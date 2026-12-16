package dev.jellyremote.data.api

import dev.jellyremote.data.auth.AuthRepository
import dev.jellyremote.data.auth.AuthState
import dev.jellyremote.data.auth.StoredLogin
import dev.jellyremote.data.emby.EmbyClient
import dev.jellyremote.util.isUnauthorized
import dev.jellyremote.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

class NotLoggedInException : IllegalStateException("You're not signed in.")

/**
 * The one way repositories talk to Emby once signed in. Every call waits for the saved login and
 * fails cleanly when signed out, runs on [Dispatchers.IO], and signs the user out when the server
 * rejects the token.
 */
@Singleton
class AuthenticatedApi @Inject constructor(
    val client: EmbyClient,
    private val authRepository: AuthRepository,
) {
    /** The current login, or null while signed out. Emits again whenever the user signs in or out. */
    val logins: Flow<StoredLogin?> = authRepository.authState
        .filter { it !is AuthState.Unknown }
        .map { (it as? AuthState.LoggedIn)?.login }
        .distinctUntilChanged()

    suspend fun <T> call(block: suspend EmbyClient.(StoredLogin) -> T): Result<T> {
        val login = authRepository.awaitLogin() ?: return Result.failure(NotLoggedInException())
        return suspendRunCatching { withContext(Dispatchers.IO) { client.block(login) } }
            .onFailure { if (it.isUnauthorized) authRepository.onUnauthorized() }
    }
}
