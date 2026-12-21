package com.example.push

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.firebase.FirebaseApp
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

    @Volatile
    private var lastInitError: String? = null

    fun isFirebaseConfigured(context: Context): Boolean = getDiagnostic(context).isFirebaseConfigured

    fun getDiagnostic(context: Context): FcmDiagnostic {
        val appContext = context.applicationContext
        val playStatus = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext)
        }.getOrDefault(ConnectionResult.UNKNOWN)
        val hasPlayServices = playStatus == ConnectionResult.SUCCESS

        return try {
            val apps = FirebaseApp.getApps(appContext)
            val firebaseApp = apps.firstOrNull() ?: FirebaseApp.initializeApp(appContext)
            if (firebaseApp != null) {
                lastInitError = null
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
                FcmDiagnostic(
                    isFirebaseConfigured = false,
                    isPlayServicesAvailable = hasPlayServices,
                    lastErrorReason = "FirebaseOptions no encontrado en google-services.json",
                )
            }
        } catch (t: Throwable) {
            val safeReason = sanitizeError(t)
            lastInitError = safeReason
            FcmDiagnostic(
                isFirebaseConfigured = false,
                isPlayServicesAvailable = hasPlayServices,
                lastErrorReason = safeReason,
            )
        }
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
