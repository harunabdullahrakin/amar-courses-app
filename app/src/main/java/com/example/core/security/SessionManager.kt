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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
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
    private val sessionLock = Mutex()

    private val _sessionEvents = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 1)
    val sessionEvents: SharedFlow<SessionEvent> = _sessionEvents.asSharedFlow()

    val sessionFlow: Flow<AuthSession?> = storage.sessionFlow
    val currentUserFlow: Flow<User?> = storage.sessionFlow.map { it?.user }
    val isAuthenticatedFlow: Flow<Boolean> = storage.sessionFlow.map { it != null }

    fun currentTokenSync(): String? = cachedToken.get()

    suspend fun loadSession(): AuthSession? = sessionLock.withLock {
        val session = storage.getSession()
        cachedToken.set(session?.token)
        session
    }

    suspend fun saveSession(session: AuthSession): Unit = sessionLock.withLock {
        storage.saveSession(session)
        cachedToken.set(session.token)
    }

    suspend fun updateUser(user: User, token: String): Unit = sessionLock.withLock {
        if (cachedToken.get() == token) storage.updateUser(user)
    }

    suspend fun clearSession(expectedToken: String? = null): Unit = sessionLock.withLock {
        if (expectedToken == null || cachedToken.get() == expectedToken) {
            cachedToken.set(null)
            storage.clearSession()
        }
    }

    fun notifyUnauthorized(rejectedToken: String) {
        scope.launch {
            sessionLock.withLock {
                if (cachedToken.get() != rejectedToken) return@withLock
                cachedToken.set(null)
                try {
                    storage.clearSession()
                } catch (_: IOException) {
                    // The server has already invalidated this credential.
                }
                _sessionEvents.tryEmit(SessionEvent.Expired)
            }
        }
    }
}
