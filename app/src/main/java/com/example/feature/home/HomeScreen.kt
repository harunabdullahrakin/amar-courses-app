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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.CloudOff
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.core.designsystem.theme.BrandOrange500
import com.example.core.designsystem.theme.Emerald500
import com.example.core.designsystem.theme.TileAmberDark
import com.example.core.designsystem.theme.TileAmberLight
import com.example.core.designsystem.theme.TileBlueDark
import com.example.core.designsystem.theme.TileBlueLight
import com.example.core.designsystem.theme.TileCoralDark
import com.example.core.designsystem.theme.TileCoralLight
import com.example.core.designsystem.theme.TileVioletDark
import com.example.core.designsystem.theme.TileVioletLight
import com.example.domain.model.AppLanguage
import com.example.domain.model.ProviderCategory
import com.example.domain.model.WatchProgress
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
    val activityCount = (watchHistory.size + uiState.enrolledCourses.size).coerceAtLeast(watchHistory.size)

    LaunchedEffect(Unit) {
        viewModel.refreshOnEntry()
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
            contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Compact Top Bar: Streak/Activity Pill (left) · Brand Wordmark (center) · Avatar (right)
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .clickable(onClick = onSeeAllMyCourses)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocalFireDepartment,
                                contentDescription = null,
                                tint = BrandOrange500,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = activityCount.toString(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AmarStudyLogoBadge(
                            size = 34.dp,
                            cornerRadius = 10.dp,
                            innerPadding = 4.dp,
                            shadowElevation = 2.dp,
                            contentDescription = strings.appName,
                            modifier = Modifier.testTag("home_brand_logo")
                        )
                        Text(
                            text = strings.appName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = viewModel::refresh,
                            modifier = Modifier.testTag("home_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = strings.refreshLabel,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        UserAvatar(
                            name = user?.name ?: strings.appName,
                            avatarId = user?.avatarId,
                            size = 40.dp,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .testTag("home_profile_avatar")
                                .clickable(onClick = onProfileClick)
                        )
                    }
                }
            }

            if (uiState.isOfflineCatalog) {
                item(key = "offline_banner") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .testTag("home_offline_banner"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = strings.offlineCatalogNotice,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onOpenDownloads) {
                                Text(text = strings.offlineDownloads)
                            }
                        }
                    }
                }
            }

            // 4-Column Colorful App-Icon Quick Action Tiles (Lessons · MCQ Bank · Downloads · Amar AI)
            item(key = "quick_action_grid") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    QuickActionAppTile(
                        label = if (language == AppLanguage.BANGLA) "লেসন'স" else "Lessons",
                        icon = Icons.Rounded.PlayArrow,
                        gradient = listOf(TileBlueLight, TileBlueDark),
                        onClick = onSeeAllMyCourses,
                        modifier = Modifier.weight(1f)
                    )
                    QuickActionAppTile(
                        label = if (language == AppLanguage.BANGLA) "প্রশ্নব্যাংক" else "MCQ Bank",
                        icon = Icons.Rounded.Quiz,
                        gradient = listOf(TileAmberLight, TileAmberDark),
                        onClick = onOpenMcqPractice,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_mcq_practice_card")
                    )
                    QuickActionAppTile(
                        label = if (language == AppLanguage.BANGLA) "ডাউনলোড" else "Downloads",
                        icon = Icons.Rounded.DownloadForOffline,
                        gradient = listOf(TileCoralLight, TileCoralDark),
                        onClick = onOpenDownloads,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_downloads_card")
                    )
                    QuickActionAppTile(
                        label = if (language == AppLanguage.BANGLA) "আমার AI" else "Amar AI",
                        icon = Icons.Rounded.AutoAwesome,
                        gradient = listOf(TileVioletLight, TileVioletDark),
                        borderGlow = TileVioletLight.copy(alpha = 0.65f),
                        onClick = onOpenAskAi,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_ask_ai_banner")
                    )
                }
            }

            // Sleek Search Pill
            item(key = "search") {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = viewModel::onSearchQueryChange,
                    placeholder = {
                        Text(
                            text = strings.searchCoursesHint,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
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
                    shape = RoundedCornerShape(14.dp),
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

            // Continue Watching Carousel (16:9 thumbnail + progress pill + title & subtitle below)
            if (watchHistory.isNotEmpty()) {
                item(key = "continue_watching_header") {
                    SectionHeader(
                        title = strings.continueWatching,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                item(key = "continue_watching_row") {
                    val courseThumbnailsById = remember(
                        uiState.enrolledCourses,
                        uiState.featuredCourses,
                        uiState.unassignedCourses
                    ) {
                        buildMap<Long, String> {
                            uiState.unassignedCourses.forEach { course ->
                                course.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { put(course.id, it) }
                            }
                            uiState.featuredCourses.forEach { course ->
                                course.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { put(course.id, it) }
                            }
                            uiState.enrolledCourses.forEach { course ->
                                course.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { put(course.id, it) }
                            }
                        }
                    }
                    val courseThumbnailsByTitle = remember(
                        uiState.enrolledCourses,
                        uiState.featuredCourses,
                        uiState.unassignedCourses
                    ) {
                        buildMap<String, String> {
                            uiState.unassignedCourses.forEach { course ->
                                val thumb = course.thumbnailUrl?.takeIf { it.isNotBlank() } ?: return@forEach
                                put(course.title.trim().lowercase(Locale.US), thumb)
                            }
                            uiState.featuredCourses.forEach { course ->
                                val thumb = course.thumbnailUrl?.takeIf { it.isNotBlank() } ?: return@forEach
                                put(course.title.trim().lowercase(Locale.US), thumb)
                            }
                            uiState.enrolledCourses.forEach { course ->
                                val thumb = course.thumbnailUrl?.takeIf { it.isNotBlank() } ?: return@forEach
                                put(course.title.trim().lowercase(Locale.US), thumb)
                            }
                        }
                    }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(watchHistory.take(6), key = { it.storageKey }) { progress ->
                            val fallbackThumb = progress.thumbnailUrl?.takeIf { it.isNotBlank() }
                                ?: courseThumbnailsById[progress.courseId]
                                ?: courseThumbnailsByTitle[progress.courseTitle.trim().lowercase(Locale.US)]
                            ContinueWatchingCard(
                                progress = progress,
                                fallbackThumbnailUrl = fallbackThumb,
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

            // Live Course Providers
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
                        uiState.providers.isEmpty() && uiState.unassignedCourses.isEmpty() -> {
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
                                if (uiState.unassignedCourses.isNotEmpty()) {
                                    item(key = "provider_unassigned") {
                                        ProviderCategoryCard(
                                            provider = ProviderCategory(
                                                id = -1001L,
                                                slug = com.example.domain.model.CatalogStructure.UNASSIGNED_PROVIDER_SLUG,
                                                name = strings.unassignedCoursesTitle,
                                                banglaName = strings.unassignedCoursesTitle,
                                                tagline = strings.unassignedCoursesTitle,
                                                accentHex = 0xFF0284C7L,
                                                courseCount = uiState.unassignedCourses.size
                                            ),
                                            language = language,
                                            onClick = {
                                                onProviderClick(
                                                    com.example.domain.model.CatalogStructure.UNASSIGNED_PROVIDER_SLUG,
                                                    strings.unassignedCoursesTitle
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Enrolled Courses section (stacked horizontal cards)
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

            // Featured Courses (stacked horizontal split cards matching reference layout)
            item(key = "featured_header") {
                SectionHeader(
                    title = strings.featuredCourses,
                    actionText = strings.seeAll,
                    onActionClick = onSeeAllCourses,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }

            when {
                uiState.isLoading -> {
                    item(key = "featured_skeleton") {
                        HorizontalCourseSkeletonRow(
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }
                }
                uiState.coursesError != null && uiState.featuredCourses.isEmpty() -> {
                    item(key = "featured_error") {
                        ErrorStateView(
                            message = uiState.coursesError.orEmpty(),
                            errorKind = uiState.coursesErrorKind,
                            onRetry = viewModel::refresh
                        )
                    }
                }
                uiState.filteredFeaturedCourses.isEmpty() -> {
                    item(key = "featured_empty") {
                        EmptyStateView(
                            icon = Icons.Rounded.School,
                            title = strings.noCoursesFound,
                            subtitle = strings.searchCoursesHint
                        )
                    }
                }
                else -> {
                    items(uiState.filteredFeaturedCourses.take(12), key = { "featured_${it.id}" }) { course ->
                        CompactFeaturedCourseCard(
                            course = course,
                            isBookmarked = course.id in bookmarkedIds,
                            language = language,
                            onClick = { onCourseClick(course.id) },
                            onBookmarkToggle = { viewModel.toggleBookmark(course.id) },
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionAppTile(
    label: String,
    icon: ImageVector,
    gradient: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderGlow: Color? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            modifier = Modifier.size(58.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color.Transparent,
            border = borderGlow?.let { BorderStroke(1.5.dp, it) },
            shadowElevation = 4.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(gradient)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ContinueWatchingCard(
    progress: WatchProgress,
    fallbackThumbnailUrl: String?,
    language: AppLanguage,
    onClick: () -> Unit
) {
    val pct = (progress.progressFraction * 100f).toInt().coerceIn(0, 100)
    val badgeText = if (language == AppLanguage.BANGLA) "$pct% দেখা হয়েছে" else "$pct% watched"

    Column(
        modifier = Modifier
            .width(236.dp)
            .testTag("continue_watching_${progress.storageKey}")
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                com.example.core.designsystem.components.LessonThumbnail(
                    lessonId = progress.lessonId,
                    modifier = Modifier.fillMaxSize(),
                    contentDescription = progress.lessonTitle
                ) {
                    if (!fallbackThumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = fallbackThumbnailUrl,
                            contentDescription = progress.lessonTitle,
                            placeholder = painterResource(id = R.drawable.img_course_placeholder_1796983730084),
                            error = painterResource(id = R.drawable.img_course_placeholder_1796983730084),
                            fallback = painterResource(id = R.drawable.img_course_placeholder_1796983730084),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.img_course_placeholder_1796983730084),
                            contentDescription = progress.lessonTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.48f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.58f)
                            )
                        )
                )
                Surface(
                    modifier = Modifier.align(Alignment.Center),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.48f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier.size(40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 8.dp, bottom = 10.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF0F172A).copy(alpha = 0.86f)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                LinearProgressIndicator(
                    progress = { progress.progressFraction },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp),
                    color = Emerald500,
                    trackColor = Color.White.copy(alpha = 0.28f)
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = progress.lessonTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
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
