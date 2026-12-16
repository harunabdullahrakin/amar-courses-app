package com.example

import com.example.core.common.AppResult
import com.example.core.network.FlexBooleanAdapter
import com.example.data.model.CourseDto
import com.example.data.model.EnrolledCourseDto
import com.example.data.model.toDomain
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Course
import com.example.domain.model.CourseStructure
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.ProviderCategory
import com.example.domain.model.groupCoursesByArchiveYear
import com.example.domain.model.groupEnrolledCoursesByArchiveYear
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.usecase.GetCatalogStructureUseCase
import com.example.feature.courses.CourseFilter
import com.example.feature.courses.CoursesCatalogUiState
import com.example.feature.courses.CoursesCatalogViewModel
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ArchiveGroupingTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var moshi: Moshi

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun dtosAndDomainModels_parseArchiveFlagsAndExtractArchiveYearLabels() {
        val courseJson = """
            {
              "id": 401,
              "title": "ACS HSC Batch Archive",
              "academic_year": "2024",
              "is_archived": true,
              "price_paisa": 0
            }
        """.trimIndent()
        val course = moshi.adapter(CourseDto::class.java).fromJson(courseJson)!!.toDomain()
        assertTrue(course.isArchived)
        assertEquals("2024", course.archiveYear)
        assertEquals("2024 Archive", course.archiveYearLabel)

        val enrolledJson = """
            {
              "id": 502,
              "title": "Udvash Engineering Archive 2025",
              "category": "Archive",
              "price_paisa": 50000
            }
        """.trimIndent()
        val enrolled = moshi.adapter(EnrolledCourseDto::class.java).fromJson(enrolledJson)!!.toDomain()
        assertTrue(enrolled.isArchived)
        assertEquals("2025", enrolled.archiveYear)
        assertEquals("2025 Archive", enrolled.archiveYearLabel)

        val activeCourse = Course(10L, "HSC 2026 Physics Cycle 1", "Live batch", null, 10000L)
        assertFalse(activeCourse.isArchived)
        assertNull(activeCourse.archiveYear)
        assertNull(activeCourse.archiveYearLabel)
    }

    @Test
    fun yearGroupingAndCatalogViewModelFiltering_separatesActiveFromDescendingYearArchives() = runTest(testDispatcher) {
        val courses = listOf(
            Course(1L, "HSC 2026 Physics", "Active cycle", null, 0L),
            Course(2L, "Physics Archive Batch", "Old batch", null, 0L, academicYear = "2024", isArchivedFlag = true),
            Course(3L, "Chemistry Archive 2025", "Old batch", null, 15000L, category = "Archive"),
            Course(4L, "Legacy Foundation Archive", "Undated archive", null, 0L, isArchivedFlag = true)
        )

        val grouped = groupCoursesByArchiveYear(courses.filter { it.isArchived })
        assertEquals(listOf("2025 Archive", "2024 Archive", "Archive"), grouped.map { it.first })
        assertEquals(listOf(3L), grouped[0].second.map { it.id })
        assertEquals(listOf(2L), grouped[1].second.map { it.id })
        assertEquals(listOf(4L), grouped[2].second.map { it.id })

        val enrolledGrouped = groupEnrolledCoursesByArchiveYear(
            listOf(
                EnrolledCourse(11L, "2023 Batch Archive", "", null, null, isArchivedFlag = true),
                EnrolledCourse(12L, "Batch Archive", "", null, null, academicYear = "2025", isArchivedFlag = true)
            )
        )
        assertEquals(listOf("2025 Archive", "2023 Archive"), enrolledGrouped.map { it.first })

        val initialState = CoursesCatalogUiState(courses = courses)
        assertEquals(listOf("2025 Archive", "2024 Archive", "Archive"), initialState.availableArchiveYears(emptySet()))
        assertEquals(listOf(1L), initialState.activeVisibleCourses(emptySet()).map { it.id })
        assertEquals(listOf("2025 Archive", "2024 Archive", "Archive"), initialState.archivedVisibleCoursesByYear(emptySet()).map { it.first })

        val fakeCurriculum = object : CurriculumRepository {
            override suspend fun getCatalogStructure() = AppResult.Success(
                CatalogStructure(
                    providers = listOf(ProviderCategory(1L, "acs", "ACS", "ACS", "", null, 0xFF0000L, courses = courses))
                )
            )
            override suspend fun getCourseStructure(courseId: Long) = AppResult.Success(CourseStructure())
            override suspend fun getCourseLessons(courseId: Long, offset: Int, unassignedOnly: Boolean) =
                throw UnsupportedOperationException()
            override suspend fun getProviders() = AppResult.Success(emptyList<ProviderCategory>())
            override suspend fun getCourseSubjects(courseId: Long) = throw UnsupportedOperationException()
            override suspend fun getSubjectChapters(subjectId: Long) = throw UnsupportedOperationException()
            override suspend fun getChapterLessons(chapterId: Long, courseId: Long) = throw UnsupportedOperationException()
            override suspend fun getLessonDetail(lessonId: Long, fallbackCourseId: Long, fallbackChapterId: Long) =
                throw UnsupportedOperationException()
        }
        val fakeBookmarks = object : BookmarkRepository {
            private val flow = MutableStateFlow(emptySet<Long>())
            override fun observeBookmarkedCourseIds(): Flow<Set<Long>> = flow
            override suspend fun toggleBookmark(courseId: Long) = Unit
        }
        val vm = CoursesCatalogViewModel(
            GetCatalogStructureUseCase(fakeCurriculum),
            fakeBookmarks
        )
        vm.loadForProvider(null, forceRefresh = true)
        advanceUntilIdle()

        vm.selectArchiveYear(CoursesCatalogUiState.ARCHIVE_SCOPE_ACTIVE_ONLY)
        assertEquals(listOf(1L), vm.uiState.value.visibleCourses(emptySet()).map { it.id })

        vm.selectArchiveYear("2024 Archive")
        assertEquals(listOf(2L), vm.uiState.value.visibleCourses(emptySet()).map { it.id })

        vm.resetFilters()
        assertNull(vm.uiState.value.selectedArchiveYear)
        assertEquals(CourseFilter.ALL, vm.uiState.value.filter)
        assertEquals(listOf(1L, 2L, 3L, 4L), vm.uiState.value.visibleCourses(emptySet()).map { it.id })
    }
}
