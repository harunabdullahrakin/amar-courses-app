package com.example.feature.mcq

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.core.designsystem.theme.Emerald600
import com.example.core.designsystem.theme.Rose600
import com.example.domain.model.McqAnswerFeedback
import com.example.domain.model.McqQuestion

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
        onReturnToCatalog = viewModel::returnToCatalog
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
    onReturnToCatalog: () -> Unit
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
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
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
                        onLoadNextPage = onLoadNextPage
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
    onLoadNextPage: () -> Unit
) {
    val question = uiState.currentQuestion ?: return
    val totalInBatch = uiState.questions.size.coerceAtLeast(1)
    val questionNumber = uiState.currentIndex + 1
    val progress = questionNumber.toFloat() / totalInBatch.toFloat()
    val feedback = uiState.currentFeedback

    LazyColumn(
        modifier = Modifier
            .widthIn(max = 680.dp)
            .fillMaxSize()
            .testTag("mcq_practice_container"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Question Progress Header
        item(key = "progress_bar") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Question $questionNumber of $totalInBatch",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("mcq_progress_label")
                    )
                    Text(
                        text = "✓ ${uiState.correctCount}  ·  ✗ ${uiState.incorrectCount}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("mcq_live_score")
                    )
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }

        // Metadata badges (subject, chapter, topic, exam_type, board, year, tags)
        item(key = "question_meta") {
            val badges = buildList {
                question.subject?.let { add(it) }
                question.chapter?.let { add(it) }
                question.topic?.let { add(it) }
                question.examType?.let { add(it) }
                question.board?.let { add(it) }
                question.examYear?.let { add(it.toString()) }
                addAll(question.tags)
            }
            if (badges.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    badges.forEach { badge ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        // Question Stem Card (generous line-height for Bangla & English readability)
        item(key = "question_card") {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Text(
                    text = question.question,
                    style = MaterialTheme.typography.titleMedium.copy(
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                        .testTag("mcq_question_text")
                )
            }
        }

        // Accessible Answer Option Cards (zero-based index)
        items(question.choices.indices.toList(), key = { "${question.id}_choice_$it" }) { idx ->
            McqChoiceCard(
                index = idx,
                text = question.choices[idx],
                isSelected = uiState.selectedChoiceIndex == idx,
                feedback = feedback,
                enabled = feedback == null && !uiState.isSubmittingAnswer,
                onClick = { onSelectChoice(idx) }
            )
        }

        // Submit error message if any
        if (uiState.submitError != null) {
            item(key = "submit_error") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer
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

        // Feedback & Explanation Card after server scoring
        item(key = "feedback_panel") {
            AnimatedVisibility(visible = feedback != null) {
                if (feedback != null) {
                    McqFeedbackCard(feedback = feedback)
                }
            }
        }

        // Action Buttons (Submit OR Next / Load Next Page / Summary)
        item(key = "practice_actions") {
            if (feedback == null) {
                Button(
                    onClick = onSubmitAnswer,
                    enabled = uiState.selectedChoiceIndex != null && !uiState.isSubmittingAnswer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("mcq_submit_button")
                ) {
                    if (uiState.isSubmittingAnswer) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Checking answer…")
                    } else {
                        Text(
                            text = "Submit Answer",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onNextQuestion,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("mcq_next_button")
                    ) {
                        Text(
                            text = if (uiState.hasNextQuestionInCurrentPage) {
                                "Next Question"
                            } else {
                                "View Session Summary"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                    }

                    if (!uiState.hasNextQuestionInCurrentPage && uiState.nextAfter != null && !uiState.isRetryMissedRound) {
                        OutlinedButton(
                            onClick = onLoadNextPage,
                            enabled = !uiState.isLoadingMoreQuestions,
                            shape = RoundedCornerShape(16.dp),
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
                }
            }
        }
    }
}

@Composable
private fun McqChoiceCard(
    index: Int,
    text: String,
    isSelected: Boolean,
    feedback: McqAnswerFeedback?,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val optionLetter = ('A' + index).toString()
    val isCorrectChoice = feedback != null && index == feedback.correctIndex
    val isWrongSelected = feedback != null && isSelected && !feedback.correct

    val borderColor by animateColorAsState(
        targetValue = when {
            isCorrectChoice -> Emerald600
            isWrongSelected -> Rose600
            isSelected -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "mcqChoiceBorder"
    )

    val containerColor by animateColorAsState(
        targetValue = when {
            isCorrectChoice -> Emerald600.copy(alpha = 0.14f)
            isWrongSelected -> Rose600.copy(alpha = 0.14f)
            isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            else -> MaterialTheme.colorScheme.surface
        },
        label = "mcqChoiceBg"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(if (isSelected || isCorrectChoice || isWrongSelected) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .semantics {
                selected = isSelected
                contentDescription = "Option $optionLetter: $text"
            }
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .testTag("mcq_choice_$index")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = when {
                    isCorrectChoice -> Emerald600
                    isWrongSelected -> Rose600
                    isSelected -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = optionLetter,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected || isCorrectChoice || isWrongSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )

            if (isCorrectChoice) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Correct option",
                    tint = Emerald600
                )
            } else if (isWrongSelected) {
                Icon(
                    imageVector = Icons.Rounded.Cancel,
                    contentDescription = "Incorrect choice",
                    tint = Rose600
                )
            }
        }
    }
}

@Composable
private fun McqFeedbackCard(feedback: McqAnswerFeedback) {
    val accent = if (feedback.correct) Emerald600 else Rose600
    val correctLetter = if (feedback.correctIndex in 0..25) ('A' + feedback.correctIndex).toString() else null

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = accent.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mcq_feedback_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (feedback.correct) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                    contentDescription = null,
                    tint = accent
                )
                Text(
                    text = if (feedback.correct) {
                        "Correct!"
                    } else {
                        "Incorrect${correctLetter?.let { " · Correct answer: $it" }.orEmpty()}"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }

            if (!feedback.explanation.isNullOrBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lightbulb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp)
                    )
                    Text(
                        text = feedback.explanation,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 23.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("mcq_explanation_text")
                    )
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
