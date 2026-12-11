package com.example.core.network

import com.example.core.security.SessionManager
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Central HTTP 401 handler.
 * Clears invalid/expired local sessions whenever an authenticated API call returns 401
 * and broadcasts a SessionEvent.Expired signal so the UI returns to Login.
 */
@Singleton
class UnauthorizedInterceptor @Inject constructor(
    private val sessionManager: SessionManager
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        val responseRequest = response.request
        if (response.code == 401 && responseRequest.url.isHttps && responseRequest.url.host == ApiConstants.WORKER_HOST) {
            val path = responseRequest.url.encodedPath
            val bearer = responseRequest.header(ApiConstants.HEADER_AUTHORIZATION)
            if (bearer?.startsWith(ApiConstants.BEARER_PREFIX) == true &&
                path != "/api/auth/google" && path != "/api/auth/logout"
            ) {
                sessionManager.notifyUnauthorized(bearer.removePrefix(ApiConstants.BEARER_PREFIX))
            }
        }
        return response
    }
}
