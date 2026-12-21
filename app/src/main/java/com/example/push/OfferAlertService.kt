package com.example.push

import android.app.KeyguardManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.ContextCompat
import com.example.R
import com.example.TapLinkApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Foreground service that plays a loud looping ringtone and strong repeating vibration pattern
 * for incoming offer alerts (up to 45 s), holds a bounded partial wake lock while ringing,
 * and shows a lock-screen-visible full-screen intent notification pointing to [OfferAlertActivity].
 */
class OfferAlertService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var countdownJob: Job? = null
    private var unlockReceiverRegistered = false
    private var pendingUnlockAlert: OfferAlert? = null

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != Intent.ACTION_USER_PRESENT) return
            val alert = pendingUnlockAlert ?: return
            val remaining = _remainingSeconds.value
            if (!_isRinging.value || remaining <= 0) return
            if (!OfferOverlayManager.canDrawOverlays(this@OfferAlertService)) return
            showOverlayForAlert(alert = alert, isTest = _isTestMode.value, remainingSeconds = remaining)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAlertAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START_OVERLAY_TEST -> {
                if (!OfferOverlayManager.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val alert = OfferAlert(
                    viajeId = "0",
                    eventoId = "overlay_test",
                    title = getString(R.string.offer_overlay_test_title),
                    body = getString(R.string.offer_overlay_test_body),
                )
                if (!startForegroundCompat(alert, isTest = true)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                stopAudioAndVibration()
                unregisterUnlockReceiver()
                _activeOffer.value = alert
                _isTestMode.value = true
                _isRinging.value = true
                _remainingSeconds.value = OVERLAY_TEST_DURATION_SECONDS

                showOverlayForAlert(
                    alert = alert,
                    isTest = true,
                    remainingSeconds = OVERLAY_TEST_DURATION_SECONDS,
                )
                startCountdown(OVERLAY_TEST_DURATION_SECONDS)
                return START_NOT_STICKY
            }
            ACTION_START_ALERT, ACTION_START_TEST_ALERT -> {
                val isTest = intent.action == ACTION_START_TEST_ALERT
                val alert = OfferAlert(
                    viajeId = intent.getStringExtra(EXTRA_VIAJE_ID)
                        ?: if (isTest) "0" else return START_NOT_STICKY,
                    eventoId = intent.getStringExtra(EXTRA_EVENTO_ID).orEmpty(),
                    title = intent.getStringExtra(EXTRA_TITLE)
                        ?: getString(if (isTest) R.string.offer_test_title else R.string.offer_default_title),
                    body = intent.getStringExtra(EXTRA_BODY)
                        ?: getString(if (isTest) R.string.offer_test_body else R.string.offer_default_body),
                )
                val durationSeconds = if (isTest) TEST_DURATION_SECONDS else OFFER_DURATION_SECONDS

                if (!startForegroundCompat(alert, isTest)) {
                    // Android 12+ may restrict starting a mediaPlayback FGS from background.
                    // Use an independent scope so stopSelf() does not cancel showing the floating pop-up.
                    if (!isTest) {
                        val appCtx = applicationContext
                        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                            val app = appCtx as? TapLinkApp
                            val settings = app?.container?.settingsStore
                            val overlayEnabled = settings?.isOverlayEnabled() ?: false
                            val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                            if (overlayEnabled && OfferOverlayManager.canDrawOverlays(appCtx)) {
                                OfferOverlayManager.showStandaloneFallback(
                                    context = appCtx,
                                    alert = alert,
                                    durationSeconds = OFFER_DURATION_SECONDS,
                                    onAttachResult = { attached, err ->
                                        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                                            settings?.setLastAlertDiagnostic(
                                                if (attached) "$ts · Oferta #${alert.viajeId} mostrada en pop-up (respaldo sin FGS)"
                                                else "$ts · Error pop-up respaldo: $err",
                                            )
                                        }
                                    },
                                )
                            } else {
                                settings?.setLastAlertDiagnostic("$ts · FGS bloqueado al recibir oferta #${alert.viajeId}")
                            }
                        }
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                acquireWakeLock(durationSeconds * 1000L + 5_000L)
                _activeOffer.value = alert
                _isTestMode.value = isTest
                _isRinging.value = true
                _remainingSeconds.value = durationSeconds

                val lockedOrScreenOff = isDeviceLockedOrScreenOff()

                // Start looping audio, vibration, and optional floating pop-up based on preferences
                serviceScope.launch {
                    val app = applicationContext as? TapLinkApp
                    val soundEnabled = app?.container?.settingsStore?.isAlarmSoundEnabled() ?: true
                    val vibrationEnabled = app?.container?.settingsStore?.isStrongVibrationEnabled() ?: true
                    val overlayEnabled = app?.container?.settingsStore?.isOverlayEnabled() ?: false
                    val canOverlay = overlayEnabled && OfferOverlayManager.canDrawOverlays(this@OfferAlertService)

                    stopAudioAndVibration()
                    if (soundEnabled) startLoopingRingtone()
                    if (vibrationEnabled) startContinuousVibration()

                    if (canOverlay) {
                        if (!isTest) {
                            pendingUnlockAlert = alert
                            registerUnlockReceiver()
                        }
                        if (!lockedOrScreenOff) {
                            showOverlayForAlert(alert = alert, isTest = isTest, remainingSeconds = durationSeconds)
                        } else {
                            launchFullScreenActivity(alert, isTest = isTest)
                        }
                    } else {
                        unregisterUnlockReceiver()
                        launchFullScreenActivity(alert, isTest = isTest)
                    }
                }

                startCountdown(durationSeconds)
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopAlertResources()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(alert: OfferAlert, isTest: Boolean): Boolean {
        val notification = NotificationHelper.buildOfferAlarmNotification(this, alert, isTest)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NotificationHelper.OFFER_ALARM_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NotificationHelper.OFFER_ALARM_NOTIFICATION_ID, notification)
            }
        }.onFailure {
            if (!isTest) {
                NotificationHelper.showOfferNotification(this, alert)
            }
        }.isSuccess
    }

    private fun startCountdown(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = serviceScope.launch {
            var remaining = seconds
            while (remaining > 0) {
                _remainingSeconds.value = remaining
                OfferOverlayManager.updateCountdown(this@OfferAlertService, remaining)
                delay(1_000L)
                remaining--
            }
            stopAlertAndSelf()
        }
    }

    private fun showOverlayForAlert(alert: OfferAlert, isTest: Boolean, remainingSeconds: Int) {
        OfferOverlayManager.show(
            context = this,
            alert = alert,
            isTest = isTest,
            remainingSeconds = remainingSeconds,
            onOpenWeb = { openOfferFromOverlay(alert) },
            onSilence = { stopAlertAndSelf() },
            onAttachResult = { attached, err ->
                if (attached) {
                    val kind = if (isTest) "prueba" else "oferta #${alert.viajeId}"
                    saveDiagnostic("Pop-up mostrado correctamente ($kind)")
                } else {
                    saveDiagnostic("No se pudo mostrar pop-up: $err")
                }
            },
        )
    }

    private fun saveDiagnostic(text: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        serviceScope.launch {
            val app = applicationContext as? TapLinkApp ?: return@launch
            app.container.settingsStore.setLastAlertDiagnostic("$ts · $text")
        }
    }

    private fun openOfferFromOverlay(alert: OfferAlert) {
        OfferEventTracker.dismissActiveAlert()
        stopAlertResources()
        NotificationHelper.clearOfferNotifications(this)
        OfferOverlayManager.openSafeOfferUrl(this, alert.viajeId)
        stopAlertAndSelf()
    }

    private fun launchFullScreenActivity(alert: OfferAlert, isTest: Boolean) {
        runCatching {
            startActivity(
                OfferAlertActivity.createIntent(
                    context = this,
                    alert = alert,
                    isTest = isTest,
                    openWebImmediately = false,
                ),
            )
        }
    }

    private fun isDeviceLockedOrScreenOff(): Boolean {
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        return keyguard.isKeyguardLocked || !powerManager.isInteractive
    }

    private fun registerUnlockReceiver() {
        if (unlockReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                this,
                unlockReceiver,
                IntentFilter(Intent.ACTION_USER_PRESENT),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            unlockReceiverRegistered = true
        }
    }

    private fun unregisterUnlockReceiver() {
        if (!unlockReceiverRegistered) return
        runCatching { unregisterReceiver(unlockReceiver) }
        unlockReceiverRegistered = false
        pendingUnlockAlert = null
    }

    private fun startLoopingRingtone() {
        runCatching {
            val audioMgr = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager = audioMgr
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener { /* keep ringing until timeout or dismiss */ }
                    .build()
                audioFocusRequest = request
                audioMgr.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                audioMgr.requestAudioFocus(
                    null,
                    AudioManager.STREAM_ALARM,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                )
            }

            val player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(this@OfferAlertService, NotificationHelper.resolveAlertRingtoneUri())
                isLooping = true
                setVolume(1.0f, 1.0f)
                prepare()
                start()
            }
            mediaPlayer = player
        }
    }

    private fun startContinuousVibration() {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                mgr.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vib.hasVibrator()) return
            vibrator = vib

            val pattern = longArrayOf(0L, 650L, 250L, 650L, 250L, 950L, 450L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amplitudes = intArrayOf(0, 255, 0, 255, 0, 255, 0)
                val effect = VibrationEffect.createWaveform(pattern, amplitudes, 0)
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vib.vibrate(effect, attributes)
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, 0)
            }
        }
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        runCatching {
            releaseWakeLock()
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "taplink:offer_alert_wake",
            ).apply {
                setReferenceCounted(false)
                acquire(timeoutMs)
            }
            wakeLock = lock
        }
    }

    private fun stopAudioAndVibration() {
        runCatching {
            mediaPlayer?.let { player ->
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        mediaPlayer = null

        runCatching {
            val audioMgr = audioManager
            if (audioMgr != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    audioFocusRequest?.let { audioMgr.abandonAudioFocusRequest(it) }
                } else {
                    @Suppress("DEPRECATION")
                    audioMgr.abandonAudioFocus(null)
                }
            }
        }
        audioFocusRequest = null

        runCatching { vibrator?.cancel() }
        vibrator = null
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    private fun stopAlertResources() {
        countdownJob?.cancel()
        countdownJob = null
        unregisterUnlockReceiver()
        OfferOverlayManager.dismiss(this)
        stopAudioAndVibration()
        releaseWakeLock()
        _isRinging.value = false
        _remainingSeconds.value = 0
        _activeOffer.value = null
        _isTestMode.value = false
    }

    private fun stopAlertAndSelf() {
        stopAlertResources()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        NotificationHelper.clearOfferNotifications(this)
        stopSelf()
    }

    companion object {
        const val ACTION_START_ALERT = "com.example.push.ACTION_START_ALERT"
        const val ACTION_START_TEST_ALERT = "com.example.push.ACTION_START_TEST_ALERT"
        const val ACTION_START_OVERLAY_TEST = "com.example.push.ACTION_START_OVERLAY_TEST"
        const val ACTION_STOP = "com.example.push.ACTION_STOP"

        private const val EXTRA_VIAJE_ID = "extra_viaje_id"
        private const val EXTRA_EVENTO_ID = "extra_evento_id"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_BODY = "extra_body"

        private const val OFFER_DURATION_SECONDS = 45
        private const val TEST_DURATION_SECONDS = 5
        private const val OVERLAY_TEST_DURATION_SECONDS = 8

        private val _isRinging = MutableStateFlow(false)
        val isRinging: StateFlow<Boolean> = _isRinging.asStateFlow()

        private val _remainingSeconds = MutableStateFlow(0)
        val remainingSeconds: StateFlow<Int> = _remainingSeconds.asStateFlow()

        private val _activeOffer = MutableStateFlow<OfferAlert?>(null)
        val activeOffer: StateFlow<OfferAlert?> = _activeOffer.asStateFlow()

        private val _isTestMode = MutableStateFlow(false)
        val isTestMode: StateFlow<Boolean> = _isTestMode.asStateFlow()

        fun startOfferAlert(context: Context, alert: OfferAlert): Boolean {
            val intent = Intent(context, OfferAlertService::class.java).apply {
                action = ACTION_START_ALERT
                putExtra(EXTRA_VIAJE_ID, alert.viajeId)
                putExtra(EXTRA_EVENTO_ID, alert.eventoId)
                putExtra(EXTRA_TITLE, alert.title)
                putExtra(EXTRA_BODY, alert.body)
            }
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            }.isSuccess
        }

        fun startTestAlert(context: Context) {
            val intent = Intent(context, OfferAlertService::class.java).apply {
                action = ACTION_START_TEST_ALERT
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun startOverlayTest(context: Context) {
            val intent = Intent(context, OfferAlertService::class.java).apply {
                action = ACTION_START_OVERLAY_TEST
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            OfferOverlayManager.dismiss(context)
            val intent = Intent(context, OfferAlertService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(intent) }
            _isRinging.value = false
            _remainingSeconds.value = 0
            _activeOffer.value = null
            _isTestMode.value = false
        }
    }
}
