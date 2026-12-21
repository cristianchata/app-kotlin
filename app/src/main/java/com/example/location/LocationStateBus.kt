package com.example.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LocationTrackingPhase {
    STOPPED,
    WAITING_FIX,
    SENDING,
    GPS_DISABLED,
    RETRYING_NETWORK,
    REJECTED_SAMPLE,
    CONFLICT_DISCONNECTED,
    UNAUTHORIZED,
    MISSING_PERMISSION,
}

data class LocationTrackingSnapshot(
    val phase: LocationTrackingPhase = LocationTrackingPhase.STOPPED,
    val lastSentLat: Double? = null,
    val lastSentLon: Double? = null,
    val lastSentAtMs: Long? = null,
    val lastAccepted: Boolean? = null,
    val isServiceRunning: Boolean = false,
)

object LocationStateBus {
    private val _state = MutableStateFlow(LocationTrackingSnapshot())
    val state: StateFlow<LocationTrackingSnapshot> = _state.asStateFlow()

    fun update(transform: (LocationTrackingSnapshot) -> LocationTrackingSnapshot) {
        _state.value = transform(_state.value)
    }

    fun resetToStopped(keepLastSent: Boolean = false) {
        val current = _state.value
        _state.value = if (keepLastSent) {
            current.copy(phase = LocationTrackingPhase.STOPPED, isServiceRunning = false)
        } else {
            LocationTrackingSnapshot(phase = LocationTrackingPhase.STOPPED, isServiceRunning = false)
        }
    }
}
