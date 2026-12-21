package com.example.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.location.LocationTrackingService

object NotificationHelper {
    const val CHANNEL_OFFERS = "taplink_offers"
    const val CHANNEL_LOCATION = "taplink_location"
    const val LOCATION_NOTIFICATION_ID = 7001
    private const val OFFER_TAG = "taplink_offer"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val offersChannel = NotificationChannel(
            CHANNEL_OFFERS,
            context.getString(R.string.channel_offers_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_offers_desc)
            enableVibration(true)
        }

        val locationChannel = NotificationChannel(
            CHANNEL_LOCATION,
            context.getString(R.string.channel_location_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_location_desc)
            setShowBadge(false)
        }

        manager.createNotificationChannel(offersChannel)
        manager.createNotificationChannel(locationChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun showOfferNotification(context: Context, alert: OfferAlert) {
        if (!hasNotificationPermission(context)) return
        createChannels(context)

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(OfferEventTracker.EXTRA_TYPE, "oferta_viaje")
            putExtra(OfferEventTracker.EXTRA_VIAJE_ID, alert.viajeId)
            putExtra(OfferEventTracker.EXTRA_EVENTO_ID, alert.eventoId)
        }
        val notificationId = offerNotificationId(alert.viajeId)
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_OFFERS)
            .setSmallIcon(R.drawable.ic_notification_pin)
            .setContentTitle(alert.title.ifBlank { context.getString(R.string.offer_default_title) })
            .setContentText(alert.body.ifBlank { context.getString(R.string.offer_default_body) })
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(OFFER_TAG, notificationId, notification)
        }
    }

    fun clearOfferNotifications(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            manager.activeNotifications
                .filter { it.tag == OFFER_TAG || it.id != LOCATION_NOTIFICATION_ID }
                .forEach { manager.cancel(it.tag, it.id) }
        } else {
            manager.cancelAll()
        }
    }

    fun buildLocationForegroundNotification(context: Context): Notification {
        createChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            LOCATION_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(context, LocationTrackingService::class.java).apply {
            action = LocationTrackingService.ACTION_STOP_USER
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            LOCATION_NOTIFICATION_ID + 1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_LOCATION)
            .setSmallIcon(R.drawable.ic_notification_pin)
            .setContentTitle(context.getString(R.string.location_service_title))
            .setContentText(context.getString(R.string.location_service_body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPendingIntent)
            .addAction(0, context.getString(R.string.location_service_stop), stopPendingIntent)
            .build()
    }

    private fun offerNotificationId(viajeId: String): Int {
        // Stable ID per viaje_id so a re-offer replaces the previous alert for the same trip
        return 10_000 + (viajeId.hashCode() and 0x0FFF_FFFF)
    }
}
