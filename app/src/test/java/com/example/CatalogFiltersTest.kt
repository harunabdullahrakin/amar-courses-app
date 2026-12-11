package com.example

import com.example.domain.model.Course
import com.example.feature.courses.CourseFilter
import com.example.feature.courses.CoursesCatalogUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogFiltersTest {
    private val courses = listOf(
        Course(1L, "Physics", "Motion basics", null, 0L),
        Course(2L, "Physics II", "Vectors in motion", null, 15000L),
        Course(3L, "Mathematics", "Algebra basics", null, 0L)
    )

    @Test
    fun searchCombinesTitleAndDescriptionWithFreeFilter() {
        val state = CoursesCatalogUiState(courses = courses, query = "  pHySiCs  motion ", filter = CourseFilter.FREE)
        assertEquals(listOf(1L), state.visibleCourses(emptySet()).map { it.id })
    }

    @Test
    fun savedFilterRespondsToLiveFavoriteIds() {
        val state = CoursesCatalogUiState(courses = courses, filter = CourseFilter.SAVED)
        assertEquals(listOf(2L), state.visibleCourses(setOf(2L, 99L)).map { it.id })
        assertEquals(emptyList<Course>(), state.visibleCourses(emptySet()))
    }
}
