package com.example

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.example.core.common.AppResult
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.data.model.McqAnswerRequestDto
import com.example.data.model.McqAnswerResponseDto
import com.example.data.model.McqCatalogResponseDto
import com.example.data.model.McqQuestionsResponseDto
import com.example.data.model.toDomain
import com.example.domain.model.AuthSession
import com.example.domain.model.McqAnswerFeedback
import com.example.domain.model.McqCatalog
import com.example.domain.model.McqFilterSelection
import com.example.domain.model.McqQuestion
import com.example.domain.model.McqQuestionsPage
import com.example.domain.model.User
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.McqRepository
import com.example.feature.mcq.McqAttemptRecord
import com.example.feature.mcq.McqPracticeContent
import com.example.feature.mcq.McqPracticeUiState
import com.example.feature.mcq.McqPracticeViewModel
import com.example.feature.mcq.McqScreenMode
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class McqPracticeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun moshiDtos_parseCatalogQuestionsAndZeroBasedAnswerContract() {
        val catalogJson = """
            {
              "success": true,
              "level": "subject",
              "values": ["Physics", "পদার্থবিজ্ঞান"],
              "exam_types": ["BUET", "Medical", "Board"],
              "boards": ["Dhaka", "Rajshahi"],
              "years": [2024, 2023],
              "tags": ["high-yield", "vector"]
            }
        """.trimIndent()
        val catalog = moshi.adapter(McqCatalogResponseDto::class.java).fromJson(catalogJson)!!.toDomain()
        assertEquals("subject", catalog.level)
        assertEquals(listOf("Physics", "পদার্থবিজ্ঞান"), catalog.values)
        assertEquals(listOf("BUET", "Medical", "Board"), catalog.examTypes)
        assertEquals(listOf("Dhaka", "Rajshahi"), catalog.boards)
        assertEquals(listOf(2024, 2023), catalog.years)
        assertEquals(listOf("high-yield", "vector"), catalog.tags)

        val questionsJson = """
            {
              "success": true,
              "questions": [
                {
                  "id": "q-101",
                  "question": "নিউটনের দ্বিতীয় সূত্র কোনটি?",
                  "choices": ["F = ma", "E = mc^2", "V = IR", "PV = nRT"],
                  "subject": "Physics",
                  "chapter": "Mechanics",
                  "topic": "Newton Laws",
                  "exam_type": "Board",
                  "board": "Dhaka",
                  "exam_year": 2024,
                  "tags": ["formula"]
                }
              ],
              "next_after": "cursor_page_2"
            }
        """.trimIndent()
        val page = moshi.adapter(McqQuestionsResponseDto::class.java).fromJson(questionsJson)!!.toDomain()
        assertEquals(1, page.questions.size)
        assertEquals("q-101", page.questions.first().id)
        assertEquals(2024, page.questions.first().examYear)
        assertEquals("cursor_page_2", page.nextAfter)

        val answerReqJson = moshi.adapter(McqAnswerRequestDto::class.java)
            .toJson(McqAnswerRequestDto(choiceIndex = 0))
        assertTrue(answerReqJson.contains("\"choice_index\":0"))

        val answerResJson = """
            {
              "success": true,
              "correct": true,
              "correct_index": 0,
              "explanation": "Force equals mass times acceleration (F = ma)."
            }
        """.trimIndent()
        val feedback = moshi.adapter(McqAnswerResponseDto::class.java).fromJson(answerResJson)!!.toDomain()
        assertTrue(feedback.correct)
        assertEquals(0, feedback.correctIndex)
        assertEquals("Force equals mass times acceleration (F = ma).", feedback.explanation)
    }

    @Test
    fun cascadingSelectors_pagination_zeroBasedScoring_andRetryMissedQuestions() = runTest(testDispatcher) {
        val fakeRepo = FakeMcqRepository()
        val vm = McqPracticeViewModel(
            mcqRepository = fakeRepo,
            authRepository = FakeAuthRepository(authenticated = true)
        )
        advanceUntilIdle()

        // 1. Root catalog loads server-returned subjects & filter chips
        val rootState = vm.uiState.value
        assertFalse(rootState.isBankEmpty)
        assertEquals(listOf("Physics", "Chemistry"), rootState.subjects)
        assertEquals(listOf("BUET", "Medical", "Board"), rootState.examTypes)
        assertEquals(listOf("Dhaka", "Chattogram"), rootState.boards)
        assertEquals(listOf(2024, 2023), rootState.years)

        // 2. Selecting Subject cascades into Chapters; selecting Chapter cascades into Topics
        vm.selectSubject("Physics")
        advanceUntilIdle()
        assertEquals("Physics", vm.uiState.value.filters.subject)
        assertEquals(listOf("Vector", "Dynamics"), vm.uiState.value.chapters)
        assertTrue(vm.uiState.value.topics.isEmpty())

        vm.selectChapter("Vector")
        advanceUntilIdle()
        assertEquals("Vector", vm.uiState.value.filters.chapter)
        assertEquals(listOf("Dot Product", "Cross Product"), vm.uiState.value.topics)

        vm.selectTopic("Dot Product")
        vm.toggleExamType("BUET")
        vm.toggleBoard("Dhaka")
        vm.toggleYear(2024)
        vm.toggleTag("high-yield")

        // 3. Start practice -> fetches page 1 with filters and next_after cursor
        vm.startPractice()
        advanceUntilIdle()
        assertEquals(McqScreenMode.PRACTICE, vm.uiState.value.mode)
        assertEquals(2, vm.uiState.value.questions.size)
        assertEquals("cursor_2", vm.uiState.value.nextAfter)
        assertEquals("q1", vm.uiState.value.currentQuestion?.id)

        // Answer Q1 correctly (zero-based index 0)
        vm.selectChoice(0)
        vm.submitCurrentAnswer()
        advanceUntilIdle()
        assertEquals(0, fakeRepo.submittedAnswers.last().second)
        assertTrue(vm.uiState.value.currentFeedback?.correct == true)
        assertNotNull(vm.uiState.value.currentFeedback?.explanation)

        // Move to Q2 and answer incorrectly (index 2, correct is 1)
        vm.nextQuestionOrSummary()
        assertEquals("q2", vm.uiState.value.currentQuestion?.id)
        vm.selectChoice(2)
        vm.submitCurrentAnswer()
        advanceUntilIdle()
        assertEquals(2, fakeRepo.submittedAnswers.last().second)
        assertFalse(vm.uiState.value.currentFeedback?.correct == true)
        assertEquals(1, vm.uiState.value.currentFeedback?.correctIndex)

        // Finish page -> local session summary shows 1 correct, 1 incorrect
        vm.nextQuestionOrSummary()
        val summary = vm.uiState.value
        assertEquals(McqScreenMode.SUMMARY, summary.mode)
        assertEquals(1, summary.correctCount)
        assertEquals(1, summary.incorrectCount)
        assertEquals(listOf("q2"), summary.missedQuestions.map { it.id })

        // 4. Retry missed questions -> runs local round with ONLY q2
        vm.retryMissedQuestions()
        assertEquals(McqScreenMode.PRACTICE, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.isRetryMissedRound)
        assertEquals(listOf("q2"), vm.uiState.value.questions.map { it.id })

        // 5. Pagination: Load next page sends next_after as after
        vm.returnToCatalog()
        vm.startPractice()
        advanceUntilIdle()
        vm.loadNextPageAndContinue()
        advanceUntilIdle()
        assertEquals("cursor_2", fakeRepo.lastAfterParam)
        assertEquals("q3", vm.uiState.value.questions.last().id)
        assertNull(vm.uiState.value.nextAfter)
    }

    @Test
    fun emptyBankAndEmptyFilter_showDistinctEmptyStates() = runTest(testDispatcher) {
        val emptyBankRepo = FakeMcqRepository(emptyBank = true)
        val vmEmpty = McqPracticeViewModel(emptyBankRepo, FakeAuthRepository(authenticated = true))
        advanceUntilIdle()
        assertTrue(vmEmpty.uiState.value.isBankEmpty)

        val emptyFilterRepo = FakeMcqRepository(emptyQuestionsForFilter = true)
        val vmFiltered = McqPracticeViewModel(emptyFilterRepo, FakeAuthRepository(authenticated = true))
        advanceUntilIdle()
        vmFiltered.selectSubject("Physics")
        advanceUntilIdle()
        vmFiltered.startPractice()
        advanceUntilIdle()
        assertTrue(vmFiltered.uiState.value.questionsEmptyForFilter)
        assertEquals(McqScreenMode.CATALOG, vmFiltered.uiState.value.mode)
    }

    @Test
    fun mcqPracticeUi_rendersBanglaEnglishQuestionAccessibleChoicesFeedbackAndSummary() {
        val sampleQuestion = McqQuestion(
            id = "q-bn-1",
            question = "দুটি ভেক্টর লম্ব হলে তাদের ডট গুণফল কত? (Dot product of perpendicular vectors)",
            choices = listOf("0 (শূন্য)", "1 (এক)", "-1", "∞"),
            subject = "Physics",
            chapter = "Vector",
            topic = "Dot Product",
            examType = "BUET",
            board = "Dhaka",
            examYear = 2024,
            tags = listOf("vector")
        )
        val feedback = McqAnswerFeedback(
            correct = false,
            correctIndex = 0,
            explanation = "cos 90° = 0 হওয়ায় A·B = |A||B|cos 90° = 0।"
        )

        var selectedChoice = -1
        var submitted = false

        composeTestRule.setContent {
            AmarCoursesTheme {
                McqPracticeContent(
                    uiState = McqPracticeUiState(
                        mode = McqScreenMode.PRACTICE,
                        isAuthenticated = true,
                        isLoadingCatalog = false,
                        questions = listOf(sampleQuestion),
                        currentIndex = 0,
                        selectedChoiceIndex = 1,
                        currentFeedback = feedback
                    ),
                    onNavigateBack = {},
                    onSignInClick = {},
                    onRetryCatalog = {},
                    onSelectSubject = {},
                    onSelectChapter = {},
                    onSelectTopic = {},
                    onToggleExamType = {},
                    onToggleBoard = {},
                    onToggleYear = {},
                    onToggleTag = {},
                    onClearFilters = {},
                    onStartPractice = {},
                    onSelectChoice = { selectedChoice = it },
                    onSubmitAnswer = { submitted = true },
                    onNextQuestion = {},
                    onLoadNextPage = {},
                    onRetryMissed = {},
                    onReturnToCatalog = {}
                )
            }
        }

        composeTestRule.onNodeWithText("দুটি ভেক্টর লম্ব হলে তাদের ডট গুণফল কত? (Dot product of perpendicular vectors)")
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("mcq_choice_0")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("mcq_practice_container")
            .performScrollToNode(hasTestTag("mcq_feedback_card"))
        composeTestRule.onNodeWithTag("mcq_feedback_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("cos 90° = 0 হওয়ায় A·B = |A||B|cos 90° = 0।").assertIsDisplayed()
    }

    @Test
    fun mcqSummaryUi_displaysTotalsAndTriggersRetryMissed() {
        val q1 = McqQuestion("q1", "Q1", listOf("A", "B"), "Physics", "Ch1", "T1", "Board", "Dhaka", 2024, emptyList())
        val q2 = McqQuestion("q2", "Q2", listOf("A", "B"), "Physics", "Ch1", "T1", "Board", "Dhaka", 2024, emptyList())
        var retryClicked = false

        composeTestRule.setContent {
            AmarCoursesTheme {
                McqPracticeContent(
                    uiState = McqPracticeUiState(
                        mode = McqScreenMode.SUMMARY,
                        isAuthenticated = true,
                        isLoadingCatalog = false,
                        questions = listOf(q1, q2),
                        attempts = listOf(
                            McqAttemptRecord(q1, 0, McqAnswerFeedback(true, 0, "Good")),
                            McqAttemptRecord(q2, 1, McqAnswerFeedback(false, 0, "Check formula"))
                        )
                    ),
                    onNavigateBack = {},
                    onSignInClick = {},
                    onRetryCatalog = {},
                    onSelectSubject = {},
                    onSelectChapter = {},
                    onSelectTopic = {},
                    onToggleExamType = {},
                    onToggleBoard = {},
                    onToggleYear = {},
                    onToggleTag = {},
                    onClearFilters = {},
                    onStartPractice = {},
                    onSelectChoice = {},
                    onSubmitAnswer = {},
                    onNextQuestion = {},
                    onLoadNextPage = {},
                    onRetryMissed = { retryClicked = true },
                    onReturnToCatalog = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("mcq_retry_missed_button").assertIsDisplayed().performClick()
        assertTrue(retryClicked)
    }

    @Test
    fun mcqStackedSheet_rendersBanglaOptionLettersCollapsibleExplanationAndInstantAnswer() = runTest(testDispatcher) {
        val fakeRepo = FakeMcqRepository()
        val vm = McqPracticeViewModel(
            mcqRepository = fakeRepo,
            authRepository = FakeAuthRepository(authenticated = true)
        )
        advanceUntilIdle()
        vm.startPractice()
        advanceUntilIdle()

        // Tapping choice on Q2 immediately scores Q2 in the stacked sheet
        vm.answerQuestion("q2", 1)
        advanceUntilIdle()
        val feedback = vm.uiState.value.feedbackFor(vm.uiState.value.questions[1])
        assertNotNull(feedback)
        assertTrue(feedback!!.correct)

        val bnQuestion1 = McqQuestion(
            id = "bn-1",
            question = "সংলাপ ও গল্প বলার ছন্দে রচিত কোনটি?",
            choices = listOf("প্রত্যাবর্তনের লজ্জা", "সুচেতনা", "সোনার তরী", "তাহারেই পড়ে মনে"),
            subject = "বাংলা",
            chapter = "পদ্য",
            topic = null,
            examType = null,
            board = null,
            examYear = null,
            tags = emptyList()
        )
        val bnFeedback = McqAnswerFeedback(
            correct = false,
            correctIndex = 0,
            explanation = "'প্রত্যাবর্তনের লজ্জা' কবিতাটি আল মাহমুদের 'সোনালি কাবিন' কাব্যগ্রন্থ থেকে সংকলিত হয়েছে।"
        )

        var hideToggled = false
        composeTestRule.setContent {
            AmarCoursesTheme {
                McqPracticeContent(
                    uiState = McqPracticeUiState(
                        mode = McqScreenMode.PRACTICE,
                        isAuthenticated = true,
                        isLoadingCatalog = false,
                        questions = listOf(bnQuestion1),
                        currentIndex = 0,
                        selectedChoiceByQuestionId = mapOf("bn-1" to 2),
                        feedbackByQuestionId = mapOf("bn-1" to bnFeedback)
                    ),
                    onNavigateBack = {},
                    onSignInClick = {},
                    onRetryCatalog = {},
                    onSelectSubject = {},
                    onSelectChapter = {},
                    onSelectTopic = {},
                    onToggleExamType = {},
                    onToggleBoard = {},
                    onToggleYear = {},
                    onToggleTag = {},
                    onClearFilters = {},
                    onStartPractice = {},
                    onSelectChoice = {},
                    onSubmitAnswer = {},
                    onNextQuestion = {},
                    onLoadNextPage = {},
                    onRetryMissed = {},
                    onReturnToCatalog = {},
                    onAnswerQuestion = { _, _ -> },
                    onToggleHideAnswers = { hideToggled = true }
                )
            }
        }

        // Bangla option letter badges ক, খ, গ, ঘ and explanation accordion render
        composeTestRule.onNodeWithText("ক").assertIsDisplayed()
        composeTestRule.onNodeWithText("গ").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mcq_practice_container")
            .performScrollToNode(hasTestTag("mcq_feedback_card"))
        composeTestRule.onNodeWithText("ব্যাখ্যা").assertIsDisplayed()
        composeTestRule.onNodeWithText("সঠিক উত্তর: (ক) প্রত্যাবর্তনের লজ্জা").assertIsDisplayed()

        // Collapse explanation accordion by tapping ব্যাখ্যা
        composeTestRule.onNodeWithText("ব্যাখ্যা").performClick()
        composeTestRule.onNodeWithText("সঠিক উত্তর: (ক) প্রত্যাবর্তনের লজ্জা").assertDoesNotExist()

        // Eye toggle FAB triggers hide/reveal callback
        composeTestRule.onNodeWithTag("mcq_hide_answers_fab").assertIsDisplayed().performClick()
        assertTrue(hideToggled)
    }
}

private class FakeAuthRepository(authenticated: Boolean) : AuthRepository {
    private val userFlow = MutableStateFlow(
        if (authenticated) User("u1", "Student", "student@amarstudy.app", "student") else null
    )
    private val authFlow = MutableStateFlow(authenticated)

    override val currentUser: Flow<User?> = userFlow
    override val isAuthenticated: Flow<Boolean> = authFlow
    override suspend fun hasStoredSession(): Boolean = authFlow.value
    override suspend fun validateSession(): AppResult<User> =
        userFlow.value?.let { AppResult.Success(it) } ?: AppResult.Error("Unauthorized")
    override suspend fun signInWithGoogle(idToken: String): AppResult<AuthSession> =
        AppResult.Error("Unused in test")
    override suspend fun logout(): AppResult<Unit> = AppResult.Success(Unit)
    override suspend fun clearLocalSession() {}
}

private class FakeMcqRepository(
    private val emptyBank: Boolean = false,
    private val emptyQuestionsForFilter: Boolean = false
) : McqRepository {

    val submittedAnswers = mutableListOf<Pair<String, Int>>()
    var lastAfterParam: String? = null

    override suspend fun getCatalog(subject: String?, chapter: String?): AppResult<McqCatalog> {
        if (emptyBank) {
            return AppResult.Success(
                McqCatalog(
                    level = "subject",
                    values = emptyList(),
                    examTypes = emptyList(),
                    boards = emptyList(),
                    years = emptyList(),
                    tags = emptyList()
                )
            )
        }
        return when {
            subject == null -> AppResult.Success(
                McqCatalog(
                    level = "subject",
                    values = listOf("Physics", "Chemistry"),
                    examTypes = listOf("BUET", "Medical", "Board"),
                    boards = listOf("Dhaka", "Chattogram"),
                    years = listOf(2024, 2023),
                    tags = listOf("high-yield", "vector")
                )
            )
            chapter == null -> AppResult.Success(
                McqCatalog(
                    level = "chapter",
                    values = listOf("Vector", "Dynamics"),
                    examTypes = listOf("BUET", "Medical", "Board"),
                    boards = listOf("Dhaka", "Chattogram"),
                    years = listOf(2024, 2023),
                    tags = listOf("high-yield", "vector")
                )
            )
            else -> AppResult.Success(
                McqCatalog(
                    level = "topic",
                    values = listOf("Dot Product", "Cross Product"),
                    examTypes = listOf("BUET", "Medical", "Board"),
                    boards = listOf("Dhaka", "Chattogram"),
                    years = listOf(2024, 2023),
                    tags = listOf("high-yield", "vector")
                )
            )
        }
    }

    override suspend fun getQuestions(
        filters: McqFilterSelection,
        limit: Int,
        after: String?
    ): AppResult<McqQuestionsPage> {
        lastAfterParam = after
        if (emptyQuestionsForFilter) {
            return AppResult.Success(McqQuestionsPage(emptyList(), null))
        }
        return if (after == null) {
            AppResult.Success(
                McqQuestionsPage(
                    questions = listOf(
                        McqQuestion(
                            id = "q1",
                            question = "Unit of Force in SI?",
                            choices = listOf("Newton", "Joule", "Watt", "Pascal"),
                            subject = "Physics",
                            chapter = "Vector",
                            topic = "Dot Product",
                            examType = "BUET",
                            board = "Dhaka",
                            examYear = 2024,
                            tags = listOf("high-yield")
                        ),
                        McqQuestion(
                            id = "q2",
                            question = "Cosine of 90 degrees is?",
                            choices = listOf("1", "0", "-1", "0.5"),
                            subject = "Physics",
                            chapter = "Vector",
                            topic = "Dot Product",
                            examType = "BUET",
                            board = "Dhaka",
                            examYear = 2024,
                            tags = listOf("high-yield")
                        )
                    ),
                    nextAfter = "cursor_2"
                )
            )
        } else {
            AppResult.Success(
                McqQuestionsPage(
                    questions = listOf(
                        McqQuestion(
                            id = "q3",
                            question = "SI unit of Work?",
                            choices = listOf("Joule", "Newton", "Tesla", "Ohm"),
                            subject = "Physics",
                            chapter = "Vector",
                            topic = "Dot Product",
                            examType = "BUET",
                            board = "Dhaka",
                            examYear = 2024,
                            tags = listOf("high-yield")
                        )
                    ),
                    nextAfter = null
                )
            )
        }
    }

    override suspend fun submitAnswer(questionId: String, choiceIndex: Int): AppResult<McqAnswerFeedback> {
        submittedAnswers += questionId to choiceIndex
        val correctIndex = when (questionId) {
            "q1" -> 0
            "q2" -> 1
            else -> 0
        }
        return AppResult.Success(
            McqAnswerFeedback(
                correct = choiceIndex == correctIndex,
                correctIndex = correctIndex,
                explanation = "Explanation for $questionId (correct index $correctIndex)."
            )
        )
    }
}
