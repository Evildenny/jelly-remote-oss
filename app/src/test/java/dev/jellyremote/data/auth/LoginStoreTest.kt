package dev.jellyremote.data.auth

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LoginStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun signingOutKeepsPairedTvBoxes() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("prefs.preferences_pb").also { it.delete() } }
        val tvBox = stringPreferencesKey("tv_box_living-room")
        val userId = stringPreferencesKey("user_id")
        dataStore.edit {
            it[tvBox] = "192.0.2.129"
            it[userId] = "someone"
        }

        LoginStore(dataStore, TokenCipher()).clear()

        val prefs = dataStore.data.first()
        assertEquals("192.0.2.129", prefs[tvBox])
        assertNull(prefs[userId])
        scope.cancel()
    }
}
