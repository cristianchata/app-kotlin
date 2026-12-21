package com.example.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed interface FcmTokenResult {
    data class Available(val token: String) : FcmTokenResult
    data object FirebaseNotConfigured : FcmTokenResult
    data object Unavailable : FcmTokenResult
}

object FcmTokenProvider {

    fun isFirebaseConfigured(context: Context): Boolean {
        return runCatching {
            val appContext = context.applicationContext
            FirebaseApp.getApps(appContext).isNotEmpty() ||
                FirebaseApp.initializeApp(appContext) != null
        }.getOrDefault(false)
    }

    suspend fun fetchToken(context: Context): FcmTokenResult {
        if (!isFirebaseConfigured(context)) {
            return FcmTokenResult.FirebaseNotConfigured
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
                                cont.resume(FcmTokenResult.Unavailable)
                            }
                        }
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(FcmTokenResult.Unavailable)
                    }
            }.onFailure {
                if (cont.isActive) cont.resume(FcmTokenResult.Unavailable)
            }
        }
    }
}
