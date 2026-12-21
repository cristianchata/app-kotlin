package com.example.push

import com.example.TapLinkApp
import com.example.data.util.DomainValidator
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TapLinkMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val clean = token.trim()
        if (clean.isEmpty() || clean.length > 4096 || clean.any { it.isWhitespace() }) return

        val app = applicationContext as? TapLinkApp ?: return
        val repo = app.container.repository
        serviceScope.launch {
            repo.onNewFcmTokenReceived(
                context = applicationContext,
                newToken = clean,
                hasPermission = NotificationHelper.hasNotificationPermission(applicationContext),
            )
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val type = data[OfferEventTracker.EXTRA_TYPE]
        val viajeId = data[OfferEventTracker.EXTRA_VIAJE_ID]
        val eventoId = data[OfferEventTracker.EXTRA_EVENTO_ID].orEmpty()

        val app = applicationContext as? TapLinkApp ?: return
        val settings = app.container.settingsStore
        val timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

        if (type != DomainValidator.OFFER_EVENT_TYPE || !DomainValidator.isPositiveTripId(viajeId)) {
            recordDiagnostic(settings, "$timestamp · FCM ignorado (type=$type, viaje_id=$viajeId)")
            return
        }

        // Execute synchronously inside onMessageReceived so Android holds the FCM wake lock
        // until the alarm service / floating pop-up is started.
        runBlocking {
            withTimeoutOrNull(4_500L) {
                val hasToken = !app.container.tokenStore.readToken().isNullOrBlank()
                val connected = settings.getLastConnectedState()
                if (!hasToken) {
                    settings.setLastAlertDiagnostic("$timestamp · Oferta #$viajeId descartada: sin sesión")
                    return@withTimeoutOrNull
                }
                if (!connected) {
                    settings.setLastAlertDiagnostic("$timestamp · Oferta #$viajeId descartada: desconectado en app")
                    return@withTimeoutOrNull
                }

                if (OfferEventTracker.markSeenAndCheckDuplicate(eventoId)) {
                    settings.setLastAlertDiagnostic("$timestamp · Oferta #$viajeId ignorada: evento_id=$eventoId duplicado")
                    return@withTimeoutOrNull
                }

                val hasNotifBlock = message.notification != null
                val title = message.notification?.title
                    ?.takeIf { it.isNotBlank() }
                    ?: data["title"]?.takeIf { it.isNotBlank() }
                    ?: getString(com.example.R.string.offer_default_title)
                val body = message.notification?.body
                    ?.takeIf { it.isNotBlank() }
                    ?: data["body"]?.takeIf { it.isNotBlank() }
                    ?: getString(com.example.R.string.offer_default_body)

                val alert = OfferAlert(
                    viajeId = viajeId!!.trim(),
                    eventoId = eventoId.trim(),
                    title = title,
                    body = body,
                )

                val payloadKind = if (hasNotifBlock) "notification+data" else "data-only"
                val overlayEnabled = settings.isOverlayEnabled()
                val canOverlay = overlayEnabled && OfferOverlayManager.canDrawOverlays(applicationContext)

                OfferEventTracker.emitForegroundAlert(alert)
                val startedService = OfferAlertService.startOfferAlert(applicationContext, alert)

                if (startedService) {
                    settings.setLastAlertDiagnostic(
                        "$timestamp · Oferta #${alert.viajeId} recibida ($payloadKind, pop-up=${if (canOverlay) "sí" else "no"})",
                    )
                } else {
                    // Fallback when Android blocks starting mediaPlayback FGS from background:
                    // still show floating pop-up directly (no FGS needed!) plus high-priority notification.
                    if (canOverlay) {
                        OfferOverlayManager.showStandaloneFallback(
                            context = applicationContext,
                            alert = alert,
                            durationSeconds = 45,
                            onAttachResult = { attached, err ->
                                recordDiagnostic(
                                    settings,
                                    if (attached) "$timestamp · Oferta #${alert.viajeId} mostrada en pop-up directo ($payloadKind)"
                                    else "$timestamp · Error pop-up directo: $err",
                                )
                            },
                        )
                    } else {
                        settings.setLastAlertDiagnostic(
                            "$timestamp · FGS bloqueado por Android ($payloadKind); aviso normal enviado",
                        )
                    }
                    NotificationHelper.showOfferNotification(applicationContext, alert)
                }
            }
        }
    }

    private fun recordDiagnostic(settings: com.example.data.preferences.AppSettingsStore, message: String) {
        serviceScope.launch {
            settings.setLastAlertDiagnostic(message)
        }
    }
}
