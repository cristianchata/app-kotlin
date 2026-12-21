package com.example.location

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.TapLinkApp
import com.example.data.api.ApiResult
import com.example.push.NotificationHelper
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Foreground location service active ONLY while the courier is connected and has granted location permission.
 * Sends at most one `PUT /ubicacion` request in flight at a time, retains only the latest sample on
 * intermittent network (never replays history or modifies `instante`), and stops immediately on
 * disconnect, 409, or 401.
 */
class LocationTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedClient: FusedLocationProviderClient

    private var locationCallback: LocationCallback? = null
    private var inFlightJob: Job? = null
    private var retryJob: Job? = null

    @Volatile
    private var latestPendingLocation: Location? = null

    private var lastSentTimeMs: Long? = null
    private var lastSentLat: Double? = null
    private var lastSentLon: Double? = null
    private var lastAttemptElapsedMs: Long? = null
    private var retryAttempt: Int = 0
    private var isActiveTracking: Boolean = false

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP, ACTION_STOP_USER -> {
                stopTrackingInternal(clearHistory = false)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (!hasLocationPermission(this)) {
                    LocationStateBus.update {
                        it.copy(phase = LocationTrackingPhase.MISSING_PERMISSION, isServiceRunning = false)
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat()
                startTracking()
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopTrackingInternal(clearHistory = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val notification = NotificationHelper.buildLocationForegroundNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NotificationHelper.LOCATION_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(NotificationHelper.LOCATION_NOTIFICATION_ID, notification)
        }
    }

    private fun startTracking() {
        if (isActiveTracking) return
        isActiveTracking = true
        retryAttempt = 0
        lastSentTimeMs = null
        lastSentLat = null
        lastSentLon = null
        lastAttemptElapsedMs = null
        latestPendingLocation = null

        if (!isDeviceLocationEnabled(this)) {
            LocationStateBus.update {
                it.copy(phase = LocationTrackingPhase.GPS_DISABLED, isServiceRunning = true)
            }
        } else {
            LocationStateBus.update {
                it.copy(phase = LocationTrackingPhase.WAITING_FIX, isServiceRunning = true)
            }
        }

        val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 5_000L)
            .setMinUpdateIntervalMillis(5_000L)
            .setMaxUpdateDelayMillis(10_000L)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                onNewLocation(loc)
            }
        }
        locationCallback = callback

        try {
            fusedClient.lastLocation.addOnSuccessListener { last ->
                if (last != null && isActiveTracking) {
                    onNewLocation(last)
                }
            }
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (_: SecurityException) {
            LocationStateBus.update {
                it.copy(phase = LocationTrackingPhase.MISSING_PERMISSION, isServiceRunning = false)
            }
            stopTrackingInternal(clearHistory = false)
            stopSelf()
        }
    }

    private fun onNewLocation(location: Location) {
        if (!isActiveTracking) return
        val nowWall = System.currentTimeMillis()
        val sampleTime = location.time
        if (!LocationPolicy.isValidCoordinates(location.latitude, location.longitude) ||
            !LocationPolicy.isTimestampAcceptable(sampleTime, nowWall)
        ) {
            return
        }
        // Always retain only the newest sample (never queue history)
        latestPendingLocation = location
        maybeDispatchLatest()
    }

    private fun maybeDispatchLatest() {
        if (!isActiveTracking) return
        if (inFlightJob?.isActive == true) return
        val candidate = latestPendingLocation ?: return
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()

        val shouldSend = LocationPolicy.shouldSend(
            sampleTimeMs = candidate.time,
            sampleLat = candidate.latitude,
            sampleLon = candidate.longitude,
            lastSentTimeMs = lastSentTimeMs,
            lastSentLat = lastSentLat,
            lastSentLon = lastSentLon,
            lastAttemptElapsedMs = lastAttemptElapsedMs,
            nowElapsedMs = nowElapsed,
            nowWallMs = nowWall,
        )
        if (!shouldSend) return

        latestPendingLocation = null
        lastAttemptElapsedMs = nowElapsed

        inFlightJob = serviceScope.launch {
            val app = applicationContext as? TapLinkApp ?: return@launch
            val repo = app.container.repository
            val result = repo.sendLocation(
                latitude = candidate.latitude,
                longitude = candidate.longitude,
                timestampMs = candidate.time,
            )

            if (!isActiveTracking) return@launch

            when (result) {
                is ApiResult.Success -> {
                    retryAttempt = 0
                    lastSentTimeMs = candidate.time
                    lastSentLat = candidate.latitude
                    lastSentLon = candidate.longitude
                    LocationStateBus.update {
                        it.copy(
                            phase = LocationTrackingPhase.SENDING,
                            lastSentLat = candidate.latitude,
                            lastSentLon = candidate.longitude,
                            lastSentAtMs = candidate.time,
                            lastAccepted = result.data.actualizada,
                            isServiceRunning = true,
                        )
                    }
                    // Dispatch a newer sample immediately if one arrived while in flight
                    if (latestPendingLocation != null) {
                        delay(LocationPolicy.MIN_INTERVAL_MS)
                        maybeDispatchLatest()
                    }
                }
                is ApiResult.Conflict -> {
                    // Server says courier is disconnected -> STOP GPS immediately, never auto-reconnect
                    repo.markDisconnectedFromServer()
                    LocationStateBus.update {
                        it.copy(
                            phase = LocationTrackingPhase.CONFLICT_DISCONNECTED,
                            isServiceRunning = false,
                        )
                    }
                    stopTrackingInternal(clearHistory = false)
                    stopSelf()
                }
                is ApiResult.Unauthorized -> {
                    repo.clearLocalSessionOnly()
                    LocationStateBus.update {
                        it.copy(
                            phase = LocationTrackingPhase.UNAUTHORIZED,
                            isServiceRunning = false,
                        )
                    }
                    stopTrackingInternal(clearHistory = false)
                    stopSelf()
                }
                is ApiResult.ValidationError -> {
                    // Discard invalid sample without re-stamping
                    LocationStateBus.update {
                        it.copy(phase = LocationTrackingPhase.REJECTED_SAMPLE, isServiceRunning = true)
                    }
                }
                is ApiResult.RateLimited -> {
                    LocationStateBus.update {
                        it.copy(phase = LocationTrackingPhase.RETRYING_NETWORK, isServiceRunning = true)
                    }
                    scheduleRetry(result.retryAfterSeconds * 1000L)
                }
                is ApiResult.NetworkError,
                is ApiResult.ServerError,
                is ApiResult.UnexpectedHttp,
                is ApiResult.InvalidResponse,
                is ApiResult.Forbidden,
                is ApiResult.UnsupportedMedia,
                -> {
                    LocationStateBus.update {
                        it.copy(phase = LocationTrackingPhase.RETRYING_NETWORK, isServiceRunning = true)
                    }
                    val waitMs = LocationPolicy.backoffDelayMs(retryAttempt++)
                    scheduleRetry(waitMs)
                }
            }
        }
    }

    private fun scheduleRetry(delayMs: Long) {
        retryJob?.cancel()
        retryJob = serviceScope.launch {
            delay(delayMs)
            if (isActiveTracking) {
                maybeDispatchLatest()
            }
        }
    }

    private fun stopTrackingInternal(clearHistory: Boolean) {
        isActiveTracking = false
        retryJob?.cancel()
        retryJob = null
        inFlightJob?.cancel()
        inFlightJob = null
        latestPendingLocation = null
        locationCallback?.let { cb ->
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        locationCallback = null
        val currentPhase = LocationStateBus.state.value.phase
        if (currentPhase != LocationTrackingPhase.CONFLICT_DISCONNECTED &&
            currentPhase != LocationTrackingPhase.UNAUTHORIZED &&
            currentPhase != LocationTrackingPhase.MISSING_PERMISSION
        ) {
            LocationStateBus.resetToStopped(keepLastSent = !clearHistory)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        const val ACTION_START = "com.example.location.ACTION_START"
        const val ACTION_STOP = "com.example.location.ACTION_STOP"
        const val ACTION_STOP_USER = "com.example.location.ACTION_STOP_USER"

        fun start(context: Context) {
            if (!hasLocationPermission(context)) return
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(intent) }
            LocationStateBus.resetToStopped(keepLastSent = true)
        }

        fun hasLocationPermission(context: Context): Boolean {
            val fine = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
            val coarse = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
            return fine || coarse
        }

        fun isDeviceLocationEnabled(context: Context): Boolean {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                manager.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        }
    }
}
