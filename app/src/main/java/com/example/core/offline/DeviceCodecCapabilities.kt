package com.example.core.offline

import android.media.MediaCodecList
import android.os.Build
import com.example.domain.model.OfflineQualityPreset
import com.example.domain.model.OfflineVideoVariant
import java.util.Locale

/**
 * Inspects device hardware video decoder capabilities so offline downloads can request
 * compact H.265 (HEVC) variants only on devices with reliable hardware decoding, while
 * always advertising H.264 for universal compatibility.
 */
interface CodecSupportProvider {
    fun supportedVideoCodecs(): List<String>
}

object DeviceCodecCapabilities : CodecSupportProvider {

    @Volatile
    private var cachedCodecs: List<String>? = null

    override fun supportedVideoCodecs(): List<String> {
        cachedCodecs?.let { return it }
        val resolved = detectHardwareSupportedCodecs()
        cachedCodecs = resolved
        return resolved
    }

    fun supportsHevc(): Boolean = "h265" in supportedVideoCodecs()

    internal fun detectHardwareSupportedCodecs(): List<String> {
        val hasHardwareHevc = runCatching {
            val codecInfos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            codecInfos.any { info ->
                if (info.isEncoder) return@any false
                val supportsHevc = info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) }
                if (!supportsHevc) return@any false
                isHardwareAcceleratedDecoder(info)
            }
        }.getOrDefault(false)

        return if (hasHardwareHevc) {
            listOf("h265", "h264")
        } else {
            listOf("h264")
        }
    }

    private fun isHardwareAcceleratedDecoder(info: android.media.MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (info.isSoftwareOnly) return false
            if (info.isHardwareAccelerated) return true
        }
        val name = info.name.lowercase(Locale.US)
        return !name.startsWith("omx.google.") &&
            !name.startsWith("c2.android.") &&
            !name.contains(".sw.")
    }
}

/**
 * Selects the best authorized [OfflineVideoVariant] matching the requested [OfflineQualityPreset]
 * and device codecs, preferring existing lower-bitrate variants over huge original uploads.
 */
object OfflineVariantSelector {

    fun selectBestVariant(
        variants: List<OfflineVideoVariant>,
        preferredQuality: String,
        supportedCodecs: List<String>
    ): OfflineVideoVariant? {
        if (variants.isEmpty()) return null
        val targetPreset = OfflineQualityPreset.fromKey(preferredQuality)
        val normalizedCodecs = supportedCodecs.map { it.lowercase(Locale.US) }

        val compatible = variants.filter { variant ->
            val c = normalizeCodec(variant.codec)
            c == "h264" || c in normalizedCodecs || normalizedCodecs.isEmpty()
        }.ifEmpty { variants }

        if (targetPreset == OfflineQualityPreset.ORIGINAL) {
            return compatible.maxByOrNull { scoreVariantForOriginal(it, normalizedCodecs) }
        }

        val targetHeight = targetPreset.targetHeightPx ?: 480

        // 1. Exact quality key match (prefer H.265 if hardware supported -> smaller files at equal visual clarity)
        val exact = compatible.filter {
            it.preset == targetPreset || it.height == targetHeight
        }
        if (exact.isNotEmpty()) {
            return exact.maxByOrNull { codecPreferenceScore(it.codec, normalizedCodecs) }
        }

        // 2. Otherwise prefer the highest variant at or below the requested resolution (never bloat up to 1080p original)
        val notExceeding = compatible.filter { v ->
            val h = v.height ?: v.preset.targetHeightPx
            h != null && h <= targetHeight
        }
        if (notExceeding.isNotEmpty()) {
            return notExceeding.maxWithOrNull(
                compareBy<OfflineVideoVariant> { it.height ?: it.preset.targetHeightPx ?: 0 }
                    .thenBy { codecPreferenceScore(it.codec, normalizedCodecs) }
            )
        }

        // 3. Fallback to smallest available bitrate/resolution variant
        return compatible.minWithOrNull(
            compareBy<OfflineVideoVariant> { it.height ?: it.preset.targetHeightPx ?: Int.MAX_VALUE }
                .thenBy { it.estimatedBytes ?: it.bitrateBps ?: Long.MAX_VALUE }
        )
    }

    fun normalizeCodec(raw: String?): String {
        val lower = raw?.trim()?.lowercase(Locale.US).orEmpty()
        return when {
            lower.contains("265") || lower.contains("hevc") || lower.startsWith("hvc") || lower.startsWith("hev") -> "h265"
            else -> "h264"
        }
    }

    private fun codecPreferenceScore(codec: String, supportedCodecs: List<String>): Int {
        val normalized = normalizeCodec(codec)
        return when {
            normalized == "h265" && "h265" in supportedCodecs -> 20
            normalized == "h264" -> 10
            else -> 1
        }
    }

    private fun scoreVariantForOriginal(v: OfflineVideoVariant, supportedCodecs: List<String>): Long {
        val heightScore = (v.height ?: v.preset.targetHeightPx ?: 1080).toLong() * 100L
        val originalBoost = if (v.preset == OfflineQualityPreset.ORIGINAL) 10_000L else 0L
        return originalBoost + heightScore + codecPreferenceScore(v.codec, supportedCodecs)
    }
}
