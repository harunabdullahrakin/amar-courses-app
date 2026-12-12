package com.example.core.offline

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.IOException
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
