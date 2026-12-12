package com.example.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.LocalAppStrings
import com.example.core.designsystem.components.AmarStudyLogoBadge
import com.example.core.designsystem.components.CompactFeaturedCourseCard
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.designsystem.components.EnrolledCourseCard
import com.example.core.designsystem.components.ErrorStateView
import com.example.core.designsystem.components.HorizontalCourseSkeletonRow
import com.example.core.designsystem.components.ProviderSkeletonRow
import com.example.core.designsystem.components.SectionHeader
import com.example.core.designsystem.components.UserAvatar
import com.example.core.designsystem.theme.Amber400
import com.example.core.designsystem.theme.BrandOrange700
import com.example.core.designsystem.theme.BrandOrange900
import com.example.core.designsystem.theme.BrandOrange950
import com.example.domain.model.AppLanguage
import com.example.domain.model.ProviderCategory
import com.example.domain.model.WatchProgress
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

    PullToRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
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
                                    contentDescription = "Clear search"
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

            // Compact Interactive Tutor Quick-Launch Banner
            item(key = "gemini_quick_banner") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.linearGradient(listOf(BrandOrange950, BrandOrange900, BrandOrange700))
                        )
                        .clickable(onClick = onOpenAskAi)
                        .testTag("home_ask_ai_banner")
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(44.dp),
                            shape = RoundedCornerShape(13.dp),
                            color = Color.White.copy(alpha = 0.16f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoGraph,
                                    contentDescription = null,
                                    tint = Amber400,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.askAiTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = strings.askAiSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = strings.askAiTitle,
                            tint = Color.White.copy(alpha = 0.92f)
                        )
                    }
                }
            }

            // Study Tools Row: MCQ Practice + Encrypted Offline Downloads
            item(key = "study_tools_row") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_mcq_practice_card")
                            .clickable(role = Role.Button, onClick = onOpenMcqPractice),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(40.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Quiz,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "MCQ Practice",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Topic & board bank",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Card(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_downloads_card")
                            .clickable(role = Role.Button, onClick = onOpenDownloads),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(40.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.DownloadForOffline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Downloads",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Offline lessons",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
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
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(watchHistory.take(6), key = { it.storageKey }) { progress ->
                            ContinueWatchingCard(
                                progress = progress,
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
                    EnrolledCourseCard(
                        course = enrolled,
                        onClick = { onCourseClick(enrolled.id) },
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    progress: WatchProgress,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .width(260.dp)
            .testTag("continue_watching_${progress.storageKey}")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = progress.lessonTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = progress.courseTitle.ifBlank {
                            if (progress.isSyncedFromServer) "Synced progress" else "Local preview"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progress.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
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
