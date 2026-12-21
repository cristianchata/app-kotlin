package com.example.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.location.LocationTrackingService

object NotificationHelper {
    const val CHANNEL_OFFERS = "taplink_offers_alarm_v2"
    private const val LEGACY_CHANNEL_OFFERS = "taplink_offers"
    const val CHANNEL_LOCATION = "taplink_location"
    const val LOCATION_NOTIFICATION_ID = 7001
    const val OFFER_ALARM_NOTIFICATION_ID = 8001
    private const val OFFER_TAG = "taplink_offer"

    private val OFFER_VIBRATION_PATTERN = longArrayOf(0L, 600L, 250L, 600L, 250L, 900L)

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Remove legacy quiet channel so device settings show only the loud alarm channel
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_OFFERS) }

        val ringtoneUri = resolveAlertRingtoneUri()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val offersChannel = NotificationChannel(
            CHANNEL_OFFERS,
            context.getString(R.string.channel_offers_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_offers_desc)
            enableVibration(true)
            vibrationPattern = OFFER_VIBRATION_PATTERN
            enableLights(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
            setSound(ringtoneUri, audioAttributes)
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

    fun resolveAlertRingtoneUri(): Uri {
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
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

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return manager.canUseFullScreenIntent()
    }

    /**
     * Builds a high-priority lock-screen-visible call-style notification with a full-screen intent
     * targeting [OfferAlertActivity], an explicit "Ver oferta en la web" button, and a "Silenciar" button.
     */
    fun buildOfferAlarmNotification(
        context: Context,
        alert: OfferAlert,
        isTest: Boolean,
    ): Notification {
        createChannels(context)

        val fullScreenIntent = OfferAlertActivity.createIntent(
            context = context,
            alert = alert,
            isTest = isTest,
            openWebImmediately = false,
        )
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            OFFER_ALARM_NOTIFICATION_ID,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val silenceIntent = Intent(context, OfferAlertService::class.java).apply {
            action = OfferAlertService.ACTION_STOP
        }
        val silencePendingIntent = PendingIntent.getService(
            context,
            OFFER_ALARM_NOTIFICATION_ID + 1,
            silenceIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_OFFERS)
            .setSmallIcon(R.drawable.ic_notification_pin)
            .setContentTitle(alert.title.ifBlank { context.getString(R.string.offer_default_title) })
            .setContentText(alert.body.ifBlank { context.getString(R.string.offer_default_body) })
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(alert.body.ifBlank { context.getString(R.string.offer_default_body) }),
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            // OfferAlertService drives the continuous looping ringtone & vibration directly
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setDeleteIntent(silencePendingIntent)
            .addAction(0, context.getString(R.string.offer_action_silence), silencePendingIntent)

        if (!isTest) {
            val openWebIntent = OfferAlertActivity.createIntent(
                context = context,
                alert = alert,
                isTest = false,
                openWebImmediately = true,
            )
            val openWebPendingIntent = PendingIntent.getActivity(
                context,
                OFFER_ALARM_NOTIFICATION_ID + 2,
                openWebIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, context.getString(R.string.offer_action_open_web), openWebPendingIntent)
        }

        return builder.build()
    }

    /**
     * Fallback high-priority notification with sound & full-screen intent when starting the
     * foreground [OfferAlertService] is restricted by the OS.
     */
    fun showOfferNotification(context: Context, alert: OfferAlert) {
        if (!hasNotificationPermission(context)) return
        createChannels(context)

        val fullScreenIntent = OfferAlertActivity.createIntent(
            context = context,
            alert = alert,
            isTest = false,
            openWebImmediately = false,
        )
        val notificationId = offerNotificationId(alert.viajeId)
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_OFFERS)
            .setSmallIcon(R.drawable.ic_notification_pin)
            .setContentTitle(alert.title.ifBlank { context.getString(R.string.offer_default_title) })
            .setContentText(alert.body.ifBlank { context.getString(R.string.offer_default_body) })
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(resolveAlertRingtoneUri())
            .setVibrate(OFFER_VIBRATION_PATTERN)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setFullScreenIntent(pendingIntent, true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(OFFER_TAG, notificationId, notification)
        }
    }

    fun clearOfferNotifications(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(OFFER_ALARM_NOTIFICATION_ID)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            manager.activeNotifications
                .filter { it.tag == OFFER_TAG || (it.id != LOCATION_NOTIFICATION_ID) }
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
        return 10_000 + (viajeId.hashCode() and 0x0FFF_FFFF)
    }
}
