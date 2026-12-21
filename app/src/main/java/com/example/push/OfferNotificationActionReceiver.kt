package com.example.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles the "Silenciar" action button on both foreground-service and fallback offer
 * notifications without risking background foreground-service start restrictions.
 */
class OfferNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_SILENCE_OFFER) return
        OfferAlertService.stop(context)
        OfferOverlayManager.dismiss(context)
        OfferEventTracker.dismissActiveAlert()
        NotificationHelper.clearOfferNotifications(context)
    }

    companion object {
        const val ACTION_SILENCE_OFFER = "com.example.push.ACTION_SILENCE_OFFER"
    }
}
