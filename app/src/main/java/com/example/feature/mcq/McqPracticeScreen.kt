package com.example.feature.mcq

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.OutlinedFlag
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.designsystem.components.ErrorStateView
import com.example.core.designsystem.components.LessonRowSkeleton
import com.example.core.designsystem.theme.Emerald400
import com.example.core.designsystem.theme.Emerald50
import com.example.core.designsystem.theme.Emerald600
import com.example.core.designsystem.theme.Emerald700
import com.example.core.designsystem.theme.McqCorrectSolid
import com.example.core.designsystem.theme.McqExplanationBgDark
import com.example.core.designsystem.theme.McqExplanationBgLight
import com.example.core.designsystem.theme.McqNeutralDark
import com.example.core.designsystem.theme.McqNeutralLight
import com.example.core.designsystem.theme.McqWrongBgDark
import com.example.core.designsystem.theme.McqWrongBgLight
import com.example.core.designsystem.theme.McqWrongSolid
import com.example.core.designsystem.theme.Rose400
import com.example.core.designsystem.theme.Rose600
import com.example.domain.model.McqAnswerFeedback
import com.example.domain.model.McqQuestion

private val BANGLA_OPTION_LETTERS = listOf("ক", "খ", "গ", "ঘ", "ঙ", "চ")

private fun containsBanglaScript(text: String): Boolean =
    text.any { it in '\u0980'..'\u09FF' }

private fun optionBadgeLabel(index: Int, useBangla: Boolean): String =
    if (useBangla) {
        BANGLA_OPTION_LETTERS.getOrElse(index) { ('A' + index).toString() }
    } else {
        ('A' + index).toString()
    }

@Composable
fun McqPracticeScreen(
    onNavigateBack: () -> Unit,
    onSignInClick: () -> Unit,
    viewModel: McqPracticeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    BackHandler(enabled = uiState.mode != McqScreenMode.CATALOG) {
        viewModel.returnToCatalog()
    }

    McqPracticeContent(
        uiState = uiState,
        onNavigateBack = {
            if (uiState.mode == McqScreenMode.CATALOG) {
                onNavigateBack()
            } else {
                viewModel.returnToCatalog()
            }
        },
        onSignInClick = onSignInClick,
        onRetryCatalog = viewModel::loadInitialCatalog,
        onSelectSubject = viewModel::selectSubject,
        onSelectChapter = viewModel::selectChapter,
        onSelectTopic = viewModel::selectTopic,
        onToggleExamType = viewModel::toggleExamType,
        onToggleBoard = viewModel::toggleBoard,
        onToggleYear = viewModel::toggleYear,
        onToggleTag = viewModel::toggleTag,
        onClearFilters = viewModel::clearAllFilters,
        onStartPractice = { viewModel.startPractice() },
        onSelectChoice = viewModel::selectChoice,
        onSubmitAnswer = viewModel::submitCurrentAnswer,
        onNextQuestion = viewModel::nextQuestionOrSummary,
        onLoadNextPage = { viewModel.loadNextPageAndContinue() },
        onRetryMissed = viewModel::retryMissedQuestions,
        onReturnToCatalog = viewModel::returnToCatalog,
        onAnswerQuestion = viewModel::answerQuestion,
        onToggleBookmarkQuestion = viewModel::toggleBookmarkQuestion,
        onToggleHideAnswers = viewModel::toggleHideAnswers,
        onOpenSummary = viewModel::openSummary
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun McqPracticeContent(
    uiState: McqPracticeUiState,
    onNavigateBack: () -> Unit,
    onSignInClick: () -> Unit,
    onRetryCatalog: () -> Unit,
    onSelectSubject: (String?) -> Unit,
    onSelectChapter: (String?) -> Unit,
    onSelectTopic: (String?) -> Unit,
    onToggleExamType: (String) -> Unit,
    onToggleBoard: (String) -> Unit,
    onToggleYear: (Int) -> Unit,
    onToggleTag: (String) -> Unit,
    onClearFilters: () -> Unit,
    onStartPractice: () -> Unit,
    onSelectChoice: (Int) -> Unit,
    onSubmitAnswer: () -> Unit,
    onNextQuestion: () -> Unit,
    onLoadNextPage: () -> Unit,
    onRetryMissed: () -> Unit,
    onReturnToCatalog: () -> Unit,
    onAnswerQuestion: ((String, Int) -> Unit)? = null,
    onToggleBookmarkQuestion: (String) -> Unit = {},
    onToggleHideAnswers: () -> Unit = {},
    onOpenSummary: () -> Unit = {}
) {
    val topBarTitle = when (uiState.mode) {
        McqScreenMode.CATALOG -> "MCQ Practice"
        McqScreenMode.PRACTICE -> if (uiState.isRetryMissedRound) "Retry Missed MCQs" else "Practice Session"
        McqScreenMode.SUMMARY -> "Session Summary"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = topBarTitle,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("mcq_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    if (uiState.mode == McqScreenMode.CATALOG && uiState.filters.hasActiveFilters) {
                        TextButton(
                            onClick = onClearFilters,
                            modifier = Modifier.testTag("mcq_clear_filters_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FilterListOff,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Reset")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            if (uiState.mode == McqScreenMode.PRACTICE && uiState.questions.isNotEmpty()) {
                FloatingActionButton(
                    onClick = onToggleHideAnswers,
                    containerColor = Emerald700,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("mcq_hide_answers_fab")
                ) {
                    Icon(
                        imageVector = if (uiState.hideAnswersMode) {
                            Icons.Rounded.Visibility
                        } else {
                            Icons.Rounded.VisibilityOff
                        },
                        contentDescription = if (uiState.hideAnswersMode) {
                            "Show answers and explanations"
                        } else {
                            "Hide answers and explanations"
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            when {
                !uiState.isAuthenticated -> {
                    EmptyStateView(
                        icon = Icons.Rounded.Quiz,
                        title = "Sign in to practice MCQs",
                        subtitle = "MCQ Practice uses your AmarStudy account session to load questions and check answers.",
                        actionLabel = "Sign In",
                        onActionClick = onSignInClick,
                        modifier = Modifier
                            .padding(24.dp)
                            .testTag("mcq_sign_in_prompt")
                    )
                }

                uiState.mode == McqScreenMode.CATALOG -> {
                    McqCatalogView(
                        uiState = uiState,
                        onRetryCatalog = onRetryCatalog,
                        onSelectSubject = onSelectSubject,
                        onSelectChapter = onSelectChapter,
                        onSelectTopic = onSelectTopic,
                        onToggleExamType = onToggleExamType,
                        onToggleBoard = onToggleBoard,
                        onToggleYear = onToggleYear,
                        onToggleTag = onToggleTag,
                        onClearFilters = onClearFilters,
                        onStartPractice = onStartPractice
                    )
                }

                uiState.mode == McqScreenMode.PRACTICE -> {
                    McqActiveQuestionView(
                        uiState = uiState,
                        onSelectChoice = onSelectChoice,
                        onSubmitAnswer = onSubmitAnswer,
                        onNextQuestion = onNextQuestion,
                        onLoadNextPage = onLoadNextPage,
                        onAnswerQuestion = onAnswerQuestion,
                        onToggleBookmarkQuestion = onToggleBookmarkQuestion,
                        onOpenSummary = onOpenSummary
                    )
                }

                uiState.mode == McqScreenMode.SUMMARY -> {
                    McqSessionSummaryView(
                        uiState = uiState,
                        onRetryMissed = onRetryMissed,
                        onLoadNextPage = onLoadNextPage,
                        onReturnToCatalog = onReturnToCatalog
                    )
                }
            }
        }
    }
}

@Composable
private fun McqCatalogView(
    uiState: McqPracticeUiState,
    onRetryCatalog: () -> Unit,
    onSelectSubject: (String?) -> Unit,
    onSelectChapter: (String?) -> Unit,
    onSelectTopic: (String?) -> Unit,
    onToggleExamType: (String) -> Unit,
    onToggleBoard: (String) -> Unit,
    onToggleYear: (Int) -> Unit,
    onToggleTag: (String) -> Unit,
    onClearFilters: () -> Unit,
    onStartPractice: () -> Unit
) {
    when {
        uiState.isLoadingCatalog -> {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                repeat(4) { LessonRowSkeleton() }
            }
        }

        uiState.catalogError != null && uiState.subjects.isEmpty() -> {
            ErrorStateView(
                message = uiState.catalogError,
                onRetry = onRetryCatalog,
                modifier = Modifier
                    .padding(24.dp)
                    .testTag("mcq_catalog_error")
            )
        }

        uiState.isBankEmpty -> {
            EmptyStateView(
                icon = Icons.Rounded.Quiz,
                title = "No MCQ questions published yet",
                subtitle = "The question bank is currently empty. Check back soon or tap Refresh once questions are added.",
                actionLabel = "Refresh",
                onActionClick = onRetryCatalog,
                modifier = Modifier
                    .padding(24.dp)
                    .testTag("mcq_bank_empty_state")
            )
        }

        else -> {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .testTag("mcq_catalog_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header card
                item(key = "mcq_intro") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(46.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.School,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Subject → Chapter → Topic",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "Filter by syllabus, exam type, board, year, or tags and get instant server-scored explanations.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Inline catalog error banner (if partial)
                if (uiState.catalogError != null) {
                    item(key = "mcq_inline_err") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = uiState.catalogError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            )
                        }
                    }
                }

                // Step 1: Subject selector
                if (uiState.subjects.isNotEmpty()) {
                    item(key = "subject_selector") {
                        CascadingFilterSection(
                            title = "1. Subject",
                            values = uiState.subjects,
                            selectedValue = uiState.filters.subject,
                            isLoading = false,
                            tagPrefix = "mcq_subject",
                            onSelect = onSelectSubject
                        )
                    }
                }

                // Step 2: Chapter selector (cascades after Subject)
                if (uiState.filters.subject != null) {
                    item(key = "chapter_selector") {
                        CascadingFilterSection(
                            title = "2. Chapter (${uiState.filters.subject})",
                            values = uiState.chapters,
                            selectedValue = uiState.filters.chapter,
                            isLoading = uiState.isLoadingChapters,
                            tagPrefix = "mcq_chapter",
                            emptyHint = "No chapters listed for this subject.",
                            onSelect = onSelectChapter
                        )
                    }
                }

                // Step 3: Topic selector (cascades after Subject + Chapter)
                if (uiState.filters.chapter != null) {
                    item(key = "topic_selector") {
                        CascadingFilterSection(
                            title = "3. Topic (${uiState.filters.chapter})",
                            values = uiState.topics,
                            selectedValue = uiState.filters.topic,
                            isLoading = uiState.isLoadingTopics,
                            tagPrefix = "mcq_topic",
                            emptyHint = "No topics listed for this chapter.",
                            onSelect = onSelectTopic
                        )
                    }
                }

                // Server-driven filter chips: Exam Types (e.g., BUET, Medical, Board)
                if (uiState.examTypes.isNotEmpty()) {
                    item(key = "exam_types_chips") {
                        ChipFilterRow(
                            title = "Exam Type",
                            items = uiState.examTypes,
                            selectedItem = uiState.filters.examType,
                            tagPrefix = "mcq_exam_type",
                            onToggle = onToggleExamType
                        )
                    }
                }

                // Server-driven filter chips: Boards
                if (uiState.boards.isNotEmpty()) {
                    item(key = "boards_chips") {
                        ChipFilterRow(
                            title = "Board",
                            items = uiState.boards,
                            selectedItem = uiState.filters.board,
                            tagPrefix = "mcq_board",
                            onToggle = onToggleBoard
                        )
                    }
                }

                // Server-driven filter chips: Years
                if (uiState.years.isNotEmpty()) {
                    item(key = "years_chips") {
                        ChipFilterRow(
                            title = "Year",
                            items = uiState.years.map { it.toString() },
                            selectedItem = uiState.filters.year?.toString(),
                            tagPrefix = "mcq_year",
                            onToggle = { yearStr -> yearStr.toIntOrNull()?.let(onToggleYear) }
                        )
                    }
                }

                // Server-driven filter chips: Tags
                if (uiState.tags.isNotEmpty()) {
                    item(key = "tags_chips") {
                        ChipFilterRow(
                            title = "Tags",
                            items = uiState.tags,
                            selectedItem = uiState.filters.tag,
                            tagPrefix = "mcq_tag",
                            onToggle = onToggleTag
                        )
                    }
                }

                // Empty state when a specific filter combination has no questions
                if (uiState.questionsEmptyForFilter) {
                    item(key = "filter_empty_state") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.testTag("mcq_filter_empty_state")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Quiz,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(30.dp)
                                )
                                Text(
                                    text = "No questions match these filters",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "Try broadening your subject, chapter, exam type, board, year, or tag filters.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (uiState.filters.hasActiveFilters) {
                                    TextButton(onClick = onClearFilters) {
                                        Text("Clear all filters")
                                    }
                                }
                            }
                        }
                    }
                }

                // Start Practice CTA
                item(key = "start_practice_cta") {
                    Button(
                        onClick = onStartPractice,
                        enabled = !uiState.isLoadingQuestions,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("mcq_start_practice_button")
                    ) {
                        if (uiState.isLoadingQuestions) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Loading questions…")
                        } else {
                            Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Start Practice",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CascadingFilterSection(
    title: String,
    values: List<String>,
    selectedValue: String?,
    isLoading: Boolean,
    tagPrefix: String,
    emptyHint: String? = null,
    onSelect: (String?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        when {
            isLoading -> {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                )
            }
            values.isEmpty() && emptyHint != null -> {
                Text(
                    text = emptyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(values, key = { it }) { item ->
                        val isSelected = selectedValue == item
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelect(item) },
                            label = { Text(item) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("${tagPrefix}_$item")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChipFilterRow(
    title: String,
    items: List<String>,
    selectedItem: String?,
    tagPrefix: String,
    onToggle: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it }) { value ->
                val isSelected = selectedItem == value
                FilterChip(
                    selected = isSelected,
                    onClick = { onToggle(value) },
                    label = { Text(value) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("${tagPrefix}_$value")
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun McqActiveQuestionView(
    uiState: McqPracticeUiState,
    onSelectChoice: (Int) -> Unit,
    onSubmitAnswer: () -> Unit,
    onNextQuestion: () -> Unit,
    onLoadNextPage: () -> Unit,
    onAnswerQuestion: ((String, Int) -> Unit)? = null,
    onToggleBookmarkQuestion: (String) -> Unit = {},
    onOpenSummary: () -> Unit = {}
) {
    if (uiState.questions.isEmpty()) return
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val sheetBg = if (isDark) MaterialTheme.colorScheme.background else Color.White
    val totalInBatch = uiState.questions.size.coerceAtLeast(1)
    val answeredCount = uiState.questions.count { uiState.feedbackFor(it) != null }
    val progress = (answeredCount.coerceAtLeast(1)).toFloat() / totalInBatch.toFloat()

    LazyColumn(
        modifier = Modifier
            .widthIn(max = 680.dp)
            .fillMaxSize()
            .background(sheetBg)
            .testTag("mcq_practice_container"),
        contentPadding = PaddingValues(bottom = 96.dp)
    ) {
        // Compact Top Score & Progress Strip
        item(key = "progress_bar") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$answeredCount / $totalInBatch answered",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("mcq_progress_label")
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "✓ ${uiState.correctCount}  ·  ✗ ${uiState.incorrectCount}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("mcq_live_score")
                        )
                        if (uiState.attempts.isNotEmpty()) {
                            TextButton(
                                onClick = onOpenSummary,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Summary")
                            }
                        }
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = Emerald600,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }

        // Stacked Question Sheet (1., 2., 3. ... matching reference screenshots 2 & 3)
        itemsIndexed(uiState.questions, key = { _, q -> q.id }) { qIdx, question ->
            val isPrimaryActive = qIdx == uiState.currentIndex
            val selectedIdx = uiState.selectedChoiceFor(question)
            val rawFeedback = uiState.feedbackFor(question)
            val displayFeedback = if (uiState.hideAnswersMode) null else rawFeedback
            val isSubmitting = (question.id in uiState.submittingQuestionIds) ||
                (isPrimaryActive && uiState.isSubmittingAnswer)
            val useBanglaLetters = remember(question.id) {
                containsBanglaScript(question.question) || question.choices.any { containsBanglaScript(it) }
            }
            val isBookmarked = question.id in uiState.bookmarkedQuestionIds
            var explanationExpanded by remember(question.id, displayFeedback != null) {
                mutableStateOf(true)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Question Header Row: Number + Question Stem (kept as its own Text node for exact test matching) + Mark Pill "1"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "${qIdx + 1}.",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 17.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = question.question,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 17.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = if (isPrimaryActive) {
                                Modifier.testTag("mcq_question_text")
                            } else {
                                Modifier
                            }
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "1",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                // Subtle metadata tags (Board, Year, Exam Type) if present
                val metaText = listOfNotNull(
                    question.examType,
                    question.board,
                    question.examYear?.toString()
                ).joinToString(" · ")
                if (metaText.isNotEmpty()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Full-width Answer Option Rows (ক, খ, গ, ঘ or A, B, C, D)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    question.choices.forEachIndexed { choiceIdx, choiceText ->
                        val choiceTag = if (isPrimaryActive) {
                            "mcq_choice_$choiceIdx"
                        } else {
                            "mcq_q_${question.id}_choice_$choiceIdx"
                        }
                        McqChoiceCard(
                            index = choiceIdx,
                            optionLetter = optionBadgeLabel(choiceIdx, useBanglaLetters),
                            text = choiceText,
                            isSelected = selectedIdx == choiceIdx,
                            feedback = displayFeedback,
                            enabled = rawFeedback == null && !isSubmitting,
                            isDarkTheme = isDark,
                            testTagName = choiceTag,
                            onClick = {
                                if (onAnswerQuestion != null) {
                                    onAnswerQuestion(question.id, choiceIdx)
                                } else {
                                    onSelectChoice(choiceIdx)
                                }
                            }
                        )
                    }
                }

                // Manual Submit fallback button when caller doesn't auto-submit on tap
                if (onAnswerQuestion == null && displayFeedback == null && selectedIdx != null && isPrimaryActive) {
                    Button(
                        onClick = onSubmitAnswer,
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("mcq_submit_button")
                    ) {
                        Text(text = if (isSubmitting) "Checking answer…" else "Submit Answer")
                    }
                }

                // Collapsible Soft-Green ব্যাখ্যা / Explanation Accordion (Screenshots 2 & 3)
                if (displayFeedback != null) {
                    val feedbackTag = if (isPrimaryActive) "mcq_feedback_card" else "mcq_q_${question.id}_feedback_card"
                    val explanationTag = if (isPrimaryActive) "mcq_explanation_text" else "mcq_q_${question.id}_explanation_text"
                    val correctChoiceIdx = displayFeedback.correctIndex
                    val correctLetter = if (correctChoiceIdx in question.choices.indices) {
                        optionBadgeLabel(correctChoiceIdx, useBanglaLetters)
                    } else null
                    val correctChoiceText = question.choices.getOrNull(correctChoiceIdx)

                    McqFeedbackCard(
                        feedback = displayFeedback,
                        useBangla = useBanglaLetters,
                        correctLetter = correctLetter,
                        correctChoiceText = correctChoiceText,
                        expanded = explanationExpanded,
                        isDarkTheme = isDark,
                        cardTag = feedbackTag,
                        explanationTag = explanationTag,
                        onToggleExpand = { explanationExpanded = !explanationExpanded }
                    )
                }

                // Bottom-Right Question Utility Actions (Bookmark & Toggle Explanation)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { onToggleBookmarkQuestion(question.id) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("mcq_bookmark_${question.id}")
                    ) {
                        Icon(
                            imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isBookmarked) "Remove MCQ bookmark" else "Bookmark MCQ",
                            tint = if (isBookmarked) Emerald600 else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            if (displayFeedback != null) {
                                explanationExpanded = !explanationExpanded
                            }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.OutlinedFlag,
                            contentDescription = "Toggle explanation",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (qIdx < uiState.questions.lastIndex) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
        }

        // Submit error message if any
        if (uiState.submitError != null) {
            item(key = "submit_error") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = uiState.submitError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            }
        }

        // Bottom Sheet Actions: Load More Questions + View Session Summary
        item(key = "practice_actions") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (uiState.nextAfter != null && !uiState.isRetryMissedRound) {
                    OutlinedButton(
                        onClick = onLoadNextPage,
                        enabled = !uiState.isLoadingMoreQuestions,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("mcq_load_more_button")
                    ) {
                        if (uiState.isLoadingMoreQuestions) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text("Load Next Page of Questions")
                    }
                }

                Button(
                    onClick = onNextQuestion,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("mcq_next_button")
                ) {
                    Text(
                        text = "View Session Summary",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun McqChoiceCard(
    index: Int,
    optionLetter: String,
    text: String,
    isSelected: Boolean,
    feedback: McqAnswerFeedback?,
    enabled: Boolean,
    isDarkTheme: Boolean,
    testTagName: String,
    onClick: () -> Unit
) {
    val isCorrectChoice = feedback != null && index == feedback.correctIndex
    val isWrongSelected = feedback != null && isSelected && !feedback.correct

    val neutralContainer = if (isDarkTheme) McqNeutralDark else McqNeutralLight
    val correctContainer = if (isDarkTheme) McqExplanationBgDark else Emerald50
    val wrongContainer = if (isDarkTheme) McqWrongBgDark else McqWrongBgLight
    val correctBorder = if (isDarkTheme) Emerald400 else McqCorrectSolid
    val wrongBorder = if (isDarkTheme) Rose400 else McqWrongSolid

    val borderColor by animateColorAsState(
        targetValue = when {
            isCorrectChoice -> correctBorder
            isWrongSelected -> wrongBorder
            isSelected -> MaterialTheme.colorScheme.primary
            else -> Color.Transparent
        },
        label = "mcqChoiceBorder"
    )

    val containerColor by animateColorAsState(
        targetValue = when {
            isCorrectChoice -> correctContainer
            isWrongSelected -> wrongContainer
            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            else -> neutralContainer
        },
        label = "mcqChoiceBg"
    )

    val badgeFill = when {
        isCorrectChoice -> McqCorrectSolid
        isWrongSelected -> McqWrongSolid
        isSelected -> MaterialTheme.colorScheme.primary
        else -> Color.Transparent
    }
    val badgeBorder = if (!isCorrectChoice && !isWrongSelected && !isSelected) {
        BorderStroke(1.2.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
    } else null

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = if (borderColor != Color.Transparent) BorderStroke(1.4.dp, borderColor) else null,
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .semantics {
                selected = isSelected
                contentDescription = "Option $optionLetter: $text"
            }
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .testTag(testTagName)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = badgeFill,
                border = badgeBorder,
                modifier = Modifier.size(28.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = optionLetter,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected || isCorrectChoice || isWrongSelected) {
                            Color.White
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }

            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 16.sp,
                    lineHeight = 23.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun McqFeedbackCard(
    feedback: McqAnswerFeedback,
    useBangla: Boolean,
    correctLetter: String?,
    correctChoiceText: String?,
    expanded: Boolean,
    isDarkTheme: Boolean,
    cardTag: String,
    explanationTag: String,
    onToggleExpand: () -> Unit
) {
    val bgColor = if (isDarkTheme) McqExplanationBgDark else McqExplanationBgLight
    val titleColor = if (isDarkTheme) Emerald400 else Color(0xFF065F46)
    val headerLabel = if (useBangla) "ব্যাখ্যা" else "Explanation"
    val answerSummaryLine = buildString {
        if (useBangla) {
            append("সঠিক উত্তর:")
            if (correctLetter != null) append(" ($correctLetter)")
            if (!correctChoiceText.isNullOrBlank()) append(" $correctChoiceText")
        } else {
            append(if (feedback.correct) "Correct:" else "Correct answer:")
            if (correctLetter != null) append(" ($correctLetter)")
            if (!correctChoiceText.isNullOrBlank()) append(" $correctChoiceText")
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .testTag(cardTag)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor
                )
                Icon(
                    imageVector = if (expanded) {
                        Icons.Rounded.KeyboardArrowUp
                    } else {
                        Icons.Rounded.KeyboardArrowDown
                    },
                    contentDescription = if (expanded) "Collapse explanation" else "Expand explanation",
                    tint = titleColor
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = answerSummaryLine,
                        style = MaterialTheme.typography.titleSmall.copy(lineHeight = 22.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!feedback.explanation.isNullOrBlank()) {
                        Text(
                            text = feedback.explanation,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                lineHeight = 24.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag(explanationTag)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun McqSessionSummaryView(
    uiState: McqPracticeUiState,
    onRetryMissed: () -> Unit,
    onLoadNextPage: () -> Unit,
    onReturnToCatalog: () -> Unit
) {
    val total = (uiState.correctCount + uiState.incorrectCount).coerceAtLeast(1)
    val accuracy = ((uiState.correctCount * 100f) / total).toInt()

    LazyColumn(
        modifier = Modifier
            .widthIn(max = 680.dp)
            .fillMaxSize()
            .testTag("mcq_summary_view"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "summary_score_card") {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "$accuracy%",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("mcq_summary_accuracy")
                    )
                    Text(
                        text = "Practice Session Complete",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Session progress is kept locally for this practice round.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SummaryStatBox(
                            label = "Correct",
                            value = uiState.correctCount.toString(),
                            accent = Emerald600,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mcq_summary_correct")
                        )
                        SummaryStatBox(
                            label = "Incorrect",
                            value = uiState.incorrectCount.toString(),
                            accent = Rose600,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mcq_summary_incorrect")
                        )
                    }
                }
            }
        }

        if (uiState.missedQuestions.isNotEmpty()) {
            item(key = "retry_missed_cta") {
                Button(
                    onClick = onRetryMissed,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("mcq_retry_missed_button")
                ) {
                    Icon(imageVector = Icons.Rounded.Replay, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Retry Missed Questions (${uiState.missedQuestions.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (uiState.nextAfter != null && !uiState.isRetryMissedRound) {
            item(key = "summary_load_next") {
                OutlinedButton(
                    onClick = onLoadNextPage,
                    enabled = !uiState.isLoadingMoreQuestions,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("mcq_summary_next_page_button")
                ) {
                    Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Practice Next Page")
                }
            }
        }

        item(key = "summary_back_filters") {
            OutlinedButton(
                onClick = onReturnToCatalog,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("mcq_back_to_filters_button")
            ) {
                Text("Back to Filters")
            }
        }
    }
}

@Composable
private fun SummaryStatBox(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
