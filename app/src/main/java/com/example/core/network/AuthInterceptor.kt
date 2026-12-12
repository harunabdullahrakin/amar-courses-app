package com.example.core.network

import com.example.core.security.SessionManager
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Attaches the application session Bearer token ONLY to HTTPS requests directed to
 * the configured Amar Courses Cloudflare Worker host (excluding unauthenticated
 * endpoints like Google sign-in exchange and health checks).
 */
@Singleton
class AuthInterceptor internal constructor(
    private val tokenProvider: () -> String?,
    private val allowedWorkerHost: String,
    private val requireHttps: Boolean
) : Interceptor {

    @Inject
    constructor(sessionManager: SessionManager) : this(
        tokenProvider = { sessionManager.currentTokenSync() },
        allowedWorkerHost = ApiConstants.WORKER_HOST,
        requireHttps = true
    )

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val url = original.url
        val path = url.encodedPath

        val isAllowedScheme = !requireHttps || url.scheme.equals("https", ignoreCase = true)
        val isWorkerHost = url.host.equals(allowedWorkerHost, ignoreCase = true)

        if (!isAllowedScheme || !isWorkerHost) {
            // Never leak the Worker app session bearer to any non-Worker host.
            val stripped = if (original.header(ApiConstants.HEADER_AUTHORIZATION) != null) {
                original.newBuilder().removeHeader(ApiConstants.HEADER_AUTHORIZATION).build()
            } else {
                original
            }
            return chain.proceed(stripped)
        }

        if (path.endsWith("/api/auth/google") ||
            path.endsWith("/health") ||
            path.endsWith("/api/offline/capabilities")
        ) {
            return chain.proceed(original)
        }

        val token = tokenProvider()
        if (token.isNullOrBlank()) {
            return chain.proceed(original)
        }

        val authenticatedRequest = original.newBuilder()
            .header(ApiConstants.HEADER_AUTHORIZATION, "${ApiConstants.BEARER_PREFIX}$token")
            .build()

        return chain.proceed(authenticatedRequest)
    }
}
