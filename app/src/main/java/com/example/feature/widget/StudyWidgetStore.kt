package com.example.feature.widget

import android.content.Context
import android.content.SharedPreferences
import com.example.domain.model.VideoLesson
import com.example.domain.model.WatchProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StudyWidgetStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    private var cachedPayload: StudyWidgetStatePayload? = null

    fun loadPayload(): StudyWidgetStatePayload = synchronized(lock) {
        cachedPayload?.let { return it }
        val raw = prefs.getString(KEY_PAYLOAD, null)
        val parsed = if (raw.isNullOrBlank()) {
            StudyWidgetStatePayload()
        } else {
            runCatching { json.decodeFromString<StudyWidgetStatePayload>(raw) }
                .getOrDefault(StudyWidgetStatePayload())
        }
        cachedPayload = parsed
        parsed
    }

    private fun updatePayload(transform: (StudyWidgetStatePayload) -> StudyWidgetStatePayload): StudyWidgetStatePayload {
        return synchronized(lock) {
            val current = loadPayload()
            val updated = transform(current)
            cachedPayload = updated
            prefs.edit().putString(KEY_PAYLOAD, json.encodeToString(updated)).apply()
            updated
        }
    }

    fun setSignedIn(signedIn: Boolean) {
        updatePayload { payload ->
            if (payload.isSignedIn == signedIn) payload else payload.copy(isSignedIn = signedIn)
        }
    }

    fun saveWidgetConfig(config: WidgetSubjectConfig) {
        updatePayload { payload ->
            payload.copy(widgetConfigs = payload.widgetConfigs + (config.appWidgetId to config))
        }
    }

    fun getWidgetConfig(appWidgetId: Int): WidgetSubjectConfig? =
        loadPayload().widgetConfigs[appWidgetId]

    fun removeWidgetConfigs(appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        updatePayload { payload ->
            val removeSet = appWidgetIds.toSet()
            payload.copy(widgetConfigs = payload.widgetConfigs - removeSet)
        }
    }

    fun savePendingPinConfig(config: WidgetSubjectConfig) {
        updatePayload { payload ->
            payload.copy(pendingPinConfig = config)
        }
    }

    fun consumePendingPinConfig(): WidgetSubjectConfig? {
        var result: WidgetSubjectConfig? = null
        updatePayload { payload ->
            result = payload.pendingPinConfig
            if (result == null) payload else payload.copy(pendingPinConfig = null)
        }
        return result
    }

    fun recordWatchProgress(
        lessonId: Long,
        lessonTitle: String,
        courseId: Long,
        courseTitle: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean,
        updatedAtMs: Long
    ) {
        if (lessonId <= 0L) return
        updatePayload { payload ->
            val existingGlobal = payload.globalPlayback?.takeIf { it.lessonId == lessonId }
            val cachedSubject = payload.subjectCaches.values.firstOrNull { cache ->
                cache.orderedLessons.any { it.lessonId == lessonId }
            }
            val existingSubjectSnap = payload.subjectPlayback.values.firstOrNull { it.lessonId == lessonId }

            val resolvedSubjectId = existingGlobal?.subjectId
                ?: existingSubjectSnap?.subjectId
                ?: cachedSubject?.subjectId
            val resolvedSubjectTitle = existingGlobal?.subjectTitle
                ?: existingSubjectSnap?.subjectTitle
                ?: cachedSubject?.subjectTitle

            val resolvedOrdered = resolvedSubjectId?.let { payload.subjectCaches[it]?.orderedLessons }.orEmpty()
            val resolvedNext = existingGlobal?.nextLesson
                ?: existingSubjectSnap?.nextLesson
                ?: findNextInOrderedList(resolvedOrdered, lessonId)

            val resolvedDuration = if (durationMs > 0L) {
                durationMs
            } else {
                existingGlobal?.durationMs ?: existingSubjectSnap?.durationMs ?: 0L
            }

            val snapshot = WidgetPlaybackSnapshot(
                lessonId = lessonId,
                lessonTitle = lessonTitle.ifBlank { existingGlobal?.lessonTitle ?: "Lesson" },
                courseId = courseId.takeIf { it > 0L } ?: existingGlobal?.courseId ?: cachedSubject?.courseId ?: 0L,
                courseTitle = courseTitle.ifBlank { existingGlobal?.courseTitle ?: cachedSubject?.courseTitle.orEmpty() },
                subjectId = resolvedSubjectId,
                subjectTitle = resolvedSubjectTitle,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = resolvedDuration,
                completed = completed,
                nextLesson = resolvedNext,
                updatedAtMs = updatedAtMs
            )

            val nextSubjectMap = if (resolvedSubjectId != null) {
                payload.subjectPlayback + (resolvedSubjectId to snapshot)
            } else {
                payload.subjectPlayback
            }

            payload.copy(
                isSignedIn = true,
                globalPlayback = snapshot,
                subjectPlayback = nextSubjectMap
            )
        }
    }

    fun recordLessonDetail(
        lesson: VideoLesson,
        courseTitleFallback: String = "",
        updatedAtMs: Long = System.currentTimeMillis()
    ) {
        if (lesson.id <= 0L) return
        updatePayload { payload ->
            val resolvedCourseTitle = courseTitleFallback.ifBlank {
                payload.globalPlayback?.takeIf { it.courseId == lesson.courseId }?.courseTitle
                    ?: lesson.subjectTitle.orEmpty()
            }
            val cachedSubject = lesson.subjectId?.let { payload.subjectCaches[it] }
                ?: payload.subjectCaches.values.firstOrNull { cache ->
                    cache.orderedLessons.any { it.lessonId == lesson.id }
                }
            val resolvedSubjectId = lesson.subjectId ?: cachedSubject?.subjectId
            val resolvedSubjectTitle = lesson.subjectTitle?.takeIf { it.isNotBlank() }
                ?: cachedSubject?.subjectTitle

            val playlistRefs = lesson.playlist
                .filter { it.id > 0L }
                .map { ref ->
                    WidgetLessonRef(
                        lessonId = ref.id,
                        courseId = ref.courseId ?: lesson.courseId,
                        chapterId = ref.chapterId ?: lesson.chapterId,
                        lessonTitle = ref.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Class",
                        courseTitle = resolvedCourseTitle,
                        subjectId = resolvedSubjectId,
                        subjectTitle = resolvedSubjectTitle
                    )
                }

            val updatedCaches = if (resolvedSubjectId != null && playlistRefs.isNotEmpty()) {
                val existingCache = payload.subjectCaches[resolvedSubjectId]
                val merged = mergeOrderedLessons(existingCache?.orderedLessons.orEmpty(), playlistRefs)
                val newCache = WidgetSubjectCache(
                    subjectId = resolvedSubjectId,
                    subjectTitle = resolvedSubjectTitle ?: existingCache?.subjectTitle ?: "Subject",
                    courseId = lesson.courseId.takeIf { it > 0L } ?: existingCache?.courseId ?: 0L,
                    courseTitle = resolvedCourseTitle.ifBlank { existingCache?.courseTitle.orEmpty() },
                    orderedLessons = merged,
                    updatedAtMs = updatedAtMs
                )
                payload.subjectCaches + (resolvedSubjectId to newCache)
            } else {
                payload.subjectCaches
            }

            val orderedAfter = resolvedSubjectId?.let { updatedCaches[it]?.orderedLessons }.orEmpty()
            val explicitNext = lesson.nextLesson?.takeIf { it.id > 0L && it.id != lesson.id }?.let { next ->
                WidgetLessonRef(
                    lessonId = next.id,
                    courseId = next.courseId ?: lesson.courseId,
                    chapterId = next.chapterId ?: lesson.chapterId,
                    lessonTitle = next.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Next class",
                    courseTitle = resolvedCourseTitle,
                    subjectId = resolvedSubjectId,
                    subjectTitle = resolvedSubjectTitle
                )
            } ?: findNextInOrderedList(orderedAfter, lesson.id)
                ?: findNextInOrderedList(playlistRefs, lesson.id)

            val prevGlobal = payload.globalPlayback?.takeIf { it.lessonId == lesson.id }
            val prevSubjectSnap = resolvedSubjectId?.let { payload.subjectPlayback[it] }?.takeIf { it.lessonId == lesson.id }
            val snapshot = WidgetPlaybackSnapshot(
                lessonId = lesson.id,
                lessonTitle = lesson.title.ifBlank { prevGlobal?.lessonTitle ?: "Lesson" },
                courseId = lesson.courseId.takeIf { it > 0L } ?: prevGlobal?.courseId ?: 0L,
                courseTitle = resolvedCourseTitle.ifBlank { prevGlobal?.courseTitle.orEmpty() },
                subjectId = resolvedSubjectId,
                subjectTitle = resolvedSubjectTitle,
                positionMs = prevGlobal?.positionMs ?: prevSubjectSnap?.positionMs ?: 0L,
                durationMs = (lesson.durationSeconds * 1000L).takeIf { it > 0L }
                    ?: prevGlobal?.durationMs
                    ?: prevSubjectSnap?.durationMs
                    ?: 0L,
                completed = prevGlobal?.completed ?: prevSubjectSnap?.completed ?: false,
                nextLesson = explicitNext ?: prevGlobal?.nextLesson ?: prevSubjectSnap?.nextLesson,
                updatedAtMs = maxOf(updatedAtMs, prevGlobal?.updatedAtMs ?: 0L)
            )

            val nextSubjectPlayback = if (resolvedSubjectId != null) {
                payload.subjectPlayback + (resolvedSubjectId to snapshot)
            } else {
                payload.subjectPlayback
            }

            payload.copy(
                isSignedIn = true,
                globalPlayback = snapshot,
                subjectPlayback = nextSubjectPlayback,
                subjectCaches = updatedCaches
            )
        }
    }

    fun cacheSubjectLessons(
        subjectId: Long,
        subjectTitle: String,
        courseId: Long,
        courseTitle: String,
        lessons: List<VideoLesson>,
        replaceAll: Boolean = false,
        updatedAtMs: Long = System.currentTimeMillis()
    ) {
        if (subjectId <= 0L || lessons.isEmpty()) return
        updatePayload { payload ->
            val refs = lessons.filter { it.id > 0L }.map { lesson ->
                WidgetLessonRef(
                    lessonId = lesson.id,
                    courseId = lesson.courseId.takeIf { it > 0L } ?: courseId,
                    chapterId = lesson.chapterId,
                    lessonTitle = lesson.title.ifBlank { "Class" },
                    courseTitle = courseTitle,
                    subjectId = subjectId,
                    subjectTitle = subjectTitle
                )
            }
            if (refs.isEmpty()) return@updatePayload payload

            val existing = payload.subjectCaches[subjectId]
            val merged = if (replaceAll) refs else mergeOrderedLessons(existing?.orderedLessons.orEmpty(), refs)
            val cache = WidgetSubjectCache(
                subjectId = subjectId,
                subjectTitle = subjectTitle.ifBlank { existing?.subjectTitle ?: "Subject" },
                courseId = courseId.takeIf { it > 0L } ?: existing?.courseId ?: 0L,
                courseTitle = courseTitle.ifBlank { existing?.courseTitle.orEmpty() },
                orderedLessons = merged,
                updatedAtMs = updatedAtMs
            )

            // Backfill nextLesson for existing subject snapshot if missing
            val existingSnap = payload.subjectPlayback[subjectId]
            val patchedSnap = if (existingSnap != null && existingSnap.nextLesson == null) {
                existingSnap.copy(nextLesson = findNextInOrderedList(merged, existingSnap.lessonId))
            } else {
                existingSnap
            }
            val patchedGlobal = payload.globalPlayback?.let { global ->
                if (global.subjectId == subjectId && global.nextLesson == null) {
                    global.copy(nextLesson = findNextInOrderedList(merged, global.lessonId))
                } else {
                    global
                }
            }

            payload.copy(
                subjectCaches = payload.subjectCaches + (subjectId to cache),
                subjectPlayback = if (patchedSnap != null) payload.subjectPlayback + (subjectId to patchedSnap) else payload.subjectPlayback,
                globalPlayback = patchedGlobal
            )
        }
    }

    fun syncRemoteContinueWatching(items: List<WatchProgress>) {
        val newest = items.filter { (it.lessonId ?: 0L) > 0L }
            .maxByOrNull { it.updatedAtMs } ?: return
        val lessonId = newest.lessonId ?: return
        updatePayload { payload ->
            val currentGlobal = payload.globalPlayback
            if (currentGlobal != null &&
                currentGlobal.lessonId == lessonId &&
                currentGlobal.updatedAtMs > newest.updatedAtMs &&
                currentGlobal.positionMs >= newest.positionMs
            ) {
                return@updatePayload payload
            }
            val cachedSubject = payload.subjectCaches.values.firstOrNull { cache ->
                cache.orderedLessons.any { it.lessonId == lessonId }
            }
            val subjectId = currentGlobal?.takeIf { it.lessonId == lessonId }?.subjectId ?: cachedSubject?.subjectId
            val subjectTitle = currentGlobal?.takeIf { it.lessonId == lessonId }?.subjectTitle ?: cachedSubject?.subjectTitle
            val nextLesson = currentGlobal?.takeIf { it.lessonId == lessonId }?.nextLesson
                ?: subjectId?.let { payload.subjectCaches[it]?.orderedLessons }?.let { findNextInOrderedList(it, lessonId) }

            val snapshot = WidgetPlaybackSnapshot(
                lessonId = lessonId,
                lessonTitle = newest.lessonTitle.ifBlank { "Lesson" },
                courseId = newest.courseId,
                courseTitle = newest.courseTitle,
                subjectId = subjectId,
                subjectTitle = subjectTitle,
                positionMs = newest.positionMs.coerceAtLeast(0L),
                durationMs = newest.durationMs.coerceAtLeast(0L),
                completed = newest.completed,
                nextLesson = nextLesson,
                updatedAtMs = newest.updatedAtMs
            )
            payload.copy(
                isSignedIn = true,
                globalPlayback = snapshot,
                subjectPlayback = if (subjectId != null) {
                    payload.subjectPlayback + (subjectId to snapshot)
                } else {
                    payload.subjectPlayback
                }
            )
        }
    }

    fun clearUserProgress() {
        updatePayload { payload ->
            payload.copy(
                isSignedIn = false,
                globalPlayback = null,
                subjectPlayback = emptyMap(),
                pendingPinConfig = null
            )
        }
    }

    fun resolveRenderState(appWidgetId: Int): StudyWidgetRenderState =
        resolveRenderState(loadPayload(), appWidgetId)

    companion object {
        private const val PREFS_NAME = "amarstudy_widget_prefs"
        private const val KEY_PAYLOAD = "widget_state_payload_v1"

        fun findNextInOrderedList(
            orderedLessons: List<WidgetLessonRef>,
            currentLessonId: Long
        ): WidgetLessonRef? {
            val index = orderedLessons.indexOfFirst { it.lessonId == currentLessonId }
            if (index < 0) return null
            return orderedLessons.getOrNull(index + 1)
        }

        private fun mergeOrderedLessons(
            existing: List<WidgetLessonRef>,
            incoming: List<WidgetLessonRef>
        ): List<WidgetLessonRef> {
            if (existing.isEmpty()) return incoming.distinctBy { it.lessonId }
            val byId = LinkedHashMap<Long, WidgetLessonRef>(existing.size + incoming.size)
            for (item in existing) {
                byId[item.lessonId] = item
            }
            for (item in incoming) {
                byId[item.lessonId] = item
            }
            return byId.values.toList()
        }

        fun resolveRenderState(
            payload: StudyWidgetStatePayload,
            appWidgetId: Int
        ): StudyWidgetRenderState {
            val config = payload.widgetConfigs[appWidgetId]
            val subjectId = config?.subjectId?.takeIf { it > 0L }

            if (!payload.isSignedIn) {
                return StudyWidgetRenderState(
                    appWidgetId = appWidgetId,
                    mode = WidgetDisplayMode.SIGNED_OUT,
                    badgeText = config?.subjectTitle?.takeIf { it.isNotBlank() } ?: "AmarStudy",
                    headline = "Sign in to study",
                    subtitle = if (config?.subjectTitle != null) {
                        "Sign in to resume ${config.subjectTitle}"
                    } else {
                        "Sign in to continue your lessons"
                    },
                    progressPercent = null,
                    primaryActionLabel = "Sign In",
                    primaryLesson = null,
                    nextLesson = null,
                    nextActionLabel = "Next",
                    subjectTargetCourseId = config?.courseId?.takeIf { it > 0L },
                    subjectTargetId = subjectId,
                    subjectTargetTitle = config?.subjectTitle,
                    subjectTargetCourseTitle = config?.courseTitle
                )
            }

            if (subjectId != null) {
                val subjectCache = payload.subjectCaches[subjectId]
                val orderedLessons = subjectCache?.orderedLessons.orEmpty()
                val subjectTitle = config.subjectTitle?.takeIf { it.isNotBlank() }
                    ?: subjectCache?.subjectTitle?.takeIf { it.isNotBlank() }
                    ?: "Subject"
                val courseId = config.courseId.takeIf { it > 0L } ?: subjectCache?.courseId ?: 0L
                val courseTitle = config.courseTitle.ifBlank { subjectCache?.courseTitle.orEmpty() }

                val snapFromSubject = payload.subjectPlayback[subjectId]
                val snapFromGlobal = payload.globalPlayback?.takeIf { it.subjectId == subjectId }
                val activeSnap = when {
                    snapFromSubject != null && snapFromGlobal != null ->
                        if (snapFromGlobal.updatedAtMs >= snapFromSubject.updatedAtMs) snapFromGlobal else snapFromSubject
                    else -> snapFromSubject ?: snapFromGlobal
                }

                if (activeSnap != null) {
                    val primaryRef = WidgetLessonRef(
                        lessonId = activeSnap.lessonId,
                        courseId = activeSnap.courseId.takeIf { it > 0L } ?: courseId,
                        chapterId = 0L,
                        lessonTitle = activeSnap.lessonTitle,
                        courseTitle = activeSnap.courseTitle.ifBlank { courseTitle },
                        subjectId = subjectId,
                        subjectTitle = subjectTitle
                    )
                    val resolvedNext = activeSnap.nextLesson
                        ?: findNextInOrderedList(orderedLessons, activeSnap.lessonId)
                    val pct = computeProgressPercent(activeSnap)
                    return StudyWidgetRenderState(
                        appWidgetId = appWidgetId,
                        mode = WidgetDisplayMode.ACTIVE_PROGRESS,
                        badgeText = subjectTitle,
                        headline = activeSnap.lessonTitle.ifBlank { subjectTitle },
                        subtitle = formatProgressSubtitle(
                            courseTitle = activeSnap.courseTitle.ifBlank { courseTitle },
                            positionMs = activeSnap.positionMs,
                            durationMs = activeSnap.durationMs,
                            completed = activeSnap.completed
                        ),
                        progressPercent = pct,
                        primaryActionLabel = when {
                            activeSnap.completed -> "Replay"
                            activeSnap.positionMs > 0L -> "Resume"
                            else -> "Start"
                        },
                        primaryLesson = primaryRef,
                        nextLesson = resolvedNext,
                        nextActionLabel = if (resolvedNext != null) "Next Lesson" else "Open Subject",
                        subjectTargetCourseId = courseId.takeIf { it > 0L },
                        subjectTargetId = subjectId,
                        subjectTargetTitle = subjectTitle,
                        subjectTargetCourseTitle = courseTitle
                    )
                }

                val firstLesson = orderedLessons.firstOrNull()
                val secondLesson = orderedLessons.getOrNull(1)
                if (firstLesson != null) {
                    return StudyWidgetRenderState(
                        appWidgetId = appWidgetId,
                        mode = WidgetDisplayMode.SUBJECT_READY,
                        badgeText = subjectTitle,
                        headline = firstLesson.lessonTitle,
                        subtitle = listOfNotNull(
                            courseTitle.takeIf { it.isNotBlank() },
                            "Up first"
                        ).joinToString(" · "),
                        progressPercent = null,
                        primaryActionLabel = "Start Lesson",
                        primaryLesson = firstLesson,
                        nextLesson = secondLesson,
                        nextActionLabel = if (secondLesson != null) "Next Lesson" else "Open Subject",
                        subjectTargetCourseId = courseId.takeIf { it > 0L },
                        subjectTargetId = subjectId,
                        subjectTargetTitle = subjectTitle,
                        subjectTargetCourseTitle = courseTitle
                    )
                }

                return StudyWidgetRenderState(
                    appWidgetId = appWidgetId,
                    mode = WidgetDisplayMode.EMPTY,
                    badgeText = subjectTitle,
                    headline = subjectTitle,
                    subtitle = courseTitle.ifBlank { "Tap to browse chapters" },
                    progressPercent = null,
                    primaryActionLabel = "Open Subject",
                    primaryLesson = null,
                    nextLesson = null,
                    nextActionLabel = "Open Subject",
                    subjectTargetCourseId = courseId.takeIf { it > 0L },
                    subjectTargetId = subjectId,
                    subjectTargetTitle = subjectTitle,
                    subjectTargetCourseTitle = courseTitle
                )
            }

            // Global / All Courses widget
            val globalSnap = payload.globalPlayback
            if (globalSnap != null) {
                val ordered = globalSnap.subjectId?.let { payload.subjectCaches[it]?.orderedLessons }.orEmpty()
                val resolvedNext = globalSnap.nextLesson ?: findNextInOrderedList(ordered, globalSnap.lessonId)
                val primaryRef = WidgetLessonRef(
                    lessonId = globalSnap.lessonId,
                    courseId = globalSnap.courseId,
                    chapterId = 0L,
                    lessonTitle = globalSnap.lessonTitle,
                    courseTitle = globalSnap.courseTitle,
                    subjectId = globalSnap.subjectId,
                    subjectTitle = globalSnap.subjectTitle
                )
                return StudyWidgetRenderState(
                    appWidgetId = appWidgetId,
                    mode = WidgetDisplayMode.ACTIVE_PROGRESS,
                    badgeText = globalSnap.subjectTitle?.takeIf { it.isNotBlank() } ?: "Continue Studying",
                    headline = globalSnap.lessonTitle.ifBlank { "Resume Lesson" },
                    subtitle = formatProgressSubtitle(
                        courseTitle = globalSnap.courseTitle,
                        positionMs = globalSnap.positionMs,
                        durationMs = globalSnap.durationMs,
                        completed = globalSnap.completed
                    ),
                    progressPercent = computeProgressPercent(globalSnap),
                    primaryActionLabel = when {
                        globalSnap.completed -> "Replay"
                        globalSnap.positionMs > 0L -> "Resume"
                        else -> "Start"
                    },
                    primaryLesson = primaryRef,
                    nextLesson = resolvedNext,
                    nextActionLabel = if (resolvedNext != null) "Next Lesson" else "All Courses",
                    subjectTargetCourseId = globalSnap.courseId.takeIf { it > 0L },
                    subjectTargetId = globalSnap.subjectId,
                    subjectTargetTitle = globalSnap.subjectTitle,
                    subjectTargetCourseTitle = globalSnap.courseTitle
                )
            }

            return StudyWidgetRenderState(
                appWidgetId = appWidgetId,
                mode = WidgetDisplayMode.EMPTY,
                badgeText = "Continue Studying",
                headline = "Pick a class to start",
                subtitle = "Play any lesson or configure a subject widget",
                progressPercent = null,
                primaryActionLabel = "Open AmarStudy",
                primaryLesson = null,
                nextLesson = null,
                nextActionLabel = "Explore"
            )
        }

        private fun computeProgressPercent(snap: WidgetPlaybackSnapshot): Int? {
            if (snap.completed) return 100
            if (snap.durationMs <= 0L) return null
            return ((snap.positionMs * 100L) / snap.durationMs).toInt().coerceIn(1, 99)
        }

        private fun formatProgressSubtitle(
            courseTitle: String,
            positionMs: Long,
            durationMs: Long,
            completed: Boolean
        ): String {
            val timePart = when {
                completed -> "Completed"
                durationMs > 0L && positionMs > 0L -> "${formatTimestamp(positionMs)} / ${formatTimestamp(durationMs)}"
                positionMs > 0L -> "At ${formatTimestamp(positionMs)}"
                else -> null
            }
            return listOfNotNull(
                courseTitle.takeIf { it.isNotBlank() },
                timePart
            ).joinToString(" · ").ifBlank { "Ready to play" }
        }

        private fun formatTimestamp(ms: Long): String {
            val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%d:%02d", minutes, seconds)
            }
        }
    }
}
