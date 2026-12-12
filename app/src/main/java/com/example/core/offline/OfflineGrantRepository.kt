package com.example.core.offline

import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.OfflineGrant
import javax.inject.Inject
import javax.inject.Singleton

sealed interface OfflineGrantRecheckResult {
    data class Valid(
        val updatedExpiresAtEpochMs: Long? = null,
        val contentVersion: String? = null
    ) : OfflineGrantRecheckResult

    data class Expired(val reason: String) : OfflineGrantRecheckResult
    data class Revoked(val reason: String) : OfflineGrantRecheckResult
    data object OfflineOrUnreachable : OfflineGrantRecheckResult
    data object BackendNotSupported : OfflineGrantRecheckResult
}

interface OfflineGrantProvider {
    /**
     * False until the Worker implements explicit offline download grants.
     * When false, real downloads stay disabled and Lesson screens hide the Download button.
     */
    val isRealOfflineGrantSupported: Boolean

    suspend fun checkEligibility(lessonId: Long): OfflineEligibility

    suspend fun requestOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String
    ): AppResult<OfflineGrant>

    suspend fun recheckOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String,
        contentVersion: String
    ): OfflineGrantRecheckResult
}

/**
 * Production/Staging Worker grant provider.
 *
 * Live probes against `https://course-platform-api-media-staging.harunabdullahrakin.workers.dev`
 * verified that explicit offline grant endpoints are not yet deployed (HTTP 404). Real downloads
 * therefore remain safely disabled until Codex adds the explicit offline grant contract on the
 * Worker; the full Android download, encryption, resume, expiry, and playback flow is verified
 * via an injectable mock grant provider in tests.
 */
@Singleton
class WorkerOfflineGrantProvider @Inject constructor() : OfflineGrantProvider {

    override val isRealOfflineGrantSupported: Boolean = false

    override suspend fun checkEligibility(lessonId: Long): OfflineEligibility {
        return OfflineEligibility(
            lessonId = lessonId,
            isAllowed = false,
            reason = DISABLED_REASON
        )
    }

    override suspend fun requestOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String
    ): AppResult<OfflineGrant> {
        return AppResult.Error(
            message = DISABLED_REASON,
            kind = ErrorKind.NOT_FOUND
        )
    }

    override suspend fun recheckOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String,
        contentVersion: String
    ): OfflineGrantRecheckResult {
        return OfflineGrantRecheckResult.BackendNotSupported
    }

    companion object {
        const val DISABLED_REASON =
            "Offline downloads are disabled until the server enables explicit offline download grants."
    }
}
