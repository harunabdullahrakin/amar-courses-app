package com.example.feature.coursedetails

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.example.data.repository.AuthorizedPlaybackRepositoryImpl
import com.example.domain.model.AppLanguage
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
    viewModel: CourseDetailsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val bookmarkedIds by viewModel.bookmarkedIds.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val isBangla = language == AppLanguage.BANGLA
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(courseId) {
        viewModel.loadCourse(courseId)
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
        when {
            uiState.isLoading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CourseCardSkeleton()
                    CourseCardSkeleton()
                }
            }
            uiState.errorMessage != null || uiState.course == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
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
                        .padding(innerPadding)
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
                                if (uiState.enrollment != null) {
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
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                text = { Text(strings.subjectsTab) },
                                modifier = Modifier.testTag("tab_subjects")
                            )
                            Tab(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                text = { Text(strings.overviewTab) },
                                modifier = Modifier.testTag("tab_overview")
                            )
                        }
                    }

                    if (selectedTab == 0) {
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
                            uiState.subjects.isEmpty() -> {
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
                                        actionLabel = if (isBangla) "আবার দেখুন" else "Refresh",
                                        onActionClick = { viewModel.loadCourse(courseId, forceRefresh = true) }
                                    )
                                }
                            }
                            else -> {
                                items(uiState.subjects, key = { it.id }) { subject ->
                                    SubjectCard(
                                        subject = subject,
                                        onClick = {
                                            onSubjectClick(course.id, subject.id, subject.title, course.title)
                                        },
                                        modifier = Modifier.padding(horizontal = 20.dp)
                                    )
                                }
                            }
                        }
                    } else {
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

@Composable
fun SubjectCard(
    subject: Subject,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("subject_card_${subject.id}")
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
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = subject.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val meta = buildList {
                    subject.chapterCount?.let { add("$it chapters") }
                    subject.lessonCount?.let { add("$it lessons") }
                }.joinToString(" • ").ifBlank { subject.description.ifBlank { "Tap to browse chapters" } }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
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
