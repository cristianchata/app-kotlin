package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RingVolume
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.location.LocationTrackingPhase
import com.example.location.LocationTrackingSnapshot
import com.example.push.OfferAlert
import com.example.ui.BannerTone
import com.example.ui.FeedbackBanner
import com.example.ui.PermissionUiStatus
import com.example.ui.ScreenState
import com.example.ui.components.LiveSignalDot
import com.example.ui.components.ServerDomainChip
import com.example.ui.components.SpacerH
import com.example.ui.components.SpacerW
import com.example.ui.components.StatusPill
import com.example.ui.components.TapLinkBrandMark
import com.example.ui.theme.LocalDispatchColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    state: ScreenState.LoggedIn,
    domain: String,
    isFirebaseConfigured: Boolean,
    fcmProjectId: String?,
    fcmErrorReason: String?,
    notificationPermission: PermissionUiStatus,
    canUseFullScreenIntent: Boolean,
    alarmSoundEnabled: Boolean,
    strongVibrationEnabled: Boolean,
    overlayEnabled: Boolean,
    canDrawOverlays: Boolean,
    lastAlertDiagnostic: String?,
    isAlarmRinging: Boolean,
    locationPermission: PermissionUiStatus,
    isDeviceGpsEnabled: Boolean,
    fcmOptedOut: Boolean,
    hasCachedFcmToken: Boolean,
    locationTracking: LocationTrackingSnapshot,
    activeOfferAlert: OfferAlert?,
    banner: FeedbackBanner?,
    showLogoutConfirm: Boolean,
    onToggleConnection: (Boolean) -> Unit,
    onRetryDisconnect: () -> Unit,
    onRefreshStatus: () -> Unit,
    onOpenWebPanel: () -> Unit,
    onOpenOffer: (OfferAlert) -> Unit,
    onDismissOffer: () -> Unit,
    onDismissBanner: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRegisterFcm: () -> Unit,
    onWithdrawFcm: () -> Unit,
    onToggleAlarmSound: (Boolean) -> Unit,
    onToggleStrongVibration: (Boolean) -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenFullScreenSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onTestAlert: () -> Unit,
    onTestOverlay: () -> Unit,
    onSilenceAlert: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenDeviceLocationSettings: () -> Unit,
    onOpenServerDialog: () -> Unit,
    onRequestLogout: () -> Unit,
    onDismissLogout: () -> Unit,
    onConfirmLogout: () -> Unit,
    onClearLocalSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dispatchColors = LocalDispatchColors.current
    val isConnected = state.session.connected && !state.pendingDisconnect
    val heroGlowColor by animateColorAsState(
        targetValue = when {
            state.pendingDisconnect -> dispatchColors.pending.copy(alpha = 0.14f)
            isConnected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.06f)
        },
        animationSpec = spring(),
        label = "hero_glow",
    )
    val bgColor = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(heroGlowColor, bgColor.copy(alpha = 0f)),
                        center = Offset(size.width * 0.5f, size.height * 0.04f),
                        radius = size.width * 0.9f,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.04f),
                    radius = size.width * 0.9f,
                )
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    TapLinkBrandMark(size = 42.dp)
                    Column {
                        Text(
                            text = state.session.courierName.ifBlank { stringResource(R.string.dashboard_greeting) },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(
                                R.string.dashboard_session_expires,
                                formatExpiryLabel(state.session.expiresAtIso),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefreshStatus,
                        enabled = !state.isRefreshing && !state.isLoggingOut,
                        modifier = Modifier.testTag("dashboard_refresh_button"),
                    ) {
                        if (state.isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.cd_refresh_status),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Server chip
            ServerDomainChip(
                domain = domain,
                onClick = onOpenServerDialog,
                modifier = Modifier.fillMaxWidth(),
            )

            // Active Offer Alert Banner (foreground FCM)
            AnimatedVisibility(visible = activeOfferAlert != null) {
                activeOfferAlert?.let { alert ->
                    OfferAlertCard(
                        alert = alert,
                        onOpen = { onOpenOffer(alert) },
                        onDismiss = onDismissOffer,
                    )
                }
            }

            // Feedback Banner
            AnimatedVisibility(visible = banner != null) {
                banner?.let { b ->
                    FeedbackBannerCard(
                        banner = b,
                        onDismiss = onDismissBanner,
                    )
                }
            }

            // Hero Availability Card
            AvailabilityHeroCard(
                state = state,
                isConnected = isConnected,
                onToggleConnection = onToggleConnection,
                onRetryDisconnect = onRetryDisconnect,
                onOpenWebPanel = onOpenWebPanel,
            )

            // Pending Logout Recovery Actions
            AnimatedVisibility(visible = state.pendingLogout) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = dispatchColors.pendingContainer,
                    contentColor = dispatchColors.onPendingContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.dashboard_logout_pending_banner),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onConfirmLogout,
                                modifier = Modifier.testTag("retry_logout_button"),
                            ) {
                                Text(stringResource(R.string.dashboard_retry_logout))
                            }
                            TextButton(
                                onClick = onClearLocalSession,
                                modifier = Modifier.testTag("clear_local_session_button"),
                            ) {
                                Text(stringResource(R.string.dashboard_clear_local_session))
                            }
                        }
                    }
                }
            }

            // Section header
            Text(
                text = stringResource(R.string.section_permissions_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )

            // Independent Card 1: Notifications (FCM)
            NotificationsPermissionCard(
                permission = notificationPermission,
                fcmRegistered = state.session.fcmRegistered,
                isFirebaseConfigured = isFirebaseConfigured,
                fcmProjectId = fcmProjectId,
                fcmErrorReason = fcmErrorReason,
                hasCachedToken = hasCachedFcmToken,
                fcmOptedOut = fcmOptedOut,
                isUpdating = state.isUpdatingFcm,
                onRequestPermission = onRequestNotificationPermission,
                onRegisterFcm = onRegisterFcm,
                onWithdrawFcm = onWithdrawFcm,
                onOpenSettings = onOpenAppSettings,
            )

            // Independent Card 2: Alarm & Lock-Screen Alerts
            AlarmSettingsCard(
                canUseFullScreenIntent = canUseFullScreenIntent,
                alarmSoundEnabled = alarmSoundEnabled,
                strongVibrationEnabled = strongVibrationEnabled,
                overlayEnabled = overlayEnabled,
                canDrawOverlays = canDrawOverlays,
                lastAlertDiagnostic = lastAlertDiagnostic,
                isAlarmRinging = isAlarmRinging,
                onToggleAlarmSound = onToggleAlarmSound,
                onToggleStrongVibration = onToggleStrongVibration,
                onToggleOverlay = onToggleOverlay,
                onOpenOverlaySettings = onOpenOverlaySettings,
                onOpenFullScreenSettings = onOpenFullScreenSettings,
                onOpenBatterySettings = onOpenBatterySettings,
                onTestAlert = onTestAlert,
                onTestOverlay = onTestOverlay,
                onSilenceAlert = onSilenceAlert,
            )

            // Independent Card 3: Private GPS Location
            LocationPermissionCard(
                permission = locationPermission,
                isConnected = isConnected,
                isDeviceGpsEnabled = isDeviceGpsEnabled,
                tracking = locationTracking,
                onRequestPermission = onRequestLocationPermission,
                onOpenSettings = onOpenAppSettings,
                onOpenDeviceGps = onOpenDeviceLocationSettings,
            )

            SpacerH(4.dp)

            // Logout action
            OutlinedButton(
                onClick = onRequestLogout,
                enabled = !state.isLoggingOut,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("dashboard_logout_button"),
            ) {
                if (state.isLoggingOut) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.error,
                    )
                    SpacerW(8.dp)
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    SpacerW(8.dp)
                }
                Text(
                    text = stringResource(R.string.dashboard_logout),
                    style = MaterialTheme.typography.titleSmall,
                )
            }

            SpacerH(8.dp)
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = onDismissLogout,
            title = {
                Text(
                    text = stringResource(R.string.dashboard_logout_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.dashboard_logout_confirm_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmLogout,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_logout_button"),
                ) {
                    Text(stringResource(R.string.dashboard_logout_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissLogout,
                    modifier = Modifier.testTag("cancel_logout_button"),
                ) {
                    Text(stringResource(R.string.dashboard_cancel))
                }
            },
        )
    }
}

@Composable
private fun AvailabilityHeroCard(
    state: ScreenState.LoggedIn,
    isConnected: Boolean,
    onToggleConnection: (Boolean) -> Unit,
    onRetryDisconnect: () -> Unit,
    onOpenWebPanel: () -> Unit,
) {
    val dispatchColors = LocalDispatchColors.current
    val cardContainer by animateColorAsState(
        targetValue = when {
            state.pendingDisconnect -> dispatchColors.pendingContainer
            isConnected -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surface
        },
        animationSpec = spring(),
        label = "hero_container",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            state.pendingDisconnect -> dispatchColors.onPendingContainer
            isConnected -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = spring(),
        label = "hero_content",
    )
    val borderColor = when {
        state.pendingDisconnect -> dispatchColors.pending.copy(alpha = 0.4f)
        isConnected -> Color.Transparent
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = cardContainer,
        contentColor = contentColor,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, borderColor, MaterialTheme.shapes.extraLarge)
            .testTag("availability_hero_card"),
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    LiveSignalDot(
                        color = when {
                            state.pendingDisconnect -> dispatchColors.pending
                            isConnected -> Color(0xFF6EE7B7)
                            else -> MaterialTheme.colorScheme.outline
                        },
                        isPulsing = isConnected && !state.pendingDisconnect,
                        size = 11.dp,
                    )
                    Text(
                        text = when {
                            state.isUpdatingConnection -> stringResource(R.string.dashboard_status_updating)
                            state.pendingDisconnect -> stringResource(R.string.dashboard_status_pending_disconnect)
                            isConnected -> stringResource(R.string.dashboard_status_connected)
                            else -> stringResource(R.string.dashboard_status_disconnected)
                        },
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }

                Switch(
                    checked = isConnected,
                    onCheckedChange = { checked -> onToggleConnection(checked) },
                    enabled = !state.isUpdatingConnection && !state.isLoggingOut,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.primary,
                        checkedTrackColor = Color.White,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                        uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                    modifier = Modifier.testTag("availability_switch"),
                )
            }

            Text(
                text = when {
                    state.pendingDisconnect -> stringResource(R.string.dashboard_hero_pending_disconnect_desc)
                    isConnected -> stringResource(R.string.dashboard_hero_connected_desc)
                    else -> stringResource(R.string.dashboard_hero_disconnected_desc)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor.copy(alpha = if (isConnected) 0.90f else 0.80f),
            )

            if (state.pendingDisconnect) {
                Button(
                    onClick = onRetryDisconnect,
                    enabled = !state.isUpdatingConnection,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = dispatchColors.pending,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("retry_disconnect_button"),
                ) {
                    Text(stringResource(R.string.dashboard_retry_disconnect))
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { onToggleConnection(!isConnected) },
                        enabled = !state.isUpdatingConnection && !state.isLoggingOut,
                        shape = RoundedCornerShape(14.dp),
                        colors = if (isConnected) {
                            ButtonDefaults.buttonColors(
                                containerColor = Color.White.copy(alpha = 0.18f),
                                contentColor = Color.White,
                            )
                        } else {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("availability_primary_button"),
                    ) {
                        if (state.isUpdatingConnection) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = contentColor,
                            )
                        } else {
                            Text(
                                text = if (isConnected) {
                                    stringResource(R.string.dashboard_switch_disconnect)
                                } else {
                                    stringResource(R.string.dashboard_switch_connect)
                                },
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenWebPanel,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = contentColor,
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            contentColor.copy(alpha = if (isConnected) 0.45f else 0.25f),
                        ),
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("open_web_panel_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        SpacerW(6.dp)
                        Text(
                            text = "Web",
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OfferAlertCard(
    alert: OfferAlert,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val dispatchColors = LocalDispatchColors.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = dispatchColors.pendingContainer,
        contentColor = dispatchColors.onPendingContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, dispatchColors.pending, MaterialTheme.shapes.large)
            .clickable(onClick = onOpen)
            .testTag("offer_alert_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = dispatchColors.pending,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.offer_banner_label, alert.viajeId),
                        style = MaterialTheme.typography.labelSmall,
                        color = dispatchColors.pending,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("offer_dismiss_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.offer_banner_dismiss),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = alert.title,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = alert.body,
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(
                onClick = onOpen,
                colors = ButtonDefaults.buttonColors(
                    containerColor = dispatchColors.pending,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("offer_open_web_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                SpacerW(8.dp)
                Text(stringResource(R.string.offer_banner_action))
            }
        }
    }
}

@Composable
private fun NotificationsPermissionCard(
    permission: PermissionUiStatus,
    fcmRegistered: Boolean,
    isFirebaseConfigured: Boolean,
    fcmProjectId: String?,
    fcmErrorReason: String?,
    hasCachedToken: Boolean,
    fcmOptedOut: Boolean,
    isUpdating: Boolean,
    onRequestPermission: () -> Unit,
    onRegisterFcm: () -> Unit,
    onWithdrawFcm: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val dispatchColors = LocalDispatchColors.current
    val isReady = permission == PermissionUiStatus.GRANTED && fcmRegistered && !fcmOptedOut

    val statusText: String
    val pillBg: Color
    val pillFg: Color
    val icon: ImageVector

    when {
        isReady -> {
            statusText = stringResource(R.string.notif_status_ready)
            pillBg = MaterialTheme.colorScheme.primaryContainer
            pillFg = MaterialTheme.colorScheme.onPrimaryContainer
            icon = Icons.Filled.NotificationsActive
        }
        permission == PermissionUiStatus.DENIED_PERMANENTLY -> {
            statusText = stringResource(R.string.notif_status_permission_denied)
            pillBg = MaterialTheme.colorScheme.errorContainer
            pillFg = MaterialTheme.colorScheme.onErrorContainer
            icon = Icons.Outlined.NotificationsOff
        }
        permission == PermissionUiStatus.NEEDED -> {
            statusText = stringResource(R.string.notif_status_permission_needed)
            pillBg = dispatchColors.pendingContainer
            pillFg = dispatchColors.onPendingContainer
            icon = Icons.Outlined.NotificationsOff
        }
        !isFirebaseConfigured && !hasCachedToken -> {
            statusText = stringResource(R.string.notif_status_token_missing)
            pillBg = MaterialTheme.colorScheme.surfaceVariant
            pillFg = MaterialTheme.colorScheme.onSurfaceVariant
            icon = Icons.Outlined.NotificationsOff
        }
        else -> {
            statusText = stringResource(R.string.notif_status_unregistered)
            pillBg = dispatchColors.pendingContainer
            pillFg = dispatchColors.onPendingContainer
            icon = Icons.Filled.NotificationsActive
        }
    }

    PermissionCardContainer(
        icon = icon,
        iconTint = if (isReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        title = stringResource(R.string.notif_title),
        statusText = statusText,
        pillContainerColor = pillBg,
        pillContentColor = pillFg,
        rationale = stringResource(R.string.notif_why),
    ) {
        if (isFirebaseConfigured && !fcmProjectId.isNullOrBlank()) {
            Text(
                text = "Firebase: $fcmProjectId",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!fcmRegistered && !fcmErrorReason.isNullOrBlank()) {
            Text(
                text = fcmErrorReason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("notif_diagnostic_error"),
            )
        }
        when {
            permission == PermissionUiStatus.NEEDED -> {
                Button(
                    onClick = onRequestPermission,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("notif_enable_button"),
                ) {
                    Text(stringResource(R.string.notif_action_enable))
                }
            }
            permission == PermissionUiStatus.DENIED_PERMANENTLY -> {
                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("notif_settings_button"),
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    SpacerW(6.dp)
                    Text(stringResource(R.string.notif_action_settings))
                }
            }
            !fcmRegistered && (isFirebaseConfigured || hasCachedToken) -> {
                Button(
                    onClick = onRegisterFcm,
                    enabled = !isUpdating,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("notif_register_button"),
                ) {
                    if (isUpdating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        SpacerW(8.dp)
                    }
                    Text(stringResource(R.string.notif_action_retry_register))
                }
            }
            fcmRegistered -> {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onWithdrawFcm,
                        enabled = !isUpdating,
                        modifier = Modifier.testTag("notif_withdraw_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.notif_action_unregister),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isUpdating) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AlarmSettingsCard(
    canUseFullScreenIntent: Boolean,
    alarmSoundEnabled: Boolean,
    strongVibrationEnabled: Boolean,
    overlayEnabled: Boolean,
    canDrawOverlays: Boolean,
    lastAlertDiagnostic: String?,
    isAlarmRinging: Boolean,
    onToggleAlarmSound: (Boolean) -> Unit,
    onToggleStrongVibration: (Boolean) -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenFullScreenSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onTestAlert: () -> Unit,
    onTestOverlay: () -> Unit,
    onSilenceAlert: () -> Unit,
) {
    val dispatchColors = LocalDispatchColors.current
    val statusText = stringResource(
        if (canUseFullScreenIntent) R.string.alarm_status_ready else R.string.alarm_status_limited,
    )
    val pillBg = if (canUseFullScreenIntent) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        dispatchColors.pendingContainer
    }
    val pillFg = if (canUseFullScreenIntent) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        dispatchColors.onPendingContainer
    }

    PermissionCardContainer(
        icon = Icons.Filled.RingVolume,
        iconTint = if (canUseFullScreenIntent) MaterialTheme.colorScheme.primary else dispatchColors.pending,
        title = stringResource(R.string.alarm_card_title),
        statusText = statusText,
        pillContainerColor = pillBg,
        pillContentColor = pillFg,
        rationale = stringResource(R.string.alarm_card_why),
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        AlarmToggleRow(
            icon = if (alarmSoundEnabled) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff,
            label = stringResource(R.string.alarm_toggle_sound),
            checked = alarmSoundEnabled,
            onCheckedChange = onToggleAlarmSound,
            testTag = "alarm_toggle_sound",
        )

        AlarmToggleRow(
            icon = Icons.Outlined.Vibration,
            label = stringResource(R.string.alarm_toggle_vibration),
            checked = strongVibrationEnabled,
            onCheckedChange = onToggleStrongVibration,
            testTag = "alarm_toggle_vibration",
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.alarm_overlay_section_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            AlarmToggleRow(
                icon = Icons.Outlined.Layers,
                label = stringResource(R.string.alarm_toggle_overlay),
                checked = overlayEnabled,
                onCheckedChange = onToggleOverlay,
                testTag = "alarm_toggle_overlay",
            )

            if (overlayEnabled) {
                StatusPill(
                    text = stringResource(
                        if (canDrawOverlays) R.string.alarm_overlay_status_ready
                        else R.string.alarm_overlay_status_permission,
                    ),
                    containerColor = if (canDrawOverlays) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        dispatchColors.pendingContainer
                    },
                    contentColor = if (canDrawOverlays) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        dispatchColors.onPendingContainer
                    },
                )
            }

            Text(
                text = stringResource(R.string.alarm_overlay_disclosure),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            )

            if (overlayEnabled && !canDrawOverlays) {
                Button(
                    onClick = onOpenOverlaySettings,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = dispatchColors.pending,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("alarm_overlay_permission_button"),
                ) {
                    Icon(Icons.Outlined.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                    SpacerW(8.dp)
                    Text(stringResource(R.string.alarm_action_allow_overlay))
                }
            }

            if (overlayEnabled && canDrawOverlays) {
                OutlinedButton(
                    onClick = onTestOverlay,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("alarm_test_overlay_button"),
                ) {
                    Icon(Icons.Outlined.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                    SpacerW(8.dp)
                    Text(stringResource(R.string.alarm_action_test_overlay))
                }
                Text(
                    text = stringResource(R.string.alarm_overlay_test_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                )
            }
        }

        if (!canUseFullScreenIntent) {
            Button(
                onClick = onOpenFullScreenSettings,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = dispatchColors.pending,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("alarm_fullscreen_button"),
            ) {
                Icon(Icons.Outlined.Fullscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                SpacerW(8.dp)
                Text(stringResource(R.string.alarm_action_allow_fullscreen))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = if (isAlarmRinging) onSilenceAlert else onTestAlert,
                shape = RoundedCornerShape(12.dp),
                colors = if (isAlarmRinging) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("alarm_test_button"),
            ) {
                Icon(
                    imageVector = if (isAlarmRinging) Icons.Outlined.VolumeOff else Icons.Filled.RingVolume,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                SpacerW(6.dp)
                Text(
                    text = stringResource(
                        if (isAlarmRinging) R.string.offer_action_silence else R.string.alarm_action_test,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        OutlinedButton(
            onClick = onOpenBatterySettings,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("alarm_battery_button"),
        ) {
            Icon(Icons.Outlined.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
            SpacerW(8.dp)
            Text(stringResource(R.string.alarm_action_battery))
        }

        Text(
            text = stringResource(R.string.alarm_battery_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
        )

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("alarm_diagnostic_box"),
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.alarm_diagnostic_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = lastAlertDiagnostic ?: stringResource(R.string.alarm_diagnostic_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun AlarmToggleRow(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun LocationPermissionCard(
    permission: PermissionUiStatus,
    isConnected: Boolean,
    isDeviceGpsEnabled: Boolean,
    tracking: LocationTrackingSnapshot,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDeviceGps: () -> Unit,
) {
    val dispatchColors = LocalDispatchColors.current
    val isSending = isConnected && permission == PermissionUiStatus.GRANTED &&
        isDeviceGpsEnabled &&
        (tracking.phase == LocationTrackingPhase.SENDING || tracking.phase == LocationTrackingPhase.WAITING_FIX)

    val statusText: String
    val pillBg: Color
    val pillFg: Color
    val icon: ImageVector

    when {
        permission == PermissionUiStatus.DENIED_PERMANENTLY -> {
            statusText = stringResource(R.string.loc_status_permission_denied)
            pillBg = MaterialTheme.colorScheme.errorContainer
            pillFg = MaterialTheme.colorScheme.onErrorContainer
            icon = Icons.Outlined.LocationOff
        }
        permission == PermissionUiStatus.NEEDED -> {
            statusText = stringResource(R.string.loc_status_permission_needed)
            pillBg = dispatchColors.pendingContainer
            pillFg = dispatchColors.onPendingContainer
            icon = Icons.Outlined.LocationOff
        }
        !isDeviceGpsEnabled -> {
            statusText = stringResource(R.string.loc_status_gps_off)
            pillBg = dispatchColors.pendingContainer
            pillFg = dispatchColors.onPendingContainer
            icon = Icons.Outlined.LocationOff
        }
        tracking.phase == LocationTrackingPhase.CONFLICT_DISCONNECTED -> {
            statusText = stringResource(R.string.loc_status_conflict)
            pillBg = dispatchColors.pendingContainer
            pillFg = dispatchColors.onPendingContainer
            icon = Icons.Outlined.LocationOff
        }
        !isConnected -> {
            statusText = stringResource(R.string.loc_status_paused)
            pillBg = MaterialTheme.colorScheme.surfaceVariant
            pillFg = MaterialTheme.colorScheme.onSurfaceVariant
            icon = Icons.Outlined.LocationOn
        }
        tracking.phase == LocationTrackingPhase.RETRYING_NETWORK -> {
            statusText = stringResource(R.string.loc_status_error_retry)
            pillBg = dispatchColors.pendingContainer
            pillFg = dispatchColors.onPendingContainer
            icon = Icons.Filled.LocationOn
        }
        tracking.phase == LocationTrackingPhase.REJECTED_SAMPLE -> {
            statusText = stringResource(R.string.loc_status_rejected)
            pillBg = MaterialTheme.colorScheme.errorContainer
            pillFg = MaterialTheme.colorScheme.onErrorContainer
            icon = Icons.Filled.LocationOn
        }
        tracking.phase == LocationTrackingPhase.SENDING -> {
            statusText = stringResource(R.string.loc_status_sending)
            pillBg = MaterialTheme.colorScheme.primaryContainer
            pillFg = MaterialTheme.colorScheme.onPrimaryContainer
            icon = Icons.Filled.LocationOn
        }
        else -> {
            statusText = stringResource(R.string.loc_status_waiting_fix)
            pillBg = MaterialTheme.colorScheme.primaryContainer
            pillFg = MaterialTheme.colorScheme.onPrimaryContainer
            icon = Icons.Filled.LocationOn
        }
    }

    PermissionCardContainer(
        icon = icon,
        iconTint = if (isSending) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        title = stringResource(R.string.loc_title),
        statusText = statusText,
        pillContainerColor = pillBg,
        pillContentColor = pillFg,
        rationale = stringResource(R.string.loc_why),
    ) {
        if (permission == PermissionUiStatus.GRANTED && tracking.lastSentLat != null && tracking.lastSentLon != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.loc_last_coords,
                        tracking.lastSentLat,
                        tracking.lastSentLon,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                tracking.lastSentAtMs?.let { ts ->
                    Text(
                        text = stringResource(R.string.loc_last_sent, formatClockTime(ts)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (permission == PermissionUiStatus.GRANTED && isConnected) {
            Text(
                text = stringResource(R.string.loc_not_sent_yet),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        when {
            permission == PermissionUiStatus.NEEDED -> {
                Button(
                    onClick = onRequestPermission,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("loc_enable_button"),
                ) {
                    Text(stringResource(R.string.loc_action_enable))
                }
            }
            permission == PermissionUiStatus.DENIED_PERMANENTLY -> {
                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("loc_settings_button"),
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    SpacerW(6.dp)
                    Text(stringResource(R.string.loc_action_settings))
                }
            }
            !isDeviceGpsEnabled -> {
                OutlinedButton(
                    onClick = onOpenDeviceGps,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("loc_device_gps_button"),
                ) {
                    Text(stringResource(R.string.loc_action_device_gps))
                }
            }
        }

        Text(
            text = stringResource(R.string.loc_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
        )
    }
}

@Composable
private fun PermissionCardContainer(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    statusText: String,
    pillContainerColor: Color,
    pillContentColor: Color,
    rationale: String,
    footer: @Composable () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    StatusPill(
                        text = statusText,
                        containerColor = pillContainerColor,
                        contentColor = pillContentColor,
                    )
                }
            }
            Text(
                text = rationale,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            footer()
        }
    }
}

@Composable
private fun FeedbackBannerCard(
    banner: FeedbackBanner,
    onDismiss: () -> Unit,
) {
    val dispatchColors = LocalDispatchColors.current
    val (bg, fg, icon) = when (banner.tone) {
        BannerTone.ERROR -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Outlined.ErrorOutline,
        )
        BannerTone.WARNING -> Triple(
            dispatchColors.pendingContainer,
            dispatchColors.onPendingContainer,
            Icons.Outlined.WarningAmber,
        )
        BannerTone.SUCCESS -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Outlined.Info,
        )
        BannerTone.INFO -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Outlined.Info,
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
            .testTag("feedback_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
        Text(
            text = banner.message,
            style = MaterialTheme.typography.bodyMedium,
            color = fg,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.offer_banner_dismiss),
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun formatClockTime(timestampMs: Long): String {
    return remember(timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
    }
}

private fun formatExpiryLabel(iso: String): String {
    // Extract yyyy-MM-dd gracefully without failing on varying timezone offsets
    return if (iso.length >= 10) iso.substring(0, 10) else iso
}
