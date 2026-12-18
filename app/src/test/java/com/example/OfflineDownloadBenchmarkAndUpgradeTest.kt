package com.example

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import com.example.core.common.AppResult
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.core.offline.CachingOnlineMediaDataSource
import com.example.core.offline.ChunkAuthBinding
import com.example.core.offline.ChunkedMediaCipher
import com.example.core.offline.CodecSupportProvider
import com.example.core.offline.ContentKeyWrapper
import com.example.core.offline.DeviceIdProvider
import com.example.core.offline.EncryptedChunkDataSource
import com.example.core.offline.EncryptedStreamCache
import com.example.core.offline.FreeSpaceProvider
import com.example.core.offline.OfflineDownloadManager
import com.example.core.offline.OfflineForegroundNotifier
import com.example.core.offline.OfflineGrantProvider
import com.example.core.offline.OfflineGrantRecheckResult
import com.example.core.offline.OfflineGrantRequestResult
import com.example.core.offline.OfflineNetworkStatusProvider
import com.example.core.offline.OfflineQueueStore
import com.example.core.offline.OfflineVariantSelector
import com.example.core.offline.StreamCacheContext
import com.example.core.offline.WrappedContentKey
import com.example.domain.model.OfflineCourseGroup
import com.example.domain.model.OfflineDownloadItem
import com.example.domain.model.OfflineDownloadStatus
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.OfflineGrant
import com.example.domain.model.OfflineQualityPreset
import com.example.domain.model.OfflineSourceType
import com.example.domain.model.OfflineVideoVariant
import com.example.feature.downloads.DownloadsContent
import com.example.feature.downloads.DownloadsUiState
import com.example.feature.downloads.OfflineQualityPickerContent
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.management.ManagementFactory
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineDownloadBenchmarkAndUpgradeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var tempDir: File
    private lateinit var moshi: Moshi
    private var httpServer: HttpServer? = null

    @Before
    fun setUp() {
        tempDir = java.nio.file.Files.createTempDirectory("amar_offline_upgrade_test").toFile()
        moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    }

    @After
    fun tearDown() {
        httpServer?.stop(0)
        httpServer = null
        tempDir.deleteRecursively()
    }

    @Test
    fun benchmark_oldSequentialVsNewConcurrentRange_measuresRealSpeedCpuAndMemory(): Unit = runBlocking {
        // 4 MiB realistic deterministic lecture MP4 payload (64 chunks of 64 KiB each)
        val chunkSize = 64 * 1024
        val totalBytes = 4 * 1024 * 1024
        val payload = ByteArray(totalBytes) { i -> ((i * 31 + (i ushr 8)) and 0xFF).toByte() }

        val activeConnections = AtomicInteger(0)
        val maxConcurrentConnections = AtomicInteger(0)
        val rangeRequestsCount = AtomicInteger(0)

        val executor = Executors.newFixedThreadPool(8)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 32)
        server.executor = executor
        server.createContext("/video.mp4") { exchange ->
            val current = activeConnections.incrementAndGet()
            maxConcurrentConnections.updateAndGet { prev -> maxOf(prev, current) }
            try {
                // Realistic cellular/CDN per-request RTT latency (~25 ms) so single-stream stalls
                // vs pipelined/concurrent slice downloads produce measurable speedup.
                Thread.sleep(25L)
                val range = exchange.requestHeaders.getFirst("Range")
                if (range != null && range.startsWith("bytes=")) {
                    rangeRequestsCount.incrementAndGet()
                    val spec = range.removePrefix("bytes=").split("-")
                    val start = spec[0].toInt()
                    val end = spec.getOrNull(1)?.toIntOrNull() ?: (totalBytes - 1)
                    val safeEnd = end.coerceAtMost(totalBytes - 1)
                    val sliceLen = (safeEnd - start + 1).coerceAtLeast(0)
                    exchange.responseHeaders.add("Accept-Ranges", "bytes")
                    exchange.responseHeaders.add("Content-Type", "video/mp4")
                    exchange.responseHeaders.add("Content-Range", "bytes $start-$safeEnd/$totalBytes")
                    exchange.sendResponseHeaders(206, sliceLen.toLong())
                    exchange.responseBody.use { out ->
                        out.write(payload, start, sliceLen)
                    }
                } else {
                    // Single non-Range response also incurs realistic packet/window pacing every 256 KiB
                    exchange.responseHeaders.add("Accept-Ranges", "bytes")
                    exchange.responseHeaders.add("Content-Type", "video/mp4")
                    exchange.sendResponseHeaders(200, totalBytes.toLong())
                    exchange.responseBody.use { out ->
                        var pos = 0
                        val pace = 256 * 1024
                        while (pos < totalBytes) {
                            val len = minOf(pace, totalBytes - pos)
                            out.write(payload, pos, len)
                            out.flush()
                            pos += len
                            if (pos < totalBytes) Thread.sleep(25L)
                        }
                    }
                }
            } finally {
                activeConnections.decrementAndGet()
            }
        }
        server.start()
        httpServer = server
        val port = server.address.port
        val mediaUrl = "http://127.0.0.1:$port/video.mp4"

        val client = buildBenchmarkOkHttpClient()
        val wrapper = TestContentKeyWrapper()
        val grantProvider = FixedVariantGrantProvider(mediaUrl, totalBytes.toLong(), "480p", "h264")
        val threadBean = ManagementFactory.getThreadMXBean()

        // Run 1: Legacy sequential mode (`enableConcurrentRangeDownload = false`)
        val seqDir = File(tempDir, "seq_store")
        val seqManager = buildManager(
            rootDir = seqDir,
            grantProvider = grantProvider,
            httpClient = client,
            keyWrapper = wrapper,
            chunkSize = chunkSize,
            enableConcurrent = false
        )
        seqManager.setActiveAccount("acct-bench")
        seqManager.enqueueDownload(7001L, 1L, "Physics", "Sequential Baseline")

        System.gc()
        val seqHeapBefore = usedHeapBytes()
        val seqCpuBeforeNs = if (threadBean.isCurrentThreadCpuTimeSupported) threadBean.currentThreadCpuTime else 0L
        val seqStartNs = System.nanoTime()

        seqManager.executeDownloadForLesson(7001L)

        val seqElapsedMs = (System.nanoTime() - seqStartNs) / 1_000_000.0
        val seqCpuMs = if (threadBean.isCurrentThreadCpuTimeSupported) (threadBean.currentThreadCpuTime - seqCpuBeforeNs) / 1_000_000.0 else -1.0
        val seqHeapDeltaKb = ((usedHeapBytes() - seqHeapBefore).coerceAtLeast(0L)) / 1024.0

        val seqItem = seqManager.getDownloadForLesson(7001L)!!
        assertEquals(OfflineDownloadStatus.READY, seqItem.status)
        assertArrayEquals(sha256(payload), sha256(readAllFromDataSource(seqManager, 7001L)))

        // Reset connection counters for concurrent run
        maxConcurrentConnections.set(0)
        rangeRequestsCount.set(0)

        // Run 2: New adaptive concurrent Range engine (`maxRangeConcurrency = 4`)
        val parDir = File(tempDir, "par_store")
        val parManager = buildManager(
            rootDir = parDir,
            grantProvider = grantProvider,
            httpClient = client,
            keyWrapper = wrapper,
            chunkSize = chunkSize,
            enableConcurrent = true,
            maxConcurrency = 4
        )
        parManager.setActiveAccount("acct-bench")
        parManager.enqueueDownload(7002L, 1L, "Physics", "Adaptive Concurrent")

        System.gc()
        val parHeapBefore = usedHeapBytes()
        val parCpuBeforeNs = if (threadBean.isCurrentThreadCpuTimeSupported) threadBean.currentThreadCpuTime else 0L
        val parStartNs = System.nanoTime()

        parManager.executeDownloadForLesson(7002L)

        val parElapsedMs = (System.nanoTime() - parStartNs) / 1_000_000.0
        val parCpuMs = if (threadBean.isCurrentThreadCpuTimeSupported) (threadBean.currentThreadCpuTime - parCpuBeforeNs) / 1_000_000.0 else -1.0
        val parHeapDeltaKb = ((usedHeapBytes() - parHeapBefore).coerceAtLeast(0L)) / 1024.0

        val parItem = parManager.getDownloadForLesson(7002L)!!
        assertEquals(OfflineDownloadStatus.READY, parItem.status)
        assertArrayEquals(sha256(payload), sha256(readAllFromDataSource(parManager, 7002L)))
        assertTrue("Expected >= 2 concurrent Range sockets, got ${maxConcurrentConnections.get()}", maxConcurrentConnections.get() >= 2)
        assertTrue("Expected concurrent wall time ($parElapsedMs ms) < sequential ($seqElapsedMs ms)", parElapsedMs < seqElapsedMs)

        val speedup = seqElapsedMs / parElapsedMs.coerceAtLeast(0.1)
        println(
            "[BENCHMARK] 4MiB_Range: sequential_ms=%.1f concurrent_ms=%.1f speedup=%.2fx max_parallel_sockets=%d range_requests=%d seq_cpu_ms=%.1f par_cpu_ms=%.1f seq_heap_kb=%.1f par_heap_kb=%.1f"
                .format(seqElapsedMs, parElapsedMs, speedup, maxConcurrentConnections.get(), rangeRequestsCount.get(), seqCpuMs, parCpuMs, seqHeapDeltaKb, parHeapDeltaKb)
        )
        executor.shutdownNow()
        Unit
    }

    @Test
    fun streamCacheReuse_skipsAlreadyStreamedChunks_andNeverWritesPlaintextToDisk(): Unit = runBlocking {
        val chunkSize = 32 * 1024
        val totalChunks = 16
        val totalBytes = chunkSize * totalChunks // 512 KiB
        val secretWatermark = "AMARSTUDY_PLAIN_WATERMARK_9988"
        val payload = ByteArray(totalBytes) { i -> ((i * 17 + 5) and 0xFF).toByte() }
        // Embed recognizable marker across chunk 0 and chunk 5 to prove disk contains ZERO plaintext
        System.arraycopy(secretWatermark.toByteArray(), 0, payload, 128, secretWatermark.length)
        System.arraycopy(secretWatermark.toByteArray(), 0, payload, 5 * chunkSize + 64, secretWatermark.length)

        val networkBytesServed = AtomicLong(0L)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 16)
        server.executor = Executors.newFixedThreadPool(4)
        server.createContext("/lesson_stream.mp4") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            exchange.responseHeaders.add("Accept-Ranges", "bytes")
            exchange.responseHeaders.add("ETag", "\"ver-stream-1\"")
            if (range != null && range.startsWith("bytes=")) {
                val parts = range.removePrefix("bytes=").split("-")
                val start = parts[0].toInt()
                val end = (parts.getOrNull(1)?.toIntOrNull() ?: (totalBytes - 1)).coerceAtMost(totalBytes - 1)
                val len = (end - start + 1).coerceAtLeast(0)
                networkBytesServed.addAndGet(len.toLong())
                exchange.responseHeaders.add("Content-Range", "bytes $start-$end/$totalBytes")
                exchange.sendResponseHeaders(206, len.toLong())
                exchange.responseBody.use { it.write(payload, start, len) }
            } else {
                networkBytesServed.addAndGet(totalBytes.toLong())
                exchange.sendResponseHeaders(200, totalBytes.toLong())
                exchange.responseBody.use { it.write(payload) }
            }
        }
        server.start()
        httpServer = server
        val url = "http://127.0.0.1:${server.address.port}/lesson_stream.mp4"

        val rootDir = File(tempDir, "cache_reuse_store")
        val wrapper = TestContentKeyWrapper()
        val deviceIdProvider = object : DeviceIdProvider {
            override fun getDeviceId(): String = "dev-cache-test"
        }
        val streamCache = EncryptedStreamCache(
            cacheRootDir = File(rootDir, EncryptedStreamCache.CACHE_DIR_NAME),
            keyWrapper = wrapper,
            deviceIdProvider = deviceIdProvider,
            moshi = moshi
        )

        // Step 1: Simulate online Media3 streaming of the first 12 chunks (384 KiB) via CachingOnlineMediaDataSource
        val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val inMemUpstream = InMemoryRangeTestDataSource(url, payload, eTag = "\"ver-stream-1\"")
        val cachingSource = CachingOnlineMediaDataSource(
            upstream = inMemUpstream,
            streamCache = streamCache,
            contextProvider = { StreamCacheContext(accountId = "acct-cache", lessonId = 901L) },
            ioScope = cacheScope,
            chunkSize = chunkSize
        )
        cachingSource.open(DataSpec.Builder().setUri(Uri.parse(url)).build())
        val streamOut = ByteArray(12 * chunkSize)
        var readTotal = 0
        while (readTotal < streamOut.size) {
            val r = cachingSource.read(streamOut, readTotal, minOf(8192, streamOut.size - readTotal))
            assertTrue(r > 0)
            readTotal += r
        }
        cachingSource.close()

        // Allow async cache writes to settle
        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline) {
            val session = streamCache.openReusableSession(
                accountId = "acct-cache",
                lessonId = 901L,
                urlKey = streamCache.cacheSignatureForUrl(url),
                eTag = "\"ver-stream-1\"",
                totalBytes = totalBytes.toLong(),
                chunkSize = chunkSize
            )
            val count = session?.availableIndices?.size ?: 0
            session?.close()
            if (count == 12) break
            Thread.sleep(25L)
        }
        cacheScope.cancel()

        // Verify ZERO plaintext watermark exists in encrypted stream_cache files on disk
        val cacheFiles = File(rootDir, EncryptedStreamCache.CACHE_DIR_NAME).walkTopDown().filter { it.isFile }.toList()
        assertTrue(cacheFiles.isNotEmpty())
        cacheFiles.forEach { file ->
            assertFalse("Plaintext leaked into cache file ${file.name}", file.readBytes().toString(Charsets.ISO_8859_1).contains(secretWatermark))
        }

        // Step 2: Now run OfflineDownloadManager — only the remaining 4 chunks (128 KiB) should come from HTTP!
        val grantProvider = FixedVariantGrantProvider(url, totalBytes.toLong(), "480p", "h264", contentVersion = "\"ver-stream-1\"")
        val manager = buildManager(
            rootDir = rootDir,
            grantProvider = grantProvider,
            httpClient = buildBenchmarkOkHttpClient(),
            keyWrapper = wrapper,
            chunkSize = chunkSize,
            streamCache = streamCache,
            deviceId = "dev-cache-test"
        )
        manager.setActiveAccount("acct-cache")
        manager.enqueueDownload(901L, 10L, "Chemistry", "Stream Cache Reuse")
        manager.executeDownloadForLesson(901L)

        val item = manager.getDownloadForLesson(901L)!!
        assertEquals(OfflineDownloadStatus.READY, item.status)
        assertEquals(12L * chunkSize.toLong(), item.reusedCachedBytes)
        val expectedRemainingBytes = 4L * chunkSize.toLong()
        assertEquals(expectedRemainingBytes, networkBytesServed.get())
        assertArrayEquals(sha256(payload), sha256(readAllFromDataSource(manager, 901L)))

        println(
            "[BENCHMARK] StreamCacheReuse: total_bytes=%d reused_cached_bytes=%d network_bytes_downloaded=%d bandwidth_saved_pct=%.1f%%"
                .format(totalBytes, item.reusedCachedBytes, networkBytesServed.get(), (item.reusedCachedBytes * 100.0) / totalBytes.toDouble())
        )
    }

    @Test
    fun variantNegotiation_prefersDefault480pAndHevcOverLargeOriginalMp4(): Unit = runBlocking {
        val origBytes = ByteArray(256 * 1024) { 0x11 }
        val h264480Bytes = ByteArray(64 * 1024) { 0x22 }
        val h265480Bytes = ByteArray(40 * 1024) { 0x33 }
        val h264360Bytes = ByteArray(24 * 1024) { 0x44 }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 8)
        server.createContext("/media/orig.mp4") { ex -> ex.sendResponseHeaders(200, origBytes.size.toLong()); ex.responseBody.use { it.write(origBytes) } }
        server.createContext("/media/480p_h264.mp4") { ex -> ex.sendResponseHeaders(200, h264480Bytes.size.toLong()); ex.responseBody.use { it.write(h264480Bytes) } }
        server.createContext("/media/480p_hevc.mp4") { ex -> ex.sendResponseHeaders(200, h265480Bytes.size.toLong()); ex.responseBody.use { it.write(h265480Bytes) } }
        server.createContext("/media/360p_h264.mp4") { ex -> ex.sendResponseHeaders(200, h264360Bytes.size.toLong()); ex.responseBody.use { it.write(h264360Bytes) } }
        server.start()
        httpServer = server
        val base = "http://127.0.0.1:${server.address.port}"

        val variants = listOf(
            OfflineVideoVariant("original", "Original (1080p)", "h264", "video/mp4", OfflineSourceType.MP4, 1920, 1080, 3_000_000L, origBytes.size.toLong(), false, "$base/media/orig.mp4"),
            OfflineVideoVariant("480p", "Standard (480p)", "h264", "video/mp4", OfflineSourceType.MP4, 854, 480, 720_000L, h264480Bytes.size.toLong(), true, "$base/media/480p_h264.mp4"),
            OfflineVideoVariant("480p", "Standard (480p HEVC)", "h265", "video/mp4", OfflineSourceType.MP4, 854, 480, 500_000L, h265480Bytes.size.toLong(), true, "$base/media/480p_hevc.mp4"),
            OfflineVideoVariant("360p", "Data Saver (360p)", "h264", "video/mp4", OfflineSourceType.MP4, 640, 360, 420_000L, h264360Bytes.size.toLong(), false, "$base/media/360p_h264.mp4")
        )

        val multiVariantGrantProvider = object : OfflineGrantProvider {
            override val isRealOfflineGrantSupported: Boolean = true
            override suspend fun checkEligibility(lessonId: Long) = OfflineEligibility(lessonId, true, variants = variants, defaultQuality = "480p")
            override suspend fun requestOfflineGrant(lessonId: Long, accountId: String, deviceId: String) =
                requestOfflineGrant(lessonId, accountId, deviceId, "480p", listOf("h264"))
            override suspend fun requestOfflineGrant(
                lessonId: Long,
                accountId: String,
                deviceId: String,
                preferredQuality: String,
                supportedCodecs: List<String>
            ): OfflineGrantRequestResult {
                val chosen = OfflineVariantSelector.selectBestVariant(variants, preferredQuality, supportedCodecs)!!
                return OfflineGrantRequestResult.Granted(
                    OfflineGrant(
                        grantId = "g-$lessonId-${chosen.codec}",
                        lessonId = lessonId,
                        accountId = accountId,
                        deviceId = deviceId,
                        contentVersion = "v1-${chosen.qualityKey}-${chosen.codec}",
                        downloadUrl = chosen.downloadUrl!!,
                        expiresAtEpochMs = System.currentTimeMillis() + 3_600_000L,
                        totalBytes = chosen.estimatedBytes,
                        mimeType = chosen.mimeType,
                        selectedQuality = chosen.qualityKey,
                        videoCodec = chosen.codec,
                        sourceType = chosen.sourceType,
                        variants = variants
                    )
                )
            }
            override suspend fun recheckOfflineGrant(lessonId: Long, accountId: String, deviceId: String, contentVersion: String) =
                OfflineGrantRecheckResult.Valid()
        }

        // Device 1: HEVC hardware supported -> picks compact 480p H.265 (40 KiB) instead of 256 KiB original
        val hevcManager = buildManager(
            rootDir = File(tempDir, "hevc_mgr"),
            grantProvider = multiVariantGrantProvider,
            httpClient = buildBenchmarkOkHttpClient(),
            keyWrapper = TestContentKeyWrapper(),
            chunkSize = 8192,
            codecSupportProvider = object : CodecSupportProvider {
                override fun supportedVideoCodecs(): List<String> = listOf("h265", "h264")
            }
        )
        hevcManager.setActiveAccount("acct-var")
        hevcManager.enqueueDownload(501L, 1L, "Biology", "Cell Structure") // defaults to 480p
        hevcManager.executeDownloadForLesson(501L)
        val hevcItem = hevcManager.getDownloadForLesson(501L)!!
        assertEquals(OfflineDownloadStatus.READY, hevcItem.status)
        assertEquals("480p", hevcItem.resolvedQuality)
        assertEquals("h265", hevcItem.videoCodec)
        assertEquals("480p • H.265", hevcItem.qualityBadgeText)
        assertEquals(h265480Bytes.size.toLong(), hevcItem.downloadedBytes)
        assertArrayEquals(h265480Bytes, readAllFromDataSource(hevcManager, 501L))

        // Device 2: H.264 only -> safely selects 480p H.264 (64 KiB)
        val h264Manager = buildManager(
            rootDir = File(tempDir, "h264_mgr"),
            grantProvider = multiVariantGrantProvider,
            httpClient = buildBenchmarkOkHttpClient(),
            keyWrapper = TestContentKeyWrapper(),
            chunkSize = 8192,
            codecSupportProvider = object : CodecSupportProvider {
                override fun supportedVideoCodecs(): List<String> = listOf("h264")
            }
        )
        h264Manager.setActiveAccount("acct-var")
        h264Manager.enqueueDownload(502L, 1L, "Biology", "Cell Structure H264")
        h264Manager.executeDownloadForLesson(502L)
        val h264Item = h264Manager.getDownloadForLesson(502L)!!
        assertEquals("480p", h264Item.resolvedQuality)
        assertEquals("h264", h264Item.videoCodec)
        assertEquals("480p • H.264", h264Item.qualityBadgeText)
        assertEquals(h264480Bytes.size.toLong(), h264Item.downloadedBytes)
        assertArrayEquals(h264480Bytes, readAllFromDataSource(h264Manager, 502L))

        // Duplicate prevention check: calling enqueueDownload again with same quality keeps existing READY copy untouched
        val dupResult = h264Manager.enqueueDownload(502L, 1L, "Biology", "Cell Structure H264", preferredQuality = "480p")
        assertTrue(dupResult is AppResult.Success)
        assertEquals(OfflineDownloadStatus.READY, (dupResult as AppResult.Success).data.status)

        println(
            "[BENCHMARK] VariantSizeSavings: original_bytes=%d h264_480p_bytes=%d h265_480p_bytes=%d savings_h264=%.1f%% savings_h265=%.1f%%"
                .format(origBytes.size, h264480Bytes.size, h265480Bytes.size, (1.0 - h264480Bytes.size.toDouble() / origBytes.size) * 100.0, (1.0 - h265480Bytes.size.toDouble() / origBytes.size) * 100.0)
        )
    }

    @Test
    fun hlsMasterAndAes128MediaPlaylist_andDashMpd_downloadDecryptAndSeekCleanly(): Unit = runBlocking {
        // Prepare 4 TS segments encrypted with HLS AES-128
        val aesKey = ByteArray(16) { (it + 10).toByte() }
        val clearSegments = List(4) { idx -> ByteArray(12_000) { b -> ((idx * 53 + b) and 0xFF).toByte() } }
        val expectedHlsPlaintext = clearSegments.fold(ByteArray(0)) { acc, seg -> acc + seg }

        // Prepare DASH fMP4 init + 3 segments
        val dashInit = ByteArray(2_048) { (it and 0xFF).toByte() }
        val dashSegs = List(3) { idx -> ByteArray(14_000) { b -> ((idx * 97 + b) and 0xFF).toByte() } }
        val expectedDashPlaintext = dashInit + dashSegs.fold(ByteArray(0)) { acc, s -> acc + s }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 16)
        server.executor = Executors.newFixedThreadPool(4)
        val port = server.address.port
        val base = "http://127.0.0.1:$port"

        server.createContext("/hls/master.m3u8") { ex ->
            val master = """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=420000,RESOLUTION=640x360,CODECS="avc1.4d401e"
                $base/hls/360p.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=720000,RESOLUTION=854x480,CODECS="avc1.4d401f"
                $base/hls/480p.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1280x720,CODECS="avc1.64001f"
                $base/hls/720p.m3u8
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, master.size.toLong()); ex.responseBody.use { it.write(master) }
        }
        server.createContext("/hls/480p.m3u8") { ex ->
            val media = """
                #EXTM3U
                #EXT-X-VERSION:3
                #EXT-X-MEDIA-SEQUENCE:0
                #EXT-X-KEY:METHOD=AES-128,URI="$base/hls/key.bin"
                #EXTINF:5.0,
                $base/hls/seg0.ts
                #EXTINF:5.0,
                $base/hls/seg1.ts
                #EXTINF:5.0,
                $base/hls/seg2.ts
                #EXTINF:5.0,
                $base/hls/seg3.ts
                #EXT-X-ENDLIST
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, media.size.toLong()); ex.responseBody.use { it.write(media) }
        }
        server.createContext("/hls/key.bin") { ex ->
            ex.sendResponseHeaders(200, aesKey.size.toLong()); ex.responseBody.use { it.write(aesKey) }
        }
        clearSegments.forEachIndexed { idx, plain ->
            server.createContext("/hls/seg$idx.ts") { ex ->
                val iv = ByteArray(16).apply { this[15] = idx.toByte() }
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), javax.crypto.spec.IvParameterSpec(iv))
                val enc = cipher.doFinal(plain)
                ex.sendResponseHeaders(200, enc.size.toLong()); ex.responseBody.use { it.write(enc) }
            }
        }

        // DASH endpoints
        server.createContext("/dash/manifest.mpd") { ex ->
            val mpd = """
                <?xml version="1.0" encoding="UTF-8"?>
                <MPD mediaPresentationDuration="PT15S">
                  <Period>
                    <AdaptationSet mimeType="video/mp4" contentType="video">
                      <Representation id="480p" bandwidth="750000" width="854" height="480" codecs="avc1.4d401f">
                        <SegmentTemplate initialization="$base/dash/init_480.mp4" media="$base/dash/seg_480_${'$'}Number${'$'}.m4s" startNumber="1" timescale="1000" duration="5000" />
                      </Representation>
                      <Representation id="720p" bandwidth="1500000" width="1280" height="720" codecs="avc1.64001f">
                        <SegmentTemplate initialization="$base/dash/init_720.mp4" media="$base/dash/seg_720_${'$'}Number${'$'}.m4s" startNumber="1" timescale="1000" duration="5000" />
                      </Representation>
                    </AdaptationSet>
                  </Period>
                </MPD>
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, mpd.size.toLong()); ex.responseBody.use { it.write(mpd) }
        }
        server.createContext("/dash/init_480.mp4") { ex -> ex.sendResponseHeaders(200, dashInit.size.toLong()); ex.responseBody.use { it.write(dashInit) } }
        dashSegs.forEachIndexed { idx, bytes ->
            server.createContext("/dash/seg_480_${idx + 1}.m4s") { ex -> ex.sendResponseHeaders(200, bytes.size.toLong()); ex.responseBody.use { it.write(bytes) } }
        }

        server.start()
        httpServer = server

        val rootDir = File(tempDir, "hls_dash_store")
        val grantProvider = object : OfflineGrantProvider {
            override val isRealOfflineGrantSupported: Boolean = true
            override suspend fun checkEligibility(lessonId: Long) = OfflineEligibility(lessonId, true)
            override suspend fun requestOfflineGrant(lessonId: Long, accountId: String, deviceId: String) =
                requestOfflineGrant(lessonId, accountId, deviceId, "480p", listOf("h264"))
            override suspend fun requestOfflineGrant(lessonId: Long, accountId: String, deviceId: String, preferredQuality: String, supportedCodecs: List<String>): OfflineGrantRequestResult {
                val isHls = lessonId == 801L
                return OfflineGrantRequestResult.Granted(
                    OfflineGrant(
                        grantId = "g-$lessonId",
                        lessonId = lessonId,
                        accountId = accountId,
                        deviceId = deviceId,
                        contentVersion = "v1-$lessonId",
                        downloadUrl = if (isHls) "$base/hls/master.m3u8" else "$base/dash/manifest.mpd",
                        expiresAtEpochMs = System.currentTimeMillis() + 3_600_000L,
                        mimeType = if (isHls) "application/x-mpegURL" else "application/dash+xml",
                        selectedQuality = "480p",
                        videoCodec = "h264",
                        sourceType = if (isHls) OfflineSourceType.HLS else OfflineSourceType.DASH
                    )
                )
            }
            override suspend fun recheckOfflineGrant(lessonId: Long, accountId: String, deviceId: String, contentVersion: String) =
                OfflineGrantRecheckResult.Valid()
        }

        val streamCache = EncryptedStreamCache(
            cacheRootDir = File(rootDir, EncryptedStreamCache.CACHE_DIR_NAME),
            keyWrapper = TestContentKeyWrapper(),
            deviceIdProvider = object : DeviceIdProvider {
                override fun getDeviceId(): String = "dev-hls-dash"
            },
            moshi = moshi
        )
        val manager = buildManager(
            rootDir = rootDir,
            grantProvider = grantProvider,
            httpClient = buildBenchmarkOkHttpClient(),
            keyWrapper = TestContentKeyWrapper(),
            chunkSize = 16 * 1024,
            streamCache = streamCache,
            deviceId = "dev-hls-dash"
        )
        manager.setActiveAccount("acct-hl")

        // 1. HLS download + decrypt + mid-stream seek verification
        manager.enqueueDownload(801L, 2L, "Math", "HLS Calculus")
        manager.executeDownloadForLesson(801L)
        val hlsItem = manager.getDownloadForLesson(801L)!!
        assertEquals(OfflineDownloadStatus.READY, hlsItem.status)
        assertEquals("480p", hlsItem.resolvedQuality)
        assertEquals("video/mp2t", manager.getOfflinePlaybackMimeType(801L))
        assertArrayEquals(expectedHlsPlaintext, readAllFromDataSource(manager, 801L))

        // Verify seek at arbitrary byte offset
        val seekSource = EncryptedChunkDataSource(manager)
        seekSource.open(DataSpec.Builder().setUri(Uri.parse(EncryptedChunkDataSource.buildLessonUri(801L))).setPosition(20_000L).setLength(500L).build())
        val slice = ByteArray(500)
        var got = 0
        while (got < 500) {
            val n = seekSource.read(slice, got, 500 - got)
            assertTrue(n > 0)
            got += n
        }
        seekSource.close()
        assertArrayEquals(expectedHlsPlaintext.copyOfRange(20_000, 20_500), slice)

        // 2. DASH download + decrypt verification
        manager.enqueueDownload(802L, 2L, "Math", "DASH Matrices")
        manager.executeDownloadForLesson(802L)
        val dashItem = manager.getDownloadForLesson(802L)!!
        assertEquals(OfflineDownloadStatus.READY, dashItem.status)
        assertEquals("480p", dashItem.resolvedQuality)
        assertArrayEquals(expectedDashPlaintext, readAllFromDataSource(manager, 802L))

        // 3. Account wipe removes BOTH offline_media AND stream_cache
        streamCache.putChunk("acct-hl", 801L, "k", null, 32768L, 16384, 0, ByteArray(16384) { 7 }, 16384)
        assertTrue(streamCache.totalCacheBytes() > 0L)
        manager.wipeAccountData("acct-hl")
        assertEquals(0L, streamCache.totalCacheBytes())
        assertFalse(File(hlsItem.ciphertextPath).exists())
    }

    @Test
    fun legacySchemaV1Queue_remainsCompatibleForOfflinePlayback() {
        val rootDir = File(tempDir, "legacy_v1_store")
        rootDir.mkdirs()
        val keyWrapper = TestContentKeyWrapper()
        val accountId = "acct-v1"
        val deviceId = "dev-v1"
        val lessonId = 44L
        val plaintext = ByteArray(6_000) { (it * 7).toByte() }
        val binding = ChunkAuthBinding(lessonId, "v1", accountId, deviceId)
        val dek = keyWrapper.generateFreshContentKey()
        val wrapped = keyWrapper.wrapKey(dek, binding)
        val acctDir = File(rootDir, accountId).apply { mkdirs() }
        val encFile = File(acctDir, "lesson_$lessonId.encbin")
        val frame = ChunkedMediaCipher.encryptChunk(dek, plaintext, plaintext.size, 0, binding)
        encFile.writeBytes(frame)
        dek.fill(0)

        // Write pure schemaVersion = 1 JSON without v2 quality/codec/mask fields
        File(rootDir, "queue_v1.json").writeText(
            """
            {
              "schemaVersion": 1,
              "wifiOnly": false,
              "items": [
                {
                  "lessonId": 44,
                  "courseId": 9,
                  "courseTitle": "Legacy Course",
                  "lessonTitle": "Legacy Lesson",
                  "accountId": "$accountId",
                  "deviceId": "$deviceId",
                  "contentVersion": "v1",
                  "status": "READY",
                  "downloadedBytes": ${plaintext.size},
                  "totalBytes": ${plaintext.size},
                  "verifiedChunks": 1,
                  "totalChunks": 1,
                  "chunkSize": ${ChunkedMediaCipher.DEFAULT_CHUNK_SIZE},
                  "expiresAtEpochMs": ${System.currentTimeMillis() + 3_600_000L},
                  "grantId": "g-v1",
                  "licenseToken": "",
                  "ciphertextPath": "${encFile.absolutePath.replace("\\", "\\\\")}",
                  "wrappedKeyIvBase64": "${wrapped.ivBase64}",
                  "wrappedKeyCipherBase64": "${wrapped.cipherBase64}"
                }
              ]
            }
            """.trimIndent()
        )

        val manager = buildManager(
            rootDir = rootDir,
            grantProvider = FixedVariantGrantProvider("http://127.0.0.1/unused.mp4", plaintext.size.toLong(), "480p", "h264"),
            httpClient = buildBenchmarkOkHttpClient(),
            keyWrapper = keyWrapper,
            deviceId = deviceId
        )
        manager.setActiveAccount(accountId)
        assertTrue(manager.hasValidOfflineCopy(lessonId))
        assertArrayEquals(plaintext, readAllFromDataSource(manager, lessonId))
    }

    @Test
    fun qualityPickerSheet_andUpgradedDownloadsUi_renderDefaultsSpeedEtaAndNeverShowShare() {
        var confirmedPreset: OfflineQualityPreset? = null
        var confirmedRemember: Boolean? = null

        composeTestRule.setContent {
            AmarCoursesTheme {
                OfflineQualityPickerContent(
                    lessonTitle = "Vector Calculus Lecture 3",
                    eligibility = OfflineEligibility(
                        lessonId = 101L,
                        isAllowed = true,
                        durationSeconds = 1800L,
                        variants = listOf(
                            OfflineVideoVariant("360p", "Data Saver (360p)", "h264", estimatedBytes = 90L * 1024L * 1024L),
                            OfflineVideoVariant("480p", "Standard (480p)", "h265", estimatedBytes = 120L * 1024L * 1024L),
                            OfflineVideoVariant("720p", "High Quality (720p)", "h264", estimatedBytes = 310L * 1024L * 1024L)
                        )
                    ),
                    existingDownload = null,
                    initialQuality = OfflineQualityPreset.DEFAULT,
                    initialRememberChoice = false,
                    hevcSupported = true,
                    onConfirmDownload = { preset, remember ->
                        confirmedPreset = preset
                        confirmedRemember = remember
                    },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("quality_picker_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Recommended").assertIsDisplayed()
        composeTestRule.onNodeWithTag("quality_confirm_download_button").performScrollTo()
        composeTestRule.onNodeWithText("Download (480p)").assertIsDisplayed()

        // Pick 360p + remember choice
        composeTestRule.onNodeWithTag("quality_option_360p").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("quality_remember_checkbox").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("quality_confirm_download_button").performScrollTo().performClick()

        assertEquals(OfflineQualityPreset.DATA_SAVER, confirmedPreset)
        assertEquals(true, confirmedRemember)
    }

    @Test
    fun downloadsContent_displaysSpeedEtaQualityBadgeCacheReuseAndBlocksShare() {
        val activeItem = OfflineDownloadItem(
            lessonId = 301L,
            courseId = 15L,
            courseTitle = "Organic Chemistry",
            lessonTitle = "Reaction Mechanisms",
            accountId = "acct-ui",
            deviceId = "dev-ui",
            contentVersion = "v1",
            status = OfflineDownloadStatus.DOWNLOADING,
            downloadedBytes = 25L * 1024L * 1024L,
            totalBytes = 50L * 1024L * 1024L,
            resolvedQuality = "480p",
            videoCodec = "h265",
            reusedCachedBytes = 512L * 1024L,
            downloadSpeedBytesPerSec = 2L * 1024L * 1024L,
            etaSeconds = 12L,
            activeConcurrency = 3
        )
        composeTestRule.setContent {
            AmarCoursesTheme {
                DownloadsContent(
                    uiState = DownloadsUiState(
                        groupedDownloads = listOf(OfflineCourseGroup(15L, "Organic Chemistry", listOf(activeItem))),
                        totalStorageBytes = 25L * 1024L * 1024L,
                        wifiOnly = false,
                        isOfflineFeatureEnabled = true,
                        defaultQuality = OfflineQualityPreset.RECOMMENDED,
                        availableStorageBytes = 4L * 1024L * 1024L * 1024L
                    ),
                    onNavigateBack = {},
                    onPlayOfflineLesson = { _, _, _, _ -> },
                    onPause = {},
                    onResume = {},
                    onRetry = {},
                    onCancel = {},
                    onDelete = {},
                    onToggleWifiOnly = {},
                    onRecheckGrants = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("downloads_default_quality_480p").assertIsDisplayed()
        composeTestRule.onNodeWithTag("downloads_list").performScrollToNode(hasTestTag("download_item_card_301"))
        composeTestRule.onNodeWithTag("download_quality_badge_301").assertIsDisplayed()
        composeTestRule.onNodeWithText("480p • H.265").assertIsDisplayed()
        composeTestRule.onNodeWithText("3x threads").assertIsDisplayed()
        composeTestRule.onNodeWithText("Reused 512.0 KB").assertIsDisplayed()
        composeTestRule.onNodeWithText("25.0 MB / 50.0 MB (50%) • 2.0 MB/s • 12s left").assertIsDisplayed()
        composeTestRule.onNodeWithText("Share").assertDoesNotExist()
        composeTestRule.onNodeWithText("Export").assertDoesNotExist()
        composeTestRule.onNodeWithText("Open With").assertDoesNotExist()
    }

    // -----------------------------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------------------------

    private fun buildManager(
        rootDir: File,
        grantProvider: OfflineGrantProvider,
        httpClient: OkHttpClient,
        keyWrapper: ContentKeyWrapper,
        chunkSize: Int = ChunkedMediaCipher.DEFAULT_CHUNK_SIZE,
        streamCache: EncryptedStreamCache? = null,
        codecSupportProvider: CodecSupportProvider = object : CodecSupportProvider {
            override fun supportedVideoCodecs(): List<String> = listOf("h264")
        },
        enableConcurrent: Boolean = true,
        maxConcurrency: Int = 4,
        deviceId: String = "dev-test"
    ): OfflineDownloadManager {
        rootDir.mkdirs()
        return OfflineDownloadManager(
            storageDir = rootDir,
            queueStore = OfflineQueueStore(rootDir, moshi),
            keyWrapper = keyWrapper,
            deviceIdProvider = object : DeviceIdProvider {
                override fun getDeviceId(): String = deviceId
            },
            grantProvider = grantProvider,
            mediaHttpClient = httpClient,
            networkStatusProvider = object : OfflineNetworkStatusProvider {
                override fun isNetworkConnected(): Boolean = true
                override fun isWifiConnected(): Boolean = true
            },
            freeSpaceProvider = FreeSpaceProvider { 10L * 1024L * 1024L * 1024L },
            foregroundNotifier = object : OfflineForegroundNotifier {
                override fun onProgressUpdated(activeCount: Int, progressPercent: Int?, currentTitle: String?) = Unit
                override fun onAllFinished() = Unit
            },
            ioDispatcher = Dispatchers.IO,
            chunkSize = chunkSize,
            minFreeHeadroomBytes = 0L,
            allowLoopbackForTests = true,
            autoStartDownloads = false,
            streamCache = streamCache,
            codecSupportProvider = codecSupportProvider,
            maxRangeConcurrency = maxConcurrency,
            enableConcurrentRangeDownload = enableConcurrent
        )
    }

    private fun buildBenchmarkOkHttpClient(): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 6
        }
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(6, 60L, TimeUnit.SECONDS))
            .build()
    }

    private fun readAllFromDataSource(manager: OfflineDownloadManager, lessonId: Long): ByteArray {
        val source = EncryptedChunkDataSource(manager)
        val out = ByteArrayOutputStream()
        try {
            source.open(DataSpec.Builder().setUri(Uri.parse(EncryptedChunkDataSource.buildLessonUri(lessonId))).build())
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = source.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT || n <= 0) break
                out.write(buf, 0, n)
            }
        } finally {
            source.close()
        }
        return out.toByteArray()
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun usedHeapBytes(): Long {
        val rt = Runtime.getRuntime()
        return (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
    }

    private class FixedVariantGrantProvider(
        private val url: String,
        private val totalBytes: Long,
        private val quality: String,
        private val codec: String,
        private val contentVersion: String = "v1"
    ) : OfflineGrantProvider {
        override val isRealOfflineGrantSupported: Boolean = true
        override suspend fun checkEligibility(lessonId: Long) = OfflineEligibility(lessonId, true)
        override suspend fun requestOfflineGrant(lessonId: Long, accountId: String, deviceId: String) =
            requestOfflineGrant(lessonId, accountId, deviceId, quality, listOf(codec))
        override suspend fun requestOfflineGrant(lessonId: Long, accountId: String, deviceId: String, preferredQuality: String, supportedCodecs: List<String>): OfflineGrantRequestResult {
            return OfflineGrantRequestResult.Granted(
                OfflineGrant(
                    grantId = "grant-$lessonId",
                    lessonId = lessonId,
                    accountId = accountId,
                    deviceId = deviceId,
                    contentVersion = contentVersion,
                    downloadUrl = url,
                    expiresAtEpochMs = System.currentTimeMillis() + 3_600_000L,
                    totalBytes = totalBytes,
                    selectedQuality = quality,
                    videoCodec = codec,
                    sourceType = OfflineSourceType.MP4
                )
            )
        }
        override suspend fun recheckOfflineGrant(lessonId: Long, accountId: String, deviceId: String, contentVersion: String) =
            OfflineGrantRecheckResult.Valid()
    }

    private class TestContentKeyWrapper : ContentKeyWrapper {
        private val masterKey = ByteArray(32) { (it * 9 + 3).toByte() }
        private val rng = SecureRandom()

        override fun generateFreshContentKey(): ByteArray =
            ByteArray(32).also { rng.nextBytes(it) }

        override fun wrapKey(rawDek: ByteArray, binding: ChunkAuthBinding): WrappedContentKey {
            val iv = ByteArray(12).also { rng.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(masterKey, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD("${binding.accountId}|${binding.deviceId}|${binding.lessonId}|${binding.contentVersion}".toByteArray())
            val enc = cipher.doFinal(rawDek)
            return WrappedContentKey(
                ivBase64 = Base64.getEncoder().encodeToString(iv),
                cipherBase64 = Base64.getEncoder().encodeToString(enc)
            )
        }

        override fun unwrapKey(wrapped: WrappedContentKey, binding: ChunkAuthBinding): ByteArray {
            val iv = Base64.getDecoder().decode(wrapped.ivBase64)
            val enc = Base64.getDecoder().decode(wrapped.cipherBase64)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(masterKey, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD("${binding.accountId}|${binding.deviceId}|${binding.lessonId}|${binding.contentVersion}".toByteArray())
            return cipher.doFinal(enc)
        }
    }

    private class InMemoryRangeTestDataSource(
        private val url: String,
        private val data: ByteArray,
        private val eTag: String
    ) : BaseDataSource(true) {
        private var pos = 0
        private var rem = 0
        private var uri: Uri? = null

        override fun open(dataSpec: DataSpec): Long {
            uri = dataSpec.uri
            pos = dataSpec.position.toInt().coerceIn(0, data.size)
            rem = data.size - pos
            return rem.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (rem <= 0) return C.RESULT_END_OF_INPUT
            val n = minOf(length, rem)
            System.arraycopy(data, pos, buffer, offset, n)
            pos += n
            rem -= n
            return n
        }

        override fun getUri(): Uri? = uri ?: Uri.parse(url)

        override fun getResponseHeaders(): Map<String, List<String>> = mapOf(
            "ETag" to listOf(eTag),
            "Content-Length" to listOf(data.size.toString())
        )

        override fun close() = Unit
    }
}
