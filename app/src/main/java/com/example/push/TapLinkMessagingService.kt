package com.example.push

import com.example.TapLinkApp
import com.example.data.util.DomainValidator
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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

        if (type != DomainValidator.OFFER_EVENT_TYPE || !DomainValidator.isPositiveTripId(viajeId)) {
            return
        }

        val app = applicationContext as? TapLinkApp ?: return
        serviceScope.launch {
            // Discard stale offer notifications if locally logged out or disconnected
            val hasToken = !app.container.tokenStore.readToken().isNullOrBlank()
            val connected = app.container.settingsStore.getLastConnectedState()
            if (!hasToken || !connected) return@launch

            if (OfferEventTracker.markSeenAndCheckDuplicate(eventoId)) {
                return@launch
            }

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

            // Emit in-app banner for foreground sessions and trigger loud alarm + full-screen alert
            OfferEventTracker.emitForegroundAlert(alert)
            OfferAlertService.startOfferAlert(applicationContext, alert)
        }
    }
}
