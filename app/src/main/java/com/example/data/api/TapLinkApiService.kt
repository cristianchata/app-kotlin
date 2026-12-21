package com.example.data.api

import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT

/**
 * TapLink Reparto mobile API contract (OpenAPI 3.1.0).
 * All requests send `Accept: application/json`; POST/PUT bodies use `application/json`.
 */
interface TapLinkApiService {

    @POST("sesion")
    suspend fun login(
        @Body body: RequestBody,
    ): Response<LoginResponse>

    @GET("sesion")
    suspend fun getSession(
        @Header("Authorization") authorization: String,
    ): Response<SessionResponse>

    @DELETE("sesion")
    suspend fun logout(
        @Header("Authorization") authorization: String,
    ): Response<Unit>

    @PUT("dispositivo")
    suspend fun updateDeviceToken(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody,
    ): Response<DeviceTokenResponse>

    @PUT("conexion")
    suspend fun updateConnection(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody,
    ): Response<ConnectionPayload>

    @PUT("ubicacion")
    suspend fun updateLocation(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody,
    ): Response<LocationResponse>
}
