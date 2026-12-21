package com.example.data.api

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class CourierDto(
    @Json(name = "id") val id: Long,
    @Json(name = "name") val name: String,
    @Json(name = "conectado") val conectado: Boolean,
)

@JsonClass(generateAdapter = true)
data class LoginResponse(
    @Json(name = "token") val token: String,
    @Json(name = "token_type") val tokenType: String,
    @Json(name = "expira_en") val expiraEn: String,
    @Json(name = "repartidor") val repartidor: CourierDto,
    @Json(name = "fcm_registrado") val fcmRegistrado: Boolean,
)

@JsonClass(generateAdapter = true)
data class SessionResponse(
    @Json(name = "expira_en") val expiraEn: String,
    @Json(name = "repartidor") val repartidor: CourierDto,
    @Json(name = "fcm_registrado") val fcmRegistrado: Boolean,
)

@JsonClass(generateAdapter = true)
data class DeviceTokenResponse(
    @Json(name = "fcm_registrado") val fcmRegistrado: Boolean,
)

@JsonClass(generateAdapter = true)
data class ConnectionPayload(
    @Json(name = "conectado") val conectado: Boolean,
)

@JsonClass(generateAdapter = true)
data class LocationRequest(
    @Json(name = "latitud") val latitud: Double,
    @Json(name = "longitud") val longitud: Double,
    @Json(name = "instante") val instante: Long,
)

@JsonClass(generateAdapter = true)
data class LocationResponse(
    @Json(name = "actualizada") val actualizada: Boolean,
)

@JsonClass(generateAdapter = true)
data class ApiErrorBody(
    @Json(name = "message") val message: String? = null,
    @Json(name = "errors") val errors: Map<String, List<String>>? = null,
)
