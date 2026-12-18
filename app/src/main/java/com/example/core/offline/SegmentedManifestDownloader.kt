package com.example.core.offline

import com.example.domain.model.OfflineGrant
import com.example.domain.model.OfflineQualityPreset
import com.example.domain.model.OfflineSourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.io.StringReader
import java.util.Arrays
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal data class SegmentDescriptor(
    val url: String,
    val byteRangeStart: Long? = null,
    val byteRangeLength: Long? = null,
    val aesKeyUrl: String? = null,
    val aesIvBytes: ByteArray? = null,
    val mediaSequence: Long = 0L
)

internal data class ResolvedSegmentPlan(
    val mimeType: String,
    val resolvedQuality: String,
    val videoCodec: String,
    val estimatedTotalBytes: Long?,
    val directRangeUrl: String? = null,
    val segments: List<SegmentDescriptor> = emptyList()
)

/**
 * Pure Kotlin HLS (`.m3u8`) master/media playlist parser that preserves strict origin checking and
 * selects the optimal quality + codec variant (`360p`/`480p`/`720p`/`original`, H.265 if HW-supported).
 */
internal object HlsPlaylistParser {

    data class MasterVariant(
        val url: String,
        val bandwidthBps: Long,
        val width: Int?,
        val height: Int?,
        val codecs: String?
    )

    fun isMasterPlaylist(content: String): Boolean =
        content.lineSequence().any { it.trim().startsWith("#EXT-X-STREAM-INF") }

    fun parseMasterVariants(content: String, baseUrl: String): List<MasterVariant> {
        val base = baseUrl.toHttpUrlOrNull() ?: return emptyList()
        val lines = content.lines()
        val variants = mutableListOf<MasterVariant>()

        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = parseAttributes(line.removePrefix("#EXT-X-STREAM-INF:"))
                var uriLine: String? = null
                var j = i + 1
                while (j < lines.size) {
                    val candidate = lines[j].trim()
                    if (candidate.isNotEmpty() && !candidate.startsWith("#")) {
                        uriLine = candidate
                        break
                    }
                    j++
                }
                if (uriLine != null) {
                    val resolved = base.resolve(uriLine)?.toString()
                    if (resolved != null) {
                        val resAttr = attrs["RESOLUTION"]
                        val (w, h) = parseResolution(resAttr)
                        variants += MasterVariant(
                            url = resolved,
                            bandwidthBps = attrs["BANDWIDTH"]?.toLongOrNull() ?: 0L,
                            width = w,
                            height = h,
                            codecs = attrs["CODECS"]
                        )
                    }
                }
                i = j
            }
            i++
        }
        return variants
    }

    fun selectMasterVariant(
        variants: List<MasterVariant>,
        preferredQuality: String,
        supportedCodecs: List<String>
    ): MasterVariant? {
        if (variants.isEmpty()) return null
        val preset = OfflineQualityPreset.fromKey(preferredQuality)
        val normalizedCodecs = supportedCodecs.map { it.lowercase(Locale.US) }

        val compatible = variants.filter { v ->
            val c = v.codecs?.lowercase(Locale.US).orEmpty()
            val isHevc = c.contains("hvc1") || c.contains("hev1")
            !isHevc || "h265" in normalizedCodecs
        }.ifEmpty { variants }

        if (preset == OfflineQualityPreset.ORIGINAL) {
            return compatible.maxWithOrNull(
                compareBy<MasterVariant> { it.height ?: 0 }
                    .thenBy { it.bandwidthBps }
            )
        }

        val targetHeight = preset.targetHeightPx ?: 480
        val exact = compatible.filter { it.height == targetHeight }
        if (exact.isNotEmpty()) {
            return exact.maxByOrNull { scoreVariantCodecAndBitrate(it, normalizedCodecs) }
        }

        val atOrBelow = compatible.filter { it.height != null && it.height <= targetHeight }
        if (atOrBelow.isNotEmpty()) {
            return atOrBelow.maxWithOrNull(
                compareBy<MasterVariant> { it.height ?: 0 }
                    .thenBy { scoreVariantCodecAndBitrate(it, normalizedCodecs) }
            )
        }

        // If resolutions aren't tagged, pick closest bitrate to target preset
        val targetBitrate = preset.estimatedBitrateBps ?: 720_000L
        return compatible.minByOrNull { kotlin.math.abs(it.bandwidthBps - targetBitrate) }
    }

    fun parseMediaPlaylist(
        content: String,
        baseUrl: String,
        bandwidthHintBps: Long? = null
    ): ResolvedSegmentPlan {
        val base = baseUrl.toHttpUrlOrNull() ?: throw IOException("Invalid HLS playlist URL.")
        val segments = mutableListOf<SegmentDescriptor>()

        var initUrl: String? = null
        var initRangeStart: Long? = null
        var initRangeLen: Long? = null
        var currentKeyMethod: String? = null
        var currentKeyUrl: String? = null
        var currentKeyIv: ByteArray? = null
        var mediaSequence = 0L
        var totalDurationSec = 0.0
        var lastByteRangeEnd = 0L
        var hasFmp4Init = false

        val lines = content.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = parseAttributes(line.removePrefix("#EXT-X-KEY:"))
                    currentKeyMethod = attrs["METHOD"]?.uppercase(Locale.US)
                    if (currentKeyMethod != null && currentKeyMethod != "NONE" && currentKeyMethod != "AES-128") {
                        throw IOException("Unsupported encrypted HLS DRM method: $currentKeyMethod")
                    }
                    currentKeyUrl = if (currentKeyMethod == "AES-128") {
                        attrs["URI"]?.let { base.resolve(it)?.toString() }
                            ?: throw IOException("HLS AES-128 key URI is missing.")
                    } else null
                    currentKeyIv = attrs["IV"]?.let { parseHexIv(it) }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val attrs = parseAttributes(line.removePrefix("#EXT-X-MAP:"))
                    val uri = attrs["URI"] ?: throw IOException("HLS EXT-X-MAP missing URI")
                    initUrl = base.resolve(uri)?.toString()
                    val br = parseByteRange(attrs["BYTERANGE"], 0L)
                    initRangeStart = br?.first
                    initRangeLen = br?.second
                    hasFmp4Init = true
                    segments += SegmentDescriptor(
                        url = initUrl!!,
                        byteRangeStart = initRangeStart,
                        byteRangeLength = initRangeLen,
                        aesKeyUrl = currentKeyUrl,
                        aesIvBytes = currentKeyIv,
                        mediaSequence = mediaSequence
                    )
                }
                line.startsWith("#EXTINF:") -> {
                    val dur = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                    totalDurationSec += dur
                    var pendingByteRange: Pair<Long, Long>? = null
                    var j = i + 1
                    while (j < lines.size) {
                        val next = lines[j].trim()
                        if (next.startsWith("#EXT-X-BYTERANGE:")) {
                            pendingByteRange = parseByteRange(
                                next.substringAfter(':'),
                                lastByteRangeEnd
                            )
                            if (pendingByteRange != null) {
                                lastByteRangeEnd = pendingByteRange.first + pendingByteRange.second
                            }
                        } else if (next.isNotEmpty() && !next.startsWith("#")) {
                            val segUrl = base.resolve(next)?.toString()
                                ?: throw IOException("Invalid HLS segment URI: $next")
                            val iv = if (currentKeyMethod == "AES-128") {
                                currentKeyIv ?: sequenceNumberToIv(mediaSequence)
                            } else null
                            segments += SegmentDescriptor(
                                url = segUrl,
                                byteRangeStart = pendingByteRange?.first,
                                byteRangeLength = pendingByteRange?.second,
                                aesKeyUrl = currentKeyUrl,
                                aesIvBytes = iv,
                                mediaSequence = mediaSequence
                            )
                            mediaSequence++
                            break
                        }
                        j++
                    }
                    i = j
                }
            }
            i++
        }

        if (segments.isEmpty()) {
            throw IOException("HLS playlist contained no playable media segments.")
        }

        val estBytes = if (bandwidthHintBps != null && bandwidthHintBps > 0L && totalDurationSec > 0.0) {
            ((bandwidthHintBps.toDouble() / 8.0) * totalDurationSec).toLong()
        } else null

        return ResolvedSegmentPlan(
            mimeType = if (hasFmp4Init) "video/mp4" else "video/mp2t",
            resolvedQuality = OfflineQualityPreset.DEFAULT.key,
            videoCodec = "h264",
            estimatedTotalBytes = estBytes,
            segments = segments
        )
    }

    private fun scoreVariantCodecAndBitrate(v: MasterVariant, supportedCodecs: List<String>): Int {
        val c = v.codecs?.lowercase(Locale.US).orEmpty()
        val isHevc = c.contains("hvc1") || c.contains("hev1")
        return when {
            isHevc && "h265" in supportedCodecs -> 100
            else -> 10
        }
    }

    private fun parseResolution(raw: String?): Pair<Int?, Int?> {
        if (raw.isNullOrBlank()) return null to null
        val parts = raw.lowercase(Locale.US).split('x')
        if (parts.size != 2) return null to null
        return parts[0].toIntOrNull() to parts[1].toIntOrNull()
    }

    private fun parseByteRange(raw: String?, defaultOffset: Long): Pair<Long, Long>? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.trim().split('@')
        val length = parts[0].toLongOrNull() ?: return null
        val offset = if (parts.size > 1) parts[1].toLongOrNull() ?: defaultOffset else defaultOffset
        return offset to length
    }

    private fun parseAttributes(raw: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val regex = Regex("""([A-Z0-9-]+)=("([^"]*)"|[^,]*)""")
        regex.findAll(raw).forEach { match ->
            val key = match.groupValues[1]
            val quoted = match.groupValues[3]
            val rawVal = match.groupValues[2]
            result[key] = if (rawVal.startsWith("\"")) quoted else rawVal.trim()
        }
        return result
    }

    private fun parseHexIv(raw: String): ByteArray? {
        val hex = raw.removePrefix("0x").removePrefix("0X").trim()
        if (hex.length != 32) return null
        val out = ByteArray(16)
        for (i in 0 until 16) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: return null
        }
        return out
    }

    private fun sequenceNumberToIv(seq: Long): ByteArray {
        val iv = ByteArray(16)
        var v = seq
        for (i in 15 downTo 8) {
            iv[i] = (v and 0xFFL).toByte()
            v = v ushr 8
        }
        return iv
    }
}

/**
 * Lightweight DASH (`.mpd`) XML parser supporting single-file `<BaseURL>` representations and
 * segmented `<SegmentTemplate>` (`$Number$`, `$Time$`, `<SegmentTimeline>`) / `<SegmentList>`.
 */
internal object DashMpdParser {

    data class DashRepresentation(
        val id: String,
        val bandwidthBps: Long,
        val width: Int?,
        val height: Int?,
        val codecs: String?,
        val mimeType: String,
        val baseUrl: String?,
        val initTemplate: String?,
        val mediaTemplate: String?,
        val startNumber: Long,
        val timescale: Long,
        val segmentDuration: Long?,
        val timelineEntries: List<TimelineEntry>,
        val segmentUrls: List<String>
    )

    data class TimelineEntry(
        val startTime: Long?,
        val duration: Long,
        val repeat: Long
    )

    fun parseAndSelectPlan(
        mpdXml: String,
        mpdUrl: String,
        preferredQuality: String,
        supportedCodecs: List<String>
    ): ResolvedSegmentPlan {
        val base = mpdUrl.toHttpUrlOrNull() ?: throw IOException("Invalid DASH MPD URL.")
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(mpdXml))

        var mpdDurationSec: Double? = null
        var mpdBaseUrl: String? = null
        var currentAdaptationMime: String? = null
        var currentAdaptationCodecs: String? = null
        var inVideoAdaptation = false
        var adaptationTemplateInit: String? = null
        var adaptationTemplateMedia: String? = null
        var adaptationStartNumber = 1L
        var adaptationTimescale = 1L
        var adaptationDuration: Long? = null
        val adaptationTimeline = mutableListOf<TimelineEntry>()

        var currentRepId: String? = null
        var currentRepBandwidth = 0L
        var currentRepWidth: Int? = null
        var currentRepHeight: Int? = null
        var currentRepCodecs: String? = null
        var currentRepMime: String? = null
        var currentRepBaseUrl: String? = null
        var repTemplateInit: String? = null
        var repTemplateMedia: String? = null
        var repStartNumber: Long? = null
        var repTimescale: Long? = null
        var repDuration: Long? = null
        val repTimeline = mutableListOf<TimelineEntry>()
        val repSegmentUrls = mutableListOf<String>()
        var inRepresentation = false
        var inSegmentTemplate = false
        var currentTimeAcc = 0L

        val videoReps = mutableListOf<DashRepresentation>()

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "MPD" -> {
                            mpdDurationSec = parseIsoDurationSeconds(
                                parser.getAttributeValue(null, "mediaPresentationDuration")
                            )
                        }
                        "BaseURL" -> {
                            val text = parser.nextText().trim()
                            if (text.isNotEmpty()) {
                                val resolved = base.resolve(text)?.toString()
                                if (inRepresentation) currentRepBaseUrl = resolved
                                else if (mpdBaseUrl == null) mpdBaseUrl = resolved
                            }
                        }
                        "AdaptationSet" -> {
                            currentAdaptationMime = parser.getAttributeValue(null, "mimeType")
                            currentAdaptationCodecs = parser.getAttributeValue(null, "codecs")
                            val contentType = parser.getAttributeValue(null, "contentType")
                            inVideoAdaptation = contentType == "video" ||
                                currentAdaptationMime?.startsWith("video/") == true ||
                                contentType == null
                            adaptationTemplateInit = null
                            adaptationTemplateMedia = null
                            adaptationStartNumber = 1L
                            adaptationTimescale = 1L
                            adaptationDuration = null
                            adaptationTimeline.clear()
                        }
                        "Representation" -> {
                            inRepresentation = true
                            currentRepId = parser.getAttributeValue(null, "id") ?: "rep"
                            currentRepBandwidth = parser.getAttributeValue(null, "bandwidth")?.toLongOrNull() ?: 0L
                            currentRepWidth = parser.getAttributeValue(null, "width")?.toIntOrNull()
                            currentRepHeight = parser.getAttributeValue(null, "height")?.toIntOrNull()
                            currentRepCodecs = parser.getAttributeValue(null, "codecs") ?: currentAdaptationCodecs
                            currentRepMime = parser.getAttributeValue(null, "mimeType") ?: currentAdaptationMime ?: "video/mp4"
                            currentRepBaseUrl = mpdBaseUrl
                            repTemplateInit = null
                            repTemplateMedia = null
                            repStartNumber = null
                            repTimescale = null
                            repDuration = null
                            repTimeline.clear()
                            repSegmentUrls.clear()
                            if (currentRepMime?.startsWith("audio/") == true) {
                                inVideoAdaptation = false
                            }
                        }
                        "SegmentTemplate" -> {
                            inSegmentTemplate = true
                            val init = parser.getAttributeValue(null, "initialization")
                            val media = parser.getAttributeValue(null, "media")
                            val startNum = parser.getAttributeValue(null, "startNumber")?.toLongOrNull()
                            val timescale = parser.getAttributeValue(null, "timescale")?.toLongOrNull()
                            val dur = parser.getAttributeValue(null, "duration")?.toLongOrNull()
                            if (inRepresentation) {
                                repTemplateInit = init
                                repTemplateMedia = media
                                repStartNumber = startNum
                                repTimescale = timescale
                                repDuration = dur
                            } else {
                                adaptationTemplateInit = init
                                adaptationTemplateMedia = media
                                if (startNum != null) adaptationStartNumber = startNum
                                if (timescale != null) adaptationTimescale = timescale
                                if (dur != null) adaptationDuration = dur
                            }
                        }
                        "SegmentTimeline" -> {
                            currentTimeAcc = 0L
                        }
                        "S" -> if (inSegmentTemplate) {
                            val t = parser.getAttributeValue(null, "t")?.toLongOrNull()
                            val d = parser.getAttributeValue(null, "d")?.toLongOrNull() ?: 0L
                            val r = parser.getAttributeValue(null, "r")?.toLongOrNull() ?: 0L
                            val resolvedT = t ?: currentTimeAcc
                            val entry = TimelineEntry(resolvedT, d, r)
                            if (inRepresentation) repTimeline += entry else adaptationTimeline += entry
                            currentTimeAcc = resolvedT + d * (r + 1L)
                        }
                        "Initialization" -> if (inRepresentation) {
                            val src = parser.getAttributeValue(null, "sourceURL")
                            if (!src.isNullOrBlank()) {
                                (currentRepBaseUrl?.toHttpUrlOrNull() ?: base).resolve(src)?.toString()?.let {
                                    repSegmentUrls += it
                                }
                            }
                        }
                        "SegmentURL" -> if (inRepresentation) {
                            val media = parser.getAttributeValue(null, "media")
                            if (!media.isNullOrBlank()) {
                                (currentRepBaseUrl?.toHttpUrlOrNull() ?: base).resolve(media)?.toString()?.let {
                                    repSegmentUrls += it
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "SegmentTemplate" -> inSegmentTemplate = false
                        "Representation" -> {
                            if (inVideoAdaptation && currentRepMime?.startsWith("video/") != false) {
                                videoReps += DashRepresentation(
                                    id = currentRepId ?: "rep",
                                    bandwidthBps = currentRepBandwidth,
                                    width = currentRepWidth,
                                    height = currentRepHeight,
                                    codecs = currentRepCodecs,
                                    mimeType = currentRepMime ?: "video/mp4",
                                    baseUrl = currentRepBaseUrl,
                                    initTemplate = repTemplateInit ?: adaptationTemplateInit,
                                    mediaTemplate = repTemplateMedia ?: adaptationTemplateMedia,
                                    startNumber = repStartNumber ?: adaptationStartNumber,
                                    timescale = (repTimescale ?: adaptationTimescale).coerceAtLeast(1L),
                                    segmentDuration = repDuration ?: adaptationDuration,
                                    timelineEntries = if (repTimeline.isNotEmpty()) repTimeline.toList() else adaptationTimeline.toList(),
                                    segmentUrls = repSegmentUrls.toList()
                                )
                            }
                            inRepresentation = false
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        if (videoReps.isEmpty()) {
            throw IOException("DASH manifest contained no playable video representations.")
        }

        val selected = selectRepresentation(videoReps, preferredQuality, supportedCodecs)
        val repBase = selected.baseUrl?.toHttpUrlOrNull() ?: base
        val qualityLabel = selected.height?.let { "${it}p" } ?: OfflineQualityPreset.fromKey(preferredQuality).key
        val codecLabel = OfflineVariantSelector.normalizeCodec(selected.codecs)
        val estBytes = if (selected.bandwidthBps > 0L && mpdDurationSec != null && mpdDurationSec > 0.0) {
            ((selected.bandwidthBps.toDouble() / 8.0) * mpdDurationSec).toLong()
        } else null

        // Single-file MP4/fMP4 BaseURL representation (no SegmentTemplate/SegmentList) -> fast concurrent Range download!
        if (selected.mediaTemplate == null && selected.segmentUrls.isEmpty() && selected.baseUrl != null) {
            return ResolvedSegmentPlan(
                mimeType = selected.mimeType,
                resolvedQuality = qualityLabel,
                videoCodec = codecLabel,
                estimatedTotalBytes = estBytes,
                directRangeUrl = selected.baseUrl
            )
        }

        val descriptors = mutableListOf<SegmentDescriptor>()
        selected.initTemplate?.let { tmpl ->
            val resolvedInit = expandTemplate(tmpl, selected.id, 0L, selected.bandwidthBps, 0L)
            val absInit = repBase.resolve(resolvedInit)?.toString()
                ?: throw IOException("Invalid DASH init URI: $resolvedInit")
            descriptors += SegmentDescriptor(url = absInit)
        }

        if (selected.segmentUrls.isNotEmpty()) {
            selected.segmentUrls.forEachIndexed { idx, url ->
                descriptors += SegmentDescriptor(url = url, mediaSequence = idx.toLong())
            }
        } else if (selected.mediaTemplate != null) {
            val tmpl = selected.mediaTemplate
            if (selected.timelineEntries.isNotEmpty()) {
                var num = selected.startNumber
                for (entry in selected.timelineEntries) {
                    var t = entry.startTime ?: 0L
                    val repeats = entry.repeat.coerceAtLeast(0L)
                    for (r in 0L..repeats) {
                        val expanded = expandTemplate(tmpl, selected.id, num, selected.bandwidthBps, t)
                        val abs = repBase.resolve(expanded)?.toString()
                            ?: throw IOException("Invalid DASH segment URI: $expanded")
                        descriptors += SegmentDescriptor(url = abs, mediaSequence = num)
                        num++
                        t += entry.duration
                    }
                }
            } else if (selected.segmentDuration != null && selected.segmentDuration > 0L && mpdDurationSec != null && mpdDurationSec > 0.0) {
                val segDurSec = selected.segmentDuration.toDouble() / selected.timescale.toDouble()
                val segCount = kotlin.math.ceil(mpdDurationSec / segDurSec).toInt().coerceAtLeast(1)
                for (i in 0 until segCount) {
                    val num = selected.startNumber + i.toLong()
                    val t = i.toLong() * selected.segmentDuration
                    val expanded = expandTemplate(tmpl, selected.id, num, selected.bandwidthBps, t)
                    val abs = repBase.resolve(expanded)?.toString()
                        ?: throw IOException("Invalid DASH segment URI: $expanded")
                    descriptors += SegmentDescriptor(url = abs, mediaSequence = num)
                }
            }
        }

        if (descriptors.isEmpty()) {
            throw IOException("DASH manifest had no downloadable segment URLs.")
        }

        return ResolvedSegmentPlan(
            mimeType = selected.mimeType,
            resolvedQuality = qualityLabel,
            videoCodec = codecLabel,
            estimatedTotalBytes = estBytes,
            segments = descriptors
        )
    }

    private fun selectRepresentation(
        reps: List<DashRepresentation>,
        preferredQuality: String,
        supportedCodecs: List<String>
    ): DashRepresentation {
        val preset = OfflineQualityPreset.fromKey(preferredQuality)
        val normalizedCodecs = supportedCodecs.map { it.lowercase(Locale.US) }
        val compatible = reps.filter { rep ->
            OfflineVariantSelector.normalizeCodec(rep.codecs) == "h264" || "h265" in normalizedCodecs
        }.ifEmpty { reps }

        if (preset == OfflineQualityPreset.ORIGINAL) {
            return compatible.maxWithOrNull(compareBy<DashRepresentation> { it.height ?: 0 }.thenBy { it.bandwidthBps })!!
        }
        val targetHeight = preset.targetHeightPx ?: 480
        val exact = compatible.filter { it.height == targetHeight }
        if (exact.isNotEmpty()) {
            return exact.maxByOrNull { rep ->
                if (OfflineVariantSelector.normalizeCodec(rep.codecs) == "h265" && "h265" in normalizedCodecs) 20 else 10
            }!!
        }
        val atOrBelow = compatible.filter { it.height != null && it.height <= targetHeight }
        if (atOrBelow.isNotEmpty()) {
            return atOrBelow.maxWithOrNull(compareBy<DashRepresentation> { it.height ?: 0 }.thenBy { it.bandwidthBps })!!
        }
        val targetBitrate = preset.estimatedBitrateBps ?: 720_000L
        return compatible.minByOrNull { kotlin.math.abs(it.bandwidthBps - targetBitrate) }!!
    }

    private fun expandTemplate(
        template: String,
        repId: String,
        number: Long,
        bandwidth: Long,
        time: Long
    ): String {
        return template
            .replace("\$RepresentationID\$", repId)
            .replace("\$Number\$", number.toString())
            .replace("\$Bandwidth\$", bandwidth.toString())
            .replace("\$Time\$", time.toString())
    }

    internal fun parseIsoDurationSeconds(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("""PT(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?""")
            .find(raw.trim().uppercase(Locale.US)) ?: return null
        val h = match.groupValues[1].toDoubleOrNull() ?: 0.0
        val m = match.groupValues[2].toDoubleOrNull() ?: 0.0
        val s = match.groupValues[3].toDoubleOrNull() ?: 0.0
        val total = h * 3600.0 + m * 60.0 + s
        return total.takeIf { it > 0.0 }
    }
}

/**
 * Downloads HLS or DASH segments concurrently in bounded prefetch batches and packs segments
 * strictly in playback order through [ChunkedMediaCipher] into encrypted `lesson_{id}.encbin`.
 * Zero unencrypted segments ever touch disk.
 */
internal class SegmentedMediaDownloadExecutor(
    private val mediaHttpClient: OkHttpClient,
    private val clockMs: () -> Long,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxConcurrentSegments: Int = 3
) {
    suspend fun resolvePlan(
        grant: OfflineGrant,
        preferredQuality: String,
        supportedCodecs: List<String>,
        isApprovedUrl: (String) -> Boolean
    ): ResolvedSegmentPlan {
        if (!isApprovedUrl(grant.downloadUrl)) {
            throw IOException("Blocked unapproved manifest origin.")
        }
        val manifestText = fetchText(grant.downloadUrl, grant.headers)
        return when (grant.sourceType) {
            OfflineSourceType.HLS -> {
                if (HlsPlaylistParser.isMasterPlaylist(manifestText)) {
                    val masterVariants = HlsPlaylistParser.parseMasterVariants(manifestText, grant.downloadUrl)
                    val selected = HlsPlaylistParser.selectMasterVariant(
                        variants = masterVariants,
                        preferredQuality = preferredQuality,
                        supportedCodecs = supportedCodecs
                    ) ?: throw IOException("No compatible HLS stream variant available.")
                    if (!isApprovedUrl(selected.url)) {
                        throw IOException("Blocked unapproved HLS variant origin.")
                    }
                    val mediaPlaylistText = fetchText(selected.url, grant.headers)
                    val mediaPlan = HlsPlaylistParser.parseMediaPlaylist(
                        content = mediaPlaylistText,
                        baseUrl = selected.url,
                        bandwidthHintBps = selected.bandwidthBps
                    )
                    mediaPlan.copy(
                        resolvedQuality = selected.height?.let { "${it}p" } ?: preferredQuality,
                        videoCodec = OfflineVariantSelector.normalizeCodec(selected.codecs)
                    )
                } else {
                    HlsPlaylistParser.parseMediaPlaylist(manifestText, grant.downloadUrl)
                        .copy(resolvedQuality = preferredQuality, videoCodec = grant.videoCodec)
                }
            }
            OfflineSourceType.DASH -> {
                DashMpdParser.parseAndSelectPlan(
                    mpdXml = manifestText,
                    mpdUrl = grant.downloadUrl,
                    preferredQuality = preferredQuality,
                    supportedCodecs = supportedCodecs
                )
            }
            OfflineSourceType.MP4 -> throw IllegalArgumentException("Expected HLS or DASH sourceType")
        }
    }

    suspend fun downloadSegmentsEncrypted(
        plan: ResolvedSegmentPlan,
        grant: OfflineGrant,
        ciphertextFile: File,
        rawDek: ByteArray,
        chunkSize: Int,
        binding: ChunkAuthBinding,
        isApprovedUrl: (String) -> Boolean,
        isActiveCheck: () -> Boolean,
        isWifiBlocked: () -> Boolean,
        isPlaybackActive: () -> Boolean,
        hasStorageForBytes: (Long) -> Boolean,
        onProgress: (downloadedBytes: Long, verifiedChunks: Int, estimatedTotalBytes: Long?, telemetry: TransferTelemetry, concurrency: Int) -> Unit
    ): SegmentedDownloadResult {
        val segments = plan.segments
        segments.forEach { seg ->
            if (!isApprovedUrl(seg.url)) {
                throw IOException("Blocked unapproved segment host.")
            }
            val keyUrl = seg.aesKeyUrl
            if (keyUrl != null && !isApprovedUrl(keyUrl)) {
                throw IOException("Blocked unapproved HLS key host.")
            }
        }

        val keyCache = mutableMapOf<String, ByteArray>()
        val metrics = TransferMetricsTracker(clockMs = clockMs)
        val totalSegments = segments.size
        val chunkBuffer = ByteArray(chunkSize)
        var bufferedLen = 0
        var chunkIndex = 0
        var downloadedPlaintextBytes = 0L

        try {
            RandomAccessFile(ciphertextFile, "rw").use { raf ->
                raf.setLength(0L)
                val effectiveWindowSize = if (isPlaybackActive()) 1 else maxConcurrentSegments.coerceIn(1, 4)
                var cursor = 0

                while (cursor < totalSegments) {
                    if (!isActiveCheck()) throw CancellationException("Download cancelled")
                    if (isWifiBlocked()) {
                        return SegmentedDownloadResult(
                            status = SegmentedDownloadResult.Status.WAITING_FOR_WIFI,
                            downloadedBytes = downloadedPlaintextBytes,
                            verifiedChunks = chunkIndex
                        )
                    }

                    val batchSize = (totalSegments - cursor).coerceAtMost(effectiveWindowSize)
                    val batch = segments.subList(cursor, cursor + batchSize)

                    // Pre-fetch AES keys for this batch sequentially on cache miss
                    for (seg in batch) {
                        val kUrl = seg.aesKeyUrl ?: continue
                        if (!keyCache.containsKey(kUrl)) {
                            keyCache[kUrl] = fetchBytes(kUrl, null, null, grant.headers)
                        }
                    }

                    val fetchedBatch = coroutineScope {
                        val semaphore = Semaphore(effectiveWindowSize)
                        batch.map { seg ->
                            async(ioDispatcher) {
                                semaphore.withPermit {
                                    fetchSegmentWithRetries(seg, grant.headers, keyCache[seg.aesKeyUrl], isActiveCheck)
                                }
                            }
                        }.awaitAll()
                    }

                    for (segResult in fetchedBatch) {
                        when (segResult) {
                            is SegmentFetchResult.Unauthorized401 -> {
                                return SegmentedDownloadResult(
                                    status = SegmentedDownloadResult.Status.RENEW_GRANT,
                                    downloadedBytes = downloadedPlaintextBytes,
                                    verifiedChunks = chunkIndex
                                )
                            }
                            is SegmentFetchResult.Data -> {
                                val segBytes = segResult.bytes
                                if (!hasStorageForBytes(segBytes.size.toLong())) {
                                    return SegmentedDownloadResult(
                                        status = SegmentedDownloadResult.Status.FAILED,
                                        downloadedBytes = downloadedPlaintextBytes,
                                        verifiedChunks = chunkIndex,
                                        errorMessage = OfflineDownloadManager.LOW_STORAGE_ERROR
                                    )
                                }
                                var offset = 0
                                while (offset < segBytes.size) {
                                    val copyLen = minOf(chunkSize - bufferedLen, segBytes.size - offset)
                                    System.arraycopy(segBytes, offset, chunkBuffer, bufferedLen, copyLen)
                                    bufferedLen += copyLen
                                    offset += copyLen
                                    downloadedPlaintextBytes += copyLen

                                    if (bufferedLen == chunkSize) {
                                        val encryptedFrame = ChunkedMediaCipher.encryptChunk(
                                            dek = rawDek,
                                            plaintext = chunkBuffer,
                                            plaintextLength = bufferedLen,
                                            chunkIndex = chunkIndex,
                                            binding = binding
                                        )
                                        raf.seek(ChunkedMediaCipher.chunkFileOffset(chunkIndex, chunkSize))
                                        raf.write(encryptedFrame)
                                        chunkIndex++
                                        bufferedLen = 0
                                    }
                                }
                                metrics.recordBytes(segBytes.size.toLong(), downloadedPlaintextBytes)
                                val completedSegments = cursor + 1
                                val dynamicTotalEstimate = if (completedSegments < totalSegments) {
                                    val avgSegSize = downloadedPlaintextBytes / completedSegments.toLong()
                                    (avgSegSize * totalSegments.toLong()).coerceAtLeast(downloadedPlaintextBytes)
                                } else {
                                    downloadedPlaintextBytes
                                }
                                onProgress(
                                    downloadedPlaintextBytes,
                                    chunkIndex,
                                    plan.estimatedTotalBytes?.coerceAtLeast(downloadedPlaintextBytes) ?: dynamicTotalEstimate,
                                    metrics.snapshot(dynamicTotalEstimate),
                                    effectiveWindowSize
                                )
                                cursor++
                            }
                        }
                    }
                }

                if (bufferedLen > 0) {
                    if (!hasStorageForBytes(bufferedLen.toLong())) {
                        return SegmentedDownloadResult(
                            status = SegmentedDownloadResult.Status.FAILED,
                            downloadedBytes = downloadedPlaintextBytes,
                            verifiedChunks = chunkIndex,
                            errorMessage = OfflineDownloadManager.LOW_STORAGE_ERROR
                        )
                    }
                    val encryptedFrame = ChunkedMediaCipher.encryptChunk(
                        dek = rawDek,
                        plaintext = chunkBuffer,
                        plaintextLength = bufferedLen,
                        chunkIndex = chunkIndex,
                        binding = binding
                    )
                    raf.seek(ChunkedMediaCipher.chunkFileOffset(chunkIndex, chunkSize))
                    raf.write(encryptedFrame)
                    chunkIndex++
                    bufferedLen = 0
                }
                raf.fd.sync()
            }
        } finally {
            Arrays.fill(chunkBuffer, 0)
            keyCache.values.forEach { Arrays.fill(it, 0) }
        }

        return SegmentedDownloadResult(
            status = SegmentedDownloadResult.Status.COMPLETED,
            downloadedBytes = downloadedPlaintextBytes,
            verifiedChunks = chunkIndex
        )
    }

    private suspend fun fetchSegmentWithRetries(
        seg: SegmentDescriptor,
        headers: Map<String, String>,
        aesKey: ByteArray?,
        isActiveCheck: () -> Boolean
    ): SegmentFetchResult {
        var attempt = 0
        while (true) {
            if (!isActiveCheck()) throw CancellationException("Download cancelled")
            try {
                val raw = fetchBytes(
                    url = seg.url,
                    rangeStart = seg.byteRangeStart,
                    rangeLength = seg.byteRangeLength,
                    headers = headers
                )
                val clearBytes = if (aesKey != null && seg.aesIvBytes != null) {
                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(seg.aesIvBytes))
                    cipher.doFinal(raw)
                } else {
                    raw
                }
                return SegmentFetchResult.Data(clearBytes)
            } catch (unauth: UnauthorizedMediaException) {
                return SegmentFetchResult.Unauthorized401
            } catch (e: IOException) {
                attempt++
                if (attempt > MAX_RETRIES) throw e
                delay(250L shl (attempt - 1))
            }
        }
    }

    private fun fetchText(url: String, headers: Map<String, String>): String {
        val bytes = fetchBytes(url, null, null, headers)
        return String(bytes, Charsets.UTF_8)
    }

    private fun fetchBytes(
        url: String,
        rangeStart: Long?,
        rangeLength: Long?,
        headers: Map<String, String>
    ): ByteArray {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (rangeStart != null && rangeLength != null && rangeLength > 0L) {
            builder.header("Range", "bytes=$rangeStart-${rangeStart + rangeLength - 1L}")
        }
        mediaHttpClient.newCall(builder.build()).execute().use { resp ->
            if (resp.code == 401) throw UnauthorizedMediaException()
            if (!resp.isSuccessful && resp.code != 206) {
                throw IOException("Segment request failed (HTTP ${resp.code})")
            }
            return resp.body?.bytes() ?: throw IOException("Empty segment body")
        }
    }

    private class UnauthorizedMediaException : IOException("Media token expired (401)")

    private sealed interface SegmentFetchResult {
        data object Unauthorized401 : SegmentFetchResult
        data class Data(val bytes: ByteArray) : SegmentFetchResult
    }

    companion object {
        private const val MAX_RETRIES = 3
    }
}

internal data class SegmentedDownloadResult(
    val status: Status,
    val downloadedBytes: Long,
    val verifiedChunks: Int,
    val errorMessage: String? = null
) {
    enum class Status {
        COMPLETED,
        RENEW_GRANT,
        WAITING_FOR_WIFI,
        FAILED
    }
}
