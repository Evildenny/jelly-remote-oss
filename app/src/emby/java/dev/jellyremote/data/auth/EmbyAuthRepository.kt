package dev.jellyremote.data.auth

import dev.jellyremote.data.emby.EmbyAuthResult
import dev.jellyremote.data.emby.EmbyClient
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EmbyAuthRepository @Inject constructor(
    private val client: EmbyClient,
    private val loginStore: LoginStore,
    @ApplicationScope scope: CoroutineScope,
) : AuthRepository {

    // The shared client is reconfigured before the new state is published, so anyone who sees
    // LoggedIn can use it straight away.
    override val authState: StateFlow<AuthState> = loginStore.login
        .onEach { login -> client.update(baseUrl = login?.serverUrl, accessToken = login?.accessToken) }
        .map { login -> if (login == null) AuthState.LoggedOut else AuthState.LoggedIn(login) }
        .stateIn(scope, SharingStarted.Eagerly, AuthState.Unknown)

    override suspend fun login(server: MediaServer, username: String, password: String): Result<Unit> =
        suspendRunCatching { withContext(Dispatchers.IO) { authenticate(server, username, password) } }

    private suspend fun authenticate(server: MediaServer, username: String, password: String) {
        val body = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }.toString()
        // Uses the server being signed in to, not the shared client's, so a failed attempt can't
        // disturb the current login.
        val text = client.execute("POST", "Users/AuthenticateByName", jsonBody = body, base = server.address, token = null)
        val result = client.decode(serializer<EmbyAuthResult>(), text)
        val token = checkNotNull(result.accessToken) { "The server didn't return an access token." }
        val user = checkNotNull(result.user) { "The server didn't return a user." }

        loginStore.save(
            StoredLogin(
                serverUrl = server.address,
                serverName = server.name,
                userId = user.id,
                userName = user.name ?: username,
                accessToken = token,
            ),
        )
        authState.first { it is AuthState.LoggedIn && it.login.accessToken == token }
    }

    override suspend fun logout() {
        if (authState.value is AuthState.LoggedIn) {
            // Revokes the token server-side. Don't let a dead server block logout.
            withTimeoutOrNull(LOGOUT_TIMEOUT_MS) {
                suspendRunCatching { withContext(Dispatchers.IO) { client.post("Sessions/Logout") } }
            }
        }
        loginStore.clear()
    }

    override suspend fun onUnauthorized() {
        loginStore.clear()
    }

    override suspend fun awaitLogin(): StoredLogin? =
        when (val state = authState.first { it !is AuthState.Unknown }) {
            is AuthState.LoggedIn -> state.login
            else -> null
        }

    private companion object {
        const val LOGOUT_TIMEOUT_MS = 3_000L
    }
}
