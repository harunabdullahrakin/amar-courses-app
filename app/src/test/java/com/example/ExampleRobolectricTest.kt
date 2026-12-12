package com.example

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SyncedLessonBookmarksDataStore
import com.example.domain.model.LessonBookmark
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `rebranded AmarStudy strings and brand assets resolve cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("AmarStudy", context.getString(R.string.app_name))
        assertEquals("AmarStudy logo", context.getString(R.string.cd_app_logo))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_amarstudy_logo))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.img_amarstudy_banner))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground))
        assertNotNull(ContextCompat.getDrawable(context, R.drawable.ic_launcher_background))
    }

    @Test
    fun `synced lesson bookmarks persist in DataStore across restarts and clear on logout`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storeBeforeRestart = SyncedLessonBookmarksDataStore(context)
        val saved = listOf(
            LessonBookmark(
                lessonId = 90003L,
                courseId = 90001L,
                chapterId = 90001L,
                lessonTitle = "ACS Physics Lecture 1",
                courseTitle = "ACS Physics Cycle 1",
                createdAt = "2026-12-12T08:00:00Z"
            ),
            LessonBookmark(
                lessonId = 92463L,
                courseId = 90002L,
                chapterId = 90008L,
                lessonTitle = "Archive class #12737",
                courseTitle = "Udvash Science",
                createdAt = "2026-12-12T08:05:00Z"
            )
        )

        storeBeforeRestart.save(saved)

        // Simulate app restart with a fresh DataStore wrapper instance
        val storeAfterRestart = SyncedLessonBookmarksDataStore(context)
        val restored = storeAfterRestart.read()
        assertEquals(2, restored.size)
        assertEquals(listOf(90003L, 92463L), restored.map { it.lessonId })
        assertEquals("ACS Physics Lecture 1", restored[0].lessonTitle)
        assertEquals("Udvash Science", restored[1].courseTitle)

        // Logout clears persisted bookmarks
        storeAfterRestart.clear()
        assertTrue(storeAfterRestart.read().isEmpty())
    }
}
