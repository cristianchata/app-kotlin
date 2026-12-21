package com.example.push

import android.content.Intent
import com.example.data.util.DomainValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.LinkedHashSet

data class OfferAlert(
    val viajeId: String,
    val eventoId: String,
    val title: String,
    val body: String,
    val receivedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Thread-safe bounded tracker to avoid duplicating the same `evento_id`
 * while allowing a newer `evento_id` for the same `viaje_id` to replace the alert.
 */
object OfferEventTracker {
    private const val MAX_EVENTS = 128
    private val seenEventIds = LinkedHashSet<String>()

    private val _activeAlert = MutableStateFlow<OfferAlert?>(null)
    val activeAlert: StateFlow<OfferAlert?> = _activeAlert.asStateFlow()

    @Synchronized
    fun markSeenAndCheckDuplicate(eventoId: String): Boolean {
        val clean = eventoId.trim()
        if (clean.isEmpty()) return false
        if (seenEventIds.contains(clean)) return true
        if (seenEventIds.size >= MAX_EVENTS) {
            val iterator = seenEventIds.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        seenEventIds.add(clean)
        return false
    }

    fun emitForegroundAlert(alert: OfferAlert) {
        _activeAlert.value = alert
    }

    fun dismissActiveAlert() {
        _activeAlert.value = null
    }

    fun clearAll() {
        synchronized(this) { seenEventIds.clear() }
        _activeAlert.value = null
    }

    fun parseOfferFromIntent(intent: Intent?): Pair<String, String?>? {
        if (intent == null) return null
        val extras = intent.extras ?: return null
        val type = extras.getString(EXTRA_TYPE)
        val viajeId = extras.getString(EXTRA_VIAJE_ID)
        val eventoId = extras.getString(EXTRA_EVENTO_ID)
        if (type != DomainValidator.OFFER_EVENT_TYPE) return null
        if (!DomainValidator.isPositiveTripId(viajeId)) return null
        return viajeId!!.trim() to eventoId?.trim()
    }

    fun clearOfferExtras(intent: Intent?) {
        intent?.removeExtra(EXTRA_TYPE)
        intent?.removeExtra(EXTRA_VIAJE_ID)
        intent?.removeExtra(EXTRA_EVENTO_ID)
    }

    const val EXTRA_TYPE = "type"
    const val EXTRA_VIAJE_ID = "viaje_id"
    const val EXTRA_EVENTO_ID = "evento_id"
}
