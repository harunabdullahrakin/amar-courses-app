package com.example.core.offline

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.AEADBadTagException

@JsonClass(generateAdapter = true)
data class CachedStreamManifestEntity(
    val accountId: String,
    val lessonId: Long,
    val urlKey: String,
    val eTag: String? = null,
    val totalBytes: Long,
    val chunkSize: Int,
    val wrappedKeyIvBase64: String,
    val wrappedKeyCipherBase64: String,
    val cachedChunkIndices: List<Int> = emptyList(),
    val updatedAtMs: Long = 0L
)

/**
 * Encrypted, account-scoped LRU chunk cache for streamed online video bytes (`noBackupFilesDir/offline_media/stream_cache/`).
 *
 * Security invariants:
 * - Zero plaintext video bytes ever touch disk. Every cached 256 KiB chunk is encrypted with
 *   AES-256-GCM using a Keystore-wrapped DEK bound to `(accountId, deviceId, lessonId, urlKey)`.
 * - Bounded to [maxCacheBytes] (default 128 MiB) with LRU eviction across lessons.
 * - Immediately wiped on account logout or account switch.
 */
class EncryptedStreamCache(
    private val cacheRootDir: File,
    private val keyWrapper: ContentKeyWrapper,
    private val deviceIdProvider: DeviceIdProvider,
    private val moshi: Moshi,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES
) {
    private val manifestAdapter = moshi.adapter(CachedStreamManifestEntity::class.java)
    private val lock = Any()

    init {
        if (!cacheRootDir.exists()) cacheRootDir.mkdirs()
    }

    fun cacheSignatureForUrl(url: String): String {
        val parsed = runCatching { URI(url) }.getOrNull()
        val host = parsed?.host?.lowercase(Locale.US).orEmpty()
        val path = parsed?.path.orEmpty()
        val raw = "$host$path"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun putChunk(
        accountId: String,
        lessonId: Long,
        urlKey: String,
        eTag: String?,
        totalBytes: Long,
        chunkSize: Int,
        chunkIndex: Int,
        plaintext: ByteArray,
        plaintextLength: Int
    ) {
        if (accountId.isBlank() || lessonId <= 0L || totalBytes <= 0L || plaintextLength <= 0) return
        val deviceId = deviceIdProvider.getDeviceId()
        val binding = ChunkAuthBinding(
            lessonId = lessonId,
            contentVersion = cacheVersionTag(urlKey, totalBytes),
            accountId = accountId,
            deviceId = deviceId
        )

        synchronized(lock) {
            val lessonDir = lessonCacheDir(accountId, lessonId)
            if (!lessonDir.exists()) lessonDir.mkdirs()
            val manifestFile = File(lessonDir, MANIFEST_FILE)
            val existing = loadManifestLocked(manifestFile)

            val rawDek: ByteArray
            val wrapped: WrappedContentKey
            val currentIndices: MutableSet<Int>

            if (existing != null &&
                existing.accountId == accountId &&
                existing.lessonId == lessonId &&
                existing.urlKey == urlKey &&
                existing.totalBytes == totalBytes &&
                existing.chunkSize == chunkSize
            ) {
                val existingWrapped = WrappedContentKey(
                    ivBase64 = existing.wrappedKeyIvBase64,
                    cipherBase64 = existing.wrappedKeyCipherBase64
                )
                val unwrapped = runCatching { keyWrapper.unwrapKey(existingWrapped, binding) }.getOrNull()
                if (unwrapped != null) {
                    rawDek = unwrapped
                    wrapped = existingWrapped
                    currentIndices = existing.cachedChunkIndices.toMutableSet()
                } else {
                    clearLessonDirLocked(lessonDir)
                    lessonDir.mkdirs()
                    rawDek = keyWrapper.generateFreshContentKey()
                    wrapped = keyWrapper.wrapKey(rawDek, binding)
                    currentIndices = mutableSetOf()
                }
            } else {
                clearLessonDirLocked(lessonDir)
                lessonDir.mkdirs()
                rawDek = keyWrapper.generateFreshContentKey()
                wrapped = keyWrapper.wrapKey(rawDek, binding)
                currentIndices = mutableSetOf()
            }

            try {
                val frame = ChunkedMediaCipher.encryptChunk(
                    dek = rawDek,
                    plaintext = plaintext,
                    plaintextLength = plaintextLength,
                    chunkIndex = chunkIndex,
                    binding = binding
                )
                val chunkFile = File(lessonDir, chunkFileName(chunkIndex))
                val tmp = File(lessonDir, "${chunkFileName(chunkIndex)}.tmp")
                tmp.writeBytes(frame)
                if (!tmp.renameTo(chunkFile)) {
                    chunkFile.writeBytes(frame)
                    tmp.delete()
                }
                currentIndices.add(chunkIndex)

                val updated = CachedStreamManifestEntity(
                    accountId = accountId,
                    lessonId = lessonId,
                    urlKey = urlKey,
                    eTag = eTag,
                    totalBytes = totalBytes,
                    chunkSize = chunkSize,
                    wrappedKeyIvBase64 = wrapped.ivBase64,
                    wrappedKeyCipherBase64 = wrapped.cipherBase64,
                    cachedChunkIndices = currentIndices.sorted(),
                    updatedAtMs = clockMs()
                )
                saveManifestLocked(manifestFile, updated)
                evictIfOverBudgetLocked(protectDir = lessonDir)
            } finally {
                rawDek.fill(0)
            }
        }
    }

    /**
     * Opens a read session for reusing cached chunks during an offline download of [lessonId].
     * Matches strictly on `(accountId, lessonId, totalBytes, chunkSize)` AND either matching
     * [urlKey] or non-blank matching [eTag] so mismatched qualities/versions are never reused.
     */
    fun openReusableSession(
        accountId: String,
        lessonId: Long,
        urlKey: String,
        eTag: String?,
        totalBytes: Long,
        chunkSize: Int
    ): ReusableCacheSession? {
        if (accountId.isBlank() || lessonId <= 0L || totalBytes <= 0L) return null
        val deviceId = deviceIdProvider.getDeviceId()
        synchronized(lock) {
            val lessonDir = lessonCacheDir(accountId, lessonId)
            val manifest = loadManifestLocked(File(lessonDir, MANIFEST_FILE)) ?: return null
            if (manifest.accountId != accountId ||
                manifest.lessonId != lessonId ||
                manifest.totalBytes != totalBytes ||
                manifest.chunkSize != chunkSize
            ) {
                return null
            }
            val urlMatches = manifest.urlKey == urlKey
            val etagMatches = !eTag.isNullOrBlank() && eTag == manifest.eTag
            if (!urlMatches && !etagMatches) {
                return null
            }
            val binding = ChunkAuthBinding(
                lessonId = lessonId,
                contentVersion = cacheVersionTag(manifest.urlKey, manifest.totalBytes),
                accountId = accountId,
                deviceId = deviceId
            )
            val rawDek = runCatching {
                keyWrapper.unwrapKey(
                    WrappedContentKey(
                        ivBase64 = manifest.wrappedKeyIvBase64,
                        cipherBase64 = manifest.wrappedKeyCipherBase64
                    ),
                    binding
                )
            }.getOrNull() ?: return null

            if (manifest.cachedChunkIndices.isEmpty()) {
                rawDek.fill(0)
                return null
            }
            return ReusableCacheSession(
                lessonDir = lessonDir,
                rawDek = rawDek,
                chunkSize = chunkSize,
                binding = binding,
                availableIndices = manifest.cachedChunkIndices.toSet()
            )
        }
    }

    fun clearAccount(accountId: String?) {
        val target = accountId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        synchronized(lock) {
            val dir = File(cacheRootDir, sanitizeSegment(target))
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    fun clearAll() {
        synchronized(lock) {
            if (cacheRootDir.exists()) {
                cacheRootDir.listFiles()?.forEach { it.deleteRecursively() }
            }
        }
    }

    fun totalCacheBytes(): Long {
        synchronized(lock) {
            return directorySize(cacheRootDir)
        }
    }

    private fun lessonCacheDir(accountId: String, lessonId: Long): File {
        return File(File(cacheRootDir, sanitizeSegment(accountId)), "lesson_$lessonId")
    }

    private fun loadManifestLocked(file: File): CachedStreamManifestEntity? {
        if (!file.exists()) return null
        return runCatching { manifestAdapter.fromJson(file.readText()) }.getOrNull()
    }

    private fun saveManifestLocked(file: File, entity: CachedStreamManifestEntity) {
        val tmp = File(file.parentFile, "$MANIFEST_FILE.tmp")
        val json = manifestAdapter.toJson(entity)
        tmp.writeText(json)
        if (!tmp.renameTo(file)) {
            file.writeText(json)
            tmp.delete()
        }
    }

    private fun clearLessonDirLocked(dir: File) {
        if (dir.exists()) dir.deleteRecursively()
    }

    private fun evictIfOverBudgetLocked(protectDir: File) {
        var currentTotal = directorySize(cacheRootDir)
        if (currentTotal <= maxCacheBytes) return

        val lessonDirs = cacheRootDir.listFiles().orEmpty()
            .flatMap { accountDir -> accountDir.listFiles().orEmpty().toList() }
            .filter { it.isDirectory && it.canonicalPath != protectDir.canonicalPath }
            .sortedBy { dir ->
                loadManifestLocked(File(dir, MANIFEST_FILE))?.updatedAtMs ?: dir.lastModified()
            }

        for (dir in lessonDirs) {
            if (currentTotal <= maxCacheBytes) break
            val size = directorySize(dir)
            dir.deleteRecursively()
            currentTotal -= size
        }
    }

    private fun directorySize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles().orEmpty().sumOf { directorySize(it) }
    }

    private fun cacheVersionTag(urlKey: String, totalBytes: Long): String =
        "stream_cache_v1|$urlKey|$totalBytes"

    private fun chunkFileName(index: Int): String = "chunk_$index.enc"

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "account" }

    class ReusableCacheSession internal constructor(
        private val lessonDir: File,
        private val rawDek: ByteArray,
        private val chunkSize: Int,
        private val binding: ChunkAuthBinding,
        val availableIndices: Set<Int>
    ) : java.io.Closeable {

        fun readVerifiedChunk(chunkIndex: Int): ByteArray? {
            if (chunkIndex !in availableIndices) return null
            val file = File(lessonDir, "chunk_$chunkIndex.enc")
            if (!file.exists()) return null
            val frame = runCatching { file.readBytes() }.getOrNull() ?: return null
            return try {
                ChunkedMediaCipher.decryptChunk(
                    dek = rawDek,
                    frameBytes = frame,
                    frameLength = frame.size,
                    chunkIndex = chunkIndex,
                    chunkSize = chunkSize,
                    binding = binding
                )
            } catch (_: AEADBadTagException) {
                null
            } catch (_: Exception) {
                null
            }
        }

        override fun close() {
            rawDek.fill(0)
        }
    }

    companion object {
        const val CACHE_DIR_NAME = "stream_cache"
        const val MANIFEST_FILE = "manifest_v1.json"
        const val DEFAULT_MAX_CACHE_BYTES = 128L * 1024L * 1024L // 128 MiB bounded encrypted stream cache
    }
}
