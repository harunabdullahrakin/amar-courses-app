package com.example.feature.mycourses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.LocalAppStrings
import com.example.core.designsystem.components.CourseCardSkeleton
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.designsystem.components.EnrolledCourseCard
import com.example.core.designsystem.components.ErrorStateView
import com.example.core.designsystem.components.SectionHeader
import com.example.domain.model.groupEnrolledCoursesByArchiveYear

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyCoursesScreen(
    onCourseClick: (Long) -> Unit,
    onExploreCatalog: () -> Unit,
    onSignInClick: () -> Unit,
    viewModel: MyCoursesViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current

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
                .testTag("my_courses_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "my_courses_header") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = strings.myCoursesTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (uiState.isAuthenticated && uiState.courses.isNotEmpty()) {
                        Text(
                            text = "${uiState.courses.size} active course${if (uiState.courses.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            when {
                !uiState.isAuthenticated -> {
                    item {
                        EmptyStateView(
                            icon = Icons.Rounded.Lock,
                            title = strings.signInRequired,
                            subtitle = strings.signInRequiredHint,
                            actionLabel = strings.goToLogin,
                            onActionClick = onSignInClick
                        )
                    }
                }
                uiState.isLoading -> {
                    items(3) { CourseCardSkeleton() }
                }
                uiState.errorMessage != null && uiState.courses.isEmpty() -> {
                    item {
                        ErrorStateView(
                            message = uiState.errorMessage.orEmpty(),
                            errorKind = uiState.errorKind,
                            onRetry = viewModel::refresh
                        )
                    }
                }
                uiState.courses.isEmpty() -> {
                    item {
                        EmptyStateView(
                            icon = Icons.Rounded.School,
                            title = strings.noEnrolledCourses,
                            subtitle = strings.noEnrolledCoursesHint,
                            actionLabel = strings.exploreCatalog,
                            onActionClick = onExploreCatalog
                        )
                    }
                }
                else -> {
                    val activeCourses = uiState.courses.filter { !it.isArchived }
                    val archivedGroups = groupEnrolledCoursesByArchiveYear(uiState.courses.filter { it.isArchived })

                    if (archivedGroups.isEmpty()) {
                        items(uiState.courses, key = { it.id }) { enrolled ->
                            EnrolledCourseCard(
                                course = enrolled,
                                onClick = { onCourseClick(enrolled.id) }
                            )
                        }
                    } else {
                        if (activeCourses.isNotEmpty()) {
                            item(key = "my_courses_active_header") {
                                SectionHeader(
                                    title = strings.activeCoursesLabel,
                                    modifier = Modifier.testTag("my_courses_active_header")
                                )
                            }
                            items(activeCourses, key = { it.id }) { enrolled ->
                                EnrolledCourseCard(
                                    course = enrolled,
                                    onClick = { onCourseClick(enrolled.id) }
                                )
                            }
                        }

                        archivedGroups.forEach { (yearLabel, groupCourses) ->
                            item(key = "my_courses_archive_header_$yearLabel") {
                                SectionHeader(
                                    title = yearLabel,
                                    modifier = Modifier.testTag("my_courses_archive_header_$yearLabel")
                                )
                            }
                            items(groupCourses, key = { it.id }) { enrolled ->
                                EnrolledCourseCard(
                                    course = enrolled,
                                    onClick = { onCourseClick(enrolled.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
