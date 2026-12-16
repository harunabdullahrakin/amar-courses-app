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
import androidx.compose.material.icons.rounded.Refresh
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
import com.example.core.designsystem.components.PreviewBanner
import com.example.core.designsystem.components.PublicCourseCard
import com.example.core.designsystem.components.SectionHeader
import com.example.domain.model.AppLanguage
import com.example.domain.model.CatalogStructure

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
    val archiveYears = uiState.availableArchiveYears(bookmarkedIds)
    val activeCourses = uiState.activeVisibleCourses(bookmarkedIds)
    val archivedGroups = uiState.archivedVisibleCoursesByYear(bookmarkedIds)
    val isBangla = language == AppLanguage.BANGLA

    LaunchedEffect(providerSlug) {
        viewModel.loadForProvider(providerSlug, forceRefresh = true)
    }

    val activeTitle = when {
        uiState.selectedProviderSlug == null && titleOverride == null -> strings.catalogTitle
        uiState.selectedProviderSlug == CatalogStructure.UNASSIGNED_PROVIDER_SLUG -> strings.unassignedCoursesTitle
        uiState.selectedProviderSlug != null ->
            uiState.providers.firstOrNull { it.slug.equals(uiState.selectedProviderSlug, ignoreCase = true) }?.name
                ?: titleOverride
                ?: strings.catalogTitle
        else -> titleOverride ?: strings.catalogTitle
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = activeTitle,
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
                actions = {
                    IconButton(
                        onClick = viewModel::refresh,
                        modifier = Modifier.testTag("catalog_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = strings.refreshLabel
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

                if (uiState.isOfflineCatalog) {
                    item(key = "catalog_offline_banner", span = { GridItemSpan(maxLineSpan) }) {
                        PreviewBanner(text = strings.offlineCatalogNotice)
                    }
                }

                if (uiState.providers.isNotEmpty() || uiState.unassignedCourses.isNotEmpty()) {
                    item(key = "catalog_providers", span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "provider_all") {
                                FilterChip(
                                    selected = uiState.selectedProviderSlug == null,
                                    onClick = { viewModel.selectProvider(null) },
                                    label = { Text(if (isBangla) "সব প্রোভাইডার" else "All providers") },
                                    modifier = Modifier.testTag("catalog_provider_chip_all")
                                )
                            }
                            items(uiState.providers.size, key = { idx -> "prov_${uiState.providers[idx].id}" }) { idx ->
                                val provider = uiState.providers[idx]
                                FilterChip(
                                    selected = uiState.selectedProviderSlug.equals(provider.slug, ignoreCase = true),
                                    onClick = { viewModel.selectProvider(provider.slug) },
                                    label = { Text(provider.name) },
                                    modifier = Modifier.testTag("catalog_provider_chip_${provider.slug}")
                                )
                            }
                            if (uiState.unassignedCourses.isNotEmpty()) {
                                item(key = "provider_unassigned") {
                                    FilterChip(
                                        selected = uiState.selectedProviderSlug == CatalogStructure.UNASSIGNED_PROVIDER_SLUG,
                                        onClick = { viewModel.selectProvider(CatalogStructure.UNASSIGNED_PROVIDER_SLUG) },
                                        label = { Text(strings.unassignedCoursesTitle) },
                                        modifier = Modifier.testTag("catalog_provider_chip_unassigned")
                                    )
                                }
                            }
                        }
                    }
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
                        if (archiveYears.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item(key = "year_all") {
                                    FilterChip(
                                        selected = uiState.selectedArchiveYear == null,
                                        onClick = { viewModel.selectArchiveYear(null) },
                                        label = { Text(strings.allYearsLabel) },
                                        modifier = Modifier.testTag("catalog_year_chip_all")
                                    )
                                }
                                item(key = "year_active") {
                                    FilterChip(
                                        selected = uiState.selectedArchiveYear == CoursesCatalogUiState.ARCHIVE_SCOPE_ACTIVE_ONLY,
                                        onClick = {
                                            viewModel.selectArchiveYear(CoursesCatalogUiState.ARCHIVE_SCOPE_ACTIVE_ONLY)
                                        },
                                        label = { Text(strings.activeCoursesLabel) },
                                        modifier = Modifier.testTag("catalog_year_chip_active")
                                    )
                                }
                                items(archiveYears.size, key = { idx -> "year_${archiveYears[idx]}" }) { idx ->
                                    val yearLabel = archiveYears[idx]
                                    FilterChip(
                                        selected = uiState.selectedArchiveYear == yearLabel,
                                        onClick = { viewModel.selectArchiveYear(yearLabel) },
                                        label = { Text(yearLabel) },
                                        modifier = Modifier.testTag("catalog_year_chip_$yearLabel")
                                    )
                                }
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
                            val filtersActive = uiState.query.isNotBlank() ||
                                uiState.filter != CourseFilter.ALL ||
                                uiState.selectedArchiveYear != null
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
                        if (activeCourses.isNotEmpty()) {
                            if (archivedGroups.isNotEmpty()) {
                                item(key = "catalog_active_header", span = { GridItemSpan(maxLineSpan) }) {
                                    SectionHeader(
                                        title = strings.activeCoursesLabel,
                                        modifier = Modifier.testTag("catalog_active_header")
                                    )
                                }
                            }
                            items(activeCourses, key = { it.id }) { course ->
                                PublicCourseCard(
                                    course = course,
                                    isBookmarked = course.id in bookmarkedIds,
                                    language = language,
                                    onClick = { onCourseClick(course.id) },
                                    onBookmarkToggle = { viewModel.toggleBookmark(course.id) }
                                )
                            }
                        }

                        archivedGroups.forEach { (yearLabel, groupCourses) ->
                            item(key = "archive_header_$yearLabel", span = { GridItemSpan(maxLineSpan) }) {
                                SectionHeader(
                                    title = yearLabel,
                                    modifier = Modifier.testTag("archive_year_header_$yearLabel")
                                )
                            }
                            items(groupCourses, key = { it.id }) { course ->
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
}
