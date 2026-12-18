package com.example.data.repository

import com.example.core.common.AppResult
import com.example.core.common.DateFormatter
import com.example.core.common.ErrorKind
import com.example.core.network.MediaAuthHeaderStore
import com.example.core.network.safeApiCall
import com.example.core.offline.OfflineDownloadManager
import com.example.core.offline.OfflineNetworkStatusProvider
import com.example.core.security.SessionManager
import com.example.data.model.GoogleAuthRequestDto
import com.example.data.model.toDomain
import com.example.data.model.toDomainUser
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.AuthSession
import com.example.domain.model.User
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.LessonBookmarkRepository
import com.example.domain.repository.LessonMaterialsRepository
import com.example.feature.widget.StudyWidgetSyncController
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import retrofit2.HttpException

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val apiService: AmarCoursesApiService,
    private val sessionManager: SessionManager,
    private val mediaAuthHeaderStore: MediaAuthHeaderStore,
    private val lessonBookmarkRepository: LessonBookmarkRepository,
    private val offlineDownloadManager: OfflineDownloadManager,
    private val offlineNetworkStatus: OfflineNetworkStatusProvider,
    private val lessonMaterialsRepository: LessonMaterialsRepository,
    private val studyWidgetSync: StudyWidgetSyncController? = null
) : AuthRepository {

    override val currentUser: Flow<User?> = sessionManager.currentUserFlow
    override val isAuthenticated: Flow<Boolean> = sessionManager.isAuthenticatedFlow

    override suspend fun hasStoredSession(): Boolean {
        val session = sessionManager.loadSession() ?: run {
            offlineDownloadManager.setActiveAccount(null)
            lessonMaterialsRepository.setActiveAccount(null)
            studyWidgetSync?.store?.setSignedIn(false)
            return false
        }
        if (session.token.isBlank() || DateFormatter.isExpired(session.expiresAt)) {
            offlineDownloadManager.wipeAccountData(session.user.id)
            lessonMaterialsRepository.clearAccountData(session.user.id)
            sessionManager.clearSession(session.token)
            offlineDownloadManager.setActiveAccount(null)
            studyWidgetSync?.onUserSignedOut()
            return false
        }
        offlineDownloadManager.setActiveAccount(session.user.id)
        lessonMaterialsRepository.setActiveAccount(session.user.id)
        studyWidgetSync?.store?.setSignedIn(true)
        return true
    }

    override suspend fun validateSession(): AppResult<User> {
        val session = sessionManager.loadSession()
            ?: return AppResult.Error(
                message = "No active session found.",
                kind = ErrorKind.UNAUTHORIZED
            )

        if (DateFormatter.isExpired(session.expiresAt)) {
            offlineDownloadManager.wipeAccountData(session.user.id)
            lessonMaterialsRepository.clearAccountData(session.user.id)
            sessionManager.clearSession(session.token)
            return AppResult.Error(
                message = "Session has expired. Please sign in again.",
                kind = ErrorKind.UNAUTHORIZED
            )
        }

        offlineDownloadManager.setActiveAccount(session.user.id)
        lessonMaterialsRepository.setActiveAccount(session.user.id)

        if (!offlineNetworkStatus.isNetworkConnected()) {
            offlineDownloadManager.enforceExpiry()
            return AppResult.Error("You’re offline. Your saved downloads are available.", ErrorKind.NETWORK)
        }

        return when (val result = safeApiCall { apiService.getMe() }) {
            is AppResult.Success -> {
                val user = result.data.toDomainUser()
                if (user != null) {
                    if (user.id != session.user.id) {
                        offlineDownloadManager.wipeAccountData(session.user.id)
                        lessonMaterialsRepository.clearAccountData(session.user.id)
                    }
                    sessionManager.updateUser(user, session.token)
                    offlineDownloadManager.setActiveAccount(user.id)
                    lessonMaterialsRepository.setActiveAccount(user.id)
                    offlineDownloadManager.recheckOnlineGrants()
                    studyWidgetSync?.onSignedInSessionVerified()
                    AppResult.Success(user)
                } else {
                    offlineDownloadManager.wipeAccountData(session.user.id)
                    lessonMaterialsRepository.clearAccountData(session.user.id)
                    sessionManager.clearSession(session.token)
                    studyWidgetSync?.onUserSignedOut()
                    AppResult.Error(
                        message = "Invalid session response from server.",
                        kind = ErrorKind.UNAUTHORIZED
                    )
                }
            }
            is AppResult.Error -> {
                if (result.kind == ErrorKind.UNAUTHORIZED) {
                    offlineDownloadManager.wipeAccountData(session.user.id)
                    lessonMaterialsRepository.clearAccountData(session.user.id)
                    sessionManager.clearSession(session.token)
                    studyWidgetSync?.onUserSignedOut()
                } else {
                    offlineDownloadManager.enforceExpiry()
                }
                result
            }
        }
    }

    override suspend fun signInWithGoogle(idToken: String): AppResult<AuthSession> {
        if (idToken.isBlank()) {
            return AppResult.Error("Google ID token was empty.", ErrorKind.UNKNOWN)
        }

        val previousUserId = sessionManager.loadSession()?.user?.id

        return when (
            val result = safeApiCall {
                apiService.authenticateWithGoogle(GoogleAuthRequestDto(idToken = idToken))
            }
        ) {
            is AppResult.Success -> {
                val body = result.data
                val token = body.token
                val user = body.user?.toDomain()
                if (body.success && !token.isNullOrBlank() && user != null) {
                    val session = AuthSession(
                        token = token,
                        expiresAt = body.expiresAt,
                        user = user
                    )
                    safeApiCall {
                        if (previousUserId != null && previousUserId != user.id) {
                            offlineDownloadManager.wipeAccountData(previousUserId)
                            lessonMaterialsRepository.clearAccountData(previousUserId)
                            studyWidgetSync?.onUserSignedOut()
                        }
                        sessionManager.saveSession(session)
                        offlineDownloadManager.setActiveAccount(user.id)
                        lessonMaterialsRepository.setActiveAccount(user.id)
                        offlineDownloadManager.recheckOnlineGrants()
                        studyWidgetSync?.onSignedInSessionVerified()
                        session
                    }
                } else {
                    AppResult.Error(
                        message = body.error ?: body.message ?: "Authentication was rejected by server.",
                        kind = ErrorKind.UNAUTHORIZED
                    )
                }
            }
            is AppResult.Error -> when (result.httpCode) {
                401 -> result.copy(message = "AmarStudy could not verify this Google sign-in. Try again.")
                403 -> result.copy(message = "This account is suspended. Contact AmarStudy support.")
                else -> result
            }
        }
    }

    override suspend fun refreshProfile() {
        val session = sessionManager.loadSession() ?: return
        if (!offlineNetworkStatus.isNetworkConnected()) return
        when (val result = safeApiCall { apiService.getMe() }) {
            is AppResult.Success -> result.data.toDomainUser()?.takeIf { it.id == session.user.id }?.let {
                sessionManager.updateUser(it, session.token)
            }
            is AppResult.Error -> Unit
        }
    }

    override suspend fun setBetaEnrollment(enrolled: Boolean): AppResult<User> = safeApiCall {
        val session = sessionManager.loadSession() ?: error("Sign in to join or leave beta.")
        val preference = if (enrolled) apiService.joinBeta() else apiService.leaveBeta()
        val current = sessionManager.loadSession()?.takeIf { it.token == session.token }
            ?: error("Your session changed. Try again.")
        val user = current.user.copy(betaEnrolled = preference.preferredChannel == "beta")
        sessionManager.updateUser(user, session.token)
        user
    }

    override suspend fun setAvatar(avatarId: String?): AppResult<User> = safeApiCall {
        val session = sessionManager.loadSession() ?: error("Sign in to update your profile.")
        val payload = com.example.data.model.AvatarSelectionDto(avatarId ?: "default")
        val user = apiService.setAvatar(payload).toDomainUser()
            ?: error("The server did not confirm the profile picture.")
        check(user.id == session.user.id)
        sessionManager.updateUser(user, session.token)
        user
    }

    override suspend fun logout(): AppResult<Unit> {
        return try {
            safeApiCall {
                val response = apiService.logout()
                if (!response.isSuccessful && response.code() != 401) throw HttpException(response)
                Unit
            }
        } finally {
            withContext(NonCancellable) { clearLocalSession() }
        }
    }

    override suspend fun clearLocalSession() {
        val currentUserId = sessionManager.loadSession()?.user?.id
        offlineDownloadManager.wipeAccountData(currentUserId)
        lessonMaterialsRepository.clearAccountData(currentUserId)
        mediaAuthHeaderStore.clear()
        lessonBookmarkRepository.clearLocalCache()
        sessionManager.clearSession()
        studyWidgetSync?.onUserSignedOut()
    }
}
