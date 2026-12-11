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
            401, 403 -> ErrorKind.UNAUTHORIZED
            404 -> ErrorKind.NOT_FOUND
            in 500..599 -> ErrorKind.SERVER
            else -> ErrorKind.UNKNOWN
        }
        val msg = when (code) {
            401 -> "Session expired or unauthorized. Please sign in again."
            403 -> "You do not have permission to access this resource."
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
