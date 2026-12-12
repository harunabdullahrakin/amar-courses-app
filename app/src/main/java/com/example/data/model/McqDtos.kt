package com.example.data.model

import com.example.domain.model.McqAnswerFeedback
import com.example.domain.model.McqCatalog
import com.example.domain.model.McqQuestion
import com.example.domain.model.McqQuestionsPage
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class McqCatalogResponseDto(
    @Json(name = "success") val success: Boolean = true,
    @Json(name = "level") val level: String? = null,
    @Json(name = "values") val values: List<String>? = null,
    @Json(name = "exam_types") val examTypes: List<String>? = null,
    @Json(name = "boards") val boards: List<String>? = null,
    @Json(name = "years") val years: List<Any>? = null,
    @Json(name = "tags") val tags: List<String>? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class McqQuestionDto(
    @Json(name = "id") val id: Any? = null,
    @Json(name = "question") val question: String? = null,
    @Json(name = "choices") val choices: List<String>? = null,
    @Json(name = "subject") val subject: String? = null,
    @Json(name = "chapter") val chapter: String? = null,
    @Json(name = "topic") val topic: String? = null,
    @Json(name = "exam_type") val examType: String? = null,
    @Json(name = "board") val board: String? = null,
    @Json(name = "exam_year") val examYear: Any? = null,
    @Json(name = "tags") val tags: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class McqQuestionsResponseDto(
    @Json(name = "success") val success: Boolean = true,
    @Json(name = "questions") val questions: List<McqQuestionDto>? = null,
    @Json(name = "next_after") val nextAfter: Any? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class McqAnswerRequestDto(
    @Json(name = "choice_index") val choiceIndex: Int
)

@JsonClass(generateAdapter = true)
data class McqAnswerResponseDto(
    @Json(name = "success") val success: Boolean = true,
    @Json(name = "correct") val correct: Boolean = false,
    @Json(name = "correct_index") val correctIndex: Int = -1,
    @Json(name = "explanation") val explanation: String? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

private fun parseFlexibleInt(raw: Any?): Int? = when (raw) {
    is Number -> raw.toInt()
    is String -> raw.trim().toIntOrNull()
    else -> null
}

private fun parseFlexibleId(raw: Any?): String? = when (raw) {
    is String -> raw.trim().takeIf { it.isNotEmpty() }
    is Number -> {
        val asLong = raw.toLong()
        if (raw.toDouble() == asLong.toDouble()) asLong.toString() else raw.toString()
    }
    else -> null
}

fun McqCatalogResponseDto.toDomain(): McqCatalog = McqCatalog(
    level = level?.trim().orEmpty(),
    values = values.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
    examTypes = examTypes.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
    boards = boards.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
    years = years.orEmpty().mapNotNull(::parseFlexibleInt).distinct().sortedDescending(),
    tags = tags.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
)

fun McqQuestionDto.toDomainOrNull(): McqQuestion? {
    val resolvedId = parseFlexibleId(id) ?: return null
    val resolvedQuestion = question?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val resolvedChoices = choices.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
    if (resolvedChoices.isEmpty()) return null
    return McqQuestion(
        id = resolvedId,
        question = resolvedQuestion,
        choices = resolvedChoices,
        subject = subject?.trim()?.takeIf { it.isNotEmpty() },
        chapter = chapter?.trim()?.takeIf { it.isNotEmpty() },
        topic = topic?.trim()?.takeIf { it.isNotEmpty() },
        examType = examType?.trim()?.takeIf { it.isNotEmpty() },
        board = board?.trim()?.takeIf { it.isNotEmpty() },
        examYear = parseFlexibleInt(examYear),
        tags = tags.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    )
}

fun McqQuestionsResponseDto.toDomain(): McqQuestionsPage = McqQuestionsPage(
    questions = questions.orEmpty().mapNotNull { it.toDomainOrNull() },
    nextAfter = parseFlexibleId(nextAfter)
)

fun McqAnswerResponseDto.toDomain(): McqAnswerFeedback = McqAnswerFeedback(
    correct = correct,
    correctIndex = correctIndex,
    explanation = explanation?.trim()?.takeIf { it.isNotEmpty() }
)
