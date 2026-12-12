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
    @Json(name = "code") val code: String? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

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
        youtubeLinks = safeYoutubeLinks
    )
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

fun isValidHttpsYouTubeUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return false
    val parsed = trimmed.toHttpUrlOrNull() ?: return false
    if (!parsed.isHttps || parsed.port != 443) return false
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
    val host = parsed.host.lowercase(Locale.US)
    return host in ALLOWED_YOUTUBE_HOSTS
}
