package com.example.core.security

import com.example.domain.model.AuthSession
import com.example.domain.model.User
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SessionEvent {
    data object Expired : SessionEvent
}

/**
 * Coordinates in-memory fast token reads for OkHttp interceptors,
 * encrypted persistent session storage, and centralized 401 expiry events.
 */
@Singleton
class SessionManager @Inject constructor(
    private val storage: SecureSessionStorage
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cachedToken = AtomicReference<String?>(null)

    private val _sessionEvents = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 1)
    val sessionEvents: SharedFlow<SessionEvent> = _sessionEvents.asSharedFlow()

    val sessionFlow: Flow<AuthSession?> = storage.sessionFlow
    val currentUserFlow: Flow<User?> = storage.sessionFlow.map { it?.user }
    val isAuthenticatedFlow: Flow<Boolean> = storage.sessionFlow.map { it != null }

    init {
        scope.launch {
            storage.sessionFlow.collect { session ->
                cachedToken.set(session?.token)
            }
        }
    }

    fun currentTokenSync(): String? = cachedToken.get()

    suspend fun loadSession(): AuthSession? {
        val session = storage.getSession()
        cachedToken.set(session?.token)
        return session
    }

    suspend fun saveSession(session: AuthSession) {
        cachedToken.set(session.token)
        storage.saveSession(session)
    }

    suspend fun updateUser(user: User) {
        storage.updateUser(user)
    }

    suspend fun clearSession() {
        cachedToken.set(null)
        storage.clearSession()
    }

    fun notifyUnauthorized() {
        val hadToken = cachedToken.getAndSet(null) != null
        scope.launch {
            storage.clearSession()
            if (hadToken) {
                _sessionEvents.tryEmit(SessionEvent.Expired)
            }
        }
    }
}
