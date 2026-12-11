package com.example

import com.example.core.network.ApiConstants
import com.example.core.network.AuthInterceptor
import com.example.core.network.MediaAuthHeaderStore
import com.example.core.network.MediaHostAuthInterceptor
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies strict host isolation between the Cloudflare Worker application session token
 * and short-lived playback Bearer tokens scoped exclusively to https://scholar.zone.id.
 */
class AuthHeaderIsolationTest {

    private fun captureRequest(client: OkHttpClient, request: Request): Request {
        var captured: Request? = null
        val clientWithTerminal = client.newBuilder()
            .addInterceptor(Interceptor { chain ->
                captured = chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        clientWithTerminal.newCall(request).execute().close()
        return requireNotNull(captured)
    }

    @Test
    fun workerAuthInterceptor_attachesAppSessionOnlyToHttpsWorkerHost() {
        val interceptor = AuthInterceptor(
            tokenProvider = { "opaque_worker_session_64hex" },
            allowedWorkerHost = ApiConstants.WORKER_HOST,
            requireHttps = true
        )
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()

        // Allowed: HTTPS Worker protected endpoint
        val workerReq = captureRequest(
            client,
            Request.Builder().url("https://${ApiConstants.WORKER_HOST}/api/my-courses").build()
        )
        assertEquals("Bearer opaque_worker_session_64hex", workerReq.header("Authorization"))

        // Excluded: /api/auth/google and /health
        val googleAuthReq = captureRequest(
            client,
            Request.Builder().url("https://${ApiConstants.WORKER_HOST}/api/auth/google").build()
        )
        assertNull(googleAuthReq.header("Authorization"))

        val healthReq = captureRequest(
            client,
            Request.Builder().url("https://${ApiConstants.WORKER_HOST}/health").build()
        )
        assertNull(healthReq.header("Authorization"))

        // Blocked: trusted media host scholar.zone.id must NEVER receive Worker app session token
        val mediaHostReq = captureRequest(
            client,
            Request.Builder()
                .url("https://${ApiConstants.MEDIA_HOST}/stream/123.mp4")
                .header("Authorization", "Bearer leaked_token")
                .build()
        )
        assertNull(mediaHostReq.header("Authorization"))

        // Blocked: insecure HTTP to Worker host must NEVER receive Worker app session token
        val httpWorkerReq = captureRequest(
            client,
            Request.Builder().url("http://${ApiConstants.WORKER_HOST}/api/my-courses").build()
        )
        assertNull(httpWorkerReq.header("Authorization"))
    }

    @Test
    fun mediaHostAuthInterceptor_scopesPlaybackTokenToTrustedScholarZoneOrigin_andPreservesRange() {
        val store = MediaAuthHeaderStore()

        // Untrusted host, subdomain spoofing, non-443 port, HTTP, userinfo, and non-Bearer are all rejected
        assertFalse(
            store.updateFromAuthorizedStream(
                streamUrl = "https://x96.media.example/lessons/123/stream.mp4",
                headers = mapOf("Authorization" to "Bearer playback_token_v1")
            )
        )
        assertFalse(
            store.updateFromAuthorizedStream(
                streamUrl = "https://evil.${ApiConstants.MEDIA_HOST}/lessons/123/stream.mp4",
                headers = mapOf("Authorization" to "Bearer playback_token_v1")
            )
        )
        assertFalse(
            store.updateFromAuthorizedStream(
                streamUrl = "https://${ApiConstants.MEDIA_HOST}:8443/lessons/123/stream.mp4",
                headers = mapOf("Authorization" to "Bearer playback_token_v1")
            )
        )
        assertFalse(
            store.updateFromAuthorizedStream(
                streamUrl = "http://${ApiConstants.MEDIA_HOST}/lessons/123/stream.mp4",
                headers = mapOf("Authorization" to "Bearer playback_token_v1")
            )
        )
        assertFalse(
            store.updateFromAuthorizedStream(
                streamUrl = "https://user:pass@${ApiConstants.MEDIA_HOST}/lessons/123/stream.mp4",
                headers = mapOf("Authorization" to "Bearer playback_token_v1")
            )
        )
        assertFalse(
            store.updateFromAuthorizedStream(
                streamUrl = "https://${ApiConstants.MEDIA_HOST}/lessons/123/stream.mp4",
                headers = mapOf("Authorization" to "Basic abc123")
            )
        )
        assertNull(store.current())

        // Trusted origin https://scholar.zone.id with Bearer token is accepted
        assertTrue(
            store.updateFromAuthorizedStream(
                streamUrl = "https://${ApiConstants.MEDIA_HOST}/lessons/123/stream.mp4",
                headers = mapOf("Authorization" to "Bearer playback_token_v1"),
                expiresAt = "2026-04-01T12:30:00Z"
            )
        )

        val interceptor = MediaHostAuthInterceptor(headerStore = store)
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()

        // Trusted HTTPS media host GET with Range header -> playback token added & Range preserved
        val rangeReq = captureRequest(
            client,
            Request.Builder()
                .url("https://${ApiConstants.MEDIA_HOST}/lessons/123/stream.mp4")
                .header("Range", "bytes=0-1023")
                .build()
        )
        assertEquals("Bearer playback_token_v1", rangeReq.header("Authorization"))
        assertEquals("bytes=0-1023", rangeReq.header("Range"))

        // Trusted HTTPS media host HEAD -> playback token added
        val headReq = captureRequest(
            client,
            Request.Builder()
                .url("https://${ApiConstants.MEDIA_HOST}/lessons/123/stream.mp4")
                .head()
                .build()
        )
        assertEquals("Bearer playback_token_v1", headReq.header("Authorization"))

        // Worker host must NEVER receive playback token
        val workerReq = captureRequest(
            client,
            Request.Builder()
                .url("https://${ApiConstants.WORKER_HOST}/api/lessons/123/play")
                .header("Authorization", "Bearer playback_token_v1")
                .build()
        )
        assertNull(workerReq.header("Authorization"))

        // Unapproved redirect host must strip Authorization
        val redirectReq = captureRequest(
            client,
            Request.Builder()
                .url("https://untrusted-cdn.example/video.mp4")
                .header("Authorization", "Bearer playback_token_v1")
                .build()
        )
        assertNull(redirectReq.header("Authorization"))

        // Same-URL renewal: updating store with new token takes effect immediately for identical signed URL
        assertTrue(
            store.updateFromAuthorizedStream(
                streamUrl = "https://${ApiConstants.MEDIA_HOST}/lessons/123/stream.mp4",
                headers = mapOf("Authorization" to "Bearer playback_token_v2"),
                expiresAt = "2026-04-01T12:45:00Z"
            )
        )
        val renewedReq = captureRequest(
            client,
            Request.Builder()
                .url("https://${ApiConstants.MEDIA_HOST}/lessons/123/stream.mp4")
                .header("Range", "bytes=4096-8191")
                .build()
        )
        assertEquals("Bearer playback_token_v2", renewedReq.header("Authorization"))
        assertEquals("bytes=4096-8191", renewedReq.header("Range"))
    }
}
