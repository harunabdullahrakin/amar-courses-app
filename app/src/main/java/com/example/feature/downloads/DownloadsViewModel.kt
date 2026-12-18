package com.example.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.offline.OfflineDownloadManager
import com.example.domain.model.OfflineCourseGroup
import com.example.domain.model.OfflineDownloadItem
import com.example.domain.model.OfflineQualityPreset
import com.example.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DownloadsUiState(
    val groupedDownloads: List<OfflineCourseGroup> = emptyList(),
    val totalStorageBytes: Long = 0L,
    val wifiOnly: Boolean = false,
    val isOfflineFeatureEnabled: Boolean = false,
    val isRefreshingGrants: Boolean = false,
    val defaultQuality: OfflineQualityPreset = OfflineQualityPreset.DEFAULT,
    val availableStorageBytes: Long? = null
)

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val offlineDownloadManager: OfflineDownloadManager,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val isRefreshingGrants = MutableStateFlow(false)

    val uiState: StateFlow<DownloadsUiState> = combine(
        offlineDownloadManager.downloads,
        offlineDownloadManager.totalStorageUsedBytes,
        offlineDownloadManager.wifiOnly,
        offlineDownloadManager.defaultQuality,
        isRefreshingGrants
    ) { items, totalBytes, wifiOnly, defaultQuality, refreshing ->
        val groups = items
            .groupBy { it.courseId to it.courseTitle.ifBlank { "Course #${it.courseId}" } }
            .map { (key, courseItems) ->
                OfflineCourseGroup(
                    courseId = key.first,
                    courseTitle = key.second,
                    items = courseItems.sortedByDescending { it.updatedAtMs }
                )
            }
            .sortedBy { it.courseTitle.lowercase() }

        DownloadsUiState(
            groupedDownloads = groups,
            totalStorageBytes = totalBytes,
            wifiOnly = wifiOnly,
            isOfflineFeatureEnabled = offlineDownloadManager.isOfflineFeatureEnabled,
            isRefreshingGrants = refreshing,
            defaultQuality = defaultQuality,
            availableStorageBytes = runCatching { offlineDownloadManager.availableStorageBytes() }.getOrNull()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DownloadsUiState(
            isOfflineFeatureEnabled = offlineDownloadManager.isOfflineFeatureEnabled
        )
    )

    init {
        recheckGrants()
    }

    fun pauseDownload(lessonId: Long) {
        offlineDownloadManager.pauseDownload(lessonId)
    }

    fun resumeDownload(lessonId: Long) {
        offlineDownloadManager.resumeDownload(lessonId)
    }

    fun retryDownload(lessonId: Long) {
        offlineDownloadManager.retryDownload(lessonId)
    }

    fun cancelDownload(lessonId: Long) {
        offlineDownloadManager.cancelDownload(lessonId)
    }

    fun deleteDownload(lessonId: Long) {
        offlineDownloadManager.deleteDownload(lessonId)
    }

    fun setWifiOnly(enabled: Boolean) {
        offlineDownloadManager.setWifiOnly(enabled)
    }

    fun setDefaultQuality(preset: OfflineQualityPreset) {
        offlineDownloadManager.setDefaultQuality(preset)
    }

    fun changeDownloadQuality(item: OfflineDownloadItem, preset: OfflineQualityPreset) {
        offlineDownloadManager.enqueueDownload(
            lessonId = item.lessonId,
            courseId = item.courseId,
            courseTitle = item.courseTitle,
            lessonTitle = item.lessonTitle,
            preferredQuality = preset.key,
            forceRedownload = true
        )
    }

    fun recheckGrants() {
        viewModelScope.launch {
            isRefreshingGrants.value = true
            try {
                if (authRepository.hasStoredSession()) offlineDownloadManager.recheckOnlineGrants()
            } finally {
                isRefreshingGrants.value = false
            }
        }
    }
}
