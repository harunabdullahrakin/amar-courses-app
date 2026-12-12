package com.example.domain.model

enum class OfflineDownloadStatus {
    QUEUED,
    WAITING_FOR_WIFI,
    DOWNLOADING,
    PAUSED,
    VERIFYING,
    READY,
    EXPIRED,
    FAILED
}

data class OfflineEligibility(
    val lessonId: Long,
    val isAllowed: Boolean,
    val reason: String? = null
)

data class OfflineGrant(
    val grantId: String,
    val lessonId: Long,
    val accountId: String,
    val deviceId: String,
    val contentVersion: String,
    val downloadUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val expiresAtEpochMs: Long,
    val licenseToken: String? = null,
    val downloadExpiresAtEpochMs: Long? = null,
    val totalBytes: Long? = null,
    val mimeType: String = "video/mp4",
    val isOfflineAllowed: Boolean = true,
    val isMockGrant: Boolean = false
)

data class OfflineDownloadItem(
    val lessonId: Long,
    val courseId: Long,
    val courseTitle: String,
    val lessonTitle: String,
    val accountId: String,
    val deviceId: String,
    val contentVersion: String,
    val status: OfflineDownloadStatus,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val verifiedChunks: Int = 0,
    val totalChunks: Int? = null,
    val chunkSize: Int = DEFAULT_OFFLINE_CHUNK_SIZE,
    val expiresAtEpochMs: Long = 0L,
    val grantId: String = "",
    val licenseToken: String = "",
    val downloadExpiresAtEpochMs: Long? = null,
    val preparingPhase: String? = null,
    val preparingProgressPercent: Int? = null,
    val needsRedownload: Boolean = false,
    val accessRevoked: Boolean = false,
    val ciphertextPath: String = "",
    val wrappedKeyIvBase64: String = "",
    val wrappedKeyCipherBase64: String = "",
    val downloadUrl: String = "",
    val mimeType: String = "video/mp4",
    val errorMessage: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val progressFraction: Float?
        get() {
            val total = totalBytes ?: return null
            if (total <= 0L) return null
            return (downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    val progressPercent: Int?
        get() = progressFraction?.let { (it * 100f).toInt().coerceIn(0, 100) }

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        return expiresAtEpochMs <= 0L || nowMs >= expiresAtEpochMs
    }

    fun isPlayableOffline(
        currentAccountId: String?,
        currentDeviceId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (status != OfflineDownloadStatus.READY) return false
        if (needsRedownload || accessRevoked) return false
        if (currentAccountId.isNullOrBlank() || currentAccountId != accountId) return false
        if (currentDeviceId.isBlank() || currentDeviceId != deviceId) return false
        if (isExpired(nowMs)) return false
        return ciphertextPath.isNotBlank() &&
            wrappedKeyIvBase64.isNotBlank() &&
            wrappedKeyCipherBase64.isNotBlank()
    }

    companion object {
        const val DEFAULT_OFFLINE_CHUNK_SIZE = 256 * 1024 // 256 KiB plaintext per authenticated chunk
    }
}

data class OfflineCourseGroup(
    val courseId: Long,
    val courseTitle: String,
    val items: List<OfflineDownloadItem>
) {
    val totalStorageBytes: Long
        get() = items.sumOf { it.downloadedBytes.coerceAtLeast(0L) }
}
