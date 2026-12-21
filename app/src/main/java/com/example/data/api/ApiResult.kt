package com.example.data.api

sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class Unauthorized(val serverMessage: String? = null) : ApiResult<Nothing>
    data class Forbidden(val serverMessage: String? = null) : ApiResult<Nothing>
    data class Conflict(val serverMessage: String? = null) : ApiResult<Nothing>
    data class UnsupportedMedia(val serverMessage: String? = null) : ApiResult<Nothing>
    data class ValidationError(
        val serverMessage: String? = null,
        val fieldErrors: Map<String, List<String>> = emptyMap(),
    ) : ApiResult<Nothing> {
        val firstFieldMessage: String?
            get() = fieldErrors.values.firstOrNull()?.firstOrNull() ?: serverMessage
    }
    data class RateLimited(
        val retryAfterSeconds: Int,
        val serverMessage: String? = null,
    ) : ApiResult<Nothing>
    data class UnexpectedHttp(val code: Int, val serverMessage: String? = null) : ApiResult<Nothing>
    data class ServerError(val code: Int, val serverMessage: String? = null) : ApiResult<Nothing>
    data class InvalidResponse(val code: Int, val serverMessage: String? = null) : ApiResult<Nothing>
    data class NetworkError(val causeMessage: String? = null) : ApiResult<Nothing>
}
