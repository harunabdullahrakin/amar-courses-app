package com.example.data.repository

import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.core.network.safeApiCall
import com.example.data.model.McqAnswerRequestDto
import com.example.data.model.toDomain
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.McqAnswerFeedback
import com.example.domain.model.McqCatalog
import com.example.domain.model.McqFilterSelection
import com.example.domain.model.McqQuestionsPage
import com.example.domain.repository.McqRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class McqRepositoryImpl @Inject constructor(
    private val apiService: AmarCoursesApiService
) : McqRepository {

    override suspend fun getCatalog(
        subject: String?,
        chapter: String?
    ): AppResult<McqCatalog> {
        return when (
            val result = safeApiCall {
                apiService.getMcqCatalog(
                    subject = subject?.takeIf { it.isNotBlank() },
                    chapter = chapter?.takeIf { it.isNotBlank() }
                )
            }
        ) {
            is AppResult.Success -> {
                val dto = result.data
                if (!dto.success) {
                    AppResult.Error(
                        message = dto.error ?: dto.message ?: "Unable to load MCQ catalog.",
                        kind = ErrorKind.SERVER
                    )
                } else {
                    AppResult.Success(dto.toDomain())
                }
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getQuestions(
        filters: McqFilterSelection,
        limit: Int,
        after: String?
    ): AppResult<McqQuestionsPage> {
        return when (
            val result = safeApiCall {
                apiService.getMcqQuestions(
                    subject = filters.subject?.takeIf { it.isNotBlank() },
                    chapter = filters.chapter?.takeIf { it.isNotBlank() },
                    topic = filters.topic?.takeIf { it.isNotBlank() },
                    examType = filters.examType?.takeIf { it.isNotBlank() },
                    board = filters.board?.takeIf { it.isNotBlank() },
                    year = filters.year,
                    tag = filters.tag?.takeIf { it.isNotBlank() },
                    limit = limit,
                    after = after?.takeIf { it.isNotBlank() }
                )
            }
        ) {
            is AppResult.Success -> {
                val dto = result.data
                if (!dto.success) {
                    AppResult.Error(
                        message = dto.error ?: dto.message ?: "Unable to load MCQ questions.",
                        kind = ErrorKind.SERVER
                    )
                } else {
                    AppResult.Success(dto.toDomain())
                }
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun submitAnswer(
        questionId: String,
        choiceIndex: Int
    ): AppResult<McqAnswerFeedback> {
        return when (
            val result = safeApiCall {
                apiService.submitMcqAnswer(
                    questionId = questionId,
                    request = McqAnswerRequestDto(choiceIndex = choiceIndex)
                )
            }
        ) {
            is AppResult.Success -> {
                val dto = result.data
                if (!dto.success) {
                    AppResult.Error(
                        message = dto.error ?: dto.message ?: "Unable to submit answer.",
                        kind = ErrorKind.SERVER
                    )
                } else {
                    AppResult.Success(dto.toDomain())
                }
            }
            is AppResult.Error -> result
        }
    }
}
