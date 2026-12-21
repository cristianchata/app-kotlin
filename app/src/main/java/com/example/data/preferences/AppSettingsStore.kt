package com.example.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.data.util.DomainValidator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.tapLinkDataStore by preferencesDataStore(name = "taplink_settings")

class AppSettingsStore(private val context: Context) {

    private val defaultDomain: String =
        DomainValidator.normalizeAndValidate(BuildConfig.DEFAULT_COURIER_DOMAIN)
            ?: "reparto.taplink.test"

    val domainFlow: Flow<String> = context.tapLinkDataStore.data.map { prefs ->
        val saved = prefs[KEY_DOMAIN]
        if (saved != null) DomainValidator.normalizeAndValidate(saved) ?: defaultDomain
        else defaultDomain
    }

    val cachedFcmTokenFlow: Flow<String?> = context.tapLinkDataStore.data.map { prefs ->
        prefs[KEY_CACHED_FCM_TOKEN]?.takeIf { it.isNotBlank() }
    }

    val pendingDisconnectFlow: Flow<Boolean> = context.tapLinkDataStore.data.map { prefs ->
        prefs[KEY_PENDING_DISCONNECT] ?: false
    }

    val pendingLogoutFlow: Flow<Boolean> = context.tapLinkDataStore.data.map { prefs ->
        prefs[KEY_PENDING_LOGOUT] ?: false
    }

    val lastConnectedStateFlow: Flow<Boolean> = context.tapLinkDataStore.data.map { prefs ->
        prefs[KEY_LAST_CONNECTED] ?: false
    }

    val fcmOptedOutFlow: Flow<Boolean> = context.tapLinkDataStore.data.map { prefs ->
        prefs[KEY_FCM_OPTED_OUT] ?: false
    }

    val alarmSoundEnabledFlow: Flow<Boolean> = context.tapLinkDataStore.data.map { prefs ->
        prefs[KEY_ALARM_SOUND_ENABLED] ?: true
    }

    val strongVibrationEnabledFlow: Flow<Boolean> = context.tapLinkDataStore.data.map { prefs ->
        prefs[KEY_STRONG_VIBRATION_ENABLED] ?: true
    }

    val overlayEnabledFlow: Flow<Boolean> = context.tapLinkDataStore.data.map { prefs ->
        prefs[KEY_OVERLAY_ENABLED] ?: false
    }

    val lastAlertDiagnosticFlow: Flow<String?> = context.tapLinkDataStore.data.map { prefs ->
        prefs[KEY_LAST_ALERT_DIAGNOSTIC]?.takeIf { it.isNotBlank() }
    }

    suspend fun getDomain(): String = domainFlow.first()

    suspend fun setDomain(domain: String) {
        val valid = DomainValidator.normalizeAndValidate(domain) ?: return
        context.tapLinkDataStore.edit { prefs -> prefs[KEY_DOMAIN] = valid }
    }

    suspend fun getCachedFcmToken(): String? = cachedFcmTokenFlow.first()

    suspend fun setCachedFcmToken(token: String?) {
        context.tapLinkDataStore.edit { prefs ->
            val clean = token?.trim()
            if (clean.isNullOrEmpty()) prefs.remove(KEY_CACHED_FCM_TOKEN)
            else prefs[KEY_CACHED_FCM_TOKEN] = clean
        }
    }

    suspend fun setPendingDisconnect(pending: Boolean) {
        context.tapLinkDataStore.edit { prefs -> prefs[KEY_PENDING_DISCONNECT] = pending }
    }

    suspend fun setPendingLogout(pending: Boolean) {
        context.tapLinkDataStore.edit { prefs -> prefs[KEY_PENDING_LOGOUT] = pending }
    }

    suspend fun setLastConnectedState(connected: Boolean) {
        context.tapLinkDataStore.edit { prefs -> prefs[KEY_LAST_CONNECTED] = connected }
    }

    suspend fun getLastConnectedState(): Boolean = lastConnectedStateFlow.first()

    suspend fun setFcmOptedOut(optedOut: Boolean) {
        context.tapLinkDataStore.edit { prefs -> prefs[KEY_FCM_OPTED_OUT] = optedOut }
    }

    suspend fun isFcmOptedOut(): Boolean = fcmOptedOutFlow.first()

    suspend fun isAlarmSoundEnabled(): Boolean = alarmSoundEnabledFlow.first()

    suspend fun setAlarmSoundEnabled(enabled: Boolean) {
        context.tapLinkDataStore.edit { prefs -> prefs[KEY_ALARM_SOUND_ENABLED] = enabled }
    }

    suspend fun isStrongVibrationEnabled(): Boolean = strongVibrationEnabledFlow.first()

    suspend fun setStrongVibrationEnabled(enabled: Boolean) {
        context.tapLinkDataStore.edit { prefs -> prefs[KEY_STRONG_VIBRATION_ENABLED] = enabled }
    }

    suspend fun isOverlayEnabled(): Boolean = overlayEnabledFlow.first()

    suspend fun setOverlayEnabled(enabled: Boolean) {
        context.tapLinkDataStore.edit { prefs -> prefs[KEY_OVERLAY_ENABLED] = enabled }
    }

    suspend fun setLastAlertDiagnostic(message: String?) {
        context.tapLinkDataStore.edit { prefs ->
            val clean = message?.trim()?.take(240)
            if (clean.isNullOrEmpty()) prefs.remove(KEY_LAST_ALERT_DIAGNOSTIC)
            else prefs[KEY_LAST_ALERT_DIAGNOSTIC] = clean
        }
    }

    suspend fun clearSessionFlags() {
        context.tapLinkDataStore.edit { prefs ->
            prefs[KEY_PENDING_DISCONNECT] = false
            prefs[KEY_PENDING_LOGOUT] = false
            prefs[KEY_LAST_CONNECTED] = false
        }
    }

    companion object {
        private val KEY_DOMAIN = stringPreferencesKey("courier_domain")
        private val KEY_CACHED_FCM_TOKEN = stringPreferencesKey("cached_fcm_token")
        private val KEY_PENDING_DISCONNECT = booleanPreferencesKey("pending_disconnect")
        private val KEY_PENDING_LOGOUT = booleanPreferencesKey("pending_logout")
        private val KEY_LAST_CONNECTED = booleanPreferencesKey("last_connected_state")
        private val KEY_FCM_OPTED_OUT = booleanPreferencesKey("fcm_opted_out")
        private val KEY_ALARM_SOUND_ENABLED = booleanPreferencesKey("alarm_sound_enabled")
        private val KEY_STRONG_VIBRATION_ENABLED = booleanPreferencesKey("strong_vibration_enabled")
        private val KEY_OVERLAY_ENABLED = booleanPreferencesKey("overlay_enabled")
        private val KEY_LAST_ALERT_DIAGNOSTIC = stringPreferencesKey("last_alert_diagnostic")
    }
}
