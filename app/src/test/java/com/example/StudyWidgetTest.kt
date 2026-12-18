package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.NextLessonRef
import com.example.domain.model.VideoLesson
import com.example.feature.widget.StudyWidgetLaunchRequest
import com.example.feature.widget.StudyWidgetStore
import com.example.feature.widget.WidgetDisplayMode
import com.example.feature.widget.WidgetLaunchCoordinator
import com.example.feature.widget.WidgetLessonRef
import com.example.feature.widget.WidgetSubjectConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudyWidgetTest {

    private lateinit var store: StudyWidgetStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        context.getSharedPreferences("amarstudy_widget_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        store = StudyWidgetStore(context)
    }

    @Test
    fun perSubjectWidgets_trackIndependentCurrentAndNextLessons() {
        store.saveWidgetConfig(
            WidgetSubjectConfig(
                appWidgetId = 101,
                subjectId = 10L,
                subjectTitle = "Physics 1st Paper",
                courseId = 1L,
                courseTitle = "HSC 26 Science"
            )
        )
        store.saveWidgetConfig(
            WidgetSubjectConfig(
                appWidgetId = 102,
                subjectId = 20L,
                subjectTitle = "Chemistry 2nd Paper",
                courseId = 1L,
                courseTitle = "HSC 26 Science"
            )
        )

        store.cacheSubjectLessons(
            subjectId = 10L,
            subjectTitle = "Physics 1st Paper",
            courseId = 1L,
            courseTitle = "HSC 26 Science",
            lessons = listOf(
                VideoLesson(id = 1001L, chapterId = 50L, courseId = 1L, title = "Vectors Part 1", subjectId = 10L, subjectTitle = "Physics 1st Paper"),
                VideoLesson(id = 1002L, chapterId = 50L, courseId = 1L, title = "Vectors Part 2", subjectId = 10L, subjectTitle = "Physics 1st Paper")
            )
        )
        store.cacheSubjectLessons(
            subjectId = 20L,
            subjectTitle = "Chemistry 2nd Paper",
            courseId = 1L,
            courseTitle = "HSC 26 Science",
            lessons = listOf(
                VideoLesson(id = 2001L, chapterId = 60L, courseId = 1L, title = "Organic Hydrocarbons", subjectId = 20L, subjectTitle = "Chemistry 2nd Paper"),
                VideoLesson(id = 2002L, chapterId = 60L, courseId = 1L, title = "Alcohols & Ethers", subjectId = 20L, subjectTitle = "Chemistry 2nd Paper")
            )
        )

        store.recordWatchProgress(
            lessonId = 1001L,
            lessonTitle = "Vectors Part 1",
            courseId = 1L,
            courseTitle = "HSC 26 Science",
            positionMs = 120_000L,
            durationMs = 600_000L,
            completed = false,
            updatedAtMs = 1_000L
        )
        store.recordWatchProgress(
            lessonId = 2001L,
            lessonTitle = "Organic Hydrocarbons",
            courseId = 1L,
            courseTitle = "HSC 26 Science",
            positionMs = 300_000L,
            durationMs = 600_000L,
            completed = false,
            updatedAtMs = 2_000L
        )

        val physicsState = store.resolveRenderState(101)
        assertEquals(WidgetDisplayMode.ACTIVE_PROGRESS, physicsState.mode)
        assertEquals("Physics 1st Paper", physicsState.badgeText)
        assertEquals(1001L, physicsState.primaryLesson?.lessonId)
        assertEquals(1002L, physicsState.nextLesson?.lessonId)
        assertEquals(20, physicsState.progressPercent)
        assertEquals("Resume", physicsState.primaryActionLabel)

        val chemState = store.resolveRenderState(102)
        assertEquals(WidgetDisplayMode.ACTIVE_PROGRESS, chemState.mode)
        assertEquals("Chemistry 2nd Paper", chemState.badgeText)
        assertEquals(2001L, chemState.primaryLesson?.lessonId)
        assertEquals(2002L, chemState.nextLesson?.lessonId)
        assertEquals(50, chemState.progressPercent)
    }

    @Test
    fun globalWidget_followsLatestLessonAndResolvesNextFromLessonDetail() {
        store.saveWidgetConfig(
            WidgetSubjectConfig(
                appWidgetId = 103,
                subjectId = null,
                subjectTitle = null,
                courseId = 0L,
                courseTitle = ""
            )
        )

        store.recordLessonDetail(
            lesson = VideoLesson(
                id = 501L,
                chapterId = 70L,
                courseId = 2L,
                title = "Calculus Limits",
                durationSeconds = 900L,
                subjectId = 30L,
                subjectTitle = "Higher Math",
                nextLesson = NextLessonRef(id = 502L, title = "Derivatives Intro", courseId = 2L, chapterId = 70L),
                playlist = listOf(
                    NextLessonRef(id = 501L, title = "Calculus Limits", courseId = 2L, chapterId = 70L),
                    NextLessonRef(id = 502L, title = "Derivatives Intro", courseId = 2L, chapterId = 70L),
                    NextLessonRef(id = 503L, title = "Chain Rule", courseId = 2L, chapterId = 70L)
                )
            ),
            courseTitleFallback = "BUET Engineering",
            updatedAtMs = 3_000L
        )
        store.recordWatchProgress(
            lessonId = 501L,
            lessonTitle = "Calculus Limits",
            courseId = 2L,
            courseTitle = "BUET Engineering",
            positionMs = 450_000L,
            durationMs = 900_000L,
            completed = false,
            updatedAtMs = 4_000L
        )

        val firstRender = store.resolveRenderState(103)
        assertEquals(501L, firstRender.primaryLesson?.lessonId)
        assertEquals(502L, firstRender.nextLesson?.lessonId)
        assertEquals(50, firstRender.progressPercent)

        // Advance to lesson 502
        store.recordWatchProgress(
            lessonId = 502L,
            lessonTitle = "Derivatives Intro",
            courseId = 2L,
            courseTitle = "BUET Engineering",
            positionMs = 60_000L,
            durationMs = 600_000L,
            completed = false,
            updatedAtMs = 5_000L
        )
        val secondRender = store.resolveRenderState(103)
        assertEquals(502L, secondRender.primaryLesson?.lessonId)
        assertEquals(503L, secondRender.nextLesson?.lessonId)
    }

    @Test
    fun newSubjectWidget_beforePlayback_startsWithFirstAndNextLesson() {
        store.saveWidgetConfig(
            WidgetSubjectConfig(
                appWidgetId = 104,
                subjectId = 40L,
                subjectTitle = "Biology 1st Paper",
                courseId = 3L,
                courseTitle = "Medical Prep"
            )
        )
        store.cacheSubjectLessons(
            subjectId = 40L,
            subjectTitle = "Biology 1st Paper",
            courseId = 3L,
            courseTitle = "Medical Prep",
            lessons = listOf(
                VideoLesson(id = 4001L, chapterId = 1L, courseId = 3L, title = "Cell Structure"),
                VideoLesson(id = 4002L, chapterId = 1L, courseId = 3L, title = "Cell Division")
            )
        )

        val state = store.resolveRenderState(104)
        assertEquals(WidgetDisplayMode.SUBJECT_READY, state.mode)
        assertEquals("Start Lesson", state.primaryActionLabel)
        assertEquals(4001L, state.primaryLesson?.lessonId)
        assertEquals(4002L, state.nextLesson?.lessonId)
    }

    @Test
    fun logoutClearsProgress_whileKeepingSubjectBinding() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        store.saveWidgetConfig(
            WidgetSubjectConfig(
                appWidgetId = 105,
                subjectId = 10L,
                subjectTitle = "Physics 1st Paper",
                courseId = 1L,
                courseTitle = "HSC 26"
            )
        )
        store.recordWatchProgress(
            lessonId = 1001L,
            lessonTitle = "Vectors",
            courseId = 1L,
            courseTitle = "HSC 26",
            positionMs = 100_000L,
            durationMs = 500_000L,
            completed = false,
            updatedAtMs = 1_000L
        )

        store.clearUserProgress()

        val signedOutState = store.resolveRenderState(105)
        assertEquals(WidgetDisplayMode.SIGNED_OUT, signedOutState.mode)
        assertEquals("Physics 1st Paper", signedOutState.badgeText)
        assertNull(signedOutState.primaryLesson)
        assertNull(signedOutState.nextLesson)

        // Survives re-instantiation of StudyWidgetStore
        val reloadedStore = StudyWidgetStore(context)
        assertNotNull(reloadedStore.getWidgetConfig(105))
        assertEquals(WidgetDisplayMode.SIGNED_OUT, reloadedStore.resolveRenderState(105).mode)
    }

    @Test
    fun widgetLaunchCoordinator_parsesPlayerAndSubjectIntents() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val coordinator = WidgetLaunchCoordinator()

        val playerIntent = WidgetLaunchCoordinator.buildPlayerIntent(
            context = context,
            lesson = WidgetLessonRef(
                lessonId = 888L,
                courseId = 9L,
                lessonTitle = "Thermo Class 1",
                courseTitle = "Physics Pro"
            ),
            slotKey = "next_101"
        )
        coordinator.handleIntent(playerIntent)
        val playerReq = coordinator.pendingRequest.value
        assertTrue(playerReq is StudyWidgetLaunchRequest.Player)
        playerReq as StudyWidgetLaunchRequest.Player
        assertEquals(888L, playerReq.lessonId)
        assertEquals(9L, playerReq.courseId)
        assertEquals("Thermo Class 1", playerReq.lessonTitle)
        coordinator.markHandled(playerReq.requestId)
        assertNull(coordinator.pendingRequest.value)

        val subjectIntent = WidgetLaunchCoordinator.buildSubjectIntent(
            context = context,
            courseId = 9L,
            subjectId = 77L,
            subjectTitle = "Thermodynamics",
            courseTitle = "Physics Pro"
        )
        coordinator.handleIntent(subjectIntent)
        val subjectReq = coordinator.pendingRequest.value as StudyWidgetLaunchRequest.Subject
        assertEquals(77L, subjectReq.subjectId)
        assertEquals("Thermodynamics", subjectReq.subjectTitle)
    }
}
