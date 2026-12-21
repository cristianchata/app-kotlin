package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.TapLinkApp
import com.example.data.api.ApiResult
import com.example.data.util.DomainValidator
import com.example.location.LocationStateBus
import com.example.location.LocationTrackingPhase
import com.example.location.LocationTrackingService
import com.example.push.FcmTokenProvider
import com.example.push.NotificationHelper
import com.example.push.OfferAlertService
import com.example.push.OfferEventTracker
import com.example.push.OfferOverlayManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TapLinkApp
    private val repo = app.container.repository
    private val connectivityManager =
        application.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val initialFcmDiagnostic = FcmTokenProvider.getDiagnostic(application)
    private val _uiState = MutableStateFlow(
        MainUiState(
            isFirebaseConfigured = initialFcmDiagnostic.isFirebaseConfigured,
            fcmProjectId = initialFcmDiagnostic.projectId,
            isPlayServicesAvailable = initialFcmDiagnostic.isPlayServicesAvailable,
            fcmErrorReason = initialFcmDiagnostic.lastErrorReason,
        ),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var hasCompletedInitialRestore = false
    private var lastNotificationGranted = false
    private var networkCallbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val current = _uiState.value.screen
            if (current is ScreenState.LoggedIn && current.pendingDisconnect) {
                retryPendingDisconnect()
            }
        }
    }

    init {
        refreshPermissionAndHardwareSnapshot(notificationDeniedPermanently = false, locationDeniedPermanently = false)
        observeRepositoryStreams()
        observeAlarmState()
        observeFcmRegistrationUpdates()
        observeLocationBus()
        observeOfferAlerts()
        registerNetworkCallback()
        prefetchFcmToken()
        restoreSessionIfPresent()
    }

    override fun onCleared() {
        if (networkCallbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            networkCallbackRegistered = false
        }
        super.onCleared()
    }

    private fun registerNetworkCallback() {
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
            networkCallbackRegistered = true
        }
    }

    private fun observeRepositoryStreams() {
        viewModelScope.launch {
            combine(
                repo.domainFlow,
                repo.cachedFcmTokenFlow,
                repo.pendingDisconnectFlow,
                repo.pendingLogoutFlow,
                repo.fcmOptedOutFlow,
            ) { domain, fcmToken, pendingDisconnect, pendingLogout, fcmOptedOut ->
                RepoSnapshot(domain, !fcmToken.isNullOrBlank(), pendingDisconnect, pendingLogout, fcmOptedOut)
            }.collect { snap ->
                _uiState.update { current ->
                    val updatedScreen = when (val s = current.screen) {
                        is ScreenState.LoggedIn -> s.copy(
                            pendingDisconnect = snap.pendingDisconnect,
                            pendingLogout = snap.pendingLogout,
                        )
                        else -> s
                    }
                    current.copy(
                        domain = snap.domain,
                        hasCachedFcmToken = snap.hasCachedFcmToken,
                        fcmOptedOut = snap.fcmOptedOut,
                        screen = updatedScreen,
                    )
                }
            }
        }
    }

    private fun observeAlarmState() {
        viewModelScope.launch {
            combine(
                repo.alarmSoundEnabledFlow,
                repo.strongVibrationEnabledFlow,
                repo.overlayEnabledFlow,
                repo.lastAlertDiagnosticFlow,
                OfferAlertService.isRinging,
            ) { soundEnabled, vibrationEnabled, overlayEnabled, diagnostic, isRinging ->
                AlarmUiSnapshot(soundEnabled, vibrationEnabled, overlayEnabled, diagnostic, isRinging)
            }.collect { snap ->
                _uiState.update { current ->
                    current.copy(
                        alarmSoundEnabled = snap.soundEnabled,
                        strongVibrationEnabled = snap.vibrationEnabled,
                        overlayEnabled = snap.overlayEnabled,
                        lastAlertDiagnostic = snap.diagnostic,
                        isAlarmRinging = snap.isRinging,
                    )
                }
            }
        }
    }

    private fun observeFcmRegistrationUpdates() {
        viewModelScope.launch {
            repo.fcmRegisteredUpdates.collect { registered ->
                _uiState.update { current ->
                    val s = current.screen
                    if (s is ScreenState.LoggedIn) {
                        current.copy(
                            fcmErrorReason = null,
                            screen = s.copy(session = s.session.copy(fcmRegistered = registered)),
                        )
                    } else {
                        current
                    }
                }
            }
        }
        viewModelScope.launch {
            repo.lastFcmFetchError.collect { reason ->
                if (reason != null) {
                    _uiState.update { it.copy(fcmErrorReason = reason) }
                }
            }
        }
    }

    private fun prefetchFcmToken() {
        viewModelScope.launch {
            repo.prefetchFcmTokenIfAllowed(
                context = app,
                hasPermission = NotificationHelper.hasNotificationPermission(app),
            )
        }
    }

    private fun observeLocationBus() {
        viewModelScope.launch {
            LocationStateBus.state.collect { snapshot ->
                _uiState.update { it.copy(locationTracking = snapshot) }
                when (snapshot.phase) {
                    LocationTrackingPhase.CONFLICT_DISCONNECTED -> {
                        OfferAlertService.stop(app)
                        NotificationHelper.clearOfferNotifications(app)
                        _uiState.update { current ->
                            val s = current.screen
                            if (s is ScreenState.LoggedIn && s.session.connected) {
                                current.copy(
                                    screen = s.copy(
                                        session = s.session.copy(connected = false),
                                        pendingDisconnect = false,
                                    ),
                                    banner = FeedbackBanner(
                                        app.getString(R.string.error_disconnected_conflict),
                                        BannerTone.WARNING,
                                    ),
                                )
                            } else {
                                current
                            }
                        }
                    }
                    LocationTrackingPhase.UNAUTHORIZED -> {
                        forceReturnToLogin(app.getString(R.string.error_session_expired))
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun observeOfferAlerts() {
        viewModelScope.launch {
            OfferEventTracker.activeAlert.collect { alert ->
                _uiState.update { current ->
                    val s = current.screen
                    val showAlert = s is ScreenState.LoggedIn && s.session.connected && !s.pendingDisconnect
                    current.copy(activeOfferAlert = if (showAlert) alert else null)
                }
            }
        }
    }

    fun refreshPermissionAndHardwareSnapshot(
        notificationDeniedPermanently: Boolean,
        locationDeniedPermanently: Boolean,
    ) {
        val notifGranted = NotificationHelper.hasNotificationPermission(app)
        val fullScreenAllowed = NotificationHelper.canUseFullScreenIntent(app)
        val overlayAllowed = OfferOverlayManager.canDrawOverlays(app)
        val locGranted = LocationTrackingService.hasLocationPermission(app)
        val gpsEnabled = LocationTrackingService.isDeviceLocationEnabled(app)
        lastNotificationGranted = notifGranted

        val fcmDiagnostic = FcmTokenProvider.getDiagnostic(app)
        _uiState.update { current ->
            current.copy(
                notificationPermission = when {
                    notifGranted -> PermissionUiStatus.GRANTED
                    notificationDeniedPermanently -> PermissionUiStatus.DENIED_PERMANENTLY
                    else -> PermissionUiStatus.NEEDED
                },
                canUseFullScreenIntent = fullScreenAllowed,
                canDrawOverlays = overlayAllowed,
                locationPermission = when {
                    locGranted -> PermissionUiStatus.GRANTED
                    locationDeniedPermanently -> PermissionUiStatus.DENIED_PERMANENTLY
                    else -> PermissionUiStatus.NEEDED
                },
                isDeviceGpsEnabled = gpsEnabled,
                isFirebaseConfigured = fcmDiagnostic.isFirebaseConfigured,
                fcmProjectId = fcmDiagnostic.projectId,
                isPlayServicesAvailable = fcmDiagnostic.isPlayServicesAvailable,
                fcmErrorReason = fcmDiagnostic.lastErrorReason ?: repo.lastFcmFetchError.value,
            )
        }

        // Start location tracking if connected and permission was just granted
        val s = _uiState.value.screen
        if (s is ScreenState.LoggedIn && s.session.connected && !s.pendingDisconnect && locGranted) {
            LocationTrackingService.start(app)
        }
    }

    fun onAppResumed(
        notificationDeniedPermanently: Boolean,
        locationDeniedPermanently: Boolean,
    ) {
        refreshPermissionAndHardwareSnapshot(notificationDeniedPermanently, locationDeniedPermanently)
        if (!hasCompletedInitialRestore) return
        val current = _uiState.value.screen
        if (current is ScreenState.LoggedIn) {
            if (current.pendingDisconnect) {
                retryPendingDisconnect()
            } else {
                refreshSessionFromServer(silent = true)
            }
        }
    }

    private fun restoreSessionIfPresent() {
        viewModelScope.launch {
            if (!repo.hasSavedToken()) {
                hasCompletedInitialRestore = true
                _uiState.update { it.copy(screen = ScreenState.LoggedOut()) }
                return@launch
            }

            when (val result = repo.fetchSession()) {
                is ApiResult.Success -> {
                    val info = SessionInfo(
                        courierId = result.data.repartidor.id,
                        courierName = result.data.repartidor.name,
                        connected = result.data.repartidor.conectado,
                        fcmRegistered = result.data.fcmRegistrado,
                        expiresAtIso = result.data.expiraEn,
                    )
                    hasCompletedInitialRestore = true
                    _uiState.update { it.copy(screen = ScreenState.LoggedIn(session = info)) }
                    applyConnectionSideEffects(info.connected)
                    // Sync FCM token silently if permission is granted and server isn't registered yet
                    if (lastNotificationGranted && !_uiState.value.fcmOptedOut && !info.fcmRegistered) {
                        syncFcmRegistration(silent = true)
                    }
                }
                is ApiResult.Unauthorized -> {
                    hasCompletedInitialRestore = true
                    LocationTrackingService.stop(app)
                    _uiState.update {
                        it.copy(
                            screen = ScreenState.LoggedOut(
                                errorMessage = app.getString(R.string.error_session_expired),
                            ),
                        )
                    }
                }
                else -> {
                    // Network or temporary server error while restoring: show Login only if no token;
                    // otherwise show friendly message on login screen or retryable logged-out state.
                    hasCompletedInitialRestore = true
                    _uiState.update {
                        it.copy(
                            screen = ScreenState.LoggedOut(
                                errorMessage = mapApiErrorMessage(result, isLogin = false),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun submitLogin(email: String, password: String) {
        val cleanEmail = email.trim()
        val emailInvalid = cleanEmail.isEmpty() || !cleanEmail.contains('@') || cleanEmail.contains(' ')
        val passwordInvalid = password.isEmpty()

        if (emailInvalid || passwordInvalid) {
            _uiState.update { current ->
                current.copy(
                    screen = ScreenState.LoggedOut(
                        emailError = if (emailInvalid) app.getString(R.string.error_email_required) else null,
                        passwordError = if (passwordInvalid) app.getString(R.string.error_password_required) else null,
                    ),
                )
            }
            return
        }

        _uiState.update { it.copy(screen = ScreenState.LoggedOut(isSubmitting = true), banner = null) }

        viewModelScope.launch {
            val result = repo.login(
                context = app,
                email = cleanEmail,
                password = password,
                notificationPermissionGranted = NotificationHelper.hasNotificationPermission(app),
            )
            when (result) {
                is ApiResult.Success -> {
                    val info = SessionInfo(
                        courierId = result.data.repartidor.id,
                        courierName = result.data.repartidor.name,
                        connected = result.data.repartidor.conectado,
                        fcmRegistered = result.data.fcmRegistrado,
                        expiresAtIso = result.data.expiraEn,
                    )
                    _uiState.update { it.copy(screen = ScreenState.LoggedIn(session = info), banner = null) }
                    applyConnectionSideEffects(info.connected)
                }
                is ApiResult.ValidationError -> {
                    val emailErr = result.fieldErrors["email"]?.firstOrNull()
                    val passErr = result.fieldErrors["password"]?.firstOrNull()
                    val generic = if (emailErr == null && passErr == null) {
                        result.firstFieldMessage ?: app.getString(R.string.error_validation_generic)
                    } else null
                    _uiState.update {
                        it.copy(
                            screen = ScreenState.LoggedOut(
                                emailError = emailErr,
                                passwordError = passErr,
                                errorMessage = generic,
                            ),
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            screen = ScreenState.LoggedOut(
                                errorMessage = mapApiErrorMessage(result, isLogin = true),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun refreshSessionFromServer(silent: Boolean = false) {
        val current = _uiState.value.screen as? ScreenState.LoggedIn ?: return
        if (current.isRefreshing || current.isUpdatingConnection || current.isLoggingOut) return

        if (!silent) {
            _uiState.update { it.copy(screen = current.copy(isRefreshing = true), banner = null) }
        }

        viewModelScope.launch {
            when (val result = repo.fetchSession()) {
                is ApiResult.Success -> {
                    val prev = _uiState.value.screen as? ScreenState.LoggedIn ?: return@launch
                    val updatedSession = SessionInfo(
                        courierId = result.data.repartidor.id,
                        courierName = result.data.repartidor.name,
                        connected = result.data.repartidor.conectado,
                        fcmRegistered = result.data.fcmRegistrado,
                        expiresAtIso = result.data.expiraEn,
                    )
                    val changedFromWebToOff = prev.session.connected && !updatedSession.connected
                    _uiState.update { state ->
                        state.copy(
                            screen = prev.copy(
                                session = updatedSession,
                                isRefreshing = false,
                                pendingDisconnect = if (!updatedSession.connected) false else prev.pendingDisconnect,
                            ),
                            banner = if (changedFromWebToOff) {
                                FeedbackBanner(app.getString(R.string.error_disconnected_conflict), BannerTone.WARNING)
                            } else {
                                state.banner
                            },
                        )
                    }
                    applyConnectionSideEffects(updatedSession.connected)
                    if (lastNotificationGranted && !_uiState.value.fcmOptedOut && !updatedSession.fcmRegistered) {
                        syncFcmRegistration(silent = true)
                    }
                }
                is ApiResult.Unauthorized -> {
                    forceReturnToLogin(app.getString(R.string.error_session_expired))
                }
                else -> {
                    val prev = _uiState.value.screen as? ScreenState.LoggedIn ?: return@launch
                    _uiState.update { state ->
                        state.copy(
                            screen = prev.copy(isRefreshing = false),
                            banner = if (!silent) {
                                FeedbackBanner(mapApiErrorMessage(result, isLogin = false), BannerTone.ERROR)
                            } else {
                                state.banner
                            },
                        )
                    }
                }
            }
        }
    }

    fun setConnected(targetConnected: Boolean) {
        val current = _uiState.value.screen as? ScreenState.LoggedIn ?: return
        if (current.isUpdatingConnection || current.isLoggingOut) return

        // Stop GPS and discard active alerts immediately upon requesting disconnect
        if (!targetConnected) {
            LocationTrackingService.stop(app)
            OfferAlertService.stop(app)
            OfferEventTracker.dismissActiveAlert()
            NotificationHelper.clearOfferNotifications(app)
        }

        _uiState.update {
            it.copy(
                screen = current.copy(isUpdatingConnection = true),
                banner = null,
            )
        }

        viewModelScope.launch {
            when (val result = repo.updateConnection(targetConnected)) {
                is ApiResult.Success -> {
                    val confirmed = result.data.conectado
                    val prev = _uiState.value.screen as? ScreenState.LoggedIn ?: return@launch
                    _uiState.update {
                        it.copy(
                            screen = prev.copy(
                                session = prev.session.copy(connected = confirmed),
                                isUpdatingConnection = false,
                                pendingDisconnect = false,
                            ),
                            banner = null,
                        )
                    }
                    applyConnectionSideEffects(confirmed)
                }
                is ApiResult.Unauthorized -> {
                    forceReturnToLogin(app.getString(R.string.error_session_expired))
                }
                is ApiResult.NetworkError, is ApiResult.ServerError -> {
                    val prev = _uiState.value.screen as? ScreenState.LoggedIn ?: return@launch
                    if (!targetConnected) {
                        _uiState.update {
                            it.copy(
                                screen = prev.copy(
                                    isUpdatingConnection = false,
                                    pendingDisconnect = true,
                                ),
                                banner = FeedbackBanner(
                                    app.getString(R.string.dashboard_hero_pending_disconnect_desc),
                                    BannerTone.WARNING,
                                ),
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                screen = prev.copy(isUpdatingConnection = false),
                                banner = FeedbackBanner(
                                    mapApiErrorMessage(result, isLogin = false),
                                    BannerTone.ERROR,
                                ),
                            )
                        }
                    }
                }
                else -> {
                    val prev = _uiState.value.screen as? ScreenState.LoggedIn ?: return@launch
                    _uiState.update {
                        it.copy(
                            screen = prev.copy(isUpdatingConnection = false),
                            banner = FeedbackBanner(
                                mapApiErrorMessage(result, isLogin = false),
                                BannerTone.ERROR,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun retryPendingDisconnect() {
        val current = _uiState.value.screen as? ScreenState.LoggedIn ?: return
        if (current.isUpdatingConnection) return
        setConnected(false)
    }

    fun onNotificationPermissionResult(granted: Boolean, permanentlyDenied: Boolean) {
        refreshPermissionAndHardwareSnapshot(
            notificationDeniedPermanently = permanentlyDenied,
            locationDeniedPermanently = _uiState.value.locationPermission == PermissionUiStatus.DENIED_PERMANENTLY,
        )
        if (_uiState.value.screen !is ScreenState.LoggedIn) return
        if (granted) {
            syncFcmRegistration(silent = false)
        } else {
            // Inform server to withdraw token when user revokes/denies notifications
            viewModelScope.launch {
                val res = repo.withdrawFcmToken()
                updateFcmStateFromResult(res, silent = true)
            }
        }
    }

    fun onLocationPermissionResult(granted: Boolean, permanentlyDenied: Boolean) {
        refreshPermissionAndHardwareSnapshot(
            notificationDeniedPermanently = _uiState.value.notificationPermission == PermissionUiStatus.DENIED_PERMANENTLY,
            locationDeniedPermanently = permanentlyDenied,
        )
        val s = _uiState.value.screen
        if (granted && s is ScreenState.LoggedIn && s.session.connected && !s.pendingDisconnect) {
            LocationTrackingService.start(app)
        }
    }

    fun syncFcmRegistration(silent: Boolean = false) {
        val current = _uiState.value.screen as? ScreenState.LoggedIn ?: return
        if (current.isUpdatingFcm) return
        _uiState.update { it.copy(screen = current.copy(isUpdatingFcm = true)) }

        viewModelScope.launch {
            val result = repo.enableAndRegisterFcm(app)
            if (result == null) {
                val prev = _uiState.value.screen as? ScreenState.LoggedIn ?: return@launch
                val diagnostic = FcmTokenProvider.getDiagnostic(app)
                val reason = repo.lastFcmFetchError.value ?: diagnostic.lastErrorReason
                val baseMessage = app.getString(
                    if (diagnostic.isFirebaseConfigured) R.string.notif_status_token_fetch_failed
                    else R.string.notif_status_token_missing,
                )
                val fullMessage = if (!reason.isNullOrBlank()) "$baseMessage ($reason)" else baseMessage
                _uiState.update {
                    it.copy(
                        isFirebaseConfigured = diagnostic.isFirebaseConfigured,
                        fcmProjectId = diagnostic.projectId,
                        isPlayServicesAvailable = diagnostic.isPlayServicesAvailable,
                        fcmErrorReason = reason,
                        screen = prev.copy(isUpdatingFcm = false),
                        banner = if (!silent) {
                            FeedbackBanner(
                                fullMessage,
                                if (diagnostic.isFirebaseConfigured) BannerTone.WARNING else BannerTone.INFO,
                            )
                        } else {
                            it.banner
                        },
                    )
                }
                return@launch
            }
            updateFcmStateFromResult(result, silent = silent)
        }
    }

    fun withdrawFcmRegistration() {
        val current = _uiState.value.screen as? ScreenState.LoggedIn ?: return
        if (current.isUpdatingFcm) return
        _uiState.update { it.copy(screen = current.copy(isUpdatingFcm = true)) }

        viewModelScope.launch {
            val result = repo.withdrawFcmToken()
            updateFcmStateFromResult(result, silent = false)
        }
    }

    private fun updateFcmStateFromResult(
        result: ApiResult<com.example.data.api.DeviceTokenResponse>,
        silent: Boolean,
    ) {
        when (result) {
            is ApiResult.Success -> {
                val prev = _uiState.value.screen as? ScreenState.LoggedIn ?: return
                _uiState.update {
                    it.copy(
                        screen = prev.copy(
                            session = prev.session.copy(fcmRegistered = result.data.fcmRegistrado),
                            isUpdatingFcm = false,
                        ),
                    )
                }
            }
            is ApiResult.Unauthorized -> {
                forceReturnToLogin(app.getString(R.string.error_session_expired))
            }
            else -> {
                val prev = _uiState.value.screen as? ScreenState.LoggedIn ?: return
                _uiState.update {
                    it.copy(
                        screen = prev.copy(isUpdatingFcm = false),
                        banner = if (!silent) {
                            FeedbackBanner(mapApiErrorMessage(result, isLogin = false), BannerTone.ERROR)
                        } else {
                            it.banner
                        },
                    )
                }
            }
        }
    }

    fun requestLogoutConfirmation() {
        _uiState.update { it.copy(showLogoutConfirm = true) }
    }

    fun dismissLogoutConfirmation() {
        _uiState.update { it.copy(showLogoutConfirm = false) }
    }

    fun confirmLogout() {
        _uiState.update { it.copy(showLogoutConfirm = false) }
        val current = _uiState.value.screen as? ScreenState.LoggedIn ?: return
        if (current.isLoggingOut) return

        // Stop GPS and clear local notifications right away
        LocationTrackingService.stop(app)
        OfferAlertService.stop(app)
        OfferEventTracker.clearAll()
        NotificationHelper.clearOfferNotifications(app)

        _uiState.update { it.copy(screen = current.copy(isLoggingOut = true), banner = null) }

        viewModelScope.launch {
            when (repo.logout(app)) {
                is ApiResult.Success, is ApiResult.Unauthorized -> {
                    _uiState.update {
                        it.copy(
                            screen = ScreenState.LoggedOut(),
                            activeOfferAlert = null,
                            banner = null,
                        )
                    }
                }
                else -> {
                    val prev = _uiState.value.screen as? ScreenState.LoggedIn ?: return@launch
                    _uiState.update {
                        it.copy(
                            screen = prev.copy(
                                isLoggingOut = false,
                                pendingLogout = true,
                            ),
                            banner = FeedbackBanner(
                                app.getString(R.string.dashboard_logout_pending_banner),
                                BannerTone.WARNING,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun clearLocalSessionOnly() {
        LocationTrackingService.stop(app)
        OfferAlertService.stop(app)
        NotificationHelper.clearOfferNotifications(app)
        viewModelScope.launch {
            repo.clearLocalSessionOnly()
            _uiState.update {
                it.copy(
                    screen = ScreenState.LoggedOut(),
                    activeOfferAlert = null,
                    banner = null,
                )
            }
        }
    }

    fun openServerDialog() {
        _uiState.update { it.copy(showServerDialog = true) }
    }

    fun dismissServerDialog() {
        _uiState.update { it.copy(showServerDialog = false) }
    }

    fun saveServerDomain(rawDomain: String): Boolean {
        val normalized = DomainValidator.normalizeAndValidate(rawDomain) ?: return false
        _uiState.update { it.copy(showServerDialog = false) }
        viewModelScope.launch {
            val changed = repo.getDomain() != normalized
            if (changed) {
                LocationTrackingService.stop(app)
                OfferAlertService.stop(app)
                NotificationHelper.clearOfferNotifications(app)
                repo.changeDomain(normalized)
                _uiState.update {
                    it.copy(
                        domain = normalized,
                        screen = ScreenState.LoggedOut(),
                        activeOfferAlert = null,
                        banner = null,
                    )
                }
            }
        }
        return true
    }

    fun dismissOfferAlert() {
        OfferAlertService.stop(app)
        NotificationHelper.clearOfferNotifications(app)
        OfferEventTracker.dismissActiveAlert()
    }

    fun setAlarmSoundEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setAlarmSoundEnabled(enabled)
        }
    }

    fun setStrongVibrationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setStrongVibrationEnabled(enabled)
        }
    }

    fun setOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setOverlayEnabled(enabled)
        }
    }

    fun triggerTestOfferAlert() {
        OfferAlertService.startTestAlert(app)
    }

    fun triggerTestOverlay() {
        OfferAlertService.startOverlayTest(app)
    }

    fun silenceActiveOfferAlert() {
        OfferAlertService.stop(app)
        OfferOverlayManager.dismiss(app)
        NotificationHelper.clearOfferNotifications(app)
    }

    fun dismissBanner() {
        _uiState.update { it.copy(banner = null) }
    }

    fun showErrorMessage(message: String) {
        _uiState.update { it.copy(banner = FeedbackBanner(message, BannerTone.ERROR)) }
    }

    fun buildSafeOfferUrl(viajeId: String): String? {
        return DomainValidator.buildSafeOfferUrl(
            domain = _uiState.value.domain,
            type = DomainValidator.OFFER_EVENT_TYPE,
            viajeId = viajeId,
        )
    }

    fun webPanelUrl(): String = DomainValidator.webPanelUrl(_uiState.value.domain)

    private fun applyConnectionSideEffects(connected: Boolean) {
        if (connected && LocationTrackingService.hasLocationPermission(app)) {
            LocationTrackingService.start(app)
        } else {
            LocationTrackingService.stop(app)
            if (!connected) {
                OfferAlertService.stop(app)
                OfferEventTracker.dismissActiveAlert()
                NotificationHelper.clearOfferNotifications(app)
            }
        }
    }

    private fun forceReturnToLogin(message: String) {
        LocationTrackingService.stop(app)
        OfferAlertService.stop(app)
        NotificationHelper.clearOfferNotifications(app)
        _uiState.update {
            it.copy(
                screen = ScreenState.LoggedOut(errorMessage = message),
                activeOfferAlert = null,
                banner = null,
            )
        }
    }

    private fun mapApiErrorMessage(result: ApiResult<*>, isLogin: Boolean): String {
        return when (result) {
            is ApiResult.Unauthorized -> {
                if (isLogin) app.getString(R.string.error_invalid_credentials)
                else app.getString(R.string.error_session_expired)
            }
            is ApiResult.Forbidden -> app.getString(R.string.error_account_disabled)
            is ApiResult.Conflict -> app.getString(R.string.error_disconnected_conflict)
            is ApiResult.RateLimited -> app.getString(R.string.error_rate_limited, result.retryAfterSeconds)
            is ApiResult.ValidationError -> {
                result.firstFieldMessage ?: app.getString(R.string.error_validation_generic)
            }
            is ApiResult.NetworkError -> app.getString(R.string.error_network)
            is ApiResult.UnsupportedMedia -> app.getString(R.string.error_api_unsupported_media)
            is ApiResult.InvalidResponse -> app.getString(R.string.error_api_invalid_response)
            is ApiResult.UnexpectedHttp -> when (result.code) {
                404 -> app.getString(R.string.error_api_not_found)
                405 -> app.getString(R.string.error_api_method_not_allowed)
                419 -> app.getString(R.string.error_api_csrf)
                else -> {
                    val detail = result.serverMessage
                    if (detail != null) app.getString(R.string.error_api_unexpected_with_detail, result.code, detail)
                    else app.getString(R.string.error_api_unexpected, result.code)
                }
            }
            is ApiResult.ServerError -> {
                val detail = result.serverMessage
                if (detail != null) app.getString(R.string.error_server_with_detail, result.code, detail)
                else app.getString(R.string.error_server, result.code)
            }
            is ApiResult.Success -> ""
        }
    }

    private data class RepoSnapshot(
        val domain: String,
        val hasCachedFcmToken: Boolean,
        val pendingDisconnect: Boolean,
        val pendingLogout: Boolean,
        val fcmOptedOut: Boolean,
    )

    private data class AlarmUiSnapshot(
        val soundEnabled: Boolean,
        val vibrationEnabled: Boolean,
        val overlayEnabled: Boolean,
        val diagnostic: String?,
        val isRinging: Boolean,
    )
}
