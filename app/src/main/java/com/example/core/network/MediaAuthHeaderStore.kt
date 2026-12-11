package com.example.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

data class ApprovedMediaAuth(
    val approvedHost: String,
    val headers: Map<String, String>,
    val expiresAt: String? = null
)

/**
 * Holds the short-lived media playback authorization headers returned by
 * POST /api/lessons/{lessonId}/play, scoped strictly to the trusted HTTPS media origin
 * (scholar.zone.id on port 443, no userinfo).
 * Updating this store takes effect immediately on subsequent OkHttp / Media3 requests
 * (GET, HEAD, and Range) even when the signed stream URL remains identical.
 */
@Singleton
class MediaAuthHeaderStore internal constructor(
    private val trustedHost: String
) {

    @Inject
    constructor() : this(trustedHost = ApiConstants.MEDIA_HOST)

    private val activeAuth = AtomicReference<ApprovedMediaAuth?>(null)

    fun updateFromAuthorizedStream(
        streamUrl: String,
        headers: Map<String, String>,
        expiresAt: String? = null,
        requireHttps: Boolean = true
    ): Boolean {
        val parsed = streamUrl.toHttpUrlOrNull() ?: run {
            clear()
            return false
        }
        val validSchemeAndPort = if (requireHttps) {
            parsed.isHttps && parsed.port == 443
        } else {
            parsed.scheme.equals("https", ignoreCase = true) || parsed.scheme.equals("http", ignoreCase = true)
        }
        if (!validSchemeAndPort ||
            !parsed.host.equals(trustedHost, ignoreCase = true) ||
            parsed.username.isNotEmpty() ||
            parsed.password.isNotEmpty()
        ) {
            clear()
            return false
        }

        val authorization = headers.entries.firstOrNull {
            it.key.equals(ApiConstants.HEADER_AUTHORIZATION, ignoreCase = true)
        }?.value?.trim()

        if (authorization.isNullOrBlank() ||
            !authorization.startsWith(ApiConstants.BEARER_PREFIX) ||
            authorization.length <= ApiConstants.BEARER_PREFIX.length
        ) {
            clear()
            return false
        }

        activeAuth.set(
            ApprovedMediaAuth(
                approvedHost = trustedHost,
                headers = mapOf(ApiConstants.HEADER_AUTHORIZATION to authorization),
                expiresAt = expiresAt
            )
        )
        return true
    }

    fun clear() {
        activeAuth.set(null)
    }

    fun current(): ApprovedMediaAuth? = activeAuth.get()
}

/**
 * OkHttp interceptor for Media3 playback requests.
 * Attaches the short-lived playback Bearer token ONLY to requests targeting the trusted HTTPS
 * media origin (scholar.zone.id:443) — never to the Worker host or any unapproved redirect target —
 * while preserving GET, HEAD, and Range headers.
 */
@Singleton
class MediaHostAuthInterceptor internal constructor(
    private val headerStore: MediaAuthHeaderStore,
    private val trustedHost: String,
    private val requireHttps: Boolean
) : Interceptor {

    @Inject
    constructor(headerStore: MediaAuthHeaderStore) : this(
        headerStore = headerStore,
        trustedHost = ApiConstants.MEDIA_HOST,
        requireHttps = true
    )

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val auth = headerStore.current()
        val url = original.url

        val isApprovedHost = auth != null &&
            (!requireHttps || (url.isHttps && url.port == 443)) &&
            url.username.isEmpty() &&
            url.password.isEmpty() &&
            url.host.equals(trustedHost, ignoreCase = true) &&
            url.host.equals(auth.approvedHost, ignoreCase = true)

        if (!isApprovedHost) {
            // Strip any Authorization header if redirected off the trusted media origin.
            val sanitized = if (original.header(ApiConstants.HEADER_AUTHORIZATION) != null) {
                original.newBuilder().removeHeader(ApiConstants.HEADER_AUTHORIZATION).build()
            } else {
                original
            }
            return chain.proceed(sanitized)
        }

        val builder = original.newBuilder()
        auth.headers.forEach { (name, value) ->
            builder.header(name, value)
        }
        return chain.proceed(builder.build())
    }
}
