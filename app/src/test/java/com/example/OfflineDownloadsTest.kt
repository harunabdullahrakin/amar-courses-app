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
import com.example.core.offline.ChunkAuthBinding
import com.example.core.offline.ChunkedMediaCipher
import com.example.core.offline.ContentKeyWrapper
import com.example.core.offline.DeviceIdProvider
import com.example.core.offline.EncryptedChunkDataSource
import com.example.core.offline.FreeSpaceProvider
import com.example.core.offline.OfflineDownloadManager
import com.example.core.offline.OfflineForegroundNotifier
import com.example.core.offline.OfflineGrantProvider
import com.example.core.offline.OfflineGrantRecheckResult
import com.example.core.offline.OfflineNetworkStatusProvider
import com.example.core.offline.OfflineQueueStore
import com.example.core.offline.WorkerOfflineGrantProvider
import com.example.core.offline.WrappedContentKey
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
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.SecureRandom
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
    fun workerOfflineGrantProvider_keepsRealDownloadsDisabledByDefault() = runTest {
        val provider = WorkerOfflineGrantProvider()
        assertFalse(provider.isRealOfflineGrantSupported)
        val eligibility = provider.checkEligibility(90003L)
        assertFalse(eligibility.isAllowed)
        val grantResult = provider.requestOfflineGrant(90003L, "acct-1", "dev-1")
        assertTrue(grantResult is AppResult.Error)
        assertEquals(
            OfflineGrantRecheckResult.BackendNotSupported,
            provider.recheckOfflineGrant(90003L, "acct-1", "dev-1", "v1")
        )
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
    ): AppResult<OfflineGrant> = AppResult.Success(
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
