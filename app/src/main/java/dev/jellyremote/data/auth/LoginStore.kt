package dev.jellyremote.data.auth

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** A saved login to one Jellyfin server. */
data class StoredLogin(
    val serverUrl: String,
    val serverName: String?,
    val userId: String,
    val userName: String?,
    val accessToken: String,
)

/**
 * Persists the current login and the device the user last picked to control. The access token is
 * encrypted with a Keystore key ([TokenCipher]).
 */
@Singleton
class LoginStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val tokenCipher: TokenCipher,
) {
    val login: Flow<StoredLogin?> = dataStore.data
        .map { prefs ->
            val url = prefs[SERVER_URL] ?: return@map null
            val userId = prefs[USER_ID] ?: return@map null
            // Null if the key is gone (e.g. data restored onto another device): sign in again.
            val token = prefs[ACCESS_TOKEN]?.let(tokenCipher::decrypt) ?: return@map null
            StoredLogin(
                serverUrl = url,
                serverName = prefs[SERVER_NAME],
                userId = userId,
                userName = prefs[USER_NAME],
                accessToken = token,
            )
        }
        .distinctUntilChanged()

    val selectedDeviceId: Flow<String?> = dataStore.data
        .map { it[SELECTED_DEVICE_ID] }
        .distinctUntilChanged()

    suspend fun save(login: StoredLogin) {
        dataStore.edit { prefs ->
            prefs[SERVER_URL] = login.serverUrl
            if (login.serverName != null) prefs[SERVER_NAME] = login.serverName else prefs.remove(SERVER_NAME)
            prefs[USER_ID] = login.userId
            if (login.userName != null) prefs[USER_NAME] = login.userName else prefs.remove(USER_NAME)
            prefs[ACCESS_TOKEN] = tokenCipher.encrypt(login.accessToken)
            prefs.remove(SELECTED_DEVICE_ID)
        }
    }

    suspend fun setSelectedDeviceId(deviceId: String?) {
        dataStore.edit { prefs ->
            if (deviceId != null) prefs[SELECTED_DEVICE_ID] = deviceId else prefs.remove(SELECTED_DEVICE_ID)
        }
    }

    /** Forgets the login only. Other settings in this store, such as the Google Play edition's, stay. */
    suspend fun clear() {
        dataStore.edit { prefs -> LOGIN_KEYS.forEach { prefs.remove(it) } }
    }

    private companion object {
        val SERVER_URL = stringPreferencesKey("server_url")
        val SERVER_NAME = stringPreferencesKey("server_name")
        val USER_ID = stringPreferencesKey("user_id")
        val USER_NAME = stringPreferencesKey("user_name")
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val SELECTED_DEVICE_ID = stringPreferencesKey("selected_device_id")
        val LOGIN_KEYS = listOf(SERVER_URL, SERVER_NAME, USER_ID, USER_NAME, ACCESS_TOKEN, SELECTED_DEVICE_ID)
    }
}
