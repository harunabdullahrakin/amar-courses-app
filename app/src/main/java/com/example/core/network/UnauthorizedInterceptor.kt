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

        if (response.code == 401) {
            val path = request.url.encodedPath
            val hadAuthHeader = request.header(ApiConstants.HEADER_AUTHORIZATION) != null
            if (hadAuthHeader && !path.endsWith("/api/auth/google") && !path.endsWith("/api/auth/logout")) {
                sessionManager.notifyUnauthorized()
            }
        }
        return response
    }
}
