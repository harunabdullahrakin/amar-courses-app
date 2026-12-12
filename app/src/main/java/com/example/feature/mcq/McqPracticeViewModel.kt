package com.example.feature.mcq

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.model.McqAnswerFeedback
import com.example.domain.model.McqFilterSelection
import com.example.domain.model.McqQuestion
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.McqRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class McqScreenMode {
    CATALOG,
    PRACTICE,
    SUMMARY
}

data class McqAttemptRecord(
    val question: McqQuestion,
    val selectedChoiceIndex: Int,
    val feedback: McqAnswerFeedback
)

data class McqPracticeUiState(
    val mode: McqScreenMode = McqScreenMode.CATALOG,
    val isAuthenticated: Boolean = true,
    val isLoadingCatalog: Boolean = true,
    val isLoadingChapters: Boolean = false,
    val isLoadingTopics: Boolean = false,
    val isLoadingQuestions: Boolean = false,
    val isLoadingMoreQuestions: Boolean = false,
    val isSubmittingAnswer: Boolean = false,
    val isBankEmpty: Boolean = false,
    val catalogError: String? = null,
    val subjects: List<String> = emptyList(),
    val chapters: List<String> = emptyList(),
    val topics: List<String> = emptyList(),
    val examTypes: List<String> = emptyList(),
    val boards: List<String> = emptyList(),
    val years: List<Int> = emptyList(),
    val tags: List<String> = emptyList(),
    val filters: McqFilterSelection = McqFilterSelection(),
    // Active practice session (kept strictly local)
    val questions: List<McqQuestion> = emptyList(),
    val nextAfter: String? = null,
    val currentIndex: Int = 0,
    val selectedChoiceIndex: Int? = null,
    val currentFeedback: McqAnswerFeedback? = null,
    val selectedChoiceByQuestionId: Map<String, Int> = emptyMap(),
    val feedbackByQuestionId: Map<String, McqAnswerFeedback> = emptyMap(),
    val submittingQuestionIds: Set<String> = emptySet(),
    val bookmarkedQuestionIds: Set<String> = emptySet(),
    val hideAnswersMode: Boolean = false,
    val submitError: String? = null,
    val questionsEmptyForFilter: Boolean = false,
    val isRetryMissedRound: Boolean = false,
    val attempts: List<McqAttemptRecord> = emptyList()
) {
    val currentQuestion: McqQuestion?
        get() = questions.getOrNull(currentIndex)

    fun selectedChoiceFor(question: McqQuestion): Int? =
        selectedChoiceByQuestionId[question.id]
            ?: if (currentQuestion?.id == question.id) selectedChoiceIndex else null

    fun feedbackFor(question: McqQuestion): McqAnswerFeedback? =
        feedbackByQuestionId[question.id]
            ?: if (currentQuestion?.id == question.id) currentFeedback else null

    val correctCount: Int
        get() = attempts.count { it.feedback.correct }

    val incorrectCount: Int
        get() = attempts.count { !it.feedback.correct }

    val missedQuestions: List<McqQuestion>
        get() = attempts.filter { !it.feedback.correct }.map { it.question }.distinctBy { it.id }

    val hasNextQuestionInCurrentPage: Boolean
        get() = currentIndex < questions.lastIndex
}

@HiltViewModel
class McqPracticeViewModel @Inject constructor(
    private val mcqRepository: McqRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(McqPracticeUiState())
    val uiState: StateFlow<McqPracticeUiState> = _uiState.asStateFlow()

    init {
        loadInitialCatalog()
    }

    fun loadInitialCatalog() {
        viewModelScope.launch {
            val signedIn = authRepository.isAuthenticated.first()
            if (!signedIn) {
                _uiState.update {
                    it.copy(
                        isAuthenticated = false,
                        isLoadingCatalog = false,
                        catalogError = null
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    isAuthenticated = true,
                    isLoadingCatalog = true,
                    catalogError = null,
                    questionsEmptyForFilter = false
                )
            }

            when (val result = mcqRepository.getCatalog()) {
                is AppResult.Success -> {
                    val catalog = result.data
                    _uiState.update {
                        it.copy(
                            isLoadingCatalog = false,
                            isBankEmpty = catalog.isEmptyBank,
                            subjects = catalog.values,
                            chapters = emptyList(),
                            topics = emptyList(),
                            examTypes = catalog.examTypes,
                            boards = catalog.boards,
                            years = catalog.years,
                            tags = catalog.tags,
                            filters = McqFilterSelection(),
                            catalogError = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingCatalog = false,
                            isAuthenticated = result.kind != ErrorKind.UNAUTHORIZED,
                            catalogError = if (result.kind == ErrorKind.UNAUTHORIZED) null else result.message
                        )
                    }
                }
            }
        }
    }

    fun selectSubject(subject: String?) {
        val normalized = subject?.takeIf { it.isNotBlank() }
        val current = _uiState.value.filters.subject
        val nextSubject = if (normalized == current) null else normalized

        _uiState.update {
            it.copy(
                filters = it.filters.copy(
                    subject = nextSubject,
                    chapter = null,
                    topic = null
                ),
                chapters = emptyList(),
                topics = emptyList(),
                questionsEmptyForFilter = false,
                catalogError = null,
                isLoadingChapters = nextSubject != null
            )
        }

        viewModelScope.launch {
            when (val result = mcqRepository.getCatalog(subject = nextSubject, chapter = null)) {
                is AppResult.Success -> {
                    val catalog = result.data
                    _uiState.update { state ->
                        if (state.filters.subject != nextSubject) return@update state
                        state.copy(
                            isLoadingChapters = false,
                            chapters = if (nextSubject != null) catalog.values else emptyList(),
                            subjects = if (nextSubject == null) catalog.values else state.subjects,
                            examTypes = catalog.examTypes,
                            boards = catalog.boards,
                            years = catalog.years,
                            tags = catalog.tags,
                            filters = state.filters.copy(
                                examType = state.filters.examType?.takeIf { it in catalog.examTypes },
                                board = state.filters.board?.takeIf { it in catalog.boards },
                                year = state.filters.year?.takeIf { it in catalog.years },
                                tag = state.filters.tag?.takeIf { it in catalog.tags }
                            )
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingChapters = false,
                            catalogError = result.message
                        )
                    }
                }
            }
        }
    }

    fun selectChapter(chapter: String?) {
        val activeSubject = _uiState.value.filters.subject ?: return
        val normalized = chapter?.takeIf { it.isNotBlank() }
        val nextChapter = if (normalized == _uiState.value.filters.chapter) null else normalized

        _uiState.update {
            it.copy(
                filters = it.filters.copy(
                    chapter = nextChapter,
                    topic = null
                ),
                topics = emptyList(),
                questionsEmptyForFilter = false,
                catalogError = null,
                isLoadingTopics = nextChapter != null
            )
        }

        viewModelScope.launch {
            when (val result = mcqRepository.getCatalog(subject = activeSubject, chapter = nextChapter)) {
                is AppResult.Success -> {
                    val catalog = result.data
                    _uiState.update { state ->
                        if (state.filters.subject != activeSubject || state.filters.chapter != nextChapter) {
                            return@update state
                        }
                        state.copy(
                            isLoadingTopics = false,
                            topics = if (nextChapter != null) catalog.values else emptyList(),
                            examTypes = catalog.examTypes,
                            boards = catalog.boards,
                            years = catalog.years,
                            tags = catalog.tags,
                            filters = state.filters.copy(
                                examType = state.filters.examType?.takeIf { it in catalog.examTypes },
                                board = state.filters.board?.takeIf { it in catalog.boards },
                                year = state.filters.year?.takeIf { it in catalog.years },
                                tag = state.filters.tag?.takeIf { it in catalog.tags }
                            )
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingTopics = false,
                            catalogError = result.message
                        )
                    }
                }
            }
        }
    }

    fun selectTopic(topic: String?) {
        val next = if (topic == _uiState.value.filters.topic) null else topic
        _uiState.update {
            it.copy(
                filters = it.filters.copy(topic = next),
                questionsEmptyForFilter = false
            )
        }
    }

    fun toggleExamType(examType: String) {
        val next = if (_uiState.value.filters.examType == examType) null else examType
        _uiState.update {
            it.copy(
                filters = it.filters.copy(examType = next),
                questionsEmptyForFilter = false
            )
        }
    }

    fun toggleBoard(board: String) {
        val next = if (_uiState.value.filters.board == board) null else board
        _uiState.update {
            it.copy(
                filters = it.filters.copy(board = next),
                questionsEmptyForFilter = false
            )
        }
    }

    fun toggleYear(year: Int) {
        val next = if (_uiState.value.filters.year == year) null else year
        _uiState.update {
            it.copy(
                filters = it.filters.copy(year = next),
                questionsEmptyForFilter = false
            )
        }
    }

    fun toggleTag(tag: String) {
        val next = if (_uiState.value.filters.tag == tag) null else tag
        _uiState.update {
            it.copy(
                filters = it.filters.copy(tag = next),
                questionsEmptyForFilter = false
            )
        }
    }

    fun clearAllFilters() {
        loadInitialCatalog()
    }

    fun startPractice(limit: Int = DEFAULT_PAGE_LIMIT) {
        val activeFilters = _uiState.value.filters
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingQuestions = true,
                    catalogError = null,
                    questionsEmptyForFilter = false,
                    submitError = null
                )
            }
            when (val result = mcqRepository.getQuestions(filters = activeFilters, limit = limit, after = null)) {
                is AppResult.Success -> {
                    val page = result.data
                    if (page.questions.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                isLoadingQuestions = false,
                                questions = emptyList(),
                                nextAfter = null,
                                questionsEmptyForFilter = true
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                mode = McqScreenMode.PRACTICE,
                                isLoadingQuestions = false,
                                questions = page.questions,
                                nextAfter = page.nextAfter,
                                currentIndex = 0,
                                selectedChoiceIndex = null,
                                currentFeedback = null,
                                selectedChoiceByQuestionId = emptyMap(),
                                feedbackByQuestionId = emptyMap(),
                                submittingQuestionIds = emptySet(),
                                hideAnswersMode = false,
                                submitError = null,
                                questionsEmptyForFilter = false,
                                isRetryMissedRound = false,
                                attempts = emptyList()
                            )
                        }
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingQuestions = false,
                            isAuthenticated = result.kind != ErrorKind.UNAUTHORIZED,
                            catalogError = result.message
                        )
                    }
                }
            }
        }
    }

    fun selectChoice(index: Int) {
        val state = _uiState.value
        if (state.currentFeedback != null || state.isSubmittingAnswer) return
        val question = state.currentQuestion ?: return
        if (index !in question.choices.indices) return
        _uiState.update {
            it.copy(
                selectedChoiceIndex = index,
                selectedChoiceByQuestionId = it.selectedChoiceByQuestionId + (question.id to index),
                submitError = null
            )
        }
    }

    fun submitCurrentAnswer() {
        val state = _uiState.value
        val question = state.currentQuestion ?: return
        val choiceIndex = state.selectedChoiceIndex ?: return
        if (state.currentFeedback != null || state.isSubmittingAnswer) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmittingAnswer = true,
                    submittingQuestionIds = it.submittingQuestionIds + question.id,
                    submitError = null
                )
            }
            when (val result = mcqRepository.submitAnswer(questionId = question.id, choiceIndex = choiceIndex)) {
                is AppResult.Success -> {
                    val feedback = result.data
                    val record = McqAttemptRecord(
                        question = question,
                        selectedChoiceIndex = choiceIndex,
                        feedback = feedback
                    )
                    _uiState.update { s ->
                        val updatedAttempts = s.attempts.filterNot { it.question.id == question.id } + record
                        s.copy(
                            isSubmittingAnswer = false,
                            submittingQuestionIds = s.submittingQuestionIds - question.id,
                            currentFeedback = feedback,
                            feedbackByQuestionId = s.feedbackByQuestionId + (question.id to feedback),
                            attempts = updatedAttempts,
                            submitError = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isSubmittingAnswer = false,
                            submittingQuestionIds = it.submittingQuestionIds - question.id,
                            submitError = result.message
                        )
                    }
                }
            }
        }
    }

    fun answerQuestion(questionId: String, choiceIndex: Int) {
        val state = _uiState.value
        val question = state.questions.firstOrNull { it.id == questionId } ?: return
        if (questionId in state.feedbackByQuestionId || questionId in state.submittingQuestionIds) return
        if (choiceIndex !in question.choices.indices) return

        val isCurrent = state.currentQuestion?.id == questionId
        _uiState.update {
            it.copy(
                selectedChoiceByQuestionId = it.selectedChoiceByQuestionId + (questionId to choiceIndex),
                submittingQuestionIds = it.submittingQuestionIds + questionId,
                selectedChoiceIndex = if (isCurrent) choiceIndex else it.selectedChoiceIndex,
                submitError = null
            )
        }

        viewModelScope.launch {
            when (val result = mcqRepository.submitAnswer(questionId = questionId, choiceIndex = choiceIndex)) {
                is AppResult.Success -> {
                    val feedback = result.data
                    val record = McqAttemptRecord(
                        question = question,
                        selectedChoiceIndex = choiceIndex,
                        feedback = feedback
                    )
                    _uiState.update { s ->
                        val updatedAttempts = s.attempts.filterNot { it.question.id == questionId } + record
                        val currentMatch = s.currentQuestion?.id == questionId
                        s.copy(
                            submittingQuestionIds = s.submittingQuestionIds - questionId,
                            feedbackByQuestionId = s.feedbackByQuestionId + (questionId to feedback),
                            currentFeedback = if (currentMatch) feedback else s.currentFeedback,
                            attempts = updatedAttempts,
                            submitError = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            submittingQuestionIds = it.submittingQuestionIds - questionId,
                            submitError = result.message
                        )
                    }
                }
            }
        }
    }

    fun toggleBookmarkQuestion(questionId: String) {
        _uiState.update { state ->
            val updated = if (questionId in state.bookmarkedQuestionIds) {
                state.bookmarkedQuestionIds - questionId
            } else {
                state.bookmarkedQuestionIds + questionId
            }
            state.copy(bookmarkedQuestionIds = updated)
        }
    }

    fun toggleHideAnswers() {
        _uiState.update { it.copy(hideAnswersMode = !it.hideAnswersMode) }
    }

    fun openSummary() {
        _uiState.update { it.copy(mode = McqScreenMode.SUMMARY, submitError = null) }
    }

    fun nextQuestionOrSummary() {
        val state = _uiState.value
        if (state.hasNextQuestionInCurrentPage) {
            _uiState.update {
                it.copy(
                    currentIndex = it.currentIndex + 1,
                    selectedChoiceIndex = null,
                    currentFeedback = null,
                    submitError = null
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    mode = McqScreenMode.SUMMARY,
                    selectedChoiceIndex = null,
                    currentFeedback = null,
                    submitError = null
                )
            }
        }
    }

    fun loadNextPageAndContinue(limit: Int = DEFAULT_PAGE_LIMIT) {
        val state = _uiState.value
        val cursor = state.nextAfter ?: return
        if (state.isLoadingMoreQuestions) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMoreQuestions = true, submitError = null) }
            when (val result = mcqRepository.getQuestions(filters = state.filters, limit = limit, after = cursor)) {
                is AppResult.Success -> {
                    val page = result.data
                    if (page.questions.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                isLoadingMoreQuestions = false,
                                nextAfter = null,
                                mode = McqScreenMode.SUMMARY
                            )
                        }
                    } else {
                        val existingIds = state.questions.map { it.id }.toSet()
                        val appended = page.questions.filterNot { it.id in existingIds }
                        if (appended.isEmpty()) {
                            _uiState.update {
                                it.copy(
                                    isLoadingMoreQuestions = false,
                                    nextAfter = page.nextAfter,
                                    mode = McqScreenMode.SUMMARY
                                )
                            }
                        } else {
                            val nextStartIdx = state.questions.size
                            _uiState.update {
                                it.copy(
                                    mode = McqScreenMode.PRACTICE,
                                    isLoadingMoreQuestions = false,
                                    questions = it.questions + appended,
                                    nextAfter = page.nextAfter,
                                    currentIndex = nextStartIdx,
                                    selectedChoiceIndex = null,
                                    currentFeedback = null,
                                    isRetryMissedRound = false
                                )
                            }
                        }
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingMoreQuestions = false,
                            submitError = result.message
                        )
                    }
                }
            }
        }
    }

    fun retryMissedQuestions() {
        val missed = _uiState.value.missedQuestions
        if (missed.isEmpty()) return
        _uiState.update {
            it.copy(
                mode = McqScreenMode.PRACTICE,
                questions = missed,
                currentIndex = 0,
                selectedChoiceIndex = null,
                currentFeedback = null,
                selectedChoiceByQuestionId = emptyMap(),
                feedbackByQuestionId = emptyMap(),
                submittingQuestionIds = emptySet(),
                hideAnswersMode = false,
                submitError = null,
                isRetryMissedRound = true,
                attempts = emptyList()
            )
        }
    }

    fun returnToCatalog() {
        _uiState.update {
            it.copy(
                mode = McqScreenMode.CATALOG,
                selectedChoiceIndex = null,
                currentFeedback = null,
                submitError = null
            )
        }
    }

    companion object {
        const val DEFAULT_PAGE_LIMIT = 10
    }
}
