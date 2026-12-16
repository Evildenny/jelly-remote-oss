package dev.jellyremote.review

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReviewPromptTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("prefs.preferences_pb").also { it.delete() } }
    }

    @After
    fun tearDown() = scope.cancel()

    /** Records a win and says whether it asked for a review. */
    private suspend fun ReviewPrompt.win(): Boolean = coroutineScope {
        val asked = async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(500) { requests.first() } != null }
        recordWin()
        asked.await()
    }

    @Test
    fun policyNeedsThreeWinsASecondLaunchAndANewVersion() {
        assertFalse(ReviewPolicy.shouldAsk(ReviewState(launches = 1, wins = 3), "1.0"))
        assertFalse(ReviewPolicy.shouldAsk(ReviewState(launches = 2, wins = 2), "1.0"))
        assertTrue(ReviewPolicy.shouldAsk(ReviewState(launches = 2, wins = 3), "1.0"))
        assertFalse(ReviewPolicy.shouldAsk(ReviewState(launches = 5, wins = 9, lastAskedVersion = "1.0"), "1.0"))
        assertTrue(ReviewPolicy.shouldAsk(ReviewState(launches = 5, wins = 3, lastAskedVersion = "0.9"), "1.0"))
    }

    @Test
    fun neverAsksDuringTheFirstLaunch() = runBlocking {
        val prompt = DataStoreReviewPrompt(dataStore, "0.9.7")
        prompt.onAppLaunched()
        repeat(5) { assertFalse(prompt.win()) }
    }

    @Test
    fun asksOnTheThirdWinThenOncePerVersion() = runBlocking {
        val prompt = DataStoreReviewPrompt(dataStore, "0.9.7")
        prompt.onAppLaunched()
        assertFalse(prompt.win())
        prompt.onAppLaunched()
        assertFalse(prompt.win())
        assertTrue(prompt.win()) // the third
        repeat(5) { assertFalse(prompt.win()) } // already asked in 0.9.7

        // An update: asks again, after three new wins.
        val updated = DataStoreReviewPrompt(dataStore, "0.9.8")
        assertFalse(updated.win())
        assertFalse(updated.win())
        assertTrue(updated.win())
        assertFalse(updated.win())
    }

    @Test
    fun noneNeverAsks() = runBlocking {
        repeat(5) { ReviewPrompt.None.recordWin() }
        assertEquals(null, ReviewPrompt.None.requests.firstOrNull())
    }
}
