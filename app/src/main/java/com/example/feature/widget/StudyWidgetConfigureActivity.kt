package com.example.feature.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.core.common.AppResult
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.domain.model.AppAccent
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.Chapter
import com.example.domain.model.Subject
import com.example.domain.model.SubjectTreeNode
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.CourseRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.repository.UserPreferencesRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WidgetCourseOption(
    val courseId: Long,
    val title: String,
    val isEnrolled: Boolean,
    val subjects: List<Subject> = emptyList(),
    val isLoadingSubjects: Boolean = false
)

data class WidgetConfigureUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val searchQuery: String = "",
    val courses: List<WidgetCourseOption> = emptyList(),
    val expandedCourseIds: Set<Long> = emptySet(),
    val currentConfig: WidgetSubjectConfig? = null,
    val errorMessage: String? = null
) {
    val filteredCourses: List<WidgetCourseOption>
        get() {
            val q = searchQuery.trim()
            if (q.isEmpty()) return courses
            return courses.filter { course ->
                course.title.contains(q, ignoreCase = true) ||
                    course.subjects.any { it.title.contains(q, ignoreCase = true) }
            }
        }
}

@HiltViewModel
class StudyWidgetConfigureViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val courseRepository: CourseRepository,
    private val curriculumRepository: CurriculumRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val widgetSyncController: StudyWidgetSyncController
) : ViewModel() {

    val themeMode: StateFlow<AppThemeMode> = preferencesRepository.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppThemeMode.SYSTEM)
    val accent: StateFlow<AppAccent> = preferencesRepository.accent
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppAccent.AMAR)
    val language: StateFlow<AppLanguage> = preferencesRepository.language
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLanguage.ENGLISH)

    private val _uiState = MutableStateFlow(WidgetConfigureUiState())
    val uiState: StateFlow<WidgetConfigureUiState> = _uiState.asStateFlow()

    fun loadOptions(appWidgetId: Int) {
        viewModelScope.launch {
            val existingConfig = widgetSyncController.store.getWidgetConfig(appWidgetId)
            _uiState.update { it.copy(isLoading = true, currentConfig = existingConfig, errorMessage = null) }

            val hasSession = authRepository.hasStoredSession()
            val enrolledDeferred = if (hasSession) async { courseRepository.getMyCourses() } else null
            val cachedCatalog = curriculumRepository.getCachedCatalogStructure()
            val publicResult = if (cachedCatalog != null && cachedCatalog.allCourses.isNotEmpty()) {
                AppResult.Success(cachedCatalog.allCourses)
            } else {
                courseRepository.getPublicCourses()
            }

            val enrolled = (enrolledDeferred?.await() as? AppResult.Success)?.data.orEmpty()
            val enrolledIds = enrolled.map { it.id }.toSet()
            val publicCourses = (publicResult as? AppResult.Success)?.data.orEmpty()

            val combined = LinkedHashMap<Long, WidgetCourseOption>()
            for (course in enrolled) {
                combined[course.id] = WidgetCourseOption(
                    courseId = course.id,
                    title = course.title,
                    isEnrolled = true
                )
            }
            for (course in publicCourses) {
                if (course.id !in combined) {
                    combined[course.id] = WidgetCourseOption(
                        courseId = course.id,
                        title = course.title,
                        isEnrolled = course.id in enrolledIds
                    )
                }
            }

            val list = combined.values.toList()
            val autoExpandId = existingConfig?.courseId?.takeIf { it > 0L }
                ?: list.firstOrNull()?.courseId

            _uiState.update {
                it.copy(
                    isLoading = false,
                    courses = list,
                    expandedCourseIds = setOfNotNull(autoExpandId),
                    errorMessage = if (list.isEmpty()) "Sign in or load courses in AmarStudy first." else null
                )
            }

            if (autoExpandId != null) {
                loadSubjectsForCourse(autoExpandId)
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleCourseExpanded(courseId: Long) {
        val current = _uiState.value
        val nextExpanded = if (courseId in current.expandedCourseIds) {
            current.expandedCourseIds - courseId
        } else {
            current.expandedCourseIds + courseId
        }
        _uiState.update { it.copy(expandedCourseIds = nextExpanded) }
        val course = current.courses.firstOrNull { it.courseId == courseId }
        if (courseId in nextExpanded && course != null && course.subjects.isEmpty() && !course.isLoadingSubjects) {
            loadSubjectsForCourse(courseId)
        }
    }

    private fun loadSubjectsForCourse(courseId: Long) {
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    courses = state.courses.map {
                        if (it.courseId == courseId) it.copy(isLoadingSubjects = true) else it
                    }
                )
            }
            val subjects = when (val structureResult = curriculumRepository.getCourseStructure(courseId)) {
                is AppResult.Success -> structureResult.data.subjects
                is AppResult.Error -> when (val subjResult = curriculumRepository.getCourseSubjects(courseId)) {
                    is AppResult.Success -> subjResult.data
                    is AppResult.Error -> emptyList()
                }
            }
            _uiState.update { state ->
                state.copy(
                    courses = state.courses.map {
                        if (it.courseId == courseId) {
                            it.copy(subjects = subjects, isLoadingSubjects = false)
                        } else {
                            it
                        }
                    }
                )
            }
        }
    }

    fun selectAllCourses(appWidgetId: Int, onSaved: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            widgetSyncController.store.saveWidgetConfig(
                WidgetSubjectConfig(
                    appWidgetId = appWidgetId,
                    subjectId = null,
                    subjectTitle = null,
                    courseId = 0L,
                    courseTitle = ""
                )
            )
            widgetSyncController.refreshWidget(appWidgetId)
            _uiState.update { it.copy(isSaving = false) }
            onSaved()
        }
    }

    fun selectSubject(
        appWidgetId: Int,
        course: WidgetCourseOption,
        subject: Subject,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            widgetSyncController.store.saveWidgetConfig(
                WidgetSubjectConfig(
                    appWidgetId = appWidgetId,
                    subjectId = subject.id,
                    subjectTitle = subject.title,
                    courseId = course.courseId,
                    courseTitle = course.title
                )
            )

            // Preload first chapter's lessons so newly created subject widget immediately shows Start + Next Lesson.
            val existingCache = widgetSyncController.store.loadPayload().subjectCaches[subject.id]
            if (existingCache == null || existingCache.orderedLessons.isEmpty()) {
                val chapters = resolveChaptersForSubject(subject)
                val firstChapters = chapters.take(2)
                val collectedLessons = firstChapters.flatMap { chapter ->
                    when (val lessonsResult = curriculumRepository.getChapterLessons(chapter.id, course.courseId)) {
                        is AppResult.Success -> lessonsResult.data
                        is AppResult.Error -> emptyList()
                    }
                }
                if (collectedLessons.isNotEmpty()) {
                    widgetSyncController.store.cacheSubjectLessons(
                        subjectId = subject.id,
                        subjectTitle = subject.title,
                        courseId = course.courseId,
                        courseTitle = course.title,
                        lessons = collectedLessons,
                        replaceAll = true
                    )
                }
            }

            widgetSyncController.refreshWidget(appWidgetId)
            _uiState.update { it.copy(isSaving = false) }
            onSaved()
        }
    }

    private suspend fun resolveChaptersForSubject(subject: Subject): List<Chapter> {
        val fromSubject = flattenChapters(subject.resolvedContentTree(includeUnpublished = false))
            .ifEmpty { subject.chapters.filter { it.published } }
        if (fromSubject.isNotEmpty()) return fromSubject
        return when (val outline = curriculumRepository.getSubjectOutline(subject.id)) {
            is AppResult.Success -> flattenChapters(outline.data.tree).ifEmpty { outline.data.chapters }
            is AppResult.Error -> emptyList()
        }
    }

    private fun flattenChapters(nodes: List<SubjectTreeNode>): List<Chapter> = nodes.flatMap { node ->
        when (node) {
            is SubjectTreeNode.ChapterItem -> if (node.published && node.chapter.published) listOf(node.chapter) else emptyList()
            is SubjectTreeNode.Folder -> if (node.published) flattenChapters(node.children) else emptyList()
        }
    }
}

@AndroidEntryPoint
class StudyWidgetConfigureActivity : ComponentActivity() {

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setResult(RESULT_CANCELED)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            val viewModel: StudyWidgetConfigureViewModel = hiltViewModel()
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val accent by viewModel.accent.collectAsStateWithLifecycle()
            val language by viewModel.language.collectAsStateWithLifecycle()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(appWidgetId) {
                viewModel.loadOptions(appWidgetId)
            }

            AmarCoursesTheme(
                themeMode = themeMode,
                language = language,
                accent = accent
            ) {
                StudyWidgetConfigureScreen(
                    appWidgetId = appWidgetId,
                    uiState = uiState,
                    onSearchQueryChange = viewModel::onSearchQueryChange,
                    onToggleCourseExpanded = viewModel::toggleCourseExpanded,
                    onSelectAllCourses = {
                        viewModel.selectAllCourses(appWidgetId) { finishWithResult() }
                    },
                    onSelectSubject = { course, subject ->
                        viewModel.selectSubject(appWidgetId, course, subject) { finishWithResult() }
                    },
                    onRefresh = { viewModel.loadOptions(appWidgetId) },
                    onCancel = { finish() }
                )
            }
        }
    }

    private fun finishWithResult() {
        val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        setResult(RESULT_OK, resultValue)
        finish()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudyWidgetConfigureScreen(
    appWidgetId: Int,
    uiState: WidgetConfigureUiState,
    onSearchQueryChange: (String) -> Unit,
    onToggleCourseExpanded: (Long) -> Unit,
    onSelectAllCourses: () -> Unit,
    onSelectSubject: (WidgetCourseOption, Subject) -> Unit,
    onRefresh: () -> Unit,
    onCancel: () -> Unit
) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.study_widget_configure_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("widget_config_close_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRefresh,
                        enabled = !uiState.isLoading && !uiState.isSaving
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh courses")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "all_courses_option") {
                    val isSelected = uiState.currentConfig?.subjectId == null
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("widget_config_all_courses_card")
                            .clickable(enabled = !uiState.isSaving, onClick = onSelectAllCourses),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayCircleFilled,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "All Courses (Latest Progress)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Always resumes your most recent class and next lesson.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                item(key = "subject_search") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Or pick a specific subject",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = onSearchQueryChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("widget_config_search"),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                            },
                            placeholder = { Text("Search course or subject") }
                        )
                    }
                }

                when {
                    uiState.isLoading -> {
                        item(key = "loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                    uiState.filteredCourses.isEmpty() -> {
                        item(key = "empty") {
                            EmptyStateView(
                                icon = Icons.Rounded.AutoStories,
                                title = "No courses available",
                                subtitle = uiState.errorMessage ?: "Open AmarStudy to sync your courses, then try again.",
                                actionLabel = "Refresh",
                                onActionClick = onRefresh
                            )
                        }
                    }
                    else -> {
                        items(
                            items = uiState.filteredCourses,
                            key = { "course_${it.courseId}" }
                        ) { course ->
                            val isExpanded = course.courseId in uiState.expandedCourseIds ||
                                uiState.searchQuery.isNotBlank()
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onToggleCourseExpanded(course.courseId) }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = course.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (course.isEnrolled) {
                                                Text(
                                                    text = "Enrolled",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = if (isExpanded) "Collapse" else "Expand"
                                        )
                                    }

                                    AnimatedVisibility(visible = isExpanded) {
                                        Column {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                            when {
                                                course.isLoadingSubjects -> {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(16.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                                    }
                                                }
                                                course.subjects.isEmpty() -> {
                                                    Text(
                                                        text = "No subjects published in this course yet.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(16.dp)
                                                    )
                                                }
                                                else -> {
                                                    val query = uiState.searchQuery.trim()
                                                    val matchingSubjects = if (query.isEmpty() || course.title.contains(query, ignoreCase = true)) {
                                                        course.subjects
                                                    } else {
                                                        course.subjects.filter { it.title.contains(query, ignoreCase = true) }
                                                    }
                                                    matchingSubjects.forEachIndexed { idx, subject ->
                                                        val selected = uiState.currentConfig?.subjectId == subject.id
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clip(RoundedCornerShape(8.dp))
                                                                .clickable(enabled = !uiState.isSaving) {
                                                                    onSelectSubject(course, subject)
                                                                }
                                                                .padding(horizontal = 16.dp, vertical = 13.dp)
                                                                .testTag("widget_config_subject_${subject.id}"),
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.AutoStories,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                            Spacer(Modifier.width(12.dp))
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(
                                                                    text = subject.title,
                                                                    style = MaterialTheme.typography.bodyMedium,
                                                                    fontWeight = FontWeight.Medium
                                                                )
                                                                subject.resolvedLessonCount?.let { count ->
                                                                    Text(
                                                                        text = "$count lessons",
                                                                        style = MaterialTheme.typography.labelSmall,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                    )
                                                                }
                                                            }
                                                            if (selected) {
                                                                Icon(
                                                                    imageVector = Icons.Rounded.CheckCircle,
                                                                    contentDescription = "Selected",
                                                                    tint = MaterialTheme.colorScheme.primary,
                                                                    modifier = Modifier.size(20.dp)
                                                                )
                                                            }
                                                        }
                                                        if (idx != matchingSubjects.lastIndex) {
                                                            HorizontalDivider(
                                                                modifier = Modifier.padding(horizontal = 16.dp),
                                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (uiState.isSaving) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.72f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Setting up widget...",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}
