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
 * POST /api/lessons/{lessonId}/play, scoped strictly to the approved HTTPS media host.
 * Updating this store takes effect immediately on subsequent OkHttp / Media3 requests
 * (GET, HEAD, and Range) even when the stream URL remains identical.
 */
@Singleton
class MediaAuthHeaderStore @Inject constructor() {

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
        if (requireHttps && !parsed.scheme.equals("https", ignoreCase = true)) {
            clear()
            return false
        }
        val cleanHeaders = headers
            .filterKeys { it.isNotBlank() }
            .filterValues { it.isNotBlank() }
        activeAuth.set(
            ApprovedMediaAuth(
                approvedHost = parsed.host,
                headers = cleanHeaders,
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
 * Attaches short-lived playback headers ONLY to requests targeting the approved HTTPS media host
 * (never to the Worker host or unapproved redirect targets) while preserving Range headers.
 */
@Singleton
class MediaHostAuthInterceptor internal constructor(
    private val headerStore: MediaAuthHeaderStore,
    private val requireHttps: Boolean
) : Interceptor {

    @Inject
    constructor(headerStore: MediaAuthHeaderStore) : this(
        headerStore = headerStore,
        requireHttps = true
    )

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val auth = headerStore.current()
        val url = original.url

        val isApprovedHost = auth != null &&
            (!requireHttps || url.scheme.equals("https", ignoreCase = true)) &&
            url.host.equals(auth.approvedHost, ignoreCase = true)

        if (!isApprovedHost) {
            // Strip any Authorization header if redirected off the approved media host.
            val sanitized = if (original.header(ApiConstants.HEADER_AUTHORIZATION) != null) {
                original.newBuilder().removeHeader(ApiConstants.HEADER_AUTHORIZATION).build()
            } else {
                original
            }
            return chain.proceed(sanitized)
        }

        val builder = original.newBuilder()
        auth!!.headers.forEach { (name, value) ->
            builder.header(name, value)
        }
        return chain.proceed(builder.build())
    }
}
