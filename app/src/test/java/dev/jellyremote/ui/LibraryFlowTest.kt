package dev.jellyremote.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.jellyremote.MainActivity
import dev.jellyremote.data.api.AuthenticatedApi
import dev.jellyremote.data.library.LibraryRepository
import dev.jellyremote.data.library.LibraryType
import dev.jellyremote.data.library.MediaItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import javax.inject.Inject

/** Browsing, search and "play on device", end to end against the test server. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [35])
// LEGACY: native graphics aborts the JVM when Coil decodes posters off the main thread.
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class LibraryFlowTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var library: LibraryRepository
    @Inject lateinit var api: AuthenticatedApi

    private var fakeTv: FakeTv? = null

    @Before
    fun setUp() {
        ShadowLog.stream = System.out
        hiltRule.inject()
    }

    @After
    fun tearDown() {
        fakeTv?.close()
    }

    /** The first movie of the first movie library, as the browse grid will show it. */
    private fun firstMovie(): MediaItem = runBlocking {
        val movies = library.getLibraries().getOrThrow().first { it.type == LibraryType.Movies }
        library.getLibraryItems(movies.id, movies.type, startIndex = 0, limit = 1).getOrThrow().items.first()
    }

    @Test
    fun browsingPagesThroughTheLibrary() {
        composeRule.signInToTestServer()
        runBlocking {
            val movies = library.getLibraries().getOrThrow().first { it.type == LibraryType.Movies }
            val page1 = library.getLibraryItems(movies.id, movies.type, startIndex = 0, limit = 20).getOrThrow()
            val page2 = library.getLibraryItems(movies.id, movies.type, startIndex = 20, limit = 20).getOrThrow()
            assertTrue("expected more than one page", page1.totalCount > 20)
            assertEquals(20, page1.items.size)
            assertTrue("pages overlap", page1.items.map { it.id }.intersect(page2.items.map { it.id }.toSet()).isEmpty())
            assertTrue("no posters", page1.items.any { it.imageUrl != null })
        }
    }

    @Test
    fun searchFindsAMovieAndOpensIt() {
        composeRule.signInToTestServer()
        val movie = firstMovie()

        composeRule.onNode(hasContentDescription("Browse library")).performClick()
        composeRule.waitFor(hasContentDescription("Search"))
        composeRule.onNode(hasContentDescription("Search")).performClick()
        composeRule.onNode(hasText("Search movies, shows, music")).performTextInput(movie.name)
        composeRule.waitForText("Movie · ", substring = true)
        composeRule.onAllNodes(hasText(movie.name)).onFirst().performClick()

        // No device picked yet: the detail screen says so instead of failing on Play.
        composeRule.waitForText("No device selected", substring = true)
        composeRule.waitForText("Play")
    }

    @Test
    fun playingFromTheLibraryStartsPlaybackOnTheDevice() {
        TestServer.assumeAccount()
        fakeTv = FakeTv().also { it.start() }
        composeRule.signInToTestServer()
        val movie = firstMovie()

        // Pick the device, like a user would.
        composeRule.waitForText(FakeTv.NAME)
        composeRule.clickText(FakeTv.NAME)
        composeRule.waitForText("Browse library")
        composeRule.clickText("Browse library")

        // Library → Movies → first movie.
        composeRule.waitForText("Movies")
        composeRule.clickText("Movies")
        composeRule.waitForText(movie.name)
        composeRule.onAllNodes(hasText(movie.name)).onFirst().performClick()
        composeRule.waitForText("Plays on ${FakeTv.NAME}")
        composeRule.clickText("Play")

        // In Robolectric the app's main thread is this thread: wait via the compose rule, and touch the UI on
        // each check, which is what lets queued main-thread work (the play request's completion) run.
        try {
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodes(isRoot()).fetchSemanticsNodes()
                fakeTv!!.playRequests.isNotEmpty()
            }
        } catch (e: Throwable) {
            println(composeRule.onRoot(useUnmergedTree = true).printToString())
            throw e
        }
        val request = fakeTv!!.playRequests.first()
        assertEquals("PlayNow", request.playCommand)
        assertEquals(listOf(movie.id), request.itemIds)

        // The app hands over to the remote for that device, which shows it playing.
        composeRule.waitFor(hasContentDescription("Pause"))
        composeRule.waitForText(FakeTv.NAME)
    }

    @Test
    fun resumingFromContinueWatchingStartsAtTheSavedPosition() {
        TestServer.assumeAccount()
        fakeTv = FakeTv().also { it.start() }
        composeRule.signInToTestServer()
        val movie = firstMovie()
        val tenMinutes = 10L * 60 * 1000 * 10_000 // ticks
        setResumePosition(movie.id, tenMinutes)
        try {
            composeRule.waitForText(FakeTv.NAME)
            composeRule.clickText(FakeTv.NAME)
            composeRule.waitForText("Browse library")
            composeRule.clickText("Browse library")

            composeRule.waitForText("Continue watching")
            composeRule.onAllNodes(hasText(movie.name)).onFirst().performClick()
            composeRule.waitForText("Resume from 10:00")
            composeRule.clickText("Resume from 10:00")

            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodes(isRoot()).fetchSemanticsNodes()
                fakeTv!!.playRequests.isNotEmpty()
            }
            val request = fakeTv!!.playRequests.first()
            assertEquals(listOf(movie.id), request.itemIds)
            assertEquals(tenMinutes, request.startPositionTicks)
        } finally {
            setResumePosition(movie.id, 0)
        }
    }

    private fun setResumePosition(itemId: String, ticks: Long) = api.setResumePosition(itemId, ticks)
}
