package com.example.data.repository

import android.content.Context
import com.example.data.api.ApiResult
import com.example.data.api.ConnectionPayload
import com.example.data.api.DeviceTokenResponse
import com.example.data.api.LocationResponse
import com.example.data.api.LoginResponse
import com.example.data.api.SessionResponse
import com.example.data.api.TapLinkApiClient
import com.example.data.preferences.AppSettingsStore
import com.example.data.security.SecureTokenStore
import com.example.push.FcmTokenProvider
import com.example.push.FcmTokenResult
import com.example.push.NotificationHelper
import com.example.push.OfferEventTracker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class CourierRepository(
    private val apiClient: TapLinkApiClient,
    private val tokenStore: SecureTokenStore,
    private val settingsStore: AppSettingsStore,
) {
    val domainFlow: Flow<String> = settingsStore.domainFlow
    val cachedFcmTokenFlow: Flow<String?> = settingsStore.cachedFcmTokenFlow
    val pendingDisconnectFlow: Flow<Boolean> = settingsStore.pendingDisconnectFlow
    val pendingLogoutFlow: Flow<Boolean> = settingsStore.pendingLogoutFlow
    val fcmOptedOutFlow: Flow<Boolean> = settingsStore.fcmOptedOutFlow
    val alarmSoundEnabledFlow: Flow<Boolean> = settingsStore.alarmSoundEnabledFlow
    val strongVibrationEnabledFlow: Flow<Boolean> = settingsStore.strongVibrationEnabledFlow
    val overlayEnabledFlow: Flow<Boolean> = settingsStore.overlayEnabledFlow
    val lastAlertDiagnosticFlow: Flow<String?> = settingsStore.lastAlertDiagnosticFlow

    private val _fcmRegisteredUpdates = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
    val fcmRegisteredUpdates: SharedFlow<Boolean> = _fcmRegisteredUpdates.asSharedFlow()

    private val _lastFcmFetchError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val lastFcmFetchError: kotlinx.coroutines.flow.StateFlow<String?> = _lastFcmFetchError

    fun hasSavedToken(): Boolean = !tokenStore.readToken().isNullOrBlank()

    suspend fun getDomain(): String = settingsStore.getDomain()

    suspend fun changeDomain(newDomain: String) {
        val current = settingsStore.getDomain()
        if (current != newDomain) {
            // Switching environment invalidates the old session token cleanly
            clearLocalSessionOnly()
            settingsStore.setDomain(newDomain)
        }
    }

    suspend fun setAlarmSoundEnabled(enabled: Boolean) {
        settingsStore.setAlarmSoundEnabled(enabled)
    }

    suspend fun setStrongVibrationEnabled(enabled: Boolean) {
        settingsStore.setStrongVibrationEnabled(enabled)
    }

    suspend fun setOverlayEnabled(enabled: Boolean) {
        settingsStore.setOverlayEnabled(enabled)
    }

    suspend fun login(
        context: Context,
        email: String,
        password: String,
        notificationPermissionGranted: Boolean,
    ): ApiResult<LoginResponse> {
        val domain = settingsStore.getDomain()
        val fcmToken = if (notificationPermissionGranted && !settingsStore.isFcmOptedOut()) {
            resolveOrFetchFcmToken(context)
        } else {
            settingsStore.getCachedFcmToken()
                ?.takeIf { notificationPermissionGranted && !settingsStore.isFcmOptedOut() }
        }

        val result = apiClient.login(domain, email, password, fcmToken)
        if (result is ApiResult.Success) {
            tokenStore.saveToken(result.data.token)
            settingsStore.setPendingDisconnect(false)
            settingsStore.setPendingLogout(false)
            settingsStore.setLastConnectedState(result.data.repartidor.conectado)
        }
        return result
    }

    suspend fun fetchSession(): ApiResult<SessionResponse> {
        val token = tokenStore.readToken() ?: return ApiResult.Unauthorized()
        val domain = settingsStore.getDomain()
        val result = apiClient.getSession(domain, token)
        when (result) {
            is ApiResult.Success -> {
                settingsStore.setLastConnectedState(result.data.repartidor.conectado)
            }
            is ApiResult.Unauthorized -> {
                clearLocalSessionOnly()
            }
            else -> Unit
        }
        return result
    }

    suspend fun updateConnection(connected: Boolean): ApiResult<ConnectionPayload> {
        val token = tokenStore.readToken() ?: return ApiResult.Unauthorized()
        val domain = settingsStore.getDomain()
        val result = apiClient.updateConnection(domain, token, connected)
        when (result) {
            is ApiResult.Success -> {
                settingsStore.setPendingDisconnect(false)
                settingsStore.setLastConnectedState(result.data.conectado)
            }
            is ApiResult.Unauthorized -> {
                clearLocalSessionOnly()
            }
            is ApiResult.NetworkError, is ApiResult.ServerError -> {
                if (!connected) {
                    settingsStore.setPendingDisconnect(true)
                    settingsStore.setLastConnectedState(false)
                }
            }
            else -> Unit
        }
        return result
    }

    suspend fun syncFcmToken(
        context: Context,
        notificationPermissionGranted: Boolean,
    ): ApiResult<DeviceTokenResponse>? {
        val token = tokenStore.readToken() ?: return null
        val domain = settingsStore.getDomain()
        if (!notificationPermissionGranted || settingsStore.isFcmOptedOut()) {
            val result = apiClient.updateDeviceToken(domain, token, null)
            if (result is ApiResult.Unauthorized) clearLocalSessionOnly()
            return result
        }
        val fcmToken = resolveOrFetchFcmToken(context) ?: return null
        val result = apiClient.updateDeviceToken(domain, token, fcmToken)
        if (result is ApiResult.Unauthorized) clearLocalSessionOnly()
        return result
    }

    suspend fun withdrawFcmToken(): ApiResult<DeviceTokenResponse> {
        val token = tokenStore.readToken() ?: return ApiResult.Unauthorized()
        val domain = settingsStore.getDomain()
        settingsStore.setFcmOptedOut(true)
        val result = apiClient.updateDeviceToken(domain, token, null)
        if (result is ApiResult.Unauthorized) clearLocalSessionOnly()
        return result
    }

    suspend fun enableAndRegisterFcm(context: Context): ApiResult<DeviceTokenResponse>? {
        settingsStore.setFcmOptedOut(false)
        val token = tokenStore.readToken() ?: return null
        val fcmToken = resolveOrFetchFcmToken(context) ?: return null
        val domain = settingsStore.getDomain()
        val result = apiClient.updateDeviceToken(domain, token, fcmToken)
        if (result is ApiResult.Unauthorized) clearLocalSessionOnly()
        return result
    }

    suspend fun onNewFcmTokenReceived(
        context: Context,
        newToken: String,
        hasPermission: Boolean,
    ) {
        settingsStore.setCachedFcmToken(newToken)
        val bearer = tokenStore.readToken() ?: return
        if (!hasPermission || settingsStore.isFcmOptedOut()) return
        val domain = settingsStore.getDomain()
        val result = apiClient.updateDeviceToken(domain, bearer, newToken)
        when (result) {
            is ApiResult.Success -> {
                _fcmRegisteredUpdates.tryEmit(result.data.fcmRegistrado)
            }
            is ApiResult.Unauthorized -> {
                clearLocalSessionOnly()
                NotificationHelper.clearOfferNotifications(context)
            }
            else -> Unit
        }
    }

    suspend fun prefetchFcmTokenIfAllowed(context: Context, hasPermission: Boolean) {
        if (!hasPermission || settingsStore.isFcmOptedOut()) return
        resolveOrFetchFcmToken(context)
    }

    suspend fun sendLocation(
        latitude: Double,
        longitude: Double,
        timestampMs: Long,
    ): ApiResult<LocationResponse> {
        val token = tokenStore.readToken() ?: return ApiResult.Unauthorized()
        val domain = settingsStore.getDomain()
        return apiClient.updateLocation(domain, token, latitude, longitude, timestampMs)
    }

    suspend fun logout(context: Context): ApiResult<Unit> {
        val token = tokenStore.readToken()
        // Immediately stop local alerts & mark disconnected while revoking
        settingsStore.setLastConnectedState(false)
        OfferEventTracker.clearAll()
        NotificationHelper.clearOfferNotifications(context)

        if (token.isNullOrBlank()) {
            clearLocalSessionOnly()
            return ApiResult.Success(Unit)
        }

        val domain = settingsStore.getDomain()
        val result = apiClient.logout(domain, token)
        when (result) {
            is ApiResult.Success, is ApiResult.Unauthorized -> {
                clearLocalSessionOnly()
            }
            is ApiResult.NetworkError, is ApiResult.ServerError, is ApiResult.RateLimited -> {
                settingsStore.setPendingLogout(true)
            }
            else -> Unit
        }
        return result
    }

    suspend fun markDisconnectedFromServer() {
        settingsStore.setLastConnectedState(false)
        settingsStore.setPendingDisconnect(false)
    }

    suspend fun clearLocalSessionOnly() {
        tokenStore.clearToken()
        settingsStore.clearSessionFlags()
        OfferEventTracker.clearAll()
    }

    private suspend fun resolveOrFetchFcmToken(context: Context): String? {
        return when (val fetched = FcmTokenProvider.fetchToken(context)) {
            is FcmTokenResult.Available -> {
                _lastFcmFetchError.value = null
                settingsStore.setCachedFcmToken(fetched.token)
                fetched.token
            }
            is FcmTokenResult.FirebaseNotConfigured -> {
                _lastFcmFetchError.value = fetched.reason
                settingsStore.getCachedFcmToken()
            }
            is FcmTokenResult.Unavailable -> {
                _lastFcmFetchError.value = fetched.reason
                settingsStore.getCachedFcmToken()
            }
        }
    }
}
