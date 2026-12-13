package com.example.core.network

import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

suspend inline fun <T> safeApiCall(crossinline block: suspend () -> T): AppResult<T> {
    return try {
        AppResult.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        val code = e.code()
        val kind = when (code) {
            401 -> ErrorKind.UNAUTHORIZED
            403 -> ErrorKind.FORBIDDEN
            404 -> ErrorKind.NOT_FOUND
            in 500..599 -> ErrorKind.SERVER
            else -> ErrorKind.UNKNOWN
        }
        val rawBody = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
        val parsedServerMsg = if (!rawBody.isNullOrBlank()) {
            runCatching {
                val obj = org.json.JSONObject(rawBody)
                obj.optString("error").takeIf { it.isNotBlank() }
                    ?: obj.optString("message").takeIf { it.isNotBlank() }
            }.getOrNull()
        } else {
            null
        }
        val msg = parsedServerMsg ?: when (code) {
            401 -> "Session expired or unauthorized. Please sign in again."
            403 -> "Your access to this course has expired or is restricted."
            404 -> "Requested item could not be found."
            in 500..599 -> "Server is temporarily unavailable ($code). Please try again shortly."
            else -> "Request failed with status $code."
        }
        AppResult.Error(message = msg, kind = kind, httpCode = code, cause = e)
    } catch (e: UnknownHostException) {
        AppResult.Error(
            message = "No internet connection. Please check your network and try again.",
            kind = ErrorKind.NETWORK,
            cause = e
        )
    } catch (e: SocketTimeoutException) {
        AppResult.Error(
            message = "Connection timed out. Please try again.",
            kind = ErrorKind.NETWORK,
            cause = e
        )
    } catch (e: IOException) {
        AppResult.Error(
            message = "Network error occurred. Please check your connection.",
            kind = ErrorKind.NETWORK,
            cause = e
        )
    } catch (e: Exception) {
        AppResult.Error(
            message = e.localizedMessage ?: "An unexpected error occurred.",
            kind = ErrorKind.UNKNOWN,
            cause = e
        )
    }
}
