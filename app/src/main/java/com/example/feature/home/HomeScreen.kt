package com.example.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.DateFormatter
import com.example.core.common.LocalAppStrings
import com.example.core.designsystem.components.AmarStudyLogoBadge
import com.example.core.designsystem.components.CompactFeaturedCourseCard
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.designsystem.components.ErrorStateView
import com.example.core.designsystem.components.HorizontalCourseSkeletonRow
import com.example.core.designsystem.components.ProviderSkeletonRow
import com.example.core.designsystem.components.SectionHeader
import com.example.core.designsystem.components.UserAvatar
import com.example.core.designsystem.theme.BrandOrange950
import com.example.domain.model.AppLanguage
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.ProviderCategory
import com.example.domain.model.WatchProgress
import java.text.NumberFormat
import java.time.LocalTime
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    language: AppLanguage,
    onCourseClick: (Long) -> Unit,
    onSeeAllCourses: () -> Unit,
    onProviderClick: (slug: String, name: String) -> Unit,
    onResumeLesson: (lessonId: Long, courseId: Long, lessonTitle: String, courseTitle: String, previewKey: String?) -> Unit,
    onProfileClick: () -> Unit,
    onSeeAllMyCourses: () -> Unit,
    onOpenAskAi: () -> Unit,
    onOpenMcqPractice: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val user by viewModel.currentUser.collectAsStateWithLifecycle()
    val watchHistory by viewModel.watchHistory.collectAsStateWithLifecycle()
    val bookmarkedIds by viewModel.bookmarkedIds.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current

    val greetingPrefix = remember(strings) {
        val hour = LocalTime.now().hour
        when {
            hour < 12 -> strings.greetingMorning
            hour < 17 -> strings.greetingAfternoon
            else -> strings.greetingEvening
        }
    }
    val displayName = user?.name?.trim()?.split(" ")?.firstOrNull().orEmpty().ifBlank {
        strings.guestLearner
    }

    val bangla = language == AppLanguage.BANGLA
    val thumbnails = remember(uiState.featuredCourses, uiState.enrolledCourses) {
        uiState.featuredCourses.mapNotNull { course ->
            course.thumbnailUrl?.takeIf(String::isNotBlank)?.let { course.id to it }
        }.toMap() + uiState.enrolledCourses.mapNotNull { course ->
            course.thumbnailUrl?.takeIf(String::isNotBlank)?.let { course.id to it }
        }.toMap()
    }

    PullToRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 900.dp)
                .fillMaxSize()
                .align(Alignment.TopCenter)
                .background(MaterialTheme.colorScheme.background)
                .testTag("home_list"),
            contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // AmarStudy Brand Header + Personalized Greeting + Profile Avatar
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AmarStudyLogoBadge(
                            size = 44.dp,
                            cornerRadius = 13.dp,
                            innerPadding = 6.dp,
                            shadowElevation = 3.dp,
                            contentDescription = strings.appName,
                            modifier = Modifier.testTag("home_brand_logo")
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.appName,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$greetingPrefix, $displayName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    UserAvatar(
                        name = user?.name ?: strings.appName,
                        size = 44.dp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .testTag("home_profile_avatar")
                            .clickable(onClick = onProfileClick)
                    )
                }
            }

            item(key = "study_shortcuts") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudyShortcut(
                        if (bangla) "কোর্স" else "Courses", Icons.Rounded.AutoStories,
                        Color(0xFFB74A1C), "home_courses_shortcut", onSeeAllCourses, Modifier.weight(1f)
                    )
                    StudyShortcut(
                        if (bangla) "প্রশ্নব্যাংক" else "Question bank", Icons.Rounded.Quiz,
                        Color(0xFF8B5225), "home_mcq_practice_card", onOpenMcqPractice, Modifier.weight(1f)
                    )
                    StudyShortcut(
                        if (bangla) "ডাউনলোড" else "Downloads", Icons.Rounded.DownloadForOffline,
                        Color(0xFF116957), "home_downloads_card", onOpenDownloads, Modifier.weight(1f)
                    )
                    StudyShortcut(
                        "Amar AI", Icons.Rounded.AutoAwesome, Color(0xFF78488A),
                        "home_ask_ai_banner", onOpenAskAi, Modifier.weight(1f)
                    )
                }
            }

            // Continue Watching section (synced GET /api/continue-watching + local fallback)
            if (watchHistory.isNotEmpty()) {
                item(key = "continue_watching_header") {
                    SectionHeader(
                        title = strings.continueWatching,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                item(key = "continue_watching_row") {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val cardWidth = (maxWidth * 0.70f).coerceIn(180.dp, 300.dp)
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(watchHistory.take(6), key = { it.storageKey }) { progress ->
                                ContinueWatchingCard(
                                    progress = progress,
                                    thumbnailUrl = thumbnails[progress.courseId],
                                    width = cardWidth,
                                    language = language,
                                    onClick = {
                                        onResumeLesson(
                                            progress.lessonId ?: -1L,
                                            progress.courseId,
                                            progress.lessonTitle,
                                            progress.courseTitle,
                                            progress.previewKey
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Enrolled Courses section (real /api/my-courses)
            if (uiState.enrolledCourses.isNotEmpty()) {
                item(key = "enrolled_header") {
                    SectionHeader(
                        title = strings.enrolledCourses,
                        actionText = strings.seeAll,
                        onActionClick = onSeeAllMyCourses,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                items(uiState.enrolledCourses.take(3), key = { "home_enrolled_${it.id}" }) { enrolled ->
                    HomeCourseRow(
                        course = enrolled,
                        onClick = { onCourseClick(enrolled.id) },
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }

            // Search input
            item(key = "search") {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = viewModel::onSearchQueryChange,
                    placeholder = { Text(text = strings.searchCoursesHint) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onSearchQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = if (bangla) "অনুসন্ধান মুছুন" else "Clear search"
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .testTag("home_search_input")
                )
            }

            // Live Course Providers (GET /api/providers) with distinct loading, empty, and error states
            item(key = "providers_section") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = strings.courseProviders,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    when {
                        uiState.isLoadingProviders -> {
                            ProviderSkeletonRow(
                                modifier = Modifier.padding(horizontal = 20.dp)
                            )
                        }
                        uiState.providersError != null && uiState.providers.isEmpty() -> {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                                    .testTag("providers_error_card"),
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = uiState.providersError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = viewModel::refresh) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(text = strings.retry)
                                    }
                                }
                            }
                        }
                        uiState.providers.isEmpty() -> {
                            Text(
                                text = "No course providers published yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(horizontal = 20.dp)
                                    .testTag("providers_empty_text")
                            )
                        }
                        else -> {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(uiState.providers, key = { it.id }) { provider ->
                                    ProviderCategoryCard(
                                        provider = provider,
                                        language = language,
                                        onClick = { onProviderClick(provider.slug, provider.name) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Featured Courses (real /api/courses)
            item(key = "featured_header") {
                SectionHeader(
                    title = strings.featuredCourses,
                    actionText = strings.seeAll,
                    onActionClick = onSeeAllCourses,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }

            item(key = "featured_content") {
                when {
                    uiState.isLoading -> {
                        HorizontalCourseSkeletonRow(
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }
                    uiState.coursesError != null && uiState.featuredCourses.isEmpty() -> {
                        ErrorStateView(
                            message = uiState.coursesError.orEmpty(),
                            errorKind = uiState.coursesErrorKind,
                            onRetry = viewModel::refresh
                        )
                    }
                    uiState.filteredFeaturedCourses.isEmpty() -> {
                        EmptyStateView(
                            icon = Icons.Rounded.School,
                            title = strings.noCoursesFound,
                            subtitle = strings.searchCoursesHint
                        )
                    }
                    else -> {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(uiState.filteredFeaturedCourses, key = { it.id }) { course ->
                                CompactFeaturedCourseCard(
                                    course = course,
                                    isBookmarked = course.id in bookmarkedIds,
                                    language = language,
                                    onClick = { onCourseClick(course.id) },
                                    onBookmarkToggle = { viewModel.toggleBookmark(course.id) }
                                )
                            }
                        }
                    }
                }
            }

            // Official AmarStudy Dashboard Hero Banner (preserves exact 16:9 ratio)
            item(key = "home_hero_banner") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .testTag("home_brand_banner"),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_amarstudy_banner),
                        contentDescription = strings.appName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    )
                }
            }


        }
    }
}

@Composable
private fun StudyShortcut(
    label: String,
    icon: ImageVector,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).testTag(tag)
            .clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(15.dp))
                .background(Brush.verticalGradient(listOf(accent, Color(0xFF292021)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ContinueWatchingCard(
    progress: WatchProgress,
    thumbnailUrl: String?,
    width: Dp,
    language: AppLanguage,
    onClick: () -> Unit
) {
    val percent = remember(language, progress.progressFraction) {
        NumberFormat.getPercentInstance(Locale.forLanguageTag(language.code)).format(progress.progressFraction)
    }
    Column(
        modifier = Modifier.width(width).clip(RoundedCornerShape(16.dp))
            .testTag("continue_watching_${progress.storageKey}")
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp))) {
            HomeCourseArtwork(thumbnailUrl, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))
            ))
            Box(
                modifier = Modifier.align(Alignment.Center).size(44.dp).clip(CircleShape)
                    .background(BrandOrange950.copy(alpha = 0.88f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White)
            }
            if (progress.durationMs > 0L) {
                Text(
                    text = percent,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                LinearProgressIndicator(
                    progress = { progress.progressFraction },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                    color = Color(0xFFFFA65A),
                    trackColor = Color.White.copy(alpha = 0.25f)
                )
            }
        }
        Text(
            text = progress.lessonTitle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (progress.courseTitle.isNotBlank()) {
            Text(
                text = progress.courseTitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HomeCourseRow(course: EnrolledCourse, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val expired = DateFormatter.isExpired(course.expiresAt)
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().testTag("enrolled_course_${course.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HomeCourseArtwork(
                thumbnailUrl = course.thumbnailUrl,
                modifier = Modifier.width(106.dp).aspectRatio(16f / 10f).clip(RoundedCornerShape(10.dp))
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(course.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    text = if (expired) strings.expiredLabel else strings.enrolledBadge,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun HomeCourseArtwork(thumbnailUrl: String?, modifier: Modifier) {
    val banner = painterResource(R.drawable.img_amarstudy_banner)
    AsyncImage(
        model = thumbnailUrl?.takeIf(String::isNotBlank),
        contentDescription = null,
        placeholder = banner,
        error = banner,
        fallback = banner,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}

private fun bundledProviderLogoRes(provider: ProviderCategory): Int? {
    val slug = provider.slug.lowercase(Locale.US).trim()
    val name = provider.name.lowercase(Locale.US).trim()
    return when {
        slug == "acs" || slug.startsWith("acs-") || slug.startsWith("acs_") ||
            name == "acs" || name.startsWith("acs ") -> R.drawable.img_provider_acs_1797028558350
        "udvash" in slug || "udvash" in name -> R.drawable.img_provider_udvash_1797028559473
        "fahad" in slug || "fahad" in name -> R.drawable.img_provider_fahad_1797028561897
        else -> null
    }
}

@Composable
private fun ProviderCategoryCard(
    provider: ProviderCategory,
    language: AppLanguage,
    onClick: () -> Unit
) {
    val accent = Color(provider.accentHex)
    val displayName = if (language == AppLanguage.BANGLA) provider.banglaName else provider.name
    val bundledLogoRes = remember(provider.slug, provider.name) { bundledProviderLogoRes(provider) }
    val remoteLogoUrl = provider.logoUrl?.trim()?.takeIf { it.isNotEmpty() }
    var remoteLoadFailed by remember(remoteLogoUrl) { mutableStateOf(false) }

    val showRemoteLogo = remoteLogoUrl != null && !remoteLoadFailed
    val showLogoTile = showRemoteLogo || bundledLogoRes != null

    Card(
        modifier = Modifier
            .width(116.dp)
            .height(84.dp)
            .testTag("provider_card_${provider.slug}")
            .semantics(mergeDescendants = true) {
                contentDescription = displayName
            }
            .clickable(role = Role.Button, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (showLogoTile) Color.White else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        when {
            showRemoteLogo -> {
                val fallbackPainter = bundledLogoRes?.let { painterResource(id = it) }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = remoteLogoUrl,
                        contentDescription = null,
                        placeholder = fallbackPainter,
                        error = fallbackPainter,
                        fallback = fallbackPainter,
                        onError = {
                            if (bundledLogoRes == null) {
                                remoteLoadFailed = true
                            }
                        },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            bundledLogoRes != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = bundledLogoRes),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            else -> {
                val fallbackIcon = if (provider.slug.equals("other", ignoreCase = true)) {
                    Icons.Rounded.AutoStories
                } else {
                    Icons.Rounded.School
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = fallbackIcon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
