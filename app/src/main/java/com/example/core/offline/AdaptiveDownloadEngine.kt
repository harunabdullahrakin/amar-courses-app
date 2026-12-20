package com.example.core.offline

import com.example.domain.model.OfflineGrant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Arrays
import java.util.BitSet
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

/**
 * Tracks real EWMA download speed (`bytesPerSecond`), downloaded bytes, and ETA (`etaSeconds`)
 * without simulating values. Safe for concurrent worker updates.
 */
internal class TransferMetricsTracker(
    private val clockMs: () -> Long,
    initialBytes: Long = 0L
) {
    private val lock = Any()
    private val startTimeMs = clockMs()
    private var lastSampleTimeMs = startTimeMs
    private var bytesSinceSample = 0L
    private var totalSessionBytes = 0L
    private var completedBytesTotal = initialBytes.coerceAtLeast(0L)
    private var ewmaSpeedBps = 0.0

    fun recordBytes(deltaBytes: Long, totalCompletedBytes: Long) {
        if (deltaBytes < 0L) return
        val now = clockMs()
        synchronized(lock) {
            bytesSinceSample += deltaBytes
            totalSessionBytes += deltaBytes
            completedBytesTotal = totalCompletedBytes

            val dt = now - lastSampleTimeMs
            if (dt >= SAMPLE_WINDOW_MS) {
                val instantRate = (bytesSinceSample.toDouble() * 1000.0) / dt.toDouble()
                ewmaSpeedBps = if (ewmaSpeedBps <= 0.0) {
                    instantRate
                } else {
                    0.35 * instantRate + 0.65 * ewmaSpeedBps
                }
                lastSampleTimeMs = now
                bytesSinceSample = 0L
            }
        }
    }

    fun snapshot(totalTargetBytes: Long?): TransferTelemetry {
        val now = clockMs()
        synchronized(lock) {
            val resolvedSpeed = if (ewmaSpeedBps > 0.0) {
                ewmaSpeedBps.toLong()
            } else {
                val elapsed = (now - startTimeMs).coerceAtLeast(1L)
                if (totalSessionBytes > 0L && elapsed >= 150L) {
                    ((totalSessionBytes.toDouble() * 1000.0) / elapsed.toDouble()).toLong()
                } else {
                    0L
                }
            }
            val remaining = totalTargetBytes?.let { (it - completedBytesTotal).coerceAtLeast(0L) }
            val eta = if (remaining != null && remaining > 0L && resolvedSpeed > 0L) {
                ceil(remaining.toDouble() / resolvedSpeed.toDouble()).toLong().coerceAtLeast(1L)
            } else if (remaining == 0L) {
                0L
            } else {
                null
            }
            return TransferTelemetry(
                speedBytesPerSec = resolvedSpeed.coerceAtLeast(0L),
                etaSeconds = eta
            )
        }
    }

    private companion object {
        const val SAMPLE_WINDOW_MS = 250L
    }
}

internal data class TransferTelemetry(
    val speedBytesPerSec: Long,
    val etaSeconds: Long?
)

/**
 * Maintains both the contiguous verified chunk watermark ([contiguousVerifiedChunks]) and a sparse
 * [BitSet] for parallel out-of-order chunks so pause/resume works seamlessly across concurrent ranges.
 */
internal class ChunkCompletionTracker(
    val totalChunks: Int,
    val totalPlaintextBytes: Long,
    val chunkSize: Int,
    initialContiguousChunks: Int,
    initialMaskHex: String
) {
    private val lock = Any()
    private val bitSet = BitSet(totalChunks)
    private var contiguousWatermark = initialContiguousChunks.coerceIn(0, totalChunks)
    private var completedCount = 0
    private var completedPlaintextBytes = 0L

    init {
        for (i in 0 until contiguousWatermark) {
            bitSet.set(i)
        }
        decodeHexIntoBitSet(initialMaskHex, bitSet, totalChunks)
        while (contiguousWatermark < totalChunks && bitSet.get(contiguousWatermark)) {
            contiguousWatermark++
        }
        for (i in 0 until totalChunks) {
            if (bitSet.get(i)) {
                completedCount++
                completedPlaintextBytes += chunkPlaintextSize(i)
            }
        }
    }

    fun chunkPlaintextSize(chunkIndex: Int): Int {
        val start = chunkIndex.toLong() * chunkSize.toLong()
        val remaining = (totalPlaintextBytes - start).coerceAtLeast(0L)
        return remaining.coerceAtMost(chunkSize.toLong()).toInt()
    }

    fun markCompleted(chunkIndex: Int): Snapshot {
        synchronized(lock) {
            if (!bitSet.get(chunkIndex)) {
                bitSet.set(chunkIndex)
                completedCount++
                completedPlaintextBytes += chunkPlaintextSize(chunkIndex)
                while (contiguousWatermark < totalChunks && bitSet.get(contiguousWatermark)) {
                    contiguousWatermark++
                }
            }
            return snapshotLocked()
        }
    }

    fun isCompleted(chunkIndex: Int): Boolean = synchronized(lock) { bitSet.get(chunkIndex) }

    fun missingChunkIndices(): List<Int> = synchronized(lock) {
        val list = ArrayList<Int>(totalChunks - completedCount)
        for (i in 0 until totalChunks) {
            if (!bitSet.get(i)) list.add(i)
        }
        list
    }

    fun isAllComplete(): Boolean = synchronized(lock) { completedCount >= totalChunks }

    fun snapshot(): Snapshot = synchronized(lock) { snapshotLocked() }

    private fun snapshotLocked(): Snapshot {
        val maskHex = if (contiguousWatermark >= totalChunks || completedCount == contiguousWatermark) {
            ""
        } else {
            encodeBitSetToHex(bitSet)
        }
        return Snapshot(
            contiguousVerifiedChunks = contiguousWatermark,
            completedChunks = completedCount,
            downloadedBytes = completedPlaintextBytes,
            maskHex = maskHex
        )
    }

    data class Snapshot(
        val contiguousVerifiedChunks: Int,
        val completedChunks: Int,
        val downloadedBytes: Long,
        val maskHex: String
    )

    companion object {
        fun encodeBitSetToHex(bitSet: BitSet): String {
            val bytes = bitSet.toByteArray()
            if (bytes.isEmpty()) return ""
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun decodeHexIntoBitSet(hex: String, target: BitSet, maxBits: Int) {
            val clean = hex.trim()
            if (clean.length < 2 || clean.length % 2 != 0) return
            val byteCount = clean.length / 2
            val bytes = ByteArray(byteCount)
            for (i in 0 until byteCount) {
                val parsed = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return
                bytes[i] = parsed.toByte()
            }
            val parsedSet = BitSet.valueOf(bytes)
            var bit = parsedSet.nextSetBit(0)
            while (bit >= 0 && bit < maxBits) {
                target.set(bit)
                bit = parsedSet.nextSetBit(bit + 1)
            }
        }
    }
}

internal data class RangeDownloadOutcome(
    val status: Status,
    val downloadedBytes: Long,
    val verifiedChunks: Int,
    val totalChunks: Int,
    val reusedCachedBytes: Long,
    val activeConcurrency: Int,
    val errorMessage: String? = null
) {
    enum class Status {
        COMPLETED,
        RENEW_GRANT,
        FALLBACK_SINGLE_STREAM,
        WAITING_FOR_WIFI,
        FAILED
    }
}

internal data class ChunkSlice(
    val startChunk: Int,
    val endChunkInclusive: Int
)

/**
 * Adaptive multi-connection HTTP Range downloader that:
 * 1. Reuses verified chunks from [EncryptedStreamCache] before issuing network requests.
 * 2. Probes `Range` capability and splits remaining chunks across 2..4 adaptive worker coroutines.
 * 3. Encrypts each 256 KiB chunk in parallel using AES-256-GCM and writes atomically to its
 *    deterministic slot in [RandomAccessFile].
 * 4. Retries transient network errors with backoff and supports cooperative bearer renewal (401).
 */
internal class ConcurrentRangeDownloadExecutor(
    private val mediaHttpClient: OkHttpClient,
    private val clockMs: () -> Long,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxWorkersCap: Int = DEFAULT_MAX_CONCURRENCY,
    private val sliceChunks: Int = DEFAULT_CHUNKS_PER_SLICE
) {
    suspend fun execute(
        grant: OfflineGrant,
        ciphertextFile: File,
        rawDek: ByteArray,
        chunkSize: Int,
        totalBytes: Long,
        binding: ChunkAuthBinding,
        initialContiguousChunks: Int,
        initialMaskHex: String,
        streamCache: EncryptedStreamCache?,
        accountId: String,
        eTag: String?,
        isActiveCheck: () -> Boolean,
        isWifiBlocked: () -> Boolean,
        isPlaybackActive: () -> Boolean,
        hasStorageForBytes: (Long) -> Boolean,
        onProgress: (ChunkCompletionTracker.Snapshot, TransferTelemetry, Long, Int) -> Unit
    ): RangeDownloadOutcome {
        val totalChunks = ((totalBytes + chunkSize - 1L) / chunkSize.toLong()).toInt().coerceAtLeast(1)
        val tracker = ChunkCompletionTracker(
            totalChunks = totalChunks,
            totalPlaintextBytes = totalBytes,
            chunkSize = chunkSize,
            initialContiguousChunks = initialContiguousChunks,
            initialMaskHex = initialMaskHex
        )

        val metrics = TransferMetricsTracker(clockMs = clockMs, initialBytes = tracker.snapshot().downloadedBytes)
        val reusedBytesCounter = AtomicLong(0L)
        val fileMutex = Mutex()

        RandomAccessFile(ciphertextFile, "rw").use { raf ->
            // Step 1: Hydrate any matching verified chunks already in encrypted stream cache.
            if (streamCache != null && !tracker.isAllComplete()) {
                val urlKey = streamCache.cacheSignatureForUrl(grant.downloadUrl)
                streamCache.openReusableSession(
                    accountId = accountId,
                    lessonId = grant.lessonId,
                    urlKey = urlKey,
                    eTag = eTag,
                    totalBytes = totalBytes,
                    chunkSize = chunkSize
                )?.use { session ->
                    val missing = tracker.missingChunkIndices()
                    for (idx in missing) {
                        if (!isActiveCheck()) throw CancellationException("Download cancelled")
                        if (idx !in session.availableIndices) continue
                        val cachedPlain = session.readVerifiedChunk(idx) ?: continue
                        try {
                            val expectedLen = tracker.chunkPlaintextSize(idx)
                            if (cachedPlain.size == expectedLen) {
                                val frame = ChunkedMediaCipher.encryptChunk(
                                    dek = rawDek,
                                    plaintext = cachedPlain,
                                    plaintextLength = cachedPlain.size,
                                    chunkIndex = idx,
                                    binding = binding
                                )
                                fileMutex.withLock {
                                    raf.seek(ChunkedMediaCipher.chunkFileOffset(idx, chunkSize))
                                    raf.write(frame)
                                }
                                val snap = tracker.markCompleted(idx)
                                val reusedNow = reusedBytesCounter.addAndGet(cachedPlain.size.toLong())
                                metrics.recordBytes(cachedPlain.size.toLong(), snap.downloadedBytes)
                                onProgress(snap, metrics.snapshot(totalBytes), reusedNow, 1)
                            }
                        } finally {
                            Arrays.fill(cachedPlain, 0)
                        }
                    }
                }
            }

            if (tracker.isAllComplete()) {
                raf.fd.sync()
                val snap = tracker.snapshot()
                return RangeDownloadOutcome(
                    status = RangeDownloadOutcome.Status.COMPLETED,
                    downloadedBytes = snap.downloadedBytes,
                    verifiedChunks = snap.contiguousVerifiedChunks,
                    totalChunks = totalChunks,
                    reusedCachedBytes = reusedBytesCounter.get(),
                    activeConcurrency = 1
                )
            }

            // Build contiguous slices from missing chunks
            val missing = tracker.missingChunkIndices()
            // Keep the first request small to detect Range support quickly.
            val firstRun = buildSlices(missing.take(minOf(sliceChunks, PROBE_CHUNKS)), sliceChunks).firstOrNull()
            val slices = if (firstRun == null) emptyList() else {
                listOf(firstRun) + buildSlices(missing.drop(firstRun.endChunkInclusive - firstRun.startChunk + 1), sliceChunks)
            }
            if (slices.isEmpty()) {
                raf.fd.sync()
                val snap = tracker.snapshot()
                return RangeDownloadOutcome(
                    status = RangeDownloadOutcome.Status.COMPLETED,
                    downloadedBytes = snap.downloadedBytes,
                    verifiedChunks = snap.contiguousVerifiedChunks,
                    totalChunks = totalChunks,
                    reusedCachedBytes = reusedBytesCounter.get(),
                    activeConcurrency = 1
                )
            }

            val queue = ConcurrentLinkedQueue(slices)
            val probeSlice = queue.poll() ?: return RangeDownloadOutcome(
                status = RangeDownloadOutcome.Status.COMPLETED,
                downloadedBytes = tracker.snapshot().downloadedBytes,
                verifiedChunks = tracker.snapshot().contiguousVerifiedChunks,
                totalChunks = totalChunks,
                reusedCachedBytes = reusedBytesCounter.get(),
                activeConcurrency = 1
            )

            // Step 2: Run first slice as a probe to confirm HTTP 206 Partial Content support.
            when (
                val probeResult = fetchSliceWithRetries(
                    slice = probeSlice,
                    grant = grant,
                    totalBytes = totalBytes,
                    chunkSize = chunkSize,
                    rawDek = rawDek,
                    binding = binding,
                    raf = raf,
                    fileMutex = fileMutex,
                    tracker = tracker,
                    metrics = metrics,
                    reusedBytesCounter = reusedBytesCounter,
                    activeWorkersCount = AtomicInteger(1),
                    isActiveCheck = isActiveCheck,
                    isWifiBlocked = isWifiBlocked,
                    hasStorageForBytes = hasStorageForBytes,
                    onProgress = onProgress
                )
            ) {
                SliceResult.Ok -> Unit
                SliceResult.Got200InsteadOf206 -> {
                    return RangeDownloadOutcome(
                        status = RangeDownloadOutcome.Status.FALLBACK_SINGLE_STREAM,
                        downloadedBytes = 0L,
                        verifiedChunks = 0,
                        totalChunks = totalChunks,
                        reusedCachedBytes = reusedBytesCounter.get(),
                        activeConcurrency = 1
                    )
                }
                SliceResult.Unauthorized401 -> {
                    return RangeDownloadOutcome(
                        status = RangeDownloadOutcome.Status.RENEW_GRANT,
                        downloadedBytes = tracker.snapshot().downloadedBytes,
                        verifiedChunks = tracker.snapshot().contiguousVerifiedChunks,
                        totalChunks = totalChunks,
                        reusedCachedBytes = reusedBytesCounter.get(),
                        activeConcurrency = 1
                    )
                }
                SliceResult.WifiBlocked -> {
                    return RangeDownloadOutcome(
                        status = RangeDownloadOutcome.Status.WAITING_FOR_WIFI,
                        downloadedBytes = tracker.snapshot().downloadedBytes,
                        verifiedChunks = tracker.snapshot().contiguousVerifiedChunks,
                        totalChunks = totalChunks,
                        reusedCachedBytes = reusedBytesCounter.get(),
                        activeConcurrency = 1
                    )
                }
                is SliceResult.Error -> {
                    return RangeDownloadOutcome(
                        status = RangeDownloadOutcome.Status.FAILED,
                        downloadedBytes = tracker.snapshot().downloadedBytes,
                        verifiedChunks = tracker.snapshot().contiguousVerifiedChunks,
                        totalChunks = totalChunks,
                        reusedCachedBytes = reusedBytesCounter.get(),
                        activeConcurrency = 1,
                        errorMessage = probeResult.message
                    )
                }
            }

            if (queue.isEmpty()) {
                raf.fd.sync()
                val snap = tracker.snapshot()
                return RangeDownloadOutcome(
                    status = RangeDownloadOutcome.Status.COMPLETED,
                    downloadedBytes = snap.downloadedBytes,
                    verifiedChunks = snap.contiguousVerifiedChunks,
                    totalChunks = totalChunks,
                    reusedCachedBytes = reusedBytesCounter.get(),
                    activeConcurrency = 1
                )
            }

            // Step 3: Adaptive concurrent range workers for remaining slices.
            val desiredConcurrency = if (isPlaybackActive()) {
                1
            } else {
                maxWorkersCap.coerceAtMost(queue.size + 1).coerceIn(1, 4)
            }
            val adaptiveTarget = AtomicInteger(desiredConcurrency.coerceAtLeast(2).coerceAtMost(maxWorkersCap))
            val activeWorkerCounter = AtomicInteger(0)
            val renewRequested = AtomicBoolean(false)
            val wifiBlocked = AtomicBoolean(false)
            val abortFatalError = AtomicBoolean(false)
            val fatalMessage = AtomicReference<String?>(null)

            coroutineScope {
                val jobs = mutableListOf<Job>()
                repeat(maxWorkersCap.coerceIn(1, 4)) { workerIndex ->
                    jobs += launch(ioDispatcher) {
                        while (isActive &&
                            !renewRequested.get() &&
                            !wifiBlocked.get() &&
                            !abortFatalError.get()
                        ) {
                            if (!isActiveCheck()) throw CancellationException("Download cancelled")
                            val allowedWorkers = if (isPlaybackActive()) 1 else adaptiveTarget.get()
                            if (workerIndex >= allowedWorkers) {
                                // Only spin down surplus workers once queue drains or backoff triggered
                                if (queue.isEmpty()) break
                                delay(120L)
                                val recheckAllowed = if (isPlaybackActive()) 1 else adaptiveTarget.get()
                                if (workerIndex >= recheckAllowed) continue
                            }

                            val nextSlice = queue.poll() ?: break
                            val activeNow = activeWorkerCounter.incrementAndGet()
                            try {
                                val res = fetchSliceWithRetries(
                                    slice = nextSlice,
                                    grant = grant,
                                    totalBytes = totalBytes,
                                    chunkSize = chunkSize,
                                    rawDek = rawDek,
                                    binding = binding,
                                    raf = raf,
                                    fileMutex = fileMutex,
                                    tracker = tracker,
                                    metrics = metrics,
                                    reusedBytesCounter = reusedBytesCounter,
                                    activeWorkersCount = activeWorkerCounter,
                                    isActiveCheck = isActiveCheck,
                                    isWifiBlocked = isWifiBlocked,
                                    hasStorageForBytes = hasStorageForBytes,
                                    onProgress = onProgress
                                )
                                when (res) {
                                    SliceResult.Ok -> {
                                        if (!isPlaybackActive() && adaptiveTarget.get() < maxWorkersCap) {
                                            adaptiveTarget.incrementAndGet()
                                        }
                                    }
                                    SliceResult.Unauthorized401 -> renewRequested.set(true)
                                    SliceResult.WifiBlocked -> wifiBlocked.set(true)
                                    SliceResult.Got200InsteadOf206 -> {
                                        abortFatalError.set(true)
                                        fatalMessage.compareAndSet(null, "Media server stopped supporting Range requests.")
                                    }
                                    is SliceResult.Error -> {
                                        adaptiveTarget.updateAndGet { (it - 1).coerceAtLeast(1) }
                                        abortFatalError.set(true)
                                        fatalMessage.compareAndSet(null, res.message)
                                    }
                                }
                            } finally {
                                activeWorkerCounter.decrementAndGet()
                            }
                            if (activeNow <= 0) break
                        }
                    }
                }
                jobs.forEach { it.join() }
            }

            if (wifiBlocked.get()) {
                val snap = tracker.snapshot()
                return RangeDownloadOutcome(
                    status = RangeDownloadOutcome.Status.WAITING_FOR_WIFI,
                    downloadedBytes = snap.downloadedBytes,
                    verifiedChunks = snap.contiguousVerifiedChunks,
                    totalChunks = totalChunks,
                    reusedCachedBytes = reusedBytesCounter.get(),
                    activeConcurrency = 1
                )
            }
            if (renewRequested.get()) {
                val snap = tracker.snapshot()
                return RangeDownloadOutcome(
                    status = RangeDownloadOutcome.Status.RENEW_GRANT,
                    downloadedBytes = snap.downloadedBytes,
                    verifiedChunks = snap.contiguousVerifiedChunks,
                    totalChunks = totalChunks,
                    reusedCachedBytes = reusedBytesCounter.get(),
                    activeConcurrency = 1
                )
            }
            if (abortFatalError.get()) {
                val snap = tracker.snapshot()
                return RangeDownloadOutcome(
                    status = RangeDownloadOutcome.Status.FAILED,
                    downloadedBytes = snap.downloadedBytes,
                    verifiedChunks = snap.contiguousVerifiedChunks,
                    totalChunks = totalChunks,
                    reusedCachedBytes = reusedBytesCounter.get(),
                    activeConcurrency = 1,
                    errorMessage = fatalMessage.get() ?: "Download failed."
                )
            }

            raf.fd.sync()
            val finalSnap = tracker.snapshot()
            return RangeDownloadOutcome(
                status = RangeDownloadOutcome.Status.COMPLETED,
                downloadedBytes = finalSnap.downloadedBytes,
                verifiedChunks = finalSnap.contiguousVerifiedChunks,
                totalChunks = totalChunks,
                reusedCachedBytes = reusedBytesCounter.get(),
                activeConcurrency = adaptiveTarget.get()
            )
        }
    }

    private suspend fun fetchSliceWithRetries(
        slice: ChunkSlice,
        grant: OfflineGrant,
        totalBytes: Long,
        chunkSize: Int,
        rawDek: ByteArray,
        binding: ChunkAuthBinding,
        raf: RandomAccessFile,
        fileMutex: Mutex,
        tracker: ChunkCompletionTracker,
        metrics: TransferMetricsTracker,
        reusedBytesCounter: AtomicLong,
        activeWorkersCount: AtomicInteger,
        isActiveCheck: () -> Boolean,
        isWifiBlocked: () -> Boolean,
        hasStorageForBytes: (Long) -> Boolean,
        onProgress: (ChunkCompletionTracker.Snapshot, TransferTelemetry, Long, Int) -> Unit
    ): SliceResult {
        var attempt = 0
        var lastError: String? = null

        while (attempt <= MAX_SLICE_RETRIES) {
            if (!isActiveCheck()) throw CancellationException("Download cancelled")
            if (isWifiBlocked()) return SliceResult.WifiBlocked

            // Skip already-completed prefix chunks if retrying a partially completed slice
            var nextChunk = slice.startChunk
            while (nextChunk <= slice.endChunkInclusive && tracker.isCompleted(nextChunk)) {
                nextChunk++
            }
            if (nextChunk > slice.endChunkInclusive) return SliceResult.Ok

            val startByte = nextChunk.toLong() * chunkSize.toLong()
            val endByte = ((slice.endChunkInclusive.toLong() + 1L) * chunkSize.toLong() - 1L)
                .coerceAtMost(totalBytes - 1L)
            val expectedSliceBytes = (endByte - startByte + 1L).coerceAtLeast(1L)

            if (!hasStorageForBytes(expectedSliceBytes)) {
                return SliceResult.Error(OfflineDownloadManager.LOW_STORAGE_ERROR)
            }

            val reqBuilder = Request.Builder()
                .url(grant.downloadUrl)
                .get()
            grant.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            reqBuilder.header("Range", "bytes=$startByte-$endByte")

            try {
                mediaHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 401) {
                        return SliceResult.Unauthorized401
                    }
                    if (resp.code == 200 && nextChunk == 0 && slice.startChunk == 0) {
                        // Server ignored Range header cleanly -> fall back to single sequential stream
                        return SliceResult.Got200InsteadOf206
                    }
                    if (resp.code == 429 || resp.code in 500..599) {
                        lastError = "Server returned HTTP ${resp.code}"
                        throw TransientRetryableException(lastError!!)
                    }
                    if (!resp.isSuccessful && resp.code != 206) {
                        return SliceResult.Error("Download failed (HTTP ${resp.code}).")
                    }
                    if (resp.code == 200) {
                        return SliceResult.Got200InsteadOf206
                    }

                    val body = resp.body ?: throw TransientRetryableException("Empty response body")
                    val chunkBuffer = ByteArray(chunkSize)
                    var bufferedLen = 0
                    var currentChunk = nextChunk

                    try {
                        body.byteStream().use { input ->
                            while (currentChunk <= slice.endChunkInclusive) {
                                if (!isActiveCheck()) throw CancellationException("Download cancelled")
                                if (isWifiBlocked()) return SliceResult.WifiBlocked

                                val targetChunkLen = tracker.chunkPlaintextSize(currentChunk)
                                val read = input.read(
                                    chunkBuffer,
                                    bufferedLen,
                                    targetChunkLen - bufferedLen
                                )
                                if (read == -1) break
                                if (read == 0) continue
                                bufferedLen += read

                                if (bufferedLen == targetChunkLen) {
                                    val encryptedFrame = ChunkedMediaCipher.encryptChunk(
                                        dek = rawDek,
                                        plaintext = chunkBuffer,
                                        plaintextLength = bufferedLen,
                                        chunkIndex = currentChunk,
                                        binding = binding
                                    )
                                    fileMutex.withLock {
                                        raf.seek(ChunkedMediaCipher.chunkFileOffset(currentChunk, chunkSize))
                                        raf.write(encryptedFrame)
                                    }
                                    val snap = tracker.markCompleted(currentChunk)
                                    metrics.recordBytes(bufferedLen.toLong(), snap.downloadedBytes)
                                    onProgress(
                                        snap,
                                        metrics.snapshot(totalBytes),
                                        reusedBytesCounter.get(),
                                        activeWorkersCount.get().coerceAtLeast(1)
                                    )
                                    currentChunk++
                                    bufferedLen = 0
                                }
                            }
                        }
                    } finally {
                        Arrays.fill(chunkBuffer, 0)
                    }

                    if (currentChunk <= slice.endChunkInclusive) {
                        throw TransientRetryableException("Truncated range response at chunk $currentChunk")
                    }
                    return SliceResult.Ok
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (tre: TransientRetryableException) {
                lastError = tre.message
            } catch (io: IOException) {
                lastError = io.localizedMessage ?: "Network interruption"
            }

            attempt++
            if (attempt <= MAX_SLICE_RETRIES) {
                delay((300L shl (attempt - 1)).coerceAtMost(2_400L))
            }
        }
        return SliceResult.Error(lastError ?: "Range download failed after retries.")
    }

    private fun buildSlices(missingIndices: List<Int>, chunksPerSlice: Int): List<ChunkSlice> {
        if (missingIndices.isEmpty()) return emptyList()
        val result = mutableListOf<ChunkSlice>()
        var runStart = missingIndices.first()
        var prev = runStart
        var runCount = 1

        for (i in 1 until missingIndices.size) {
            val idx = missingIndices[i]
            if (idx == prev + 1 && runCount < chunksPerSlice) {
                prev = idx
                runCount++
            } else {
                result += ChunkSlice(runStart, prev)
                runStart = idx
                prev = idx
                runCount = 1
            }
        }
        result += ChunkSlice(runStart, prev)
        return result
    }

    private class TransientRetryableException(message: String) : IOException(message)

    private sealed interface SliceResult {
        data object Ok : SliceResult
        data object Got200InsteadOf206 : SliceResult
        data object Unauthorized401 : SliceResult
        data object WifiBlocked : SliceResult
        data class Error(val message: String) : SliceResult
    }

    companion object {
        const val DEFAULT_MAX_CONCURRENCY = 4
        const val DEFAULT_CHUNKS_PER_SLICE = 16
        private const val PROBE_CHUNKS = 4
        const val MAX_SLICE_RETRIES = 3
    }
}
