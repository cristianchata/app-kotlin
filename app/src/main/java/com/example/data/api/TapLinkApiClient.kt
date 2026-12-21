package com.example.data.api

import com.example.data.util.DomainValidator
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Strict HTTPS-only Retrofit client without body logging so credentials, tokens,
 * and GPS coordinates never appear in logs or URLs.
 */
class TapLinkApiClient {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val errorAdapter = moshi.adapter(ApiErrorBody::class.java)

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("Accept", "application/json")
                .build()
            chain.proceed(request)
        }
        .build()

    @Volatile
    private var cachedDomain: String? = null

    @Volatile
    private var cachedService: TapLinkApiService? = null

    private fun serviceFor(domain: String): TapLinkApiService {
        val safeDomain = DomainValidator.normalizeAndValidate(domain) ?: "reparto.taplink.test"
        val existing = cachedService
        if (existing != null && cachedDomain == safeDomain) return existing
        return synchronized(this) {
            val recheck = cachedService
            if (recheck != null && cachedDomain == safeDomain) return@synchronized recheck
            val retrofit = Retrofit.Builder()
                .baseUrl(DomainValidator.apiBaseUrl(safeDomain))
                .client(okHttpClient)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
            val created = retrofit.create(TapLinkApiService::class.java)
            cachedDomain = safeDomain
            cachedService = created
            created
        }
    }

    suspend fun login(
        domain: String,
        email: String,
        password: String,
        fcmToken: String?,
    ): ApiResult<LoginResponse> {
        val json = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
            if (!fcmToken.isNullOrBlank()) {
                put("fcm_token", fcmToken.trim())
            }
        }
        return execute { serviceFor(domain).login(json.toJsonBody()) }
    }

    suspend fun getSession(domain: String, bearerToken: String): ApiResult<SessionResponse> {
        return execute { serviceFor(domain).getSession("Bearer $bearerToken") }
    }

    suspend fun logout(domain: String, bearerToken: String): ApiResult<Unit> {
        return executeUnit { serviceFor(domain).logout("Bearer $bearerToken") }
    }

    /**
     * Explicitly encodes `{"fcm_token":null}` when withdrawing the device token,
     * and `{"fcm_token":"<token>"}` when registering or rotating it.
     */
    suspend fun updateDeviceToken(
        domain: String,
        bearerToken: String,
        fcmToken: String?,
    ): ApiResult<DeviceTokenResponse> {
        val json = JSONObject().apply {
            if (fcmToken.isNullOrBlank()) {
                put("fcm_token", JSONObject.NULL)
            } else {
                put("fcm_token", fcmToken.trim())
            }
        }
        return execute {
            serviceFor(domain).updateDeviceToken("Bearer $bearerToken", json.toJsonBody())
        }
    }

    suspend fun updateConnection(
        domain: String,
        bearerToken: String,
        connected: Boolean,
    ): ApiResult<ConnectionPayload> {
        val json = JSONObject().apply {
            put("conectado", connected)
        }
        return execute {
            serviceFor(domain).updateConnection(
                authorization = "Bearer $bearerToken",
                body = json.toJsonBody(),
            )
        }
    }

    suspend fun updateLocation(
        domain: String,
        bearerToken: String,
        latitude: Double,
        longitude: Double,
        timestampMs: Long,
    ): ApiResult<LocationResponse> {
        val json = JSONObject().apply {
            put("latitud", latitude)
            put("longitud", longitude)
            put("instante", timestampMs)
        }
        return execute {
            serviceFor(domain).updateLocation(
                authorization = "Bearer $bearerToken",
                body = json.toJsonBody(),
            )
        }
    }

    private fun JSONObject.toJsonBody(): RequestBody =
        toString().toByteArray(Charsets.UTF_8).toRequestBody(JSON_MEDIA_TYPE)

    private suspend fun <T : Any> execute(call: suspend () -> Response<T>): ApiResult<T> {
        return try {
            val response = call()
            if (response.isSuccessful) {
                val body = response.body()
                if (body != null) ApiResult.Success(body)
                else ApiResult.InvalidResponse(response.code())
            } else {
                mapError(response)
            }
        } catch (_: JsonEncodingException) {
            ApiResult.InvalidResponse(200)
        } catch (_: JsonDataException) {
            ApiResult.InvalidResponse(200)
        } catch (e: IOException) {
            ApiResult.NetworkError(e.message)
        } catch (e: Exception) {
            ApiResult.NetworkError(e.message)
        }
    }

    private suspend fun executeUnit(call: suspend () -> Response<Unit>): ApiResult<Unit> {
        return try {
            val response = call()
            if (response.isSuccessful) ApiResult.Success(Unit)
            else mapError(response)
        } catch (e: IOException) {
            ApiResult.NetworkError(e.message)
        } catch (e: Exception) {
            ApiResult.NetworkError(e.message)
        }
    }

    private fun <T> mapError(response: Response<T>): ApiResult<Nothing> {
        val code = response.code()
        val parsed = runCatching {
            val raw = response.errorBody()?.string()
            if (raw.isNullOrBlank() || !raw.trimStart().startsWith("{")) null
            else errorAdapter.fromJson(raw)
        }.getOrNull()
        val safeMessage = parsed?.message?.let(::sanitizeServerMessage)

        return when (code) {
            401 -> ApiResult.Unauthorized(safeMessage)
            403 -> ApiResult.Forbidden(safeMessage)
            409 -> ApiResult.Conflict(safeMessage)
            415 -> ApiResult.UnsupportedMedia(safeMessage)
            422 -> ApiResult.ValidationError(safeMessage, parsed?.errors.orEmpty())
            429 -> {
                val retryAfter = response.headers()["Retry-After"]?.trim()?.toIntOrNull()
                    ?.coerceIn(1, 300) ?: 60
                ApiResult.RateLimited(retryAfter, safeMessage)
            }
            in 500..599 -> ApiResult.ServerError(code, safeMessage)
            else -> ApiResult.UnexpectedHttp(code, safeMessage)
        }
    }

    private fun sanitizeServerMessage(raw: String): String? {
        val cleaned = raw
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty()) return null
        // Avoid dumping HTML or overly verbose traces into the UI
        if (cleaned.contains("<html", ignoreCase = true) || cleaned.contains("<!doctype", ignoreCase = true)) {
            return null
        }
        return if (cleaned.length > 180) cleaned.substring(0, 180) + "…" else cleaned
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
