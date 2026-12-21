package com.example.domain.model

import java.util.Locale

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

enum class OfflineQualityPreset(
    val key: String,
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val badge: String?,
    val targetHeightPx: Int?,
    val estimatedBitrateBps: Long?
) {
    DATA_SAVER(
        key = "360p",
        label = "Data Saver (360p)",
        shortLabel = "360p",
        subtitle = "Smallest file size • Clear voice & slides",
        badge = "Data Saver",
        targetHeightPx = 360,
        estimatedBitrateBps = 420_000L
    ),
    RECOMMENDED(
        key = "480p",
        label = "Standard (480p)",
        shortLabel = "480p",
        subtitle = "Sharp board text with compact size",
        badge = "Recommended",
        targetHeightPx = 480,
        estimatedBitrateBps = 720_000L
    ),
    HIGH_720P(
        key = "720p",
        label = "High Quality (720p)",
        shortLabel = "720p",
        subtitle = "Crisp HD board writing & diagrams",
        badge = "HD",
        targetHeightPx = 720,
        estimatedBitrateBps = 1_450_000L
    ),
    ORIGINAL(
        key = "original",
        label = "Original",
        shortLabel = "Original",
        subtitle = "Source stream as uploaded",
        badge = null,
        targetHeightPx = null,
        estimatedBitrateBps = null
    );

    companion object {
        val DEFAULT: OfflineQualityPreset = RECOMMENDED

        fun fromKey(raw: String?): OfflineQualityPreset {
            val normalized = raw?.trim()?.lowercase(Locale.US) ?: return DEFAULT
            return when {
                normalized == "360p" || normalized == "data_saver" || normalized == "low" -> DATA_SAVER
                normalized == "480p" || normalized == "standard" || normalized == "recommended" || normalized == "medium" -> RECOMMENDED
                normalized == "720p" || normalized == "hd" || normalized == "high" -> HIGH_720P
                normalized == "original" || normalized == "source" || normalized == "1080p" -> ORIGINAL
                else -> entries.firstOrNull { it.key == normalized } ?: DEFAULT
            }
        }
    }
}

enum class OfflineSourceType {
    MP4,
    HLS,
    DASH;

    companion object {
        fun fromMimeOrUrl(
            mimeType: String?,
            url: String?,
            explicitSourceType: String? = null
        ): OfflineSourceType {
            val explicit = explicitSourceType?.trim()?.lowercase(Locale.US)
            when (explicit) {
                "hls", "m3u8" -> return HLS
                "dash", "mpd" -> return DASH
                "mp4", "fmp4", "progressive" -> return MP4
            }
            val mime = mimeType?.trim()?.lowercase(Locale.US).orEmpty()
            val cleanUrl = url?.substringBefore('?')?.trim()?.lowercase(Locale.US).orEmpty()
            return when {
                mime.contains("mpegurl") || cleanUrl.endsWith(".m3u8") -> HLS
                mime.contains("dash+xml") || cleanUrl.endsWith(".mpd") -> DASH
                else -> MP4
            }
        }
    }
}

data class OfflineVideoVariant(
    val qualityKey: String,
    val label: String,
    val codec: String = "h264",
    val mimeType: String = "video/mp4",
    val sourceType: OfflineSourceType = OfflineSourceType.MP4,
    val width: Int? = null,
    val height: Int? = null,
    val bitrateBps: Long? = null,
    val estimatedBytes: Long? = null,
    val isRecommended: Boolean = qualityKey == OfflineQualityPreset.RECOMMENDED.key,
    val downloadUrl: String? = null
) {
    val preset: OfflineQualityPreset
        get() = OfflineQualityPreset.fromKey(qualityKey)
}

data class OfflineEligibility(
    val lessonId: Long,
    val isAllowed: Boolean,
    val reason: String? = null,
    val variants: List<OfflineVideoVariant> = emptyList(),
    val defaultQuality: String = OfflineQualityPreset.DEFAULT.key,
    val durationSeconds: Long? = null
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
    val isMockGrant: Boolean = false,
    val selectedQuality: String = OfflineQualityPreset.DEFAULT.key,
    val videoCodec: String = "h264",
    val sourceType: OfflineSourceType = OfflineSourceType.fromMimeOrUrl(mimeType, downloadUrl),
    val variants: List<OfflineVideoVariant> = emptyList(),
    val youtubeVideoId: String? = null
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
    val updatedAtMs: Long = System.currentTimeMillis(),
    val requestedQuality: String = OfflineQualityPreset.DEFAULT.key,
    val resolvedQuality: String = requestedQuality,
    val preferServerOne: Boolean = true,
    val videoCodec: String = "h264",
    val sourceType: String = OfflineSourceType.MP4.name,
    val completedChunksMaskHex: String = "",
    val reusedCachedBytes: Long = 0L,
    val downloadSpeedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val activeConcurrency: Int = 1
) {
    val progressFraction: Float?
        get() {
            val total = totalBytes ?: return null
            if (total <= 0L) return null
            return (downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    val progressPercent: Int?
        get() = progressFraction?.let { (it * 100f).toInt().coerceIn(0, 100) }

    val qualityBadgeText: String
        get() {
            val presetLabel = OfflineQualityPreset.fromKey(resolvedQuality.ifBlank { requestedQuality }).shortLabel
            val codecLabel = when (videoCodec.lowercase(Locale.US)) {
                "h265", "hevc" -> "H.265"
                "h264", "avc" -> "H.264"
                else -> videoCodec.uppercase(Locale.US).takeIf { it.isNotBlank() }
            }
            return if (codecLabel != null) "$presetLabel • $codecLabel" else presetLabel
        }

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

