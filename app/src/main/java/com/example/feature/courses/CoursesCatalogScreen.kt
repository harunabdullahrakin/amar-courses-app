package com.example.feature.courses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.LocalAppStrings
import com.example.core.designsystem.components.CourseCardSkeleton
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.designsystem.components.ErrorStateView
import com.example.core.designsystem.components.PublicCourseCard
import com.example.domain.model.AppLanguage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoursesCatalogScreen(
    language: AppLanguage,
    titleOverride: String? = null,
    providerSlug: String? = null,
    onNavigateBack: () -> Unit,
    onCourseClick: (Long) -> Unit,
    viewModel: CoursesCatalogViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val bookmarkedIds by viewModel.bookmarkedIds.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val visibleCourses = uiState.visibleCourses(bookmarkedIds)
    val isBangla = language == AppLanguage.BANGLA

    LaunchedEffect(providerSlug) {
        viewModel.loadForProvider(providerSlug)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = titleOverride ?: strings.catalogTitle,
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("catalog_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Navigate back"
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
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(320.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("catalog_course_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "catalog_search", span = { GridItemSpan(maxLineSpan) }) {
                    OutlinedTextField(
                        value = uiState.query,
                        onValueChange = viewModel::onQueryChange,
                        placeholder = { Text(text = strings.searchCoursesHint) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (uiState.query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onQueryChange("") }) {
                                    Icon(imageVector = Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("catalog_search_input")
                    )
                }

                item(key = "catalog_filters", span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(CourseFilter.entries.size) { index ->
                                val filter = CourseFilter.entries[index]
                                val label = when (filter) {
                                    CourseFilter.ALL -> if (isBangla) "সব কোর্স" else "All courses"
                                    CourseFilter.FREE -> if (isBangla) "ফ্রি" else "Free"
                                    CourseFilter.SAVED -> if (isBangla) "সংরক্ষিত" else "Saved"
                                }
                                FilterChip(
                                    selected = uiState.filter == filter,
                                    onClick = { viewModel.selectFilter(filter) },
                                    label = { Text(label) }
                                )
                            }
                        }
                        if (!uiState.isLoading && uiState.courses.isNotEmpty()) {
                            val count = visibleCourses.size
                            Text(
                                text = if (isBangla) "$count টি কোর্স" else "$count ${if (count == 1) "course" else "courses"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (uiState.errorMessage != null && uiState.courses.isNotEmpty()) {
                    item(key = "catalog_refresh_error", span = { GridItemSpan(maxLineSpan) }) {
                        ErrorStateView(
                            message = uiState.errorMessage.orEmpty(),
                            errorKind = uiState.errorKind,
                            onRetry = viewModel::refresh
                        )
                    }
                }

                when {
                    uiState.isLoading -> {
                        items(3) { CourseCardSkeleton() }
                    }
                    uiState.errorMessage != null && uiState.courses.isEmpty() -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ErrorStateView(
                                message = uiState.errorMessage.orEmpty(),
                                errorKind = uiState.errorKind,
                                onRetry = viewModel::refresh
                            )
                        }
                    }
                    visibleCourses.isEmpty() -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            val filtersActive = uiState.query.isNotBlank() || uiState.filter != CourseFilter.ALL
                            EmptyStateView(
                                icon = Icons.AutoMirrored.Rounded.MenuBook,
                                title = strings.noCoursesFound,
                                subtitle = if (filtersActive) {
                                    if (isBangla) "অন্য শব্দ বা ফিল্টার দিয়ে খুঁজুন।" else "Try a different search or filter."
                                } else if (providerSlug != null) {
                                    "No courses are listed under this provider yet."
                                } else {
                                    strings.searchCoursesHint
                                },
                                actionLabel = if (filtersActive) (if (isBangla) "ফিল্টার মুছুন" else "Clear filters") else null,
                                onActionClick = if (filtersActive) viewModel::resetFilters else null
                            )
                        }
                    }
                    else -> {
                        items(visibleCourses, key = { it.id }) { course ->
                            PublicCourseCard(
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
    }
}
