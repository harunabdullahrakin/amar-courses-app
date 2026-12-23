package com.example.domain.model

data class LessonMaterialDocument(
    val id: String,
    val lessonId: Long,
    val title: String,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val downloadPath: String
)

data class LessonMaterials(
    val documents: List<LessonMaterialDocument> = emptyList(),
    val youtubeLinks: List<String> = emptyList(),
    val youtubeAvailable: Boolean = false,
    val udvashOriginAvailable: Boolean = false,
    val driveLinks: List<String> = emptyList(),
    val drivePreviews: List<String> = emptyList(),
    val documentsTemporarilyUnavailable: Boolean = false
)

sealed interface LessonMaterialsResult {
    data class Success(val materials: LessonMaterials) : LessonMaterialsResult
    data class MaterialsUnavailable(
        val message: String,
        val code: String? = null
    ) : LessonMaterialsResult
    data object SessionExpired : LessonMaterialsResult
    data class Hidden(val reason: String? = null) : LessonMaterialsResult
}

enum class SheetDownloadPhase {
    IDLE,
    DOWNLOADING,
    READY,
    FAILED
}

data class SheetDownloadState(
    val key: String,
    val lessonId: Long,
    val documentId: String,
    val phase: SheetDownloadPhase = SheetDownloadPhase.IDLE,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val localFilePath: String? = null,
    val resolvedMimeType: String? = null,
    val errorMessage: String? = null
) {
    val progressFraction: Float?
        get() {
            val total = totalBytes ?: return null
            if (total <= 0L) return null
            return (downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    val progressPercent: Int?
        get() = progressFraction?.let { (it * 100f).toInt().coerceIn(0, 100) }
}

data class DownloadedSheetFile(
    val filePath: String,
    val fileName: String,
    val mimeType: String
)

fun lessonSheetStateKey(lessonId: Long, documentId: String): String = "$lessonId:$documentId"
