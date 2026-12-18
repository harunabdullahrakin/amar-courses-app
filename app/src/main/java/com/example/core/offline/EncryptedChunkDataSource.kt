package com.example.core.offline

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch
import kotlin.math.min

data class ResolvedOfflineStream(
    val lessonId: Long,
    val ciphertextFile: File,
    val rawDek: ByteArray,
    val chunkSize: Int,
    val totalPlaintextBytes: Long,
    val binding: ChunkAuthBinding
)

fun interface OfflineStreamResolver {
    @Throws(IOException::class)
    fun resolveForPlayback(lessonId: Long): ResolvedOfflineStream
}

/**
 * Seekable Media3 DataSource that decrypts authenticated AES-256-GCM chunks on demand into
 * bounded memory buffers. Never writes plaintext to disk or loads the entire file at once.
 */
@UnstableApi
class EncryptedChunkDataSource(
    private val streamResolver: OfflineStreamResolver
) : BaseDataSource(/* isNetwork = */ false) {

    private var currentUri: Uri? = null
    private var reader: EncryptedChunkFileReader? = null
    private var position: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val uri = dataSpec.uri
        if (uri.scheme != OFFLINE_SCHEME) {
            throw IOException("Unsupported URI scheme for EncryptedChunkDataSource: ${uri.scheme}")
        }
        val lessonId = extractLessonId(uri)
            ?: throw IOException("Invalid offline lesson URI: $uri")

        val resolved = streamResolver.resolveForPlayback(lessonId)
        val totalBytes = resolved.totalPlaintextBytes
        if (dataSpec.position < 0L || dataSpec.position > totalBytes) {
            java.util.Arrays.fill(resolved.rawDek, 0)
            throw IOException("Seek position ${dataSpec.position} out of bounds (total=$totalBytes).")
        }

        reader = EncryptedChunkFileReader(
            file = resolved.ciphertextFile,
            rawDek = resolved.rawDek,
            chunkSize = resolved.chunkSize,
            totalPlaintextBytes = totalBytes,
            binding = resolved.binding
        )
        currentUri = uri
        position = dataSpec.position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            min(dataSpec.length, totalBytes - dataSpec.position)
        } else {
            totalBytes - dataSpec.position
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining <= 0L) return C.RESULT_END_OF_INPUT
        val activeReader = reader ?: throw IOException("EncryptedChunkDataSource is not open.")

        val toRead = min(length.toLong(), bytesRemaining).toInt()
        val readCount = activeReader.readAt(
            plaintextOffset = position,
            target = buffer,
            targetOffset = offset,
            requestedLength = toRead
        )
        if (readCount <= 0) {
            return C.RESULT_END_OF_INPUT
        }
        position += readCount
        bytesRemaining -= readCount
        bytesTransferred(readCount)
        return readCount
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        try {
            reader?.close()
        } finally {
            reader = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    class Factory(
        private val streamResolver: OfflineStreamResolver
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = EncryptedChunkDataSource(streamResolver)
    }

    companion object {
        const val OFFLINE_SCHEME = "amar-offline"

        fun buildLessonUri(lessonId: Long): String = "$OFFLINE_SCHEME://lesson/$lessonId"

        fun isOfflineUri(uriString: String?): Boolean {
            return uriString?.startsWith("$OFFLINE_SCHEME://") == true
        }

        fun extractLessonId(uri: Uri): Long? {
            return uri.lastPathSegment?.toLongOrNull()
        }
    }
}

/**
 * Routes `amar-offline://` URIs to [EncryptedChunkDataSource] and leaves all online HTTPS
 * streams on the existing `OkHttpDataSource.Factory` completely untouched.
 */
@UnstableApi
class HybridMediaDataSource(
    private val offlineDataSource: DataSource,
    private val onlineDataSource: DataSource
) : DataSource {

    private var activeDataSource: DataSource? = null

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
        offlineDataSource.addTransferListener(transferListener)
        onlineDataSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val target = if (dataSpec.uri.scheme == EncryptedChunkDataSource.OFFLINE_SCHEME) {
            offlineDataSource
        } else {
            onlineDataSource
        }
        activeDataSource = target
        return target.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        return (activeDataSource ?: throw IOException("DataSource not opened."))
            .read(buffer, offset, length)
    }

    override fun getUri(): Uri? = activeDataSource?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeDataSource?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            activeDataSource?.close()
        } finally {
            activeDataSource = null
        }
    }

    class Factory(
        private val offlineFactory: DataSource.Factory,
        private val onlineFactory: DataSource.Factory
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = HybridMediaDataSource(
            offlineDataSource = offlineFactory.createDataSource(),
            onlineDataSource = onlineFactory.createDataSource()
        )
    }
}

data class StreamCacheContext(
    val accountId: String,
    val lessonId: Long
)

fun interface StreamCacheContextProvider {
    fun getActiveStreamContext(): StreamCacheContext?
}

/**
 * Transparently captures sequential chunk-aligned video bytes streamed via ExoPlayer into
 * [EncryptedStreamCache] on a background coroutine so switching to an offline download reuses
 * already-streamed bytes without re-downloading them. Zero plaintext ever touches disk.
 */
@UnstableApi
class CachingOnlineMediaDataSource(
    private val upstream: DataSource,
    private val streamCache: EncryptedStreamCache,
    private val contextProvider: StreamCacheContextProvider,
    private val ioScope: kotlinx.coroutines.CoroutineScope,
    private val chunkSize: Int = ChunkedMediaCipher.DEFAULT_CHUNK_SIZE
) : DataSource {

    private var activeContext: StreamCacheContext? = null
    private var activeUrlKey: String = ""
    private var activeETag: String? = null
    private var totalStreamBytes: Long = -1L
    private var currentOffset: Long = 0L
    private var captureChunkIndex: Int = -1
    private var nextCaptureStartOffset: Long = Long.MAX_VALUE
    private var chunkBuffer: ByteArray? = null
    private var chunkFill: Int = 0
    private var capturingEnabled: Boolean = false

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val openedLength = upstream.open(dataSpec)
        resetCaptureState()

        val ctx = contextProvider.getActiveStreamContext()
        val url = (upstream.uri ?: dataSpec.uri).toString()
        val pathLower = (upstream.uri?.path ?: dataSpec.uri.path).orEmpty().lowercase(java.util.Locale.US)
        val isManifestOrKey = pathLower.endsWith(".m3u8") ||
            pathLower.endsWith(".mpd") ||
            pathLower.endsWith(".key")

        if (ctx != null && !isManifestOrKey && ctx.accountId.isNotBlank() && ctx.lessonId > 0L) {
            val headers = upstream.responseHeaders
            val resolvedTotal = resolveTotalBytesFromHeaders(
                headers = headers,
                requestPosition = dataSpec.position,
                openedLength = openedLength
            )
            if (resolvedTotal != null && resolvedTotal > chunkSize.toLong()) {
                activeContext = ctx
                activeUrlKey = streamCache.cacheSignatureForUrl(url)
                activeETag = findHeaderIgnoreCase(headers, "ETag")
                totalStreamBytes = resolvedTotal
                currentOffset = dataSpec.position.coerceAtLeast(0L)
                capturingEnabled = true
                alignToNextChunkBoundary(currentOffset)
            }
        }
        return openedLength
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val readCount = upstream.read(buffer, offset, length)
        if (!capturingEnabled) return readCount

        if (readCount > 0) {
            processStreamBytes(buffer, offset, readCount)
            currentOffset += readCount.toLong()
        } else if (readCount == C.RESULT_END_OF_INPUT) {
            flushFinalChunkIfComplete()
        }
        return readCount
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        try {
            resetCaptureState()
        } finally {
            upstream.close()
        }
    }

    private fun alignToNextChunkBoundary(pos: Long) {
        if (pos % chunkSize.toLong() == 0L) {
            captureChunkIndex = (pos / chunkSize.toLong()).toInt()
            nextCaptureStartOffset = pos
            chunkBuffer = ByteArray(chunkSize)
            chunkFill = 0
        } else {
            val nextBoundary = ((pos / chunkSize.toLong()) + 1L) * chunkSize.toLong()
            captureChunkIndex = (nextBoundary / chunkSize.toLong()).toInt()
            nextCaptureStartOffset = nextBoundary
            chunkBuffer = null
            chunkFill = 0
        }
    }

    private fun processStreamBytes(buffer: ByteArray, offset: Int, readCount: Int) {
        var cursor = 0
        while (cursor < readCount) {
            val absolutePos = currentOffset + cursor.toLong()
            if (absolutePos < nextCaptureStartOffset) {
                val skip = min(
                    (readCount - cursor).toLong(),
                    nextCaptureStartOffset - absolutePos
                ).toInt()
                cursor += skip
                continue
            }
            if (chunkBuffer == null) {
                chunkBuffer = ByteArray(chunkSize)
                chunkFill = 0
            }
            val buf = chunkBuffer!!
            val expectedLen = expectedChunkLength(captureChunkIndex)
            if (expectedLen <= 0) {
                capturingEnabled = false
                return
            }
            val copyLen = min(readCount - cursor, expectedLen - chunkFill)
            System.arraycopy(buffer, offset + cursor, buf, chunkFill, copyLen)
            chunkFill += copyLen
            cursor += copyLen

            if (chunkFill == expectedLen) {
                persistChunkAsync(captureChunkIndex, buf, expectedLen)
                chunkFill = 0
                captureChunkIndex++
                nextCaptureStartOffset = captureChunkIndex.toLong() * chunkSize.toLong()
            }
        }
    }

    private fun flushFinalChunkIfComplete() {
        val buf = chunkBuffer ?: return
        val expectedLen = expectedChunkLength(captureChunkIndex)
        if (expectedLen > 0 && chunkFill == expectedLen) {
            persistChunkAsync(captureChunkIndex, buf, expectedLen)
            chunkFill = 0
        }
    }

    private fun expectedChunkLength(index: Int): Int {
        if (totalStreamBytes <= 0L || index < 0) return 0
        val start = index.toLong() * chunkSize.toLong()
        if (start >= totalStreamBytes) return 0
        return min(chunkSize.toLong(), totalStreamBytes - start).toInt()
    }

    private fun persistChunkAsync(index: Int, sourceBuf: ByteArray, length: Int) {
        val ctx = activeContext ?: return
        val urlKey = activeUrlKey
        val eTag = activeETag
        val total = totalStreamBytes
        val payloadCopy = sourceBuf.copyOf(length)
        ioScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                streamCache.putChunk(
                    accountId = ctx.accountId,
                    lessonId = ctx.lessonId,
                    urlKey = urlKey,
                    eTag = eTag,
                    totalBytes = total,
                    chunkSize = chunkSize,
                    chunkIndex = index,
                    plaintext = payloadCopy,
                    plaintextLength = payloadCopy.size
                )
            } finally {
                java.util.Arrays.fill(payloadCopy, 0)
            }
        }
    }

    private fun resetCaptureState() {
        chunkBuffer?.let { java.util.Arrays.fill(it, 0) }
        chunkBuffer = null
        chunkFill = 0
        captureChunkIndex = -1
        nextCaptureStartOffset = Long.MAX_VALUE
        activeContext = null
        activeUrlKey = ""
        activeETag = null
        totalStreamBytes = -1L
        currentOffset = 0L
        capturingEnabled = false
    }

    private fun resolveTotalBytesFromHeaders(
        headers: Map<String, List<String>>,
        requestPosition: Long,
        openedLength: Long
    ): Long? {
        val contentRange = findHeaderIgnoreCase(headers, "Content-Range")
        if (!contentRange.isNullOrBlank()) {
            val slashTotal = contentRange.substringAfter('/', "").trim().toLongOrNull()
            if (slashTotal != null && slashTotal > 0L) return slashTotal
        }
        if (requestPosition == 0L && openedLength > 0L && openedLength != C.LENGTH_UNSET.toLong()) {
            return openedLength
        }
        return null
    }

    private fun findHeaderIgnoreCase(headers: Map<String, List<String>>, name: String): String? {
        return headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
            ?.value?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val streamCache: EncryptedStreamCache,
        private val contextProvider: StreamCacheContextProvider,
        private val ioScope: kotlinx.coroutines.CoroutineScope,
        private val chunkSize: Int = ChunkedMediaCipher.DEFAULT_CHUNK_SIZE
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = CachingOnlineMediaDataSource(
            upstream = upstreamFactory.createDataSource(),
            streamCache = streamCache,
            contextProvider = contextProvider,
            ioScope = ioScope,
            chunkSize = chunkSize
        )
    }
}

