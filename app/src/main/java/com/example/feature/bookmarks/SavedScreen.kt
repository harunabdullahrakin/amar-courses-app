package com.example.feature.bookmarks

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.LocalAppStrings
import com.example.core.designsystem.components.CourseCardSkeleton
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.designsystem.components.ErrorStateView
import com.example.core.designsystem.components.LessonRowSkeleton
import com.example.core.designsystem.components.PublicCourseCard
import com.example.domain.model.AppLanguage
import com.example.domain.model.LessonBookmark

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedScreen(
    language: AppLanguage,
    onCourseClick: (Long) -> Unit,
    onLessonClick: (lessonId: Long, courseId: Long, chapterId: Long, courseTitle: String) -> Unit,
    onExploreCatalog: () -> Unit,
    onSignInClick: () -> Unit,
    viewModel: SavedViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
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
                .testTag("saved_courses_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "saved_header") {
                Text(
                    text = strings.savedTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item(key = "saved_tabs") {
                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.background
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = {
                            Text(
                                text = strings.lessonBookmarksTab,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("tab_synced_lesson_bookmarks")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            Text(
                                text = strings.courseFavoritesTab,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("tab_local_course_favorites")
                    )
                }
            }

            if (selectedTab == 0) {
                if (uiState.isAuthenticated && uiState.lessonBookmarksError != null && uiState.lessonBookmarks.isNotEmpty()) {
                    item(key = "lessons_inline_error") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lesson_bookmarks_inline_error"),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = uiState.lessonBookmarksError.orEmpty(),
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
                }

                when {
                    !uiState.isAuthenticated -> {
                        item(key = "lessons_signin") {
                            EmptyStateView(
                                icon = Icons.Rounded.Lock,
                                title = strings.signInRequired,
                                subtitle = strings.signInToSyncBookmarks,
                                actionLabel = strings.goToLogin,
                                onActionClick = onSignInClick
                            )
                        }
                    }
                    uiState.isLoadingLessonBookmarks -> {
                        items(4) { LessonRowSkeleton() }
                    }
                    uiState.lessonBookmarksError != null && uiState.lessonBookmarks.isEmpty() -> {
                        item(key = "lessons_error") {
                            ErrorStateView(
                                message = uiState.lessonBookmarksError.orEmpty(),
                                errorKind = uiState.lessonBookmarksErrorKind,
                                onRetry = viewModel::refresh
                            )
                        }
                    }
                    uiState.lessonBookmarks.isEmpty() -> {
                        item(key = "lessons_empty") {
                            EmptyStateView(
                                icon = Icons.Rounded.BookmarkBorder,
                                title = strings.noBookmarkedLessons,
                                subtitle = strings.noBookmarkedLessonsHint
                            )
                        }
                    }
                    else -> {
                        items(uiState.lessonBookmarks, key = { "lesson_bm_${it.lessonId}" }) { bookmark ->
                            SyncedLessonBookmarkCard(
                                bookmark = bookmark,
                                onClick = {
                                    onLessonClick(
                                        bookmark.lessonId,
                                        bookmark.courseId ?: 0L,
                                        bookmark.chapterId ?: 0L,
                                        bookmark.courseTitle
                                    )
                                },
                                onRemove = { viewModel.removeLessonBookmark(bookmark.lessonId) }
                            )
                        }
                    }
                }
            } else {
                when {
                    uiState.isLoadingCourses -> {
                        items(2) { CourseCardSkeleton() }
                    }
                    uiState.coursesError != null && uiState.favoriteCourses.isEmpty() -> {
                        item(key = "courses_error") {
                            ErrorStateView(
                                message = uiState.coursesError.orEmpty(),
                                errorKind = uiState.coursesErrorKind,
                                onRetry = viewModel::refresh
                            )
                        }
                    }
                    uiState.favoriteCourses.isEmpty() -> {
                        item(key = "courses_empty") {
                            EmptyStateView(
                                icon = Icons.Rounded.BookmarkBorder,
                                title = strings.noSavedCourses,
                                subtitle = strings.noSavedCoursesHint,
                                actionLabel = strings.exploreCatalog,
                                onActionClick = onExploreCatalog
                            )
                        }
                    }
                    else -> {
                        items(uiState.favoriteCourses, key = { "course_fav_${it.id}" }) { course ->
                            PublicCourseCard(
                                course = course,
                                isBookmarked = true,
                                language = language,
                                onClick = { onCourseClick(course.id) },
                                onBookmarkToggle = { viewModel.removeCourseFavorite(course.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncedLessonBookmarkCard(
    bookmark: LessonBookmark,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lesson_bookmark_card_${bookmark.lessonId}")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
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
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = bookmark.lessonTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (bookmark.courseTitle.isNotBlank()) {
                    Text(
                        text = bookmark.courseTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("remove_lesson_bookmark_${bookmark.lessonId}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bookmark,
                    contentDescription = "Remove lesson bookmark",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
