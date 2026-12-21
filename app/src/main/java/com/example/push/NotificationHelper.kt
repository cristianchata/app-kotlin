package com.example.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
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

    @Volatile
    private var cachedBadgeBitmap: Bitmap? = null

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
            lightColor = ContextCompat.getColor(context, R.color.offer_notification_accent)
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
     * Builds a bold, colorized high-priority notification with a vivid lightning badge,
     * full-screen intent targeting [OfferAlertActivity], primary "Revisar y aceptar" button
     * (opens the safe HTTPS web offer), and "Silenciar" button.
     */
    fun buildOfferAlarmNotification(
        context: Context,
        alert: OfferAlert,
        isTest: Boolean,
    ): Notification {
        createChannels(context)

        val fullScreenPendingIntent = buildOfferActivityPendingIntent(
            context = context,
            requestCode = OFFER_ALARM_NOTIFICATION_ID,
            alert = alert,
            isTest = isTest,
            openWebImmediately = false,
        )
        val silencePendingIntent = buildSilencePendingIntent(
            context = context,
            requestCode = OFFER_ALARM_NOTIFICATION_ID + 1,
        )

        val title = alert.title.ifBlank { context.getString(R.string.offer_default_title) }
        val body = alert.body.ifBlank { context.getString(R.string.offer_default_body) }
        val expandedBody = if (isTest) {
            body
        } else {
            "$body\n${context.getString(R.string.offer_manual_note)}"
        }
        val subText = if (isTest) {
            context.getString(R.string.offer_notif_test_subtext)
        } else {
            context.getString(R.string.offer_notif_subtext, alert.viajeId)
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_OFFERS)
            .setSmallIcon(R.drawable.ic_notification_bolt)
            .setColor(ContextCompat.getColor(context, R.color.offer_notification_bg))
            .setColorized(true)
            .setContentTitle(title)
            .setContentText(body)
            .setSubText(subText)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText(expandedBody)
                    .setSummaryText(subText),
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

        renderLargeBadgeBitmap(context)?.let { builder.setLargeIcon(it) }

        if (!isTest) {
            val acceptPendingIntent = buildOfferActivityPendingIntent(
                context = context,
                requestCode = OFFER_ALARM_NOTIFICATION_ID + 2,
                alert = alert,
                isTest = false,
                openWebImmediately = true,
            )
            builder.addAction(
                R.drawable.ic_action_accept_web,
                context.getString(R.string.offer_action_open_web),
                acceptPendingIntent,
            )
        }

        builder.addAction(
            R.drawable.ic_action_silence,
            context.getString(R.string.offer_action_silence),
            silencePendingIntent,
        )

        return builder.build()
    }

    /**
     * Fallback high-priority notification with vivid badge, sound, vibration, full-screen intent,
     * and prominent "Revisar y aceptar" / "Silenciar" action buttons when starting the foreground
     * [OfferAlertService] is restricted by the OS.
     */
    fun showOfferNotification(context: Context, alert: OfferAlert) {
        if (!hasNotificationPermission(context)) return
        createChannels(context)

        val notificationId = offerNotificationId(alert.viajeId)
        val openAlertPendingIntent = buildOfferActivityPendingIntent(
            context = context,
            requestCode = notificationId,
            alert = alert,
            isTest = false,
            openWebImmediately = false,
        )
        val acceptPendingIntent = buildOfferActivityPendingIntent(
            context = context,
            requestCode = notificationId + 1,
            alert = alert,
            isTest = false,
            openWebImmediately = true,
        )
        val silencePendingIntent = buildSilencePendingIntent(
            context = context,
            requestCode = notificationId + 2,
        )

        val title = alert.title.ifBlank { context.getString(R.string.offer_default_title) }
        val body = alert.body.ifBlank { context.getString(R.string.offer_default_body) }
        val subText = context.getString(R.string.offer_notif_subtext, alert.viajeId)
        val expandedBody = "$body\n${context.getString(R.string.offer_manual_note)}"

        val builder = NotificationCompat.Builder(context, CHANNEL_OFFERS)
            .setSmallIcon(R.drawable.ic_notification_bolt)
            .setColor(ContextCompat.getColor(context, R.color.offer_notification_accent))
            .setContentTitle(title)
            .setContentText(body)
            .setSubText(subText)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText(expandedBody)
                    .setSummaryText(subText),
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(resolveAlertRingtoneUri())
            .setVibrate(OFFER_VIBRATION_PATTERN)
            .setLights(ContextCompat.getColor(context, R.color.offer_notification_accent), 600, 600)
            .setAutoCancel(true)
            .setContentIntent(openAlertPendingIntent)
            .setFullScreenIntent(openAlertPendingIntent, true)
            .addAction(
                R.drawable.ic_action_accept_web,
                context.getString(R.string.offer_action_open_web),
                acceptPendingIntent,
            )
            .addAction(
                R.drawable.ic_action_silence,
                context.getString(R.string.offer_action_silence),
                silencePendingIntent,
            )

        renderLargeBadgeBitmap(context)?.let { builder.setLargeIcon(it) }

        runCatching {
            NotificationManagerCompat.from(context).notify(OFFER_TAG, notificationId, builder.build())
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

    private fun buildOfferActivityPendingIntent(
        context: Context,
        requestCode: Int,
        alert: OfferAlert,
        isTest: Boolean,
        openWebImmediately: Boolean,
    ): PendingIntent {
        val intent = OfferAlertActivity.createIntent(
            context = context,
            alert = alert,
            isTest = isTest,
            openWebImmediately = openWebImmediately,
        )
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildSilencePendingIntent(context: Context, requestCode: Int): PendingIntent {
        val silenceIntent = Intent(context, OfferNotificationActionReceiver::class.java).apply {
            action = OfferNotificationActionReceiver.ACTION_SILENCE_OFFER
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            silenceIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun renderLargeBadgeBitmap(context: Context): Bitmap? {
        cachedBadgeBitmap?.let { return it }
        return runCatching {
            val drawable = ContextCompat.getDrawable(context, R.drawable.ic_offer_alert_badge)
                ?: return null
            val sizePx = 192
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, sizePx, sizePx)
            drawable.draw(canvas)
            cachedBadgeBitmap = bitmap
            bitmap
        }.getOrNull()
    }

    private fun offerNotificationId(viajeId: String): Int {
        return 10_000 + (viajeId.hashCode() and 0x0FFF_FFFF)
    }
}
