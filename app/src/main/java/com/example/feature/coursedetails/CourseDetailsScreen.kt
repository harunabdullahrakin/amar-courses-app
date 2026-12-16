package com.example.feature.coursedetails

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.R
import com.example.core.common.CurrencyFormatter
import com.example.core.common.DateFormatter
import com.example.core.common.LocalAppStrings
import com.example.core.designsystem.components.CourseCardSkeleton
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.designsystem.components.ErrorStateView
import com.example.core.designsystem.components.LessonRowSkeleton
import com.example.core.designsystem.components.SectionHeader
import com.example.data.repository.AuthorizedPlaybackRepositoryImpl
import com.example.domain.model.AppLanguage
import com.example.domain.model.Chapter
import com.example.domain.model.DocumentType
import com.example.domain.model.StudyDocument
import com.example.domain.model.Subject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailsScreen(
    courseId: Long,
    language: AppLanguage,
    onNavigateBack: () -> Unit,
    onSubjectClick: (courseId: Long, subjectId: Long, subjectTitle: String, courseTitle: String) -> Unit,
    onPlaySamplePreview: (courseId: Long, courseTitle: String, previewKey: String) -> Unit,
    onSignInClick: () -> Unit,
    onAskGeminiAboutCourse: (courseTitle: String) -> Unit = {},
    onChapterClick: (courseId: Long, subjectId: Long, chapterId: Long, chapterTitle: String, courseTitle: String) -> Unit = { _, _, _, _, _ -> },
    onLessonClick: (lessonId: Long, courseId: Long, chapterId: Long, courseTitle: String) -> Unit = { _, _, _, _ -> },
    onPlayLesson: (lessonId: Long, courseId: Long, lessonTitle: String, courseTitle: String) -> Unit = { _, _, _, _ -> },
    viewModel: CourseDetailsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val bookmarkedIds by viewModel.bookmarkedIds.collectAsStateWithLifecycle()
    val bookmarkedLessonIds by viewModel.bookmarkedLessonIds.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val isBangla = language == AppLanguage.BANGLA
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(courseId) {
        viewModel.loadCourse(courseId, forceRefresh = true)
    }

    LaunchedEffect(selectedTab, courseId) {
        if (selectedTab == 1) {
            viewModel.ensureAllLessonsLoaded(courseId)
        }
    }

    val isBookmarked = courseId in bookmarkedIds

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = uiState.course?.title ?: strings.courseDetailsTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("course_details_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Navigate back"
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadCourse(courseId, forceRefresh = true) },
                        modifier = Modifier.testTag("course_details_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = strings.refreshLabel
                        )
                    }
                    IconButton(
                        onClick = { viewModel.toggleBookmark(courseId) },
                        modifier = Modifier.testTag("course_details_bookmark_button")
                    ) {
                        Icon(
                            imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = "Toggle local course favorite",
                            tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { viewModel.loadCourse(courseId, forceRefresh = true) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                uiState.isLoading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CourseCardSkeleton()
                        CourseCardSkeleton()
                    }
                }
                uiState.errorMessage != null || uiState.course == null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        ErrorStateView(
                            message = uiState.errorMessage ?: "Course not found.",
                            errorKind = uiState.errorKind,
                            onRetry = { viewModel.loadCourse(courseId, forceRefresh = true) }
                        )
                    }
                }
                else -> {
                    val course = uiState.course!!
                    val priceLabel = CurrencyFormatter.formatPaisaToBdt(
                        pricePaisa = course.pricePaisa,
                        isBangla = language == AppLanguage.BANGLA
                    )

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("course_details_content"),
                        contentPadding = PaddingValues(bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        item(key = "hero") {
                            Column(
                                modifier = Modifier.padding(horizontal = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                AsyncImage(
                                    model = course.thumbnailUrl,
                                    contentDescription = course.title,
                                    placeholder = painterResource(id = R.drawable.img_course_placeholder_1796983730084),
                                    error = painterResource(id = R.drawable.img_course_placeholder_1796983730084),
                                    fallback = painterResource(id = R.drawable.img_course_placeholder_1796983730084),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(MaterialTheme.shapes.large)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            text = priceLabel,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                    if (uiState.isAccessExpired) {
                                        Text(
                                            text = strings.expiredLabel,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    } else if (uiState.enrollment != null) {
                                        Text(
                                            text = if (isBangla) "ভর্তি আছেন" else "Enrolled",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                Text(
                                    text = course.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                DateFormatter.formatIsoDate(uiState.enrollment?.expiresAt)?.let { expiry ->
                                    Text(
                                        text = if (isBangla) "$expiry পর্যন্ত অ্যাক্সেস" else "Access until $expiry",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (uiState.isAccessExpired) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onAskGeminiAboutCourse(course.title) },
                                        shape = MaterialTheme.shapes.medium,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("ask_gemini_course_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Ask AI",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (BuildConfig.DEBUG) OutlinedButton(
                                        onClick = {
                                            onPlaySamplePreview(
                                                course.id,
                                                course.title,
                                                AuthorizedPlaybackRepositoryImpl.SAMPLE_HLS_PREVIEW_KEY
                                            )
                                        },
                                        shape = MaterialTheme.shapes.medium,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("watch_sample_lesson_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayCircleFilled,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Sample Player",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "tabs") {
                            TabRow(
                                selectedTabIndex = selectedTab,
                                containerColor = MaterialTheme.colorScheme.background
                            ) {
                                Tab(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    text = {
                                        Text(
                                            text = strings.subjectsTab,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("tab_subjects")
                                )
                                Tab(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    text = {
                                        Text(
                                            text = strings.allLessonsTab,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("tab_all_lessons")
                                )
                                Tab(
                                    selected = selectedTab == 2,
                                    onClick = { selectedTab = 2 },
                                    text = {
                                        Text(
                                            text = strings.overviewTab,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("tab_overview")
                                )
                            }
                        }

                        when (selectedTab) {
                            0 -> {
                                when {
                                    !uiState.isAuthenticated -> {
                                        item(key = "subjects_signin") {
                                            EmptyStateView(
                                                icon = Icons.Rounded.Lock,
                                                title = strings.signInRequired,
                                                subtitle = "Sign in with your enrolled account to view subjects, chapters, and lessons.",
                                                actionLabel = strings.goToLogin,
                                                onActionClick = onSignInClick
                                            )
                                        }
                                    }
                                    uiState.isAccessExpired -> {
                                        item(key = "subjects_expired") {
                                            EmptyStateView(
                                                icon = Icons.Rounded.Lock,
                                                title = strings.accessExpiredTitle,
                                                subtitle = strings.accessExpiredHint,
                                                actionLabel = strings.refreshLabel,
                                                onActionClick = { viewModel.loadCourse(courseId, forceRefresh = true) },
                                                modifier = Modifier.testTag("course_access_expired_state")
                                            )
                                        }
                                    }
                                    uiState.isLoadingSubjects -> {
                                        item(key = "subjects_loading") {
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
                                    uiState.subjectsError != null -> {
                                        item(key = "subjects_error") {
                                            ErrorStateView(
                                                message = uiState.subjectsError.orEmpty(),
                                                errorKind = uiState.subjectsErrorKind,
                                                onRetry = { viewModel.loadCourse(courseId, forceRefresh = true) }
                                            )
                                        }
                                    }
                                    uiState.subjects.isEmpty() && uiState.directChapters.isEmpty() && !uiState.hasUnassignedLessons -> {
                                        item(key = "subjects_empty") {
                                            val needsEnrollment = uiState.isEnrollmentKnown && uiState.enrollment == null
                                            val hasEnrollment = uiState.enrollment != null
                                            EmptyStateView(
                                                icon = if (needsEnrollment) Icons.Rounded.Lock else Icons.AutoMirrored.Rounded.MenuBook,
                                                title = when {
                                                    needsEnrollment -> if (isBangla) "ভর্তি প্রয়োজন" else "Enrollment required"
                                                    hasEnrollment -> if (isBangla) "এখনও কোনো বিষয় নেই" else "No subjects published yet"
                                                    else -> if (isBangla) "কোনো বিষয় পাওয়া যায়নি" else "No accessible subjects"
                                                },
                                                subtitle = when {
                                                    needsEnrollment -> if (isBangla) "অ্যাক্সেসের জন্য কোর্স প্রদানকারীর সঙ্গে যোগাযোগ করুন।" else "Contact the course provider for access."
                                                    hasEnrollment -> if (isBangla) "বিষয় প্রকাশিত হলে এখানে দেখা যাবে।" else "New subjects will appear here when published."
                                                    else -> if (isBangla) "আপনার অ্যাক্সেস আবার যাচাই করুন।" else "Refresh to check your course access again."
                                                },
                                                actionLabel = strings.refreshLabel,
                                                onActionClick = { viewModel.loadCourse(courseId, forceRefresh = true) }
                                            )
                                        }
                                    }
                                    else -> {
                                        if (uiState.hasUnassignedLessons) {
                                            item(key = "direct_lessons_shortcut") {
                                                DirectLessonsBannerCard(
                                                    count = uiState.unassignedLessonsCount,
                                                    label = strings.directLessonsOnly,
                                                    onClick = {
                                                        selectedTab = 1
                                                        viewModel.setUnassignedFilter(course.id, true)
                                                    },
                                                    modifier = Modifier.padding(horizontal = 20.dp)
                                                )
                                            }
                                        }

                                        if (uiState.subjects.isNotEmpty()) {
                                            item(key = "subjects_step_header") {
                                                SectionHeader(
                                                    title = if (isBangla) "ধাপ ১ • বিষয় নির্বাচন করুন" else "Step 1 • Select a Subject",
                                                    modifier = Modifier
                                                        .padding(horizontal = 20.dp)
                                                        .testTag("subjects_step_header")
                                                )
                                            }
                                        }

                                        val subjectRows = uiState.subjects.chunked(2)
                                        items(
                                            items = subjectRows,
                                            key = { row -> "subject_row_${row.first().id}" }
                                        ) { rowSubjects ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(IntrinsicSize.Max)
                                                    .padding(horizontal = 20.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                rowSubjects.forEach { subject ->
                                                    SubjectCard(
                                                        subject = subject,
                                                        isBangla = isBangla,
                                                        onClick = {
                                                            onSubjectClick(course.id, subject.id, subject.title, course.title)
                                                        },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .fillMaxHeight()
                                                    )
                                                }
                                                if (rowSubjects.size == 1) {
                                                    Spacer(modifier = Modifier.weight(1f))
                                                }
                                            }
                                        }

                                        val visibleDirectChapters = uiState.directChapters.filter { it.published }
                                        if (visibleDirectChapters.isNotEmpty()) {
                                            item(key = "direct_chapters_header") {
                                                SectionHeader(
                                                    title = "Chapters",
                                                    modifier = Modifier.padding(horizontal = 20.dp)
                                                )
                                            }
                                            items(visibleDirectChapters, key = { "direct_chapter_${it.id}" }) { chapter ->
                                                DirectChapterRow(
                                                    chapter = chapter,
                                                    onClick = {
                                                        onChapterClick(course.id, 0L, chapter.id, chapter.title, course.title)
                                                    },
                                                    modifier = Modifier.padding(horizontal = 20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            1 -> {
                                when {
                                    !uiState.isAuthenticated -> {
                                        item(key = "all_lessons_signin") {
                                            EmptyStateView(
                                                icon = Icons.Rounded.Lock,
                                                title = strings.signInRequired,
                                                subtitle = "Sign in with your enrolled account to view all lessons in this course.",
                                                actionLabel = strings.goToLogin,
                                                onActionClick = onSignInClick
                                            )
                                        }
                                    }
                                    uiState.isAccessExpired -> {
                                        item(key = "all_lessons_expired") {
                                            EmptyStateView(
                                                icon = Icons.Rounded.Lock,
                                                title = strings.accessExpiredTitle,
                                                subtitle = strings.accessExpiredHint,
                                                actionLabel = strings.refreshLabel,
                                                onActionClick = { viewModel.loadCourse(courseId, forceRefresh = true) },
                                                modifier = Modifier.testTag("all_lessons_expired_state")
                                            )
                                        }
                                    }
                                    else -> {
                                        item(key = "all_lessons_filter") {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 20.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                FilterChip(
                                                    selected = uiState.unassignedOnly,
                                                    onClick = {
                                                        viewModel.setUnassignedFilter(course.id, !uiState.unassignedOnly)
                                                    },
                                                    label = { Text(strings.directLessonsOnly) },
                                                    modifier = Modifier.testTag("unassigned_lessons_chip")
                                                )
                                                val totalCount = uiState.allLessonsTotal ?: uiState.allLessons.size
                                                if (uiState.allLessonsLoadedOnce) {
                                                    Text(
                                                        text = "$totalCount lesson${if (totalCount == 1) "" else "s"}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }

                                        when {
                                            uiState.isLoadingAllLessons -> {
                                                items(4, key = { "all_lessons_skeleton_$it" }) {
                                                    Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                                                        LessonRowSkeleton()
                                                    }
                                                }
                                            }
                                            uiState.allLessonsError != null && uiState.allLessons.isEmpty() -> {
                                                item(key = "all_lessons_error") {
                                                    ErrorStateView(
                                                        message = uiState.allLessonsError.orEmpty(),
                                                        errorKind = uiState.allLessonsErrorKind,
                                                        onRetry = {
                                                            viewModel.loadAllLessons(
                                                                courseId = course.id,
                                                                unassignedOnly = uiState.unassignedOnly,
                                                                reset = true
                                                            )
                                                        }
                                                    )
                                                }
                                            }
                                            uiState.allLessons.isEmpty() -> {
                                                item(key = "all_lessons_empty") {
                                                    EmptyStateView(
                                                        icon = Icons.Rounded.VideoLibrary,
                                                        title = "No lessons available",
                                                        subtitle = if (uiState.unassignedOnly) {
                                                            "No direct course lessons found without a chapter."
                                                        } else {
                                                            "Lessons in this course will appear here when published."
                                                        },
                                                        actionLabel = strings.refreshLabel,
                                                        onActionClick = {
                                                            viewModel.loadAllLessons(
                                                                courseId = course.id,
                                                                unassignedOnly = uiState.unassignedOnly,
                                                                reset = true
                                                            )
                                                        }
                                                    )
                                                }
                                            }
                                            else -> {
                                                items(uiState.allLessons, key = { "all_lesson_${it.id}" }) { lesson ->
                                                    Column(
                                                        modifier = Modifier.padding(horizontal = 20.dp),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        val hierarchyLabel = listOfNotNull(
                                                            lesson.subjectTitle?.takeIf { it.isNotBlank() },
                                                            lesson.chapterTitle?.takeIf { it.isNotBlank() }
                                                        ).joinToString(" • ")
                                                        if (hierarchyLabel.isNotBlank()) {
                                                            Text(
                                                                text = hierarchyLabel,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.primary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.padding(start = 4.dp)
                                                            )
                                                        }
                                                        VideoLessonRow(
                                                            lesson = lesson,
                                                            isBookmarked = lesson.id in bookmarkedLessonIds,
                                                            onClick = {
                                                                onLessonClick(
                                                                    lesson.id,
                                                                    course.id,
                                                                    lesson.chapterId,
                                                                    course.title
                                                                )
                                                            },
                                                            onPlayClick = {
                                                                onPlayLesson(
                                                                    lesson.id,
                                                                    course.id,
                                                                    lesson.title,
                                                                    course.title
                                                                )
                                                            },
                                                            onBookmarkToggle = {
                                                                viewModel.toggleLessonBookmark(lesson, course.title)
                                                            }
                                                        )
                                                    }
                                                }

                                                if (uiState.allLessonsHasMore) {
                                                    item(key = "all_lessons_load_more") {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(horizontal = 20.dp),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            OutlinedButton(
                                                                onClick = {
                                                                    viewModel.loadAllLessons(
                                                                        courseId = course.id,
                                                                        unassignedOnly = uiState.unassignedOnly,
                                                                        reset = false
                                                                    )
                                                                },
                                                                enabled = !uiState.isLoadingMoreLessons,
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .height(48.dp)
                                                                    .testTag("all_lessons_load_more_button")
                                                            ) {
                                                                if (uiState.isLoadingMoreLessons) {
                                                                    CircularProgressIndicator(
                                                                        modifier = Modifier.size(18.dp),
                                                                        strokeWidth = 2.dp
                                                                    )
                                                                } else {
                                                                    Text(strings.loadMore)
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

                            else -> {
                                item(key = "overview_body") {
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp),
                                        shape = MaterialTheme.shapes.large,
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(18.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text(
                                                text = strings.overviewTab,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = course.description.ifBlank {
                                                    "Full course syllabus, chapter breakdowns, lecture sheets, and recorded video classes."
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
private fun DirectLessonsBannerCard(
    count: Int?,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("direct_course_lessons_card")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.VideoLibrary,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                if (count != null) {
                    Text(
                        text = "$count lesson${if (count == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
fun SubjectCard(
    subject: Subject,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isBangla: Boolean = false,
    onChapterClick: ((Chapter) -> Unit)? = null
) {
    val lessonCount = subject.resolvedLessonCount ?: 0
    val chapterTotal = subject.chapterCount ?: subject.chapters.size.takeIf { it > 0 }
    val lessonLabel = if (isBangla) {
        "$lessonCount টি ক্লাস"
    } else {
        "$lessonCount ${if (lessonCount == 1) "lesson" else "lessons"}"
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 126.dp)
            .testTag("subject_card_${subject.id}")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = subject.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildList {
                    add(lessonLabel)
                    if (chapterTotal != null && chapterTotal > 0) {
                        add(
                            if (isBangla) "$chapterTotal টি অধ্যায়"
                            else "$chapterTotal ${if (chapterTotal == 1) "topic" else "topics"}"
                        )
                    }
                }.joinToString(" • ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (subject.chapters.isNotEmpty() && onChapterClick != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    subject.chapters.forEach { chapter ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onChapterClick(chapter) }
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                                .testTag("inline_chapter_row_${chapter.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = chapter.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            val countText = when (val count = chapter.lessonCount) {
                                0 -> "Empty"
                                null -> null
                                else -> "$count"
                            }
                            if (countText != null) {
                                Text(
                                    text = countText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectChapterRow(
    chapter: Chapter,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("direct_chapter_card_${chapter.id}")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = chapter.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                chapter.lessonCount?.let { count ->
                    Text(
                        text = if (count == 0) "No lessons yet" else "$count lesson${if (count == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun StudyDocumentRow(
    document: StudyDocument,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val isPdf = document.type == DocumentType.PDF_DOCUMENT

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("document_card_${document.id}")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                modifier = Modifier.size(46.dp),
                shape = RoundedCornerShape(12.dp),
                color = if (isPdf) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPdf) Icons.Rounded.PictureAsPdf else Icons.Rounded.Description,
                        contentDescription = null,
                        tint = if (isPdf) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val subtitle = buildList {
                    add(if (isPdf) strings.pdfDocument else strings.lectureSheet)
                    document.pagesCount?.let { add("$it pages") }
                    document.fileSizeLabel?.let { add(it) }
                    if (document.deliveryPending) add("Metadata only")
                }.joinToString(" • ")
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
