package com.example.data.model

import com.example.domain.model.LessonMaterialDocument
import com.example.domain.model.LessonMaterials
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

@JsonClass(generateAdapter = true)
data class LessonMaterialDocumentDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "mime_type") val mimeType: String? = null,
    @Json(name = "size_bytes") val sizeBytes: Long? = null,
    @Json(name = "download_path") val downloadPath: String? = null
)

@JsonClass(generateAdapter = true)
data class LessonMaterialsResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "documents") val documents: List<LessonMaterialDocumentDto>? = null,
    @Json(name = "youtube_links") val youtubeLinks: List<String>? = null,
    @Json(name = "youtube_available") val youtubeAvailable: Boolean = false,
    @Json(name = "drive_links") val driveLinks: List<String>? = null,
    @Json(name = "drive_previews") val drivePreviews: List<String>? = null,
    @Json(name = "documents_temporarily_unavailable") val documentsTemporarilyUnavailable: Boolean = false,
    @Json(name = "udvash_origin_available") val udvashOriginAvailable: Boolean = false,
    @Json(name = "code") val code: String? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class YouTubePlaybackDto(@Json(name = "embed_url") val embedUrl: String? = null)

internal fun approvedEmbedVideoId(url: String?): String? =
    url?.takeIf { Regex("https://www[.]youtube-nocookie[.]com/embed/[A-Za-z0-9_-]{11}").matches(it) }
        ?.substringAfterLast('/')

fun LessonMaterialDocumentDto.toDomainOrNull(
    lessonId: Long,
    index: Int
): LessonMaterialDocument? {
    val cleanDownloadPath = downloadPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val resolvedId = id?.trim()?.takeIf { it.isNotEmpty() } ?: "lesson_${lessonId}_sheet_$index"
    val resolvedTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: "Lecture Sheet ${index + 1}"
    val cleanMime = mimeType?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
    val validSize = sizeBytes?.takeIf { it >= 0L }
    return LessonMaterialDocument(
        id = resolvedId,
        lessonId = lessonId,
        title = resolvedTitle,
        mimeType = cleanMime,
        sizeBytes = validSize,
        downloadPath = cleanDownloadPath
    )
}

fun LessonMaterialsResponseDto.toDomain(
    lessonId: Long,
    includeAdminYouTubeLinks: Boolean
): LessonMaterials {
    val docs = documents.orEmpty()
        .mapIndexedNotNull { idx, dto -> dto.toDomainOrNull(lessonId = lessonId, index = idx) }
    val safeYoutubeLinks = if (includeAdminYouTubeLinks) {
        youtubeLinks.orEmpty()
            .map { it.trim() }
            .filter { isValidHttpsYouTubeUrl(it) }
            .distinct()
    } else {
        emptyList()
    }
    return LessonMaterials(
        documents = docs,
        youtubeLinks = safeYoutubeLinks,
        youtubeAvailable = youtubeAvailable,
        udvashOriginAvailable = udvashOriginAvailable,
        driveLinks = driveLinks.orEmpty().filter(::isValidDriveUrl).distinct(),
        drivePreviews = drivePreviews.orEmpty().filter(::isValidDrivePreview).distinct(),
        documentsTemporarilyUnavailable = documentsTemporarilyUnavailable
    )
}

internal fun isValidDrivePreview(value: String): Boolean {
    if (!isValidDriveUrl(value)) return false
    val url = value.toHttpUrlOrNull() ?: return false
    return url.encodedPath.matches(Regex("/(?:file|document|presentation|spreadsheets)/d/[A-Za-z0-9_-]+/preview")) ||
        (url.host == "drive.google.com" && url.encodedPath == "/embeddedfolderview" &&
            url.queryParameter("id")?.matches(Regex("[A-Za-z0-9_-]+")) == true)
}

private fun isValidDriveUrl(value: String): Boolean {
    val url = value.toHttpUrlOrNull() ?: return false
    return url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
        url.host in setOf("drive.google.com", "docs.google.com")
}

private val ALLOWED_YOUTUBE_HOSTS = setOf(
    "youtube.com",
    "www.youtube.com",
    "m.youtube.com",
    "music.youtube.com",
    "youtu.be",
    "www.youtu.be",
    "youtube-nocookie.com",
    "www.youtube-nocookie.com"
)

private val YOUTUBE_VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
private val EMBED_PATH_PREFIXES = setOf("embed", "shorts", "live")

data class YouTubeEmbedVideo(
    val videoId: String,
    val sourceUrl: String,
    val embedUrl: String
)

fun isValidHttpsYouTubeUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return false
    val parsed = trimmed.toHttpUrlOrNull() ?: return false
    if (!parsed.isHttps || parsed.port != 443) return false
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
    val host = parsed.host.lowercase(Locale.US)
    return host in ALLOWED_YOUTUBE_HOSTS
}

fun isValidYouTubeVideoId(videoId: String?): Boolean =
    !videoId.isNullOrBlank() && YOUTUBE_VIDEO_ID_REGEX.matches(videoId.trim())

fun extractValidYouTubeVideoId(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (!isValidHttpsYouTubeUrl(trimmed)) return null
    val parsed = trimmed.toHttpUrlOrNull() ?: return null
    val host = parsed.host.lowercase(Locale.US)
    val segments = parsed.pathSegments.filter { it.isNotEmpty() }

    val candidate = when {
        host == "youtu.be" || host == "www.youtu.be" -> segments.firstOrNull()
        segments.isEmpty() -> parsed.queryParameter("v")
        segments.first().equals("watch", ignoreCase = true) -> parsed.queryParameter("v")
        segments.size >= 2 && segments.first().lowercase(Locale.US) in EMBED_PATH_PREFIXES ->
            segments[1]
        else -> null
    }?.trim()

    return candidate?.takeIf { isValidYouTubeVideoId(it) }
}

fun parseYouTubeEmbedVideo(rawUrl: String): YouTubeEmbedVideo? {
    val videoId = extractValidYouTubeVideoId(rawUrl) ?: return null
    return YouTubeEmbedVideo(
        videoId = videoId,
        sourceUrl = rawUrl.trim(),
        embedUrl = "https://www.youtube.com/embed/$videoId?playsinline=1&rel=0&enablejsapi=1"
    )
}
