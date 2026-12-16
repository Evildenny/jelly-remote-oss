package dev.jellyremote.data.auth

import dev.jellyremote.data.server.MediaServer
import dev.jellyremote.di.ApplicationScope
import dev.jellyremote.util.suspendRunCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AuthState {
    /** Still reading the saved login from disk. */
    data object Unknown : AuthState
    data object LoggedOut : AuthState
    data class LoggedIn(val login: StoredLogin) : AuthState
}

interface AuthRepository {
    val authState: StateFlow<AuthState>

    suspend fun login(server: MediaServer, username: String, password: String): Result<Unit>

    /** Ends the session on the server (best effort) and forgets the saved login. */
    suspend fun logout()

    /** Call when the server rejects our token, e.g. it was revoked from the dashboard. */
    suspend fun onUnauthorized()

    /** Waits until the saved login has been loaded, then returns it, or null if logged out. */
    suspend fun awaitLogin(): StoredLogin?
}
