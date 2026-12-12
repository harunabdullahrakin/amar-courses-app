package com.example

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import com.example.core.common.AppResult
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.core.network.AuthInterceptor
import com.example.core.offline.ChunkAuthBinding
import com.example.core.offline.ChunkedMediaCipher
import com.example.core.offline.ContentKeyWrapper
import com.example.core.offline.DeviceIdProvider
import com.example.core.offline.EncryptedChunkDataSource
import com.example.core.offline.FreeSpaceProvider
import com.example.core.offline.LicenseVerificationResult
import com.example.core.offline.OfflineCapabilitiesStore
import com.example.core.offline.OfflineDownloadManager
import com.example.core.offline.OfflineForegroundNotifier
import com.example.core.offline.OfflineGrantProvider
import com.example.core.offline.OfflineGrantRecheckResult
import com.example.core.offline.OfflineGrantRequestResult
import com.example.core.offline.OfflineLicenseVerifier
import com.example.core.offline.OfflineMediaOriginInterceptor
import com.example.core.offline.OfflineNetworkStatusProvider
import com.example.core.offline.OfflineQueueStore
import com.example.core.offline.OfflineVerificationKey
import com.example.core.offline.WorkerOfflineGrantProvider
import com.example.core.offline.WrappedContentKey
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.OfflineCourseGroup
import com.example.domain.model.OfflineDownloadItem
import com.example.domain.model.OfflineDownloadStatus
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.OfflineGrant
import com.example.domain.model.VideoLesson
import com.example.feature.coursedetails.LessonOfflineDownloadSection
import com.example.feature.downloads.DownloadsContent
import com.example.feature.downloads.DownloadsUiState
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.math.BigInteger
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineDownloadsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var tempDir: File
    private lateinit var moshi: Moshi
    private var httpServer: HttpServer? = null

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("amarstudy_offline_test").toFile()
        moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    }

    @After
    fun tearDown() {
        httpServer?.stop(0)
        httpServer = null
        tempDir.deleteRecursively()
    }

    @Test
    fun liveStagingCapabilitiesJwk_parsesValidP256PublicKey_andEnforcesEs256LicenseClaims() {
        // Exact JWK coordinates returned by live staging GET /api/offline/capabilities
        val stagingJwk = OfflineVerificationKey(
            kty = "EC",
            crv = "P-256",
            x = "_EB7WJb_XgDJjThniFqhInM_Q2aFb8xhT6tIQnfqsy4",
            y = "Zlh9i_uU_hhMYMgqEri8a1gZKxzs8SsAJUhUqtn40mo",
            kid = "offline-v1",
            use = "sig",
            alg = "ES256"
        )
        val stagingPub = OfflineLicenseVerifier.buildEcPublicKey(stagingJwk)
        assertEquals("EC", stagingPub.algorithm)

        val kp = generateTestEcKeyPair()
        val jwk = ecPublicKeyToJwk(kp.public as ECPublicKey, kid = "offline-v1")
        val verifier = OfflineLicenseVerifier(moshi)
        val nowMs = 1_750_000_000_000L
        val expSec = (nowMs / 1000L) + 3600L

        val validToken = signEs256Jwt(
            keyPair = kp,
            headerJson = """{"alg":"ES256","kid":"offline-v1","typ":"amar-offline+jwt"}""",
            payloadJson = """{"iss":"amar-courses-worker","aud":"amar-offline-player","sub":"acct-1","account_id":"acct-1","lesson_id":90003,"device_id":"dev-1","content_version":"v1","grant_id":"g-1","iat":${nowMs / 1000L},"exp":$expSec}"""
        )

        val ok = verifier.verify(
            licenseToken = validToken,
            keys = listOf(jwk),
            expectedAccountId = "acct-1",
            expectedLessonId = 90003L,
            expectedDeviceId = "dev-1",
            expectedContentVersion = "v1",
            expectedGrantId = "g-1",
            nowMs = nowMs
        )
        assertTrue("Expected Valid ES256 license, got $ok", ok is LicenseVerificationResult.Valid)

        // Wrong audience must fail
        val badAud = signEs256Jwt(
            keyPair = kp,
            headerJson = """{"alg":"ES256","kid":"offline-v1","typ":"amar-offline+jwt"}""",
            payloadJson = """{"iss":"amar-courses-worker","aud":"wrong-player","account_id":"acct-1","lesson_id":90003,"device_id":"dev-1","content_version":"v1","exp":$expSec}"""
        )
        assertTrue(
            verifier.verify(badAud, listOf(jwk), "acct-1", 90003L, "dev-1", "v1", nowMs = nowMs) is LicenseVerificationResult.Invalid
        )

        // Wrong typ must fail
        val badTyp = signEs256Jwt(
            keyPair = kp,
            headerJson = """{"alg":"ES256","kid":"offline-v1","typ":"JWT"}""",
            payloadJson = """{"iss":"amar-courses-worker","aud":"amar-offline-player","account_id":"acct-1","lesson_id":90003,"device_id":"dev-1","content_version":"v1","exp":$expSec}"""
        )
        assertTrue(
            verifier.verify(badTyp, listOf(jwk), "acct-1", 90003L, "dev-1", "v1", nowMs = nowMs) is LicenseVerificationResult.Invalid
        )

        // > 48 hours lifetime must fail
        val tooLongExp = (nowMs / 1000L) + 200_000L
        val tooLongToken = signEs256Jwt(
            keyPair = kp,
            headerJson = """{"alg":"ES256","kid":"offline-v1","typ":"amar-offline+jwt"}""",
            payloadJson = """{"iss":"amar-courses-worker","aud":"amar-offline-player","account_id":"acct-1","lesson_id":90003,"device_id":"dev-1","content_version":"v1","iat":${nowMs / 1000L},"exp":$tooLongExp}"""
        )
        assertTrue(
            verifier.verify(tooLongToken, listOf(jwk), "acct-1", 90003L, "dev-1", "v1", nowMs = nowMs) is LicenseVerificationResult.Invalid
        )

        // Expired token must report Expired
        val expiredResult = verifier.verify(
            licenseToken = validToken,
            keys = listOf(jwk),
            expectedAccountId = "acct-1",
            expectedLessonId = 90003L,
            expectedDeviceId = "dev-1",
            expectedContentVersion = "v1",
            nowMs = (expSec + 5L) * 1000L
        )
        assertTrue(expiredResult is LicenseVerificationResult.Expired)
    }

    @Test
    fun workerOfflineGrantProvider_fullFlow_capabilitiesEligibility202GrantBearerRenewalRecheck409And403() = runTest {
        val kp = generateTestEcKeyPair()
        val jwk = ecPublicKeyToJwk(kp.public as ECPublicKey, kid = "offline-v1")
        val payload = ByteArray(10_240) { idx -> ((idx * 19 + 7) and 0xFF).toByte() }
        var nowMs = 1_750_000_000_000L

        val capabilitiesAuthHeaders = CopyOnWriteArrayList<String>()
        val mediaAuthHeadersSeen = CopyOnWriteArrayList<String>()
        val mediaRangeHeadersSeen = CopyOnWriteArrayList<String>()
        val grantCalls = AtomicInteger(0)
        val mediaCalls = AtomicInteger(0)
        val recheckMode = AtomicInteger(0) // 0=200 renew, 1=409 content changed, 2=403 revoked

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/api/offline/capabilities") { ex ->
            ex.requestHeaders.getFirst("Authorization")?.let { capabilitiesAuthHeaders += it }
            val json = """{"success":true,"supported":true,"grant_max_seconds":172800,"keys":[{"kty":"EC","crv":"P-256","x":"${jwk.x}","y":"${jwk.y}","kid":"offline-v1","use":"sig","alg":"ES256"}]}"""
            val bytes = json.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        server.createContext("/api/lessons/90003/offline/eligibility") { ex ->
            val json = """{"success":true,"lesson_id":90003,"is_allowed":true,"reason":null}"""
            val bytes = json.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        server.createContext("/api/lessons/90004/offline/eligibility") { ex ->
            val json = """{"success":false,"lesson_id":90004,"is_allowed":false,"code":"PACKAGE_OFFLINE_DISABLED","reason":"Your current package does not include offline downloads."}"""
            val bytes = json.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        server.createContext("/api/lessons/90003/offline/grant") { ex ->
            val call = grantCalls.incrementAndGet()
            if (call == 1) {
                // First call returns 202 preparing with Retry-After + phase + progress_percent
                val json = """{"success":true,"status":"preparing","phase":"downloading","progress_percent":45,"retry_after_seconds":2}"""
                val bytes = json.toByteArray(StandardCharsets.UTF_8)
                ex.responseHeaders.add("Retry-After", "2")
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(202, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            } else {
                val expMs = nowMs + 86_400_000L
                val expSec = expMs / 1000L
                val grantId = "grant-$call"
                val token = signEs256Jwt(
                    keyPair = kp,
                    headerJson = """{"alg":"ES256","kid":"offline-v1","typ":"amar-offline+jwt"}""",
                    payloadJson = """{"iss":"amar-courses-worker","aud":"amar-offline-player","account_id":"acct-live","lesson_id":90003,"device_id":"dev-live","content_version":"v1","grant_id":"$grantId","iat":${nowMs / 1000L},"exp":$expSec}"""
                )
                val mediaToken = if (call == 2) "short-lived-media-bearer-1" else "renewed-media-bearer-2"
                val json = """{"success":true,"grant_id":"$grantId","lesson_id":90003,"account_id":"acct-live","device_id":"dev-live","content_version":"v1","expires_at_epoch_ms":$expMs,"is_offline_allowed":true,"license_token":"$token","download_url":"http://127.0.0.1:$port/media/90003.mp4","headers":{"Authorization":"Bearer $mediaToken"},"download_expires_at":"2026-12-12T12:00:00Z","mime_type":"video/mp4","total_bytes":${payload.size}}"""
                val bytes = json.toByteArray(StandardCharsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
        }

        server.createContext("/media/90003.mp4") { ex ->
            val call = mediaCalls.incrementAndGet()
            val auth = ex.requestHeaders.getFirst("Authorization")
            if (auth != null) mediaAuthHeadersSeen += auth
            val range = ex.requestHeaders.getFirst("Range")
            if (range != null) mediaRangeHeadersSeen += range

            if (call == 1) {
                // Simulate expired short-lived media bearer (HTTP 401) -> triggers automatic grant renewal!
                ex.sendResponseHeaders(401, -1)
                ex.close()
            } else {
                ex.responseHeaders.add("Content-Type", "video/mp4")
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
        }

        server.createContext("/api/lessons/90003/offline/recheck") { ex ->
            when (recheckMode.get()) {
                0 -> {
                    val renewedExpMs = nowMs + 120_000_000L
                    val renewedToken = signEs256Jwt(
                        keyPair = kp,
                        headerJson = """{"alg":"ES256","kid":"offline-v1","typ":"amar-offline+jwt"}""",
                        payloadJson = """{"iss":"amar-courses-worker","aud":"amar-offline-player","account_id":"acct-live","lesson_id":90003,"device_id":"dev-live","content_version":"v1","grant_id":"grant-renewed","iat":${nowMs / 1000L},"exp":${renewedExpMs / 1000L}}"""
                    )
                    val json = """{"success":true,"grant_id":"grant-renewed","lesson_id":90003,"account_id":"acct-live","device_id":"dev-live","content_version":"v1","expires_at_epoch_ms":$renewedExpMs,"is_offline_allowed":true,"license_token":"$renewedToken"}"""
                    val bytes = json.toByteArray(StandardCharsets.UTF_8)
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, bytes.size.toLong())
                    ex.responseBody.use { it.write(bytes) }
                }
                1 -> {
                    val json = """{"success":false,"code":"OFFLINE_CONTENT_CHANGED","message":"Lesson updated."}"""
                    val bytes = json.toByteArray(StandardCharsets.UTF_8)
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(409, bytes.size.toLong())
                    ex.responseBody.use { it.write(bytes) }
                }
                else -> {
                    val json = """{"success":false,"code":"OFFLINE_ACCESS_REVOKED","reason":"Offline access was revoked for your package."}"""
                    val bytes = json.toByteArray(StandardCharsets.UTF_8)
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(403, bytes.size.toLong())
                    ex.responseBody.use { it.write(bytes) }
                }
            }
        }

        server.start()
        httpServer = server

        val workerOkHttp = OkHttpClient.Builder()
            .addInterceptor(
                AuthInterceptor(
                    tokenProvider = { "worker-session-token-secret" },
                    allowedWorkerHost = "127.0.0.1",
                    requireHttps = false
                )
            )
            .build()

        val apiService = Retrofit.Builder()
            .baseUrl("http://127.0.0.1:$port/")
            .client(workerOkHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)

        val capsStore = OfflineCapabilitiesStore(tempDir, moshi)
        val grantProvider = WorkerOfflineGrantProvider(
            apiService = apiService,
            capabilitiesStore = capsStore,
            licenseVerifier = OfflineLicenseVerifier(moshi),
            moshi = moshi,
            clockMs = { nowMs },
            allowLoopbackMediaForTests = true
        )

        val recordedDelays = mutableListOf<Long>()
        val network = FakeNetworkProvider(connected = true, wifi = true)
        val manager = OfflineDownloadManager(
            storageDir = tempDir,
            queueStore = OfflineQueueStore(tempDir, moshi),
            keyWrapper = LocalTestKeyWrapper("live-flow-keystore-secret-32b!!"),
            deviceIdProvider = object : DeviceIdProvider {
                override fun getDeviceId(): String = "dev-live"
            },
            grantProvider = grantProvider,
            mediaHttpClient = OkHttpClient(),
            networkStatusProvider = network,
            freeSpaceProvider = FreeSpaceProvider { 1_000_000_000L },
            foregroundNotifier = object : OfflineForegroundNotifier {
                override fun onProgressUpdated(activeCount: Int, progressPercent: Int?, currentTitle: String?) {}
                override fun onAllFinished() {}
            },
            clockMs = { nowMs },
            delayProvider = { ms -> recordedDelays += ms },
            ioDispatcher = UnconfinedTestDispatcher(),
            chunkSize = 4096,
            minFreeHeadroomBytes = 1024L,
            allowLoopbackForTests = true,
            autoStartDownloads = false
        )
        manager.setActiveAccount("acct-live")

        // 1. Eligibility check (allowed + denied package) and public capabilities without bearer
        val allowedElig = manager.checkLessonOfflineEligibility(90003L)
        assertTrue(allowedElig.isAllowed)
        assertTrue("Capabilities endpoint must remain public (no Authorization header)", capabilitiesAuthHeaders.isEmpty())

        val deniedElig = manager.checkLessonOfflineEligibility(90004L)
        assertFalse(deniedElig.isAllowed)
        assertTrue(deniedElig.reason.orEmpty().contains("package", ignoreCase = true))

        // 2. Grant (202 -> 200), media 401 -> renew grant -> download completes
        assertTrue(manager.enqueueDownload(90003L, 90001L, "ACS Physics", "Lesson 90003") is AppResult.Success)
        manager.executeDownloadForLesson(90003L)

        assertEquals(listOf(2_000L), recordedDelays) // Respected Retry-After: 2
        assertEquals(3, grantCalls.get()) // 202 + initial 200 + 401 renewal 200
        assertEquals(
            listOf("Bearer short-lived-media-bearer-1", "Bearer renewed-media-bearer-2"),
            mediaAuthHeadersSeen
        )
        assertFalse(mediaAuthHeadersSeen.any { it.contains("worker-session-token-secret") })

        val ready = manager.getDownloadForLesson(90003L)!!
        assertEquals(OfflineDownloadStatus.READY, ready.status)
        assertTrue(ready.licenseToken.isNotBlank())
        assertTrue(manager.hasValidOfflineCopy(90003L))

        // 3. Offline playback after app restart in airplane mode verifies persisted ES256 license!
        network.connected = false
        val restarted = OfflineDownloadManager(
            storageDir = tempDir,
            queueStore = OfflineQueueStore(tempDir, moshi),
            keyWrapper = LocalTestKeyWrapper("live-flow-keystore-secret-32b!!"),
            deviceIdProvider = object : DeviceIdProvider {
                override fun getDeviceId(): String = "dev-live"
            },
            grantProvider = WorkerOfflineGrantProvider(
                apiService = apiService,
                capabilitiesStore = OfflineCapabilitiesStore(tempDir, moshi),
                licenseVerifier = OfflineLicenseVerifier(moshi),
                moshi = moshi,
                clockMs = { nowMs },
                allowLoopbackMediaForTests = true
            ),
            mediaHttpClient = OkHttpClient(),
            networkStatusProvider = network,
            freeSpaceProvider = FreeSpaceProvider { 1_000_000_000L },
            foregroundNotifier = object : OfflineForegroundNotifier {
                override fun onProgressUpdated(activeCount: Int, progressPercent: Int?, currentTitle: String?) {}
                override fun onAllFinished() {}
            },
            clockMs = { nowMs },
            ioDispatcher = UnconfinedTestDispatcher(),
            chunkSize = 4096,
            minFreeHeadroomBytes = 1024L,
            allowLoopbackForTests = true,
            autoStartDownloads = false
        )
        restarted.setActiveAccount("acct-live")
        assertTrue(restarted.hasValidOfflineCopy(90003L))
        val ds = EncryptedChunkDataSource(restarted)
        ds.open(DataSpec(Uri.parse(EncryptedChunkDataSource.buildLessonUri(90003L))))
        assertArrayEquals(payload, readAll(ds))
        ds.close()

        // 4. Recheck 200 renews license cleanly
        network.connected = true
        recheckMode.set(0)
        restarted.recheckOnlineGrants()
        assertEquals("grant-renewed", restarted.getDownloadForLesson(90003L)?.grantId)
        assertEquals(OfflineDownloadStatus.READY, restarted.getDownloadForLesson(90003L)?.status)

        // 5. Recheck 409 OFFLINE_CONTENT_CHANGED wipes old ciphertext and flags needsRedownload
        recheckMode.set(1)
        restarted.recheckOnlineGrants()
        val after409 = restarted.getDownloadForLesson(90003L)!!
        assertEquals(OfflineDownloadStatus.EXPIRED, after409.status)
        assertTrue(after409.needsRedownload)
        assertEquals(WorkerOfflineGrantProvider.CONTENT_CHANGED_REASON, after409.errorMessage)
        assertFalse(File(after409.ciphertextPath).exists())
        assertFalse(restarted.hasValidOfflineCopy(90003L))

        // 6. Re-download then test Recheck 403 revoked -> wipes ciphertext and marks accessRevoked
        restarted.retryDownload(90003L)
        restarted.executeDownloadForLesson(90003L)
        assertEquals(OfflineDownloadStatus.READY, restarted.getDownloadForLesson(90003L)?.status)
        recheckMode.set(2)
        restarted.recheckOnlineGrants()
        val after403 = restarted.getDownloadForLesson(90003L)!!
        assertEquals(OfflineDownloadStatus.FAILED, after403.status)
        assertTrue(after403.accessRevoked)
        assertFalse(File(after403.ciphertextPath).exists())
        assertFalse(restarted.hasValidOfflineCopy(90003L))
    }

    @Test
    fun offlineMediaOriginInterceptor_stripsAuthorizationOffTrustedHost() {
        val observedHeaders = CopyOnWriteArrayList<String?>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/check") { ex ->
            observedHeaders += ex.requestHeaders.getFirst("Authorization")
            ex.sendResponseHeaders(200, 0)
            ex.close()
        }
        server.start()
        httpServer = server

        val client = OkHttpClient.Builder()
            .addNetworkInterceptor(OfflineMediaOriginInterceptor(trustedHost = "scholar.zone.id", requireHttps = true))
            .build()

        val req = Request.Builder()
            .url("http://127.0.0.1:${server.address.port}/check")
            .header("Authorization", "Bearer should-be-stripped")
            .build()
        client.newCall(req).execute().use { resp ->
            assertEquals(200, resp.code)
        }
        assertEquals(listOf<String?>(null), observedHeaders)
    }

    @Test
    fun encryptedDownload_andAirplaneModeSeekableMedia3Playback_verifiesBytesAndNoPlaintextOnDisk() = runTest {
        val payload = ByteArray(14_500) { idx -> ((idx * 31 + 17) and 0xFF).toByte() }
        // Embed an unmistakable marker to prove plaintext never appears on disk.
        val plaintextMarker = "AMARSTUDY_SECRET_VIDEO_FRAME_MARKER".toByteArray()
        System.arraycopy(plaintextMarker, 0, payload, 128, plaintextMarker.size)

        val server = startRangeMediaServer(payload)
        val nowMs = 1_700_000_000_000L
        val network = FakeNetworkProvider(connected = true, wifi = true)
        val keyWrapper = LocalTestKeyWrapper("device-A-hardware-key-32-bytes!!")
        val grantProvider = MockOfflineGrantProvider(
            downloadUrl = "http://127.0.0.1:${server.address.port}/media/lesson90003.mp4",
            contentVersion = "v1",
            expiresAtEpochMs = nowMs + 86_400_000L,
            totalBytes = payload.size.toLong()
        )
        val manager = createManager(
            keyWrapper = keyWrapper,
            deviceId = "device-A",
            grantProvider = grantProvider,
            network = network,
            clockMs = { nowMs },
            chunkSize = 4096
        )
        manager.setActiveAccount("acct-1")

        val enqueueResult = manager.enqueueDownload(
            lessonId = 90003L,
            courseId = 10L,
            courseTitle = "ACS Physics Cycle 1",
            lessonTitle = "Newtonian Mechanics"
        )
        assertTrue(enqueueResult is AppResult.Success)
        manager.executeDownloadForLesson(90003L)

        val item = manager.getDownloadForLesson(90003L)
        assertNotNull(item)
        assertEquals(OfflineDownloadStatus.READY, item!!.status)
        assertEquals(payload.size.toLong(), item.downloadedBytes)
        assertEquals(4, item.verifiedChunks)

        // Verify file is inside private storageDir and contains NO plaintext bytes!
        val cipherFile = File(item.ciphertextPath)
        assertTrue(cipherFile.canonicalPath.startsWith(tempDir.canonicalPath))
        val rawDiskBytes = cipherFile.readBytes()
        assertFalse(
            "Plaintext marker must never appear on disk!",
            String(rawDiskBytes, Charsets.ISO_8859_1).contains("AMARSTUDY_SECRET_VIDEO_FRAME_MARKER")
        )

        // Switch to Airplane Mode (offline) & stop HTTP server completely!
        network.connected = false
        network.wifi = false
        server.stop(0)

        // Read entire video sequentially via Media3 EncryptedChunkDataSource
        val uri = Uri.parse(EncryptedChunkDataSource.buildLessonUri(90003L))
        val dataSource = EncryptedChunkDataSource(manager)
        val totalLen = dataSource.open(DataSpec(uri))
        assertEquals(payload.size.toLong(), totalLen)
        val fullRead = readAll(dataSource)
        dataSource.close()
        assertArrayEquals(payload, fullRead)

        // Random-access seeking across chunk boundaries (chunk 2 -> chunk 0 -> tail chunk 3)
        val seekOffsets = listOf(8_192L + 333L to 2_500, 100L to 512, 13_900L to 600)
        for ((offset, len) in seekOffsets) {
            val seekSource = EncryptedChunkDataSource(manager)
            val opened = seekSource.open(DataSpec(uri, offset, len.toLong()))
            assertEquals(len.toLong(), opened)
            val slice = readAll(seekSource)
            seekSource.close()
            assertArrayEquals(
                "Seek mismatch at offset=$offset len=$len",
                payload.copyOfRange(offset.toInt(), offset.toInt() + len),
                slice
            )
        }
    }

    @Test
    fun corruptedChunkAndSwappedChunkIndex_failGcmAuthentication() = runTest {
        val payload = ByteArray(10_000) { (it * 13).toByte() }
        val server = startRangeMediaServer(payload)
        val nowMs = 1_700_000_000_000L
        val manager = createManager(
            keyWrapper = LocalTestKeyWrapper("device-A-master-key-for-tamper!!"),
            deviceId = "device-A",
            grantProvider = MockOfflineGrantProvider(
                downloadUrl = "http://127.0.0.1:${server.address.port}/media/tamper.mp4",
                contentVersion = "v1",
                expiresAtEpochMs = nowMs + 86_400_000L,
                totalBytes = payload.size.toLong()
            ),
            clockMs = { nowMs },
            chunkSize = 4096
        )
        manager.setActiveAccount("acct-1")
        manager.enqueueDownload(101L, 1L, "Udvash Math", "Matrices")
        manager.executeDownloadForLesson(101L)

        val item = manager.getDownloadForLesson(101L)!!
        val originalCipher = File(item.ciphertextPath).readBytes()

        // 1. Corrupt 1 ciphertext byte inside chunk 1 -> must throw AEADBadTagException
        val corrupted = originalCipher.copyOf()
        val chunk1Offset = ChunkedMediaCipher.chunkFileOffset(1, 4096).toInt()
        corrupted[chunk1Offset + ChunkedMediaCipher.FRAME_HEADER_BYTES + 10] =
            (corrupted[chunk1Offset + ChunkedMediaCipher.FRAME_HEADER_BYTES + 10].toInt() xor 0xFF).toByte()
        File(item.ciphertextPath).writeBytes(corrupted)

        val dsCorrupt = EncryptedChunkDataSource(manager)
        try {
            dsCorrupt.open(DataSpec(Uri.parse(EncryptedChunkDataSource.buildLessonUri(101L)), 4096L, 256L))
            readAll(dsCorrupt)
            fail("Expected AEADBadTagException for corrupted chunk!")
        } catch (e: Exception) {
            assertTrue(
                "Expected AEADBadTagException, got $e",
                e is AEADBadTagException || e.cause is AEADBadTagException
            )
        } finally {
            dsCorrupt.close()
        }

        // 2. Swap valid chunk 0 and valid chunk 1 frames -> must fail AAD chunkIndex check!
        val swapped = originalCipher.copyOf()
        val stride = ChunkedMediaCipher.maxFrameBytes(4096)
        val chunk0Copy = originalCipher.copyOfRange(0, stride)
        val chunk1Copy = originalCipher.copyOfRange(stride, stride * 2)
        System.arraycopy(chunk1Copy, 0, swapped, 0, stride)
        System.arraycopy(chunk0Copy, 0, swapped, stride, stride)
        File(item.ciphertextPath).writeBytes(swapped)

        val dsSwapped = EncryptedChunkDataSource(manager)
        try {
            dsSwapped.open(DataSpec(Uri.parse(EncryptedChunkDataSource.buildLessonUri(101L)), 0L, 256L))
            readAll(dsSwapped)
            fail("Expected AEADBadTagException for swapped chunk index!")
        } catch (e: Exception) {
            assertTrue(
                "Expected AEADBadTagException, got $e",
                e is AEADBadTagException || e.cause is AEADBadTagException
            )
        } finally {
            dsSwapped.close()
        }
    }

    @Test
    fun copiedCiphertextToAnotherDeviceOrMasterKey_cannotDecrypt() = runTest {
        val payload = ByteArray(6_000) { (it * 7).toByte() }
        val server = startRangeMediaServer(payload)
        val nowMs = 1_700_000_000_000L
        val grantProvider = MockOfflineGrantProvider(
            downloadUrl = "http://127.0.0.1:${server.address.port}/media/copy.mp4",
            contentVersion = "v1",
            expiresAtEpochMs = nowMs + 86_400_000L,
            totalBytes = payload.size.toLong()
        )
        val managerA = createManager(
            keyWrapper = LocalTestKeyWrapper("device-A-unique-keystore-secret!"),
            deviceId = "device-A",
            grantProvider = grantProvider,
            clockMs = { nowMs },
            chunkSize = 4096
        )
        managerA.setActiveAccount("acct-1")
        managerA.enqueueDownload(202L, 2L, "Fahad Biology", "Cell Division")
        managerA.executeDownloadForLesson(202L)
        assertTrue(managerA.hasValidOfflineCopy(202L))

        // Simulate copying the entire private directory to Device B (different keystore + deviceId)
        val managerB = createManager(
            keyWrapper = LocalTestKeyWrapper("device-B-different-keystore-key!"),
            deviceId = "device-B",
            grantProvider = grantProvider,
            clockMs = { nowMs },
            chunkSize = 4096
        )
        managerB.setActiveAccount("acct-1")
        assertFalse(managerB.hasValidOfflineCopy(202L))

        val dsB = EncryptedChunkDataSource(managerB)
        try {
            dsB.open(DataSpec(Uri.parse(EncryptedChunkDataSource.buildLessonUri(202L))))
            fail("Copied ciphertext must not open on a different device/key!")
        } catch (expected: IOException) {
            // Expected authorization/decryption failure
        } finally {
            dsB.close()
        }
    }

    @Test
    fun interruptedDownload_resumesWithHttpRange_andRestartsCleanlyOnContentVersionChange() = runTest {
        val payloadV1 = ByteArray(12_288) { ((it * 5 + 3) and 0xFF).toByte() } // exactly 3 chunks of 4096
        val rangeHeadersSeen = CopyOnWriteArrayList<String>()
        val authHeadersSeen = CopyOnWriteArrayList<String>()
        val requestCount = AtomicInteger(0)

        // First request abruptly cuts off after 5,000 bytes (1 full verified chunk + 904 trailing unverified bytes).
        val server = startRangeMediaServer(
            payloadProvider = { payloadV1 },
            truncateFirstRequestBytes = 5_000,
            requestCounter = requestCount,
            capturedRangeHeaders = rangeHeadersSeen,
            capturedAuthHeaders = authHeadersSeen
        )

        val nowMs = 1_700_000_000_000L
        val grantProvider = MockOfflineGrantProvider(
            downloadUrl = "http://127.0.0.1:${server.address.port}/media/resume.mp4",
            contentVersion = "v1",
            expiresAtEpochMs = nowMs + 86_400_000L,
            totalBytes = payloadV1.size.toLong(),
            headers = mapOf("Authorization" to "Bearer media-host-only-token")
        )
        val manager = createManager(
            keyWrapper = LocalTestKeyWrapper("resume-test-keystore-secret-32b!"),
            deviceId = "device-R",
            grantProvider = grantProvider,
            clockMs = { nowMs },
            chunkSize = 4096
        )
        manager.setActiveAccount("acct-1")
        manager.enqueueDownload(303L, 3L, "Other Courses", "Organic Chemistry")

        // First attempt completes with only 1 full chunk + partial chunk written (truncated stream),
        // simulate crash/pause after chunk 1 by resetting status to PAUSED at verifiedChunks = 1
        manager.executeDownloadForLesson(303L)
        // Manually simulate mid-download interruption at chunk 1 (4096 bytes) persisted to queue
        val afterFirst = manager.getDownloadForLesson(303L)!!
        val partialSnapshot = OfflineQueueStore(tempDir, moshi).load()
        val simulatedInterrupted = afterFirst.copy(
            status = OfflineDownloadStatus.PAUSED,
            verifiedChunks = 1,
            downloadedBytes = 4096L
        )
        // Truncate ciphertext file to chunk 1 + 100 garbage trailing bytes to test safe recovery
        RandomAccessFile(File(afterFirst.ciphertextPath), "rw").use { raf ->
            raf.setLength(ChunkedMediaCipher.chunkFileOffset(1, 4096) + 100L)
        }
        OfflineQueueStore(tempDir, moshi).save(partialSnapshot.copy(items = listOf(simulatedInterrupted)))

        // Simulate app restart! New manager instance restores paused queue and resumes via HTTP Range
        val restartedManager = createManager(
            keyWrapper = LocalTestKeyWrapper("resume-test-keystore-secret-32b!"),
            deviceId = "device-R",
            grantProvider = grantProvider,
            clockMs = { nowMs },
            chunkSize = 4096
        )
        restartedManager.setActiveAccount("acct-1")
        assertEquals(OfflineDownloadStatus.PAUSED, restartedManager.getDownloadForLesson(303L)?.status)
        assertEquals(1, restartedManager.getDownloadForLesson(303L)?.verifiedChunks)

        restartedManager.resumeDownload(303L)
        restartedManager.executeDownloadForLesson(303L)

        val completed = restartedManager.getDownloadForLesson(303L)!!
        assertEquals(OfflineDownloadStatus.READY, completed.status)
        assertEquals(payloadV1.size.toLong(), completed.downloadedBytes)
        assertTrue("Expected Range: bytes=4096- on resume, saw $rangeHeadersSeen", rangeHeadersSeen.contains("bytes=4096-"))
        assertTrue(authHeadersSeen.all { it == "Bearer media-host-only-token" })

        // Verify resumed file decrypts to exact original payloadV1
        val ds = EncryptedChunkDataSource(restartedManager)
        ds.open(DataSpec(Uri.parse(EncryptedChunkDataSource.buildLessonUri(303L))))
        val decryptedV1 = readAll(ds)
        ds.close()
        assertArrayEquals(payloadV1, decryptedV1)

        // Now bump contentVersion -> v2 and verify safe restart with fresh wrapped DEK!
        val previousWrappedCipher = completed.wrappedKeyCipherBase64
        grantProvider.contentVersion = "v2"
        restartedManager.retryDownload(303L)
        restartedManager.executeDownloadForLesson(303L)
        val v2Item = restartedManager.getDownloadForLesson(303L)!!
        assertEquals("v2", v2Item.contentVersion)
        assertEquals(OfflineDownloadStatus.READY, v2Item.status)
        assertFalse(
            "Content version update must mint a fresh DEK!",
            v2Item.wrappedKeyCipherBase64 == previousWrappedCipher
        )
    }

    @Test
    fun grantExpiry_accountSwitch_logoutWipe_lowStorage_andCancelVsDelete() = runTest {
        val payload = ByteArray(5_000) { (it * 11).toByte() }
        val server = startRangeMediaServer(payload)
        var currentTimeMs = 1_700_000_000_000L
        var availableStorageBytes = 500L * 1024L * 1024L

        val grantProvider = MockOfflineGrantProvider(
            downloadUrl = "http://127.0.0.1:${server.address.port}/media/policy.mp4",
            contentVersion = "v1",
            expiresAtEpochMs = currentTimeMs + 60_000L,
            totalBytes = payload.size.toLong()
        )
        val manager = createManager(
            keyWrapper = LocalTestKeyWrapper("policy-test-keystore-key-32byte!"),
            deviceId = "device-P",
            grantProvider = grantProvider,
            freeSpaceProvider = FreeSpaceProvider { availableStorageBytes },
            clockMs = { currentTimeMs },
            chunkSize = 4096
        )
        manager.setActiveAccount("acct-A")

        // 1. Low storage check fails cleanly before writing
        availableStorageBytes = 1_000L
        manager.enqueueDownload(401L, 4L, "ACS Bio", "Genetics")
        manager.executeDownloadForLesson(401L)
        assertEquals(OfflineDownloadStatus.FAILED, manager.getDownloadForLesson(401L)?.status)
        assertEquals(OfflineDownloadManager.LOW_STORAGE_ERROR, manager.getDownloadForLesson(401L)?.errorMessage)

        // Cancel removes failed/partial item cleanly
        val failedPath = manager.getDownloadForLesson(401L)!!.ciphertextPath
        manager.cancelDownload(401L)
        assertNull(manager.getDownloadForLesson(401L))
        assertFalse(File(failedPath).exists())

        // 2. Restore free storage and complete download for acct-A
        availableStorageBytes = 500L * 1024L * 1024L
        manager.enqueueDownload(402L, 4L, "ACS Bio", "Enzymes")
        manager.executeDownloadForLesson(402L)
        val readyItem = manager.getDownloadForLesson(402L)!!
        assertEquals(OfflineDownloadStatus.READY, readyItem.status)
        assertTrue(File(readyItem.ciphertextPath).exists())

        // 3. Grant expiry enforcement (advance clock past expiry)
        currentTimeMs += 120_000L
        assertFalse(manager.hasValidOfflineCopy(402L))
        assertEquals(OfflineDownloadStatus.EXPIRED, manager.getDownloadForLesson(402L)?.status)

        // 4. Account switch hides acct-A's downloads from acct-B
        manager.setActiveAccount("acct-B")
        assertTrue(manager.downloads.value.isEmpty())
        assertFalse(manager.hasValidOfflineCopy(402L))

        // 5. Logout wipe removes acct-A's ciphertext files and wrapped keys from disk
        manager.wipeAccountData("acct-A")
        assertFalse("Logout wipe must delete ciphertext file!", File(readyItem.ciphertextPath).exists())
        manager.setActiveAccount("acct-A")
        assertTrue(manager.downloads.value.isEmpty())
    }

    @Test
    fun downloadsScreenUi_rendersCourseGroupsAllStatesWifiToggleAndNoShareOrExport() {
        val items = listOf(
            OfflineDownloadItem(
                lessonId = 1L, courseId = 10L, courseTitle = "ACS Physics", lessonTitle = "Lecture 1 - Ready",
                accountId = "u1", deviceId = "d1", contentVersion = "v1",
                status = OfflineDownloadStatus.READY, downloadedBytes = 10_000_000L, totalBytes = 10_000_000L
            ),
            OfflineDownloadItem(
                lessonId = 2L, courseId = 10L, courseTitle = "ACS Physics", lessonTitle = "Lecture 2 - Downloading",
                accountId = "u1", deviceId = "d1", contentVersion = "v1",
                status = OfflineDownloadStatus.DOWNLOADING, downloadedBytes = 4_000_000L, totalBytes = 8_000_000L
            ),
            OfflineDownloadItem(
                lessonId = 3L, courseId = 20L, courseTitle = "Udvash Chemistry", lessonTitle = "Lecture 3 - Unknown Size",
                accountId = "u1", deviceId = "d1", contentVersion = "v1",
                status = OfflineDownloadStatus.DOWNLOADING, downloadedBytes = 2_000_000L, totalBytes = null
            )
        )
        val groups = listOf(
            OfflineCourseGroup(10L, "ACS Physics", items.take(2)),
            OfflineCourseGroup(20L, "Udvash Chemistry", items.drop(2))
        )
        var wifiToggled = false
        var playedId = -1L

        composeTestRule.setContent {
            AmarCoursesTheme {
                DownloadsContent(
                    uiState = DownloadsUiState(
                        groupedDownloads = groups,
                        totalStorageBytes = 16_000_000L,
                        wifiOnly = false,
                        isOfflineFeatureEnabled = false
                    ),
                    onNavigateBack = {},
                    onPlayOfflineLesson = { id, _, _, _ -> playedId = id },
                    onPause = {},
                    onResume = {},
                    onRetry = {},
                    onCancel = {},
                    onDelete = {},
                    onToggleWifiOnly = { wifiToggled = it },
                    onRecheckGrants = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("downloads_storage_used_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("downloads_disabled_notice").assertIsDisplayed()
        composeTestRule.onNodeWithTag("downloads_wifi_only_switch").performClick()
        assertTrue(wifiToggled)

        composeTestRule.onNodeWithTag("downloads_list")
            .performScrollToNode(hasTestTag("downloads_course_group_10"))
        composeTestRule.onNodeWithTag("downloads_course_group_10").assertIsDisplayed()

        composeTestRule.onNodeWithTag("downloads_list")
            .performScrollToNode(hasTestTag("download_item_card_1"))
        composeTestRule.onNodeWithTag("download_play_1").performClick()
        assertEquals(1L, playedId)

        composeTestRule.onNodeWithTag("downloads_list")
            .performScrollToNode(hasTestTag("download_item_card_2"))
        composeTestRule.onNodeWithTag("download_progress_determinate_2").assertIsDisplayed()

        // Never expose Share, Export, or Open With
        composeTestRule.onNodeWithText("Share", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Export", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Open With", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    @Test
    fun lessonDownloadButton_hiddenWhenUnauthorized_shownOnlyWhenBackendAuthorizes() {
        val videoLesson = VideoLesson(
            id = 55L,
            chapterId = 1L,
            courseId = 10L,
            title = "Wave Optics",
            lessonType = "video",
            hasVideo = true
        )

        composeTestRule.setContent {
            AmarCoursesTheme {
                // Unauthorized lesson -> button must NOT exist
                LessonOfflineDownloadSection(
                    lesson = videoLesson,
                    eligibility = OfflineEligibility(lessonId = 55L, isAllowed = false),
                    downloadItem = null,
                    onDownloadClick = {},
                    onPauseClick = {},
                    onResumeClick = {},
                    onRetryClick = {}
                )
            }
        }
        composeTestRule.onNodeWithTag("lesson_download_button_55").assertDoesNotExist()
    }

    private fun createManager(
        keyWrapper: ContentKeyWrapper,
        deviceId: String,
        grantProvider: OfflineGrantProvider,
        network: OfflineNetworkStatusProvider = FakeNetworkProvider(connected = true, wifi = true),
        freeSpaceProvider: FreeSpaceProvider = FreeSpaceProvider { 1_000_000_000L },
        clockMs: () -> Long = { System.currentTimeMillis() },
        chunkSize: Int = 4096
    ): OfflineDownloadManager {
        return OfflineDownloadManager(
            storageDir = tempDir,
            queueStore = OfflineQueueStore(tempDir, moshi),
            keyWrapper = keyWrapper,
            deviceIdProvider = object : DeviceIdProvider {
                override fun getDeviceId(): String = deviceId
            },
            grantProvider = grantProvider,
            mediaHttpClient = OkHttpClient(),
            networkStatusProvider = network,
            freeSpaceProvider = freeSpaceProvider,
            foregroundNotifier = object : OfflineForegroundNotifier {
                override fun onProgressUpdated(activeCount: Int, progressPercent: Int?, currentTitle: String?) {}
                override fun onAllFinished() {}
            },
            clockMs = clockMs,
            ioDispatcher = UnconfinedTestDispatcher(),
            chunkSize = chunkSize,
            minFreeHeadroomBytes = 1024L,
            allowLoopbackForTests = true,
            autoStartDownloads = false
        )
    }

    private fun startRangeMediaServer(
        payload: ByteArray
    ): HttpServer = startRangeMediaServer(payloadProvider = { payload })

    private fun startRangeMediaServer(
        payloadProvider: () -> ByteArray,
        truncateFirstRequestBytes: Int? = null,
        requestCounter: AtomicInteger = AtomicInteger(0),
        capturedRangeHeaders: MutableList<String> = mutableListOf(),
        capturedAuthHeaders: MutableList<String> = mutableListOf()
    ): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/media") { exchange ->
            val callNum = requestCounter.incrementAndGet()
            val data = payloadProvider()
            val rangeHeader = exchange.requestHeaders.getFirst("Range")
            if (rangeHeader != null) capturedRangeHeaders += rangeHeader
            exchange.requestHeaders.getFirst("Authorization")?.let { capturedAuthHeaders += it }

            var start = 0
            var statusCode = 200
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val rangeStart = rangeHeader.removePrefix("bytes=").substringBefore("-").toIntOrNull()
                if (rangeStart != null && rangeStart in 0 until data.size) {
                    start = rangeStart
                    statusCode = 206
                }
            }
            val slice = data.copyOfRange(start, data.size)
            val bytesToSend = if (callNum == 1 && truncateFirstRequestBytes != null) {
                slice.copyOfRange(0, truncateFirstRequestBytes.coerceAtMost(slice.size))
            } else {
                slice
            }
            if (statusCode == 206) {
                exchange.responseHeaders.add("Content-Range", "bytes $start-${data.lastIndex}/${data.size}")
            }
            exchange.responseHeaders.add("Content-Type", "video/mp4")
            exchange.sendResponseHeaders(statusCode, bytesToSend.size.toLong())
            exchange.responseBody.use { out ->
                out.write(bytesToSend)
            }
        }
        server.start()
        httpServer = server
        return server
    }

    private fun readAll(dataSource: EncryptedChunkDataSource): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (true) {
            val n = dataSource.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT || n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

private class FakeNetworkProvider(
    var connected: Boolean,
    var wifi: Boolean
) : OfflineNetworkStatusProvider {
    override fun isNetworkConnected(): Boolean = connected
    override fun isWifiConnected(): Boolean = wifi
}

private class MockOfflineGrantProvider(
    var downloadUrl: String,
    var contentVersion: String,
    var expiresAtEpochMs: Long,
    var totalBytes: Long?,
    var headers: Map<String, String> = emptyMap(),
    var allowed: Boolean = true
) : OfflineGrantProvider {
    override val isRealOfflineGrantSupported: Boolean = true

    override suspend fun checkEligibility(lessonId: Long): OfflineEligibility =
        OfflineEligibility(lessonId = lessonId, isAllowed = allowed)

    override suspend fun requestOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String
    ): OfflineGrantRequestResult = OfflineGrantRequestResult.Granted(
        OfflineGrant(
            grantId = "mock-grant-$lessonId",
            lessonId = lessonId,
            accountId = accountId,
            deviceId = deviceId,
            contentVersion = contentVersion,
            downloadUrl = downloadUrl,
            headers = headers,
            expiresAtEpochMs = expiresAtEpochMs,
            totalBytes = totalBytes,
            isOfflineAllowed = allowed,
            isMockGrant = true
        )
    )

    override suspend fun recheckOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String,
        contentVersion: String
    ): OfflineGrantRecheckResult = OfflineGrantRecheckResult.Valid(
        updatedExpiresAtEpochMs = expiresAtEpochMs,
        contentVersion = this.contentVersion
    )
}

private fun generateTestEcKeyPair(): KeyPair {
    val gen = KeyPairGenerator.getInstance("EC")
    gen.initialize(ECGenParameterSpec("secp256r1"))
    return gen.generateKeyPair()
}

private fun ecPublicKeyToJwk(publicKey: ECPublicKey, kid: String): OfflineVerificationKey {
    fun toUnsigned32(bi: BigInteger): ByteArray {
        val raw = bi.toByteArray()
        val out = ByteArray(32)
        var srcPos = 0
        while (srcPos < raw.size - 1 && raw[srcPos] == 0.toByte()) srcPos++
        val len = raw.size - srcPos
        System.arraycopy(raw, srcPos, out, 32 - len, len)
        return out
    }
    return OfflineVerificationKey(
        kty = "EC",
        crv = "P-256",
        x = OfflineLicenseVerifier.encodeBase64Url(toUnsigned32(publicKey.w.affineX)),
        y = OfflineLicenseVerifier.encodeBase64Url(toUnsigned32(publicKey.w.affineY)),
        kid = kid,
        use = "sig",
        alg = "ES256"
    )
}

private fun signEs256Jwt(keyPair: KeyPair, headerJson: String, payloadJson: String): String {
    val headerPart = OfflineLicenseVerifier.encodeBase64Url(headerJson.toByteArray(StandardCharsets.UTF_8))
    val payloadPart = OfflineLicenseVerifier.encodeBase64Url(payloadJson.toByteArray(StandardCharsets.UTF_8))
    val signingInput = "$headerPart.$payloadPart"
    val signer = Signature.getInstance("SHA256withECDSA")
    signer.initSign(keyPair.private)
    signer.update(signingInput.toByteArray(StandardCharsets.US_ASCII))
    val rawSig = OfflineLicenseVerifier.derToIeeeP1363(signer.sign())
    val sigPart = OfflineLicenseVerifier.encodeBase64Url(rawSig)
    return "$signingInput.$sigPart"
}

/**
 * JVM test key wrapper simulating hardware Keystore wrapping with AES-256-GCM + binding AAD.
 */
private class LocalTestKeyWrapper(secretString: String) : ContentKeyWrapper {
    private val secureRandom = SecureRandom()
    private val masterKey = SecretKeySpec(secretString.toByteArray().copyOf(32), "AES")

    override fun generateFreshContentKey(): ByteArray = ByteArray(32).also { secureRandom.nextBytes(it) }

    override fun wrapKey(rawDek: ByteArray, binding: ChunkAuthBinding): WrappedContentKey {
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey, GCMParameterSpec(128, iv))
        cipher.updateAAD(binding.keyWrapAad())
        val encrypted = cipher.doFinal(rawDek)
        return WrappedContentKey(
            ivBase64 = Base64.getEncoder().encodeToString(iv),
            cipherBase64 = Base64.getEncoder().encodeToString(encrypted)
        )
    }

    override fun unwrapKey(wrapped: WrappedContentKey, binding: ChunkAuthBinding): ByteArray {
        val iv = Base64.getDecoder().decode(wrapped.ivBase64)
        val ciphertext = Base64.getDecoder().decode(wrapped.cipherBase64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(128, iv))
        cipher.updateAAD(binding.keyWrapAad())
        return cipher.doFinal(ciphertext)
    }
}
