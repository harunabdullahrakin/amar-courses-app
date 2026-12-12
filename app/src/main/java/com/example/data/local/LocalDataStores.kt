package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.LessonBookmark
import com.example.domain.model.WatchProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.appPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "amar_courses_prefs"
)

@Singleton
class UserPreferencesDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val themeMode: Flow<AppThemeMode> = context.appPreferencesDataStore.data.map { prefs ->
        when (prefs[KEY_THEME_MODE]) {
            AppThemeMode.LIGHT.name -> AppThemeMode.LIGHT
            AppThemeMode.DARK.name -> AppThemeMode.DARK
            else -> AppThemeMode.SYSTEM
        }
    }

    val language: Flow<AppLanguage> = context.appPreferencesDataStore.data.map { prefs ->
        when (prefs[KEY_LANGUAGE]) {
            AppLanguage.BANGLA.code -> AppLanguage.BANGLA
            else -> AppLanguage.ENGLISH
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.appPreferencesDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.appPreferencesDataStore.edit { prefs ->
            prefs[KEY_LANGUAGE] = language.code
        }
    }

    private companion object {
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_LANGUAGE = stringPreferencesKey("language_code")
    }
}

/**
 * Local device-only storage for favorite course IDs.
 * Never uploaded to /api/bookmarks (which is strictly for lessons).
 */
@Singleton
class BookmarksDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val bookmarkedCourseIds: Flow<Set<Long>> = context.appPreferencesDataStore.data.map { prefs ->
        prefs[KEY_BOOKMARKS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }

    suspend fun toggleBookmark(courseId: Long) {
        context.appPreferencesDataStore.edit { prefs ->
            val current = prefs[KEY_BOOKMARKS].orEmpty().toMutableSet()
            val key = courseId.toString()
            if (!current.add(key)) {
                current.remove(key)
            }
            prefs[KEY_BOOKMARKS] = current
        }
    }

    private companion object {
        val KEY_BOOKMARKS = stringSetPreferencesKey("bookmarked_courses")
    }
}

@Serializable
private data class WatchProgressRecord(
    val storageKey: String,
    val lessonId: Long? = null,
    val previewKey: String? = null,
    val courseId: Long = 0L,
    val lessonTitle: String = "",
    val courseTitle: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val updatedAtMs: Long = 0L
)

interface LocalWatchProgressStore {
    val watchHistory: Flow<List<WatchProgress>>
    suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?): Long
    suspend fun saveProgress(progress: WatchProgress)
}

@Singleton
class PlaybackProgressDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) : LocalWatchProgressStore {
    private val json = Json { ignoreUnknownKeys = true }

    override val watchHistory: Flow<List<WatchProgress>> = context.appPreferencesDataStore.data.map { prefs ->
        val raw = prefs[KEY_WATCH_HISTORY] ?: return@map emptyList()
        runCatching {
            json.decodeFromString<List<WatchProgressRecord>>(raw)
                .sortedByDescending { it.updatedAtMs }
                .map {
                    WatchProgress(
                        lessonId = it.lessonId,
                        previewKey = it.previewKey,
                        courseId = it.courseId,
                        lessonTitle = it.lessonTitle,
                        courseTitle = it.courseTitle,
                        positionMs = it.positionMs,
                        durationMs = it.durationMs,
                        completed = it.completed,
                        updatedAtMs = it.updatedAtMs,
                        isSyncedFromServer = false
                    )
                }
        }.getOrDefault(emptyList())
    }

    override suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?): Long {
        val targetKey = previewKey ?: "lesson_${lessonId ?: 0L}"
        return watchHistory.first().firstOrNull { it.storageKey == targetKey }?.positionMs ?: 0L
    }

    override suspend fun saveProgress(progress: WatchProgress) {
        context.appPreferencesDataStore.edit { prefs ->
            val existing = prefs[KEY_WATCH_HISTORY]?.let { raw ->
                runCatching { json.decodeFromString<List<WatchProgressRecord>>(raw) }.getOrNull()
            }.orEmpty().filterNot { it.storageKey == progress.storageKey }.toMutableList()

            existing.add(
                0,
                WatchProgressRecord(
                    storageKey = progress.storageKey,
                    lessonId = progress.lessonId,
                    previewKey = progress.previewKey,
                    courseId = progress.courseId,
                    lessonTitle = progress.lessonTitle,
                    courseTitle = progress.courseTitle,
                    positionMs = progress.positionMs,
                    durationMs = progress.durationMs,
                    completed = progress.completed,
                    updatedAtMs = progress.updatedAtMs
                )
            )
            prefs[KEY_WATCH_HISTORY] = json.encodeToString(existing.take(20))
        }
    }

    private companion object {
        val KEY_WATCH_HISTORY = stringPreferencesKey("watch_history_v2")
    }
}

@Serializable
private data class SyncedLessonBookmarkRecord(
    val lessonId: Long,
    val courseId: Long? = null,
    val chapterId: Long? = null,
    val lessonTitle: String = "",
    val courseTitle: String = "",
    val createdAt: String? = null
)

interface LocalLessonBookmarksStore {
    suspend fun read(): List<LessonBookmark>
    suspend fun save(bookmarks: List<LessonBookmark>)
    suspend fun clear()
}

class InMemoryLessonBookmarksStore(
    initial: List<LessonBookmark> = emptyList()
) : LocalLessonBookmarksStore {
    private var cached: List<LessonBookmark> = initial
    override suspend fun read(): List<LessonBookmark> = cached
    override suspend fun save(bookmarks: List<LessonBookmark>) {
        cached = bookmarks
    }
    override suspend fun clear() {
        cached = emptyList()
    }
}

/**
 * Local DataStore cache for synced lesson bookmarks so bookmarks persist immediately
 * across app restarts before the live GET /api/bookmarks refresh completes.
 * Cleared on logout or unauthenticated session cleanup.
 */
@Singleton
class SyncedLessonBookmarksDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) : LocalLessonBookmarksStore {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun read(): List<LessonBookmark> {
        val raw = context.appPreferencesDataStore.data.first()[KEY_SYNCED_LESSON_BOOKMARKS]
            ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<SyncedLessonBookmarkRecord>>(raw)
                .filter { it.lessonId > 0L }
                .map {
                    LessonBookmark(
                        lessonId = it.lessonId,
                        courseId = it.courseId,
                        chapterId = it.chapterId,
                        lessonTitle = it.lessonTitle.ifBlank { "Lesson #${it.lessonId}" },
                        courseTitle = it.courseTitle,
                        createdAt = it.createdAt
                    )
                }
        }.getOrDefault(emptyList())
    }

    override suspend fun save(bookmarks: List<LessonBookmark>) {
        context.appPreferencesDataStore.edit { prefs ->
            val records = bookmarks
                .filter { it.lessonId > 0L }
                .distinctBy { it.lessonId }
                .map {
                    SyncedLessonBookmarkRecord(
                        lessonId = it.lessonId,
                        courseId = it.courseId,
                        chapterId = it.chapterId,
                        lessonTitle = it.lessonTitle,
                        courseTitle = it.courseTitle,
                        createdAt = it.createdAt
                    )
                }
            prefs[KEY_SYNCED_LESSON_BOOKMARKS] = json.encodeToString(records)
        }
    }

    override suspend fun clear() {
        context.appPreferencesDataStore.edit { prefs ->
            prefs.remove(KEY_SYNCED_LESSON_BOOKMARKS)
        }
    }

    private companion object {
        val KEY_SYNCED_LESSON_BOOKMARKS = stringPreferencesKey("synced_lesson_bookmarks_v1")
    }
}

