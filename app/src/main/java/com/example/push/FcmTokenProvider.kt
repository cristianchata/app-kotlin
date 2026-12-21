package com.example.push

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class FcmDiagnostic(
    val isFirebaseConfigured: Boolean,
    val projectId: String? = null,
    val isPlayServicesAvailable: Boolean = true,
    val lastErrorReason: String? = null,
)

sealed interface FcmTokenResult {
    data class Available(val token: String) : FcmTokenResult
    data class FirebaseNotConfigured(val reason: String? = null) : FcmTokenResult
    data class Unavailable(val reason: String? = null) : FcmTokenResult
}

object FcmTokenProvider {

    fun isFirebaseConfigured(context: Context): Boolean = getDiagnostic(context).isFirebaseConfigured

    fun getDiagnostic(context: Context): FcmDiagnostic {
        val appContext = context.applicationContext
        val playStatus = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext)
        }.getOrDefault(ConnectionResult.UNKNOWN)
        val hasPlayServices = playStatus == ConnectionResult.SUCCESS

        return try {
            val firebaseApp = FirebaseApp.getApps(appContext).firstOrNull()
                ?: FirebaseApp.initializeApp(appContext)
                ?: tryInitializeFromPackageResources(appContext)

            if (firebaseApp != null) {
                val projectId = firebaseApp.options.projectId?.takeIf { it.isNotBlank() }
                FcmDiagnostic(
                    isFirebaseConfigured = true,
                    projectId = projectId,
                    isPlayServicesAvailable = hasPlayServices,
                    lastErrorReason = if (!hasPlayServices) {
                        "Google Play Services no disponible (código $playStatus)"
                    } else null,
                )
            } else {
                val pkg = appContext.packageName
                val appIdRes = appContext.resources.getIdentifier("google_app_id", "string", pkg)
                val senderRes = appContext.resources.getIdentifier("gcm_defaultSenderId", "string", pkg)
                val detail = if (appIdRes == 0) {
                    "Este APK se compiló sin app/google-services.json (falta google_app_id en $pkg)."
                } else if (senderRes == 0) {
                    "Falta gcm_defaultSenderId en este APK ($pkg)."
                } else {
                    "FirebaseOptions no pudo leerse en $pkg."
                }
                FcmDiagnostic(
                    isFirebaseConfigured = false,
                    isPlayServicesAvailable = hasPlayServices,
                    lastErrorReason = detail,
                )
            }
        } catch (t: Throwable) {
            FcmDiagnostic(
                isFirebaseConfigured = false,
                isPlayServicesAvailable = hasPlayServices,
                lastErrorReason = sanitizeError(t),
            )
        }
    }

    /**
     * Fallback lookup directly against `context.packageName` in case resource package resolution
     * differs from the default `StringResourceValueReader` lookup after repackaging.
     */
    private fun tryInitializeFromPackageResources(context: Context): FirebaseApp? {
        val appId = readStringResource(context, "google_app_id") ?: return null
        val apiKey = readStringResource(context, "google_api_key") ?: return null
        val options = FirebaseOptions.Builder()
            .setApplicationId(appId)
            .setApiKey(apiKey)
            .apply {
                readStringResource(context, "project_id")?.let(::setProjectId)
                readStringResource(context, "gcm_defaultSenderId")?.let(::setGcmSenderId)
                readStringResource(context, "google_storage_bucket")?.let(::setStorageBucket)
                readStringResource(context, "firebase_database_url")?.let(::setDatabaseUrl)
            }
            .build()
        return FirebaseApp.initializeApp(context, options)
    }

    private fun readStringResource(context: Context, name: String): String? {
        val resId = context.resources.getIdentifier(name, "string", context.packageName)
        if (resId == 0) return null
        return runCatching { context.resources.getString(resId) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    suspend fun fetchToken(context: Context): FcmTokenResult {
        val diagnostic = getDiagnostic(context)
        if (!diagnostic.isFirebaseConfigured) {
            return FcmTokenResult.FirebaseNotConfigured(diagnostic.lastErrorReason)
        }
        if (!diagnostic.isPlayServicesAvailable) {
            return FcmTokenResult.Unavailable(diagnostic.lastErrorReason)
        }
        return suspendCancellableCoroutine { cont ->
            runCatching {
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token ->
                        if (cont.isActive) {
                            val clean = token?.trim()
                            if (!clean.isNullOrEmpty() && clean.length <= 4096 && clean.none { it.isWhitespace() }) {
                                cont.resume(FcmTokenResult.Available(clean))
                            } else {
                                cont.resume(FcmTokenResult.Unavailable("Firebase devolvió un token vacío"))
                            }
                        }
                    }
                    .addOnFailureListener { error ->
                        if (cont.isActive) {
                            cont.resume(FcmTokenResult.Unavailable(sanitizeError(error)))
                        }
                    }
            }.onFailure { error ->
                if (cont.isActive) {
                    cont.resume(FcmTokenResult.Unavailable(sanitizeError(error)))
                }
            }
        }
    }

    private fun sanitizeError(error: Throwable): String {
        val name = error::class.java.simpleName.ifBlank { "Error" }
        val msg = error.message
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(140)
            .orEmpty()
        return if (msg.isNotEmpty()) "$name: $msg" else name
    }
}
