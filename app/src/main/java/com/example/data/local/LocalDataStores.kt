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
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Course
import com.example.domain.model.LessonBookmark
import com.example.domain.model.ProviderCategory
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
            AppThemeMode.AMOLED.name -> AppThemeMode.AMOLED
            else -> AppThemeMode.SYSTEM
        }
    }

    val accent: Flow<com.example.domain.model.AppAccent> = context.appPreferencesDataStore.data.map { prefs ->
        com.example.domain.model.AppAccent.entries.firstOrNull { it.name == prefs[KEY_ACCENT] }
            ?: com.example.domain.model.AppAccent.AMAR
    }

    suspend fun setAccent(accent: com.example.domain.model.AppAccent) {
        context.appPreferencesDataStore.edit { prefs -> prefs[KEY_ACCENT] = accent.name }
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
        val KEY_ACCENT = stringPreferencesKey("theme_accent")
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
    val updatedAtMs: Long = 0L,
    val thumbnailUrl: String? = null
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
                        isSyncedFromServer = false,
                        thumbnailUrl = it.thumbnailUrl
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
                    updatedAtMs = progress.updatedAtMs,
                    thumbnailUrl = progress.thumbnailUrl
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

@Serializable
private data class CachedCourseRecord(
    val id: Long,
    val title: String,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val pricePaisa: Long = 0L,
    val providerId: Long? = null,
    val providerSlug: String? = null,
    val academicYear: String? = null,
    val category: String? = null,
    val isArchivedFlag: Boolean = false
)

@Serializable
private data class CachedProviderRecord(
    val id: Long,
    val slug: String,
    val name: String,
    val banglaName: String,
    val tagline: String,
    val logoUrl: String? = null,
    val accentHex: Long,
    val courseCount: Int? = null,
    val sortOrder: Int = 0,
    val courses: List<CachedCourseRecord> = emptyList()
)

@Serializable
private data class CachedCatalogRecord(
    val providers: List<CachedProviderRecord> = emptyList(),
    val unassignedCourses: List<CachedCourseRecord> = emptyList()
)

interface LocalCatalogCache {
    suspend fun read(): CatalogStructure?
    suspend fun save(structure: CatalogStructure)
    suspend fun clear()
}

class InMemoryCatalogCache(
    private var cached: CatalogStructure? = null
) : LocalCatalogCache {
    override suspend fun read(): CatalogStructure? = cached?.copy(isFromOfflineCache = true)
    override suspend fun save(structure: CatalogStructure) {
        cached = structure.copy(isFromOfflineCache = false)
    }
    override suspend fun clear() {
        cached = null
    }
}

@Singleton
class CatalogCacheDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) : LocalCatalogCache {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun read(): CatalogStructure? {
        val raw = context.appPreferencesDataStore.data.first()[KEY_CATALOG_STRUCTURE] ?: return null
        return runCatching {
            val decoded = json.decodeFromString<CachedCatalogRecord>(raw)
            CatalogStructure(
                providers = decoded.providers.map { p ->
                    ProviderCategory(
                        id = p.id,
                        slug = p.slug,
                        name = p.name,
                        banglaName = p.banglaName,
                        tagline = p.tagline,
                        logoUrl = p.logoUrl,
                        accentHex = p.accentHex,
                        courseCount = p.courseCount,
                        isPreview = false,
                        sortOrder = p.sortOrder,
                        courses = p.courses.map { c -> c.toDomain() }
                    )
                },
                unassignedCourses = decoded.unassignedCourses.map { it.toDomain() },
                isFromOfflineCache = true
            )
        }.getOrNull()
    }

    override suspend fun save(structure: CatalogStructure) {
        context.appPreferencesDataStore.edit { prefs ->
            val record = CachedCatalogRecord(
                providers = structure.providers.map { p ->
                    CachedProviderRecord(
                        id = p.id,
                        slug = p.slug,
                        name = p.name,
                        banglaName = p.banglaName,
                        tagline = p.tagline,
                        logoUrl = p.logoUrl,
                        accentHex = p.accentHex,
                        courseCount = p.courseCount,
                        sortOrder = p.sortOrder,
                        courses = p.courses.map { c -> c.toRecord() }
                    )
                },
                unassignedCourses = structure.unassignedCourses.map { it.toRecord() }
            )
            prefs[KEY_CATALOG_STRUCTURE] = json.encodeToString(record)
        }
    }

    override suspend fun clear() {
        context.appPreferencesDataStore.edit { prefs ->
            prefs.remove(KEY_CATALOG_STRUCTURE)
        }
    }

    private fun CachedCourseRecord.toDomain(): Course = Course(
        id = id,
        title = title,
        description = description,
        thumbnailUrl = thumbnailUrl,
        pricePaisa = pricePaisa,
        providerId = providerId,
        providerSlug = providerSlug,
        academicYear = academicYear,
        category = category,
        isArchivedFlag = isArchivedFlag
    )

    private fun Course.toRecord(): CachedCourseRecord = CachedCourseRecord(
        id = id,
        title = title,
        description = description,
        thumbnailUrl = thumbnailUrl,
        pricePaisa = pricePaisa,
        providerId = providerId,
        providerSlug = providerSlug,
        academicYear = academicYear,
        category = category,
        isArchivedFlag = isArchivedFlag
    )

    private companion object {
        val KEY_CATALOG_STRUCTURE = stringPreferencesKey("catalog_structure_cache_v1")
    }
}

