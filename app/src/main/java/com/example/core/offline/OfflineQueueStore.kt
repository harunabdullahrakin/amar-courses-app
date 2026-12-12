package com.example.core.offline

import com.example.domain.model.OfflineDownloadItem
import com.example.domain.model.OfflineDownloadStatus
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.io.File

@JsonClass(generateAdapter = true)
data class OfflineDownloadItemEntity(
    val lessonId: Long,
    val courseId: Long,
    val courseTitle: String,
    val lessonTitle: String,
    val accountId: String,
    val deviceId: String,
    val contentVersion: String,
    val status: String,
    val downloadedBytes: Long,
    val totalBytes: Long?,
    val verifiedChunks: Int,
    val totalChunks: Int?,
    val chunkSize: Int,
    val expiresAtEpochMs: Long,
    val grantId: String = "",
    val licenseToken: String = "",
    val downloadExpiresAtEpochMs: Long? = null,
    val needsRedownload: Boolean = false,
    val accessRevoked: Boolean = false,
    val ciphertextPath: String,
    val wrappedKeyIvBase64: String,
    val wrappedKeyCipherBase64: String,
    val downloadUrl: String,
    val mimeType: String,
    val errorMessage: String?,
    val updatedAtMs: Long
)

@JsonClass(generateAdapter = true)
data class OfflineQueueSnapshotEntity(
    val schemaVersion: Int = 1,
    val wifiOnly: Boolean = false,
    val items: List<OfflineDownloadItemEntity> = emptyList()
)

data class OfflineQueueSnapshot(
    val wifiOnly: Boolean = false,
    val items: List<OfflineDownloadItem> = emptyList()
)

/**
 * Atomic JSON persistence inside app-private `noBackupFilesDir/offline_media/` so download queue
 * state, resume checkpoints, and Keystore-wrapped DEK metadata survive app restarts without ever
 * leaking into cloud backups or MediaStore.
 */
class OfflineQueueStore(
    private val storageDir: File,
    private val moshi: Moshi
) {
    private val adapter = moshi.adapter(OfflineQueueSnapshotEntity::class.java)
    private val queueFile: File
        get() = File(storageDir, QUEUE_FILE_NAME)

    @Synchronized
    fun load(): OfflineQueueSnapshot {
        if (!queueFile.exists()) return OfflineQueueSnapshot()
        return runCatching {
            val raw = queueFile.readText()
            val entity = adapter.fromJson(raw) ?: return OfflineQueueSnapshot()
            OfflineQueueSnapshot(
                wifiOnly = entity.wifiOnly,
                items = entity.items.map { it.toDomain() }
            )
        }.getOrElse {
            OfflineQueueSnapshot()
        }
    }

    @Synchronized
    fun save(snapshot: OfflineQueueSnapshot) {
        if (!storageDir.exists()) storageDir.mkdirs()
        val entity = OfflineQueueSnapshotEntity(
            schemaVersion = 1,
            wifiOnly = snapshot.wifiOnly,
            items = snapshot.items.map { it.toEntity() }
        )
        val json = adapter.toJson(entity)
        val tmpFile = File(storageDir, "$QUEUE_FILE_NAME.tmp")
        tmpFile.writeText(json)
        if (!tmpFile.renameTo(queueFile)) {
            queueFile.writeText(json)
            tmpFile.delete()
        }
    }

    private fun OfflineDownloadItem.toEntity(): OfflineDownloadItemEntity =
        OfflineDownloadItemEntity(
            lessonId = lessonId,
            courseId = courseId,
            courseTitle = courseTitle,
            lessonTitle = lessonTitle,
            accountId = accountId,
            deviceId = deviceId,
            contentVersion = contentVersion,
            status = status.name,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            verifiedChunks = verifiedChunks,
            totalChunks = totalChunks,
            chunkSize = chunkSize,
            expiresAtEpochMs = expiresAtEpochMs,
            grantId = grantId,
            licenseToken = licenseToken,
            downloadExpiresAtEpochMs = downloadExpiresAtEpochMs,
            needsRedownload = needsRedownload,
            accessRevoked = accessRevoked,
            ciphertextPath = ciphertextPath,
            wrappedKeyIvBase64 = wrappedKeyIvBase64,
            wrappedKeyCipherBase64 = wrappedKeyCipherBase64,
            downloadUrl = downloadUrl,
            mimeType = mimeType,
            errorMessage = errorMessage,
            updatedAtMs = updatedAtMs
        )

    private fun OfflineDownloadItemEntity.toDomain(): OfflineDownloadItem {
        val parsedStatus = runCatching { OfflineDownloadStatus.valueOf(status) }
            .getOrDefault(OfflineDownloadStatus.FAILED)
        return OfflineDownloadItem(
            lessonId = lessonId,
            courseId = courseId,
            courseTitle = courseTitle,
            lessonTitle = lessonTitle,
            accountId = accountId,
            deviceId = deviceId,
            contentVersion = contentVersion,
            status = parsedStatus,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            verifiedChunks = verifiedChunks,
            totalChunks = totalChunks,
            chunkSize = chunkSize.coerceAtLeast(1024),
            expiresAtEpochMs = expiresAtEpochMs,
            grantId = grantId,
            licenseToken = licenseToken,
            downloadExpiresAtEpochMs = downloadExpiresAtEpochMs,
            needsRedownload = needsRedownload,
            accessRevoked = accessRevoked,
            ciphertextPath = ciphertextPath,
            wrappedKeyIvBase64 = wrappedKeyIvBase64,
            wrappedKeyCipherBase64 = wrappedKeyCipherBase64,
            downloadUrl = downloadUrl,
            mimeType = mimeType,
            errorMessage = errorMessage,
            updatedAtMs = updatedAtMs
        )
    }

    companion object {
        private const val QUEUE_FILE_NAME = "queue_v1.json"
    }
}
