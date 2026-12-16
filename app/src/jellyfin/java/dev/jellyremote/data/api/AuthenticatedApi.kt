package dev.jellyremote.data.api

import dev.jellyremote.data.auth.AuthRepository
import dev.jellyremote.data.auth.AuthState
import dev.jellyremote.data.auth.StoredLogin
import dev.jellyremote.util.isUnauthorized
import dev.jellyremote.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

class NotLoggedInException : IllegalStateException("You're not signed in.")

/**
 * The one way repositories talk to the server once signed in. Every call:
 * - waits for the saved login and fails cleanly when signed out,
 * - runs on [Dispatchers.IO]: the SDK reads response bodies on the calling thread, so a call made from
 *   the main thread throws NetworkOnMainThreadException (Robolectric tests don't catch this),
 * - signs the user out when the server rejects the token.
 */
@Singleton
class AuthenticatedApi @Inject constructor(
    val client: ApiClient,
    private val authRepository: AuthRepository,
) {
    /** The current login, or null while signed out. Emits again whenever the user signs in or out. */
    val logins: Flow<StoredLogin?> = authRepository.authState
        .filter { it !is AuthState.Unknown }
        .map { (it as? AuthState.LoggedIn)?.login }
        .distinctUntilChanged()

    suspend fun <T> call(block: suspend ApiClient.(StoredLogin) -> T): Result<T> {
        val login = authRepository.awaitLogin() ?: return Result.failure(NotLoggedInException())
        return suspendRunCatching { withContext(Dispatchers.IO) { client.block(login) } }
            .onFailure { if (it.isUnauthorized) authRepository.onUnauthorized() }
    }
}

val StoredLogin.userUuid: UUID get() = UUID.fromString(userId)
