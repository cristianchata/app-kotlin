package com.example

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.data.util.DomainValidator
import com.example.push.NotificationHelper
import com.example.push.OfferAlertService
import com.example.push.OfferEventTracker
import com.example.push.OfferOverlayManager
import com.example.ui.MainViewModel
import com.example.ui.ScreenState
import com.example.ui.components.ServerConfigDialog
import com.example.ui.components.TapLinkBrandMark
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.theme.TapLinkTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleOfferIntent(intent)

        setContent {
            TapLinkTheme {
                TapLinkRoot(
                    activity = this,
                    viewModel = viewModel,
                    onOpenExternalUrl = { url -> openSafeBrowserUrl(url) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOfferIntent(intent)
    }

    /**
     * Handles notification taps both on cold start and when resuming via `singleTop`.
     * Strictly verifies `type == "oferta_viaje"` and positive numeric `viaje_id`,
     * then reconstructs the URL using ONLY the configured HTTPS domain.
     */
    private fun handleOfferIntent(intent: Intent?) {
        val parsed = OfferEventTracker.parseOfferFromIntent(intent) ?: return
        val (viajeId, _) = parsed
        OfferEventTracker.clearOfferExtras(intent)
        OfferEventTracker.dismissActiveAlert()
        OfferAlertService.stop(this)
        OfferOverlayManager.dismiss(this)
        NotificationHelper.clearOfferNotifications(this)

        lifecycleScope.launch {
            val app = application as TapLinkApp
            val domain = app.container.repository.getDomain()
            val safeUrl = DomainValidator.buildSafeOfferUrl(
                domain = domain,
                type = DomainValidator.OFFER_EVENT_TYPE,
                viajeId = viajeId,
            ) ?: return@launch
            openSafeBrowserUrl(safeUrl)
        }
    }

    private fun openSafeBrowserUrl(url: String) {
        val uri = Uri.parse(url)
        if (uri.scheme != "https") return
        val browserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        runCatching { startActivity(browserIntent) }
            .onFailure {
                viewModel.showErrorMessage(getString(R.string.error_open_browser))
            }
    }

    fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        runCatching { startActivity(intent) }
    }

    fun openDeviceLocationSettings() {
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        runCatching { startActivity(intent) }
    }

    fun openFullScreenIntentSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.fromParts("package", packageName, null)
            }
            val opened = runCatching { startActivity(intent) }.isSuccess
            if (!opened) openAppSettings()
        } else {
            openAppSettings()
        }
    }

    fun openBatteryOptimizationSettings() {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        val opened = runCatching { startActivity(intent) }.isSuccess
        if (!opened) openAppSettings()
    }

    fun openOverlayPermissionSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        val opened = runCatching { startActivity(intent) }.isSuccess
        if (!opened) openAppSettings()
    }

    fun isNotificationPermanentlyDenied(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            )
    }

    fun isLocationPermanentlyDenied(): Boolean {
        val fineRationale = ActivityCompat.shouldShowRequestPermissionRationale(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
        val coarseRationale = ActivityCompat.shouldShowRequestPermissionRationale(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        return !fineRationale && !coarseRationale
    }
}

@Composable
private fun TapLinkRoot(
    activity: MainActivity,
    viewModel: MainViewModel,
    onOpenExternalUrl: (String) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var askedNotificationOnce by remember { mutableStateOf(false) }
    var askedLocationOnce by remember { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        askedNotificationOnce = true
        val permanentlyDenied = !granted && activity.isNotificationPermanentlyDenied()
        viewModel.onNotificationPermissionResult(granted, permanentlyDenied)
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        askedLocationOnce = true
        val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val permanentlyDenied = !granted && activity.isLocationPermanentlyDenied()
        viewModel.onLocationPermissionResult(granted, permanentlyDenied)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onAppResumed(
                    notificationDeniedPermanently = askedNotificationOnce && activity.isNotificationPermanentlyDenied(),
                    locationDeniedPermanently = askedLocationOnce && activity.isLocationPermanentlyDenied(),
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Crossfade(
            targetState = uiState.screen,
            label = "root_screen_transition",
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) { screen ->
            when (screen) {
                is ScreenState.Restoring -> {
                    RestoringSessionView()
                }
                is ScreenState.LoggedOut -> {
                    LoginScreen(
                        state = screen,
                        domain = uiState.domain,
                        isFirebaseConfigured = uiState.isFirebaseConfigured,
                        onSubmitLogin = { email, password -> viewModel.submitLogin(email, password) },
                        onOpenServerDialog = { viewModel.openServerDialog() },
                    )
                }
                is ScreenState.LoggedIn -> {
                    DashboardScreen(
                        state = screen,
                        domain = uiState.domain,
                        isFirebaseConfigured = uiState.isFirebaseConfigured,
                        fcmProjectId = uiState.fcmProjectId,
                        fcmErrorReason = uiState.fcmErrorReason,
                        notificationPermission = uiState.notificationPermission,
                        canUseFullScreenIntent = uiState.canUseFullScreenIntent,
                        alarmSoundEnabled = uiState.alarmSoundEnabled,
                        strongVibrationEnabled = uiState.strongVibrationEnabled,
                        overlayEnabled = uiState.overlayEnabled,
                        canDrawOverlays = uiState.canDrawOverlays,
                        lastAlertDiagnostic = uiState.lastAlertDiagnostic,
                        isAlarmRinging = uiState.isAlarmRinging,
                        locationPermission = uiState.locationPermission,
                        isDeviceGpsEnabled = uiState.isDeviceGpsEnabled,
                        fcmOptedOut = uiState.fcmOptedOut,
                        hasCachedFcmToken = uiState.hasCachedFcmToken,
                        locationTracking = uiState.locationTracking,
                        activeOfferAlert = uiState.activeOfferAlert,
                        banner = uiState.banner,
                        showLogoutConfirm = uiState.showLogoutConfirm,
                        onToggleConnection = { target -> viewModel.setConnected(target) },
                        onRetryDisconnect = { viewModel.retryPendingDisconnect() },
                        onRefreshStatus = { viewModel.refreshSessionFromServer(silent = false) },
                        onOpenWebPanel = { onOpenExternalUrl(viewModel.webPanelUrl()) },
                        onOpenOffer = { alert ->
                            viewModel.dismissOfferAlert()
                            viewModel.buildSafeOfferUrl(alert.viajeId)?.let(onOpenExternalUrl)
                        },
                        onDismissOffer = { viewModel.dismissOfferAlert() },
                        onDismissBanner = { viewModel.dismissBanner() },
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                activity.openAppSettings()
                            }
                        },
                        onRegisterFcm = { viewModel.syncFcmRegistration(silent = false) },
                        onWithdrawFcm = { viewModel.withdrawFcmRegistration() },
                        onToggleAlarmSound = { enabled -> viewModel.setAlarmSoundEnabled(enabled) },
                        onToggleStrongVibration = { enabled -> viewModel.setStrongVibrationEnabled(enabled) },
                        onToggleOverlay = { enabled ->
                            viewModel.setOverlayEnabled(enabled)
                            if (enabled && !OfferOverlayManager.canDrawOverlays(activity)) {
                                activity.openOverlayPermissionSettings()
                            }
                        },
                        onOpenOverlaySettings = { activity.openOverlayPermissionSettings() },
                        onOpenFullScreenSettings = { activity.openFullScreenIntentSettings() },
                        onOpenBatterySettings = { activity.openBatteryOptimizationSettings() },
                        onTestAlert = { viewModel.triggerTestOfferAlert() },
                        onTestOverlay = { viewModel.triggerTestOverlay() },
                        onSilenceAlert = { viewModel.silenceActiveOfferAlert() },
                        onRequestLocationPermission = {
                            locationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        },
                        onOpenAppSettings = { activity.openAppSettings() },
                        onOpenDeviceLocationSettings = { activity.openDeviceLocationSettings() },
                        onOpenServerDialog = { viewModel.openServerDialog() },
                        onRequestLogout = { viewModel.requestLogoutConfirmation() },
                        onDismissLogout = { viewModel.dismissLogoutConfirmation() },
                        onConfirmLogout = { viewModel.confirmLogout() },
                        onClearLocalSession = { viewModel.clearLocalSessionOnly() },
                    )
                }
            }
        }
    }

    if (uiState.showServerDialog) {
        ServerConfigDialog(
            currentDomain = uiState.domain,
            isLoggedIn = uiState.screen is ScreenState.LoggedIn,
            onDismiss = { viewModel.dismissServerDialog() },
            onSave = { rawDomain -> viewModel.saveServerDomain(rawDomain) },
        )
    }
}

@Composable
private fun RestoringSessionView() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            TapLinkBrandMark(size = 64.dp)
            CircularProgressIndicator(strokeWidth = 3.dp)
            Text(
                text = stringResource(R.string.restoring_session),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
