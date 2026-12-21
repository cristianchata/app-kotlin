package com.example.ui

import com.example.location.LocationTrackingSnapshot
import com.example.push.OfferAlert

enum class PermissionUiStatus {
    GRANTED,
    NEEDED,
    DENIED_PERMANENTLY,
}

enum class BannerTone {
    INFO,
    WARNING,
    ERROR,
    SUCCESS,
}

data class FeedbackBanner(
    val message: String,
    val tone: BannerTone,
)

data class SessionInfo(
    val courierId: Long,
    val courierName: String,
    val connected: Boolean,
    val fcmRegistered: Boolean,
    val expiresAtIso: String,
)

sealed interface ScreenState {
    data object Restoring : ScreenState
    data class LoggedOut(
        val isSubmitting: Boolean = false,
        val errorMessage: String? = null,
        val emailError: String? = null,
        val passwordError: String? = null,
    ) : ScreenState
    data class LoggedIn(
        val session: SessionInfo,
        val isUpdatingConnection: Boolean = false,
        val isUpdatingFcm: Boolean = false,
        val isLoggingOut: Boolean = false,
        val isRefreshing: Boolean = false,
        val pendingDisconnect: Boolean = false,
        val pendingLogout: Boolean = false,
    ) : ScreenState
}

data class MainUiState(
    val screen: ScreenState = ScreenState.Restoring,
    val domain: String = "reparto.taplink.test",
    val isFirebaseConfigured: Boolean = false,
    val fcmProjectId: String? = null,
    val isPlayServicesAvailable: Boolean = true,
    val fcmErrorReason: String? = null,
    val notificationPermission: PermissionUiStatus = PermissionUiStatus.NEEDED,
    val canUseFullScreenIntent: Boolean = true,
    val alarmSoundEnabled: Boolean = true,
    val strongVibrationEnabled: Boolean = true,
    val overlayEnabled: Boolean = false,
    val canDrawOverlays: Boolean = false,
    val lastAlertDiagnostic: String? = null,
    val isAlarmRinging: Boolean = false,
    val locationPermission: PermissionUiStatus = PermissionUiStatus.NEEDED,
    val isDeviceGpsEnabled: Boolean = true,
    val fcmOptedOut: Boolean = false,
    val hasCachedFcmToken: Boolean = false,
    val locationTracking: LocationTrackingSnapshot = LocationTrackingSnapshot(),
    val activeOfferAlert: OfferAlert? = null,
    val banner: FeedbackBanner? = null,
    val showServerDialog: Boolean = false,
    val showLogoutConfirm: Boolean = false,
)
