package com.example.data.repository

import com.example.core.common.AppResult
import com.example.core.common.DateFormatter
import com.example.core.common.ErrorKind
import com.example.core.network.MediaAuthHeaderStore
import com.example.core.network.safeApiCall
import com.example.core.security.SessionManager
import com.example.data.model.GoogleAuthRequestDto
import com.example.data.model.toDomain
import com.example.data.model.toDomainUser
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.AuthSession
import com.example.domain.model.User
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.LessonBookmarkRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val apiService: AmarCoursesApiService,
    private val sessionManager: SessionManager,
    private val mediaAuthHeaderStore: MediaAuthHeaderStore,
    private val lessonBookmarkRepository: LessonBookmarkRepository
) : AuthRepository {

    override val currentUser: Flow<User?> = sessionManager.currentUserFlow
    override val isAuthenticated: Flow<Boolean> = sessionManager.isAuthenticatedFlow

    override suspend fun hasStoredSession(): Boolean {
        val session = sessionManager.loadSession() ?: return false
        if (session.token.isBlank()) {
            sessionManager.clearSession()
            return false
        }
        return true
    }

    override suspend fun validateSession(): AppResult<User> {
        val session = sessionManager.loadSession()
            ?: return AppResult.Error(
                message = "No active session found.",
                kind = ErrorKind.UNAUTHORIZED
            )

        if (DateFormatter.isExpired(session.expiresAt)) {
            sessionManager.clearSession()
            return AppResult.Error(
                message = "Session has expired. Please sign in again.",
                kind = ErrorKind.UNAUTHORIZED
            )
        }

        return when (val result = safeApiCall { apiService.getMe() }) {
            is AppResult.Success -> {
                val user = result.data.toDomainUser()
                if (user != null) {
                    sessionManager.updateUser(user)
                    AppResult.Success(user)
                } else {
                    sessionManager.clearSession()
                    AppResult.Error(
                        message = "Invalid session response from server.",
                        kind = ErrorKind.UNAUTHORIZED
                    )
                }
            }
            is AppResult.Error -> {
                if (result.kind == ErrorKind.UNAUTHORIZED) {
                    sessionManager.clearSession()
                }
                result
            }
        }
    }

    override suspend fun signInWithGoogle(idToken: String): AppResult<AuthSession> {
        if (idToken.isBlank()) {
            return AppResult.Error("Google ID token was empty.", ErrorKind.UNKNOWN)
        }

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
                    sessionManager.saveSession(session)
                    AppResult.Success(session)
                } else {
                    AppResult.Error(
                        message = body.error ?: body.message ?: "Authentication was rejected by server.",
                        kind = ErrorKind.UNAUTHORIZED
                    )
                }
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun logout(): AppResult<Unit> {
        val networkResult = safeApiCall {
            apiService.logout()
            Unit
        }
        // Always revoke local credentials and in-memory playback/bookmark state regardless of network connectivity.
        mediaAuthHeaderStore.clear()
        lessonBookmarkRepository.clearLocalCache()
        sessionManager.clearSession()
        return networkResult
    }

    override suspend fun clearLocalSession() {
        mediaAuthHeaderStore.clear()
        lessonBookmarkRepository.clearLocalCache()
        sessionManager.clearSession()
    }
}
