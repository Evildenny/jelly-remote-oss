package dev.jellyremote.review

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Decides when to ask for a Google Play review: only after the app has just done its job (something
 * started playing on the chosen device), never in the first launch, and at most once per app version.
 */
interface ReviewPrompt {
    /** Emits when the activity should show Google Play's review sheet. */
    val requests: Flow<Unit>

    /** Counts a new start of the app (not a screen rotation). */
    suspend fun onAppLaunched()

    /** Counts a success: something started playing on the device the user picked. */
    suspend fun recordWin()

    /** Never asks: for tests and previews. */
    object None : ReviewPrompt {
        override val requests: Flow<Unit> = emptyFlow()
        override suspend fun onAppLaunched() = Unit
        override suspend fun recordWin() = Unit
    }
}

/** What's remembered between launches. */
data class ReviewState(
    val launches: Int = 0,
    /** Successes since the last time a review was asked for (or ever), in versions that haven't asked. */
    val wins: Int = 0,
    /** The app version that last asked, or null if it never has. */
    val lastAskedVersion: String? = null,
)

object ReviewPolicy {
    /** Ask on the third success. */
    const val WINS_NEEDED = 3

    fun shouldAsk(state: ReviewState, appVersion: String): Boolean =
        state.launches >= 2 && state.wins >= WINS_NEEDED && state.lastAskedVersion != appVersion
}

/** [ReviewPrompt] that keeps its counts in the app's preferences. */
class DataStoreReviewPrompt(
    private val dataStore: DataStore<Preferences>,
    private val appVersion: String,
) : ReviewPrompt {
    private val _requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val requests: Flow<Unit> = _requests.asSharedFlow()

    override suspend fun onAppLaunched() {
        runCatching { dataStore.edit { it[LAUNCHES] = (it[LAUNCHES] ?: 0) + 1 } }
    }

    override suspend fun recordWin() {
        var ask = false
        runCatching {
            dataStore.edit { prefs ->
                val lastAsked = prefs[LAST_ASKED_VERSION]
                // Once this version has asked, wins don't count: the next version starts from zero.
                if (lastAsked == appVersion) return@edit
                val state = ReviewState(
                    launches = prefs[LAUNCHES] ?: 0,
                    wins = (prefs[WINS] ?: 0) + 1,
                    lastAskedVersion = lastAsked,
                )
                ask = ReviewPolicy.shouldAsk(state, appVersion)
                if (ask) {
                    prefs[WINS] = 0
                    prefs[LAST_ASKED_VERSION] = appVersion
                } else {
                    prefs[WINS] = state.wins
                }
            }
        }
        if (ask) _requests.tryEmit(Unit)
    }

    private companion object {
        val LAUNCHES = intPreferencesKey("review_launches")
        val WINS = intPreferencesKey("review_wins")
        val LAST_ASKED_VERSION = stringPreferencesKey("review_last_asked_version")
    }
}
