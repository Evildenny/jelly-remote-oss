package dev.jellyremote.ui

import dev.jellyremote.ServerBrand

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.jellyremote.MainActivity
import dev.jellyremote.data.library.LibraryRepository
import dev.jellyremote.data.library.LibraryType
import dev.jellyremote.data.library.MediaItem
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.livetv.LiveTvRepository
import androidx.compose.ui.test.performTextInput
import dev.jellyremote.ui.remote.VolumeKeys
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.UninstallModules
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextReplacement
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import javax.inject.Inject

/** The now-playing remote and moving playback between devices, end to end against the test server. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
// A phone-sized screen, so the remote's controls are laid out as they would be on a real phone.
@Config(application = HiltTestApplication::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class NowPlayingFlowTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var library: LibraryRepository
    @Inject lateinit var remoteControl: RemoteControlRepository
    @Inject lateinit var liveTv: LiveTvRepository

    /** Lives as long as the app; cancelled after each test, so nothing left running reaches the next test's TV. */
    @Inject @dev.jellyremote.di.ApplicationScope lateinit var appScope: kotlinx.coroutines.CoroutineScope

    private val fakeTvs = mutableListOf<FakeTv>()

    @Before
    fun setUp() {
        ShadowLog.stream = System.out
        hiltRule.inject()
    }

    @After
    fun tearDown() {
        if (::appScope.isInitialized) appScope.cancel()
        fakeTvs.forEach { it.close() }
    }

    private fun startTv(
        name: String = FakeTv.NAME,
        deviceId: String = FakeTv.DEVICE_ID,
        reportsVolume: Boolean = true,
        takesText: Boolean = true,
    ): FakeTv =
        FakeTv(name, deviceId, reportsVolume, takesText = takesText).also {
            fakeTvs += it
            it.start()
        }

    private fun firstMovie(): MediaItem = runBlocking {
        val movies = library.getLibraries().getOrThrow().first { it.type == LibraryType.Movies }
        library.getLibraryItems(movies.id, movies.type, startIndex = 0, limit = 1).getOrThrow().items.first()
    }

    /** Waits for something the fake TV records, keeping the app's main thread running meanwhile. */
    private fun waitForTv(description: String, condition: () -> Boolean) {
        try {
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodes(isRoot()).fetchSemanticsNodes()
                condition()
            }
        } catch (e: Throwable) {
            println("Timed out waiting for: $description")
            println(composeRule.onAllNodes(isRoot(), useUnmergedTree = true).printToString())
            throw e
        }
    }

    /** Taps a button by its description, scrolling it into view first if it's in the scrolling content. */
    private fun click(description: String) {
        val node = composeRule.onNode(hasContentDescription(description))
        if (composeRule.onAllNodes(hasContentDescription(description) and hasAnyAncestor(hasScrollAction()))
                .fetchSemanticsNodes().isNotEmpty()
        ) {
            node.performScrollTo()
        }
        node.performClick()
    }

    /** Taps a button by its text, scrolling it into view first if it's in the scrolling content. */
    private fun clickButton(text: String) {
        val matcher = hasText(text) and hasClickAction()
        val node = composeRule.onAllNodes(matcher).onFirst()
        if (composeRule.onAllNodes(matcher and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            node.performScrollTo()
        }
        node.performClick()
    }

    @Test
    fun remoteShowsWhatIsPlayingAndControlsIt() {
        TestServer.assumeAccount()
        val tv = startTv()
        composeRule.signInToTestServer()
        val movie = firstMovie()
        tv.startPlaying(listOf(movie.id), positionTicks = minutes(10))

        composeRule.waitForText(FakeTv.NAME)
        composeRule.clickText(FakeTv.NAME)
        // Live state: title, position and a Pause button, as the TV reported them.
        composeRule.waitForText(movie.name)
        composeRule.waitFor(hasContentDescription("Pause"))
        composeRule.waitForText("10:0", substring = true)

        click("Pause")
        waitForTv("pause") { tv.playstateRequests.any { it.command == "PlayPause" } }
        composeRule.waitFor(hasContentDescription("Play"))

        click("Forward 30 seconds")
        waitForTv("seek") { tv.playstateRequests.any { it.command == "Seek" } }
        val seek = tv.playstateRequests.first { it.command == "Seek" }.seekPositionTicks!!
        assertTrue("seeked to $seek", seek in minutes(10) + seconds(25)..minutes(10) + seconds(35))

        click("Mute")
        waitForTv("mute") { tv.generalCommands.any { it.name == "Mute" } }
        composeRule.waitFor(hasContentDescription("Unmute"))

        composeRule.onNode(hasContentDescription("Volume"))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { setProgress -> setProgress(0.25f) }
        waitForTv("volume 25") { tv.volume == 25 }

        // The phone's volume-up button nudges the TV's volume while the remote is open.
        composeRule.runOnUiThread {
            composeRule.activity.onKeyDown(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP))
        }
        waitForTv("volume 30") { tv.volume == 30 }
    }

    @Test
    fun picksAudioAndSubtitleTracks() {
        TestServer.assumeAccount()
        val tv = startTv()
        composeRule.signInToTestServer()
        // Both test servers have this one with two audio tracks and two subtitle tracks.
        val movie = runBlocking { library.search("Grumpy Old Men").getOrThrow() }.firstOrNull { it.name == "Grumpy Old Men" }
        org.junit.Assume.assumeTrue("the test library has no Grumpy Old Men", movie != null)
        tv.startPlaying(listOf(movie!!.id))

        composeRule.waitForText(FakeTv.NAME)
        composeRule.clickText(FakeTv.NAME)
        composeRule.waitForText(movie.name)
        val playing = runBlocking { remoteControl.getSession(FakeTv.DEVICE_ID).getOrThrow()!!.nowPlaying!! }
        assertEquals(2, playing.audioTracks.size)
        assertTrue(playing.subtitleTracks.isNotEmpty())

        val secondAudio = playing.audioTracks[1]
        clickButton("Audio")
        composeRule.waitForText("Audio track")
        composeRule.clickText(secondAudio.title)
        waitForTv("audio track") { tv.audioStreamIndex == secondAudio.index }
        assertEquals(
            listOf(secondAudio.index.toString()),
            tv.generalCommands.filter { it.name == "SetAudioStreamIndex" }.map { it.arguments["Index"] },
        )

        val subtitle = playing.subtitleTracks.last()
        clickButton("Subtitles")
        composeRule.waitForText("Off")
        composeRule.clickText(subtitle.title)
        waitForTv("subtitle track") { tv.subtitleStreamIndex == subtitle.index }
        clickButton("Subtitles")
        composeRule.waitForText("Off")
        composeRule.clickText("Off")
        waitForTv("subtitles off") { tv.subtitleStreamIndex == -1 }

        // The TV's reports come back to the phone: reopened, the picker marks the track it plays.
        composeRule.waitUntil(10_000) {
            runBlocking { remoteControl.getSession(FakeTv.DEVICE_ID).getOrNull()?.nowPlaying?.subtitleTrackIndex } == -1
        }
    }

    @Test
    fun sleepTimerPausesTheTv() {
        TestServer.assumeAccount()
        val tv = startTv()
        composeRule.signInToTestServer()
        val movies = runBlocking {
            val lib = library.getLibraries().getOrThrow().first { it.type == LibraryType.Movies }
            library.getLibraryItems(lib.id, lib.type, startIndex = 0, limit = 2).getOrThrow().items
        }
        tv.startPlaying(movies.map { it.id })

        composeRule.waitForText(FakeTv.NAME)
        composeRule.clickText(FakeTv.NAME)
        composeRule.waitForText(movies[0].name)

        // A timed one counts down on the button, and can be turned off.
        clickButton("Sleep timer")
        composeRule.waitForText("Pause the TV after…")
        composeRule.clickText("15 minutes")
        composeRule.waitForText("Pausing in 14:5", substring = true)
        composeRule.onAllNodes(hasText("Pausing in", substring = true) and hasClickAction()).onFirst()
            .performScrollTo().performClick()
        composeRule.waitForText("Turn off timer")
        composeRule.clickText("Turn off timer")
        composeRule.waitForText("Sleep timer")

        // At the end of the movie: the TV pauses once it moves on to the next one.
        clickButton("Sleep timer")
        composeRule.clickText("End of this movie")
        composeRule.waitForText("Pausing after this")
        runBlocking {
            remoteControl.send(remoteControl.getSession(FakeTv.DEVICE_ID).getOrThrow()!!.sessionId, dev.jellyremote.data.remote.PlaybackCommand.Next)
        }
        waitForTv("paused after the first movie") { tv.nowPlayingId == movies[1].id && tv.isPaused }
        composeRule.waitForText("Sleep timer")
        assertTrue(tv.playstateRequests.any { it.command == "Pause" })
    }

    @Test
    fun noVolumeControlsWhenTheTvDoesNotReportItsLevel() {
        // Like the Jellyfin app on a Google TV box: it advertises volume commands but never reports a
        // level, and the commands don't change anything you can hear.
        TestServer.assumeAccount()
        val tv = startTv(reportsVolume = false)
        composeRule.signInToTestServer()
        tv.startPlaying(listOf(firstMovie().id))

        composeRule.waitForText(FakeTv.NAME)
        composeRule.clickText(FakeTv.NAME)
        composeRule.waitForText("doesn't let apps change its volume", substring = true)
        assertTrue(composeRule.onAllNodes(hasContentDescription("Volume")).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodes(hasContentDescription("Mute")).fetchSemanticsNodes().isEmpty())

        // The phone's volume buttons are left to change the phone's volume.
        var handled = true
        composeRule.runOnUiThread { handled = VolumeKeys.handler?.invoke(VolumeKeys.STEP) ?: false }
        assertFalse(handled)
        assertTrue(tv.generalCommands.isEmpty())
    }

    @Test
    fun movingPlaybackContinuesOnTheOtherDevice() {
        TestServer.assumeAccount()
        val livingRoom = startTv()
        val bedroom = startTv(name = "Fake TV 2", deviceId = "jellyremote-fake-tv-2")
        composeRule.signInToTestServer()
        val movie = firstMovie()
        livingRoom.startPlaying(listOf(movie.id), positionTicks = minutes(20))

        composeRule.waitForText(FakeTv.NAME)
        composeRule.clickText(FakeTv.NAME)
        composeRule.waitForText(movie.name)
        click("Move to another device")
        composeRule.waitForText("Move playback to")
        composeRule.waitForText("Fake TV 2")
        composeRule.clickText("Fake TV 2")

        waitForTv("play on the second TV") { bedroom.playRequests.isNotEmpty() }
        val request = bedroom.playRequests.first()
        assertEquals("PlayNow", request.playCommand)
        assertEquals(listOf(movie.id), request.itemIds)
        val start = request.startPositionTicks ?: 0L
        // It was playing, so it moved on a little while the test clicked through.
        assertTrue("started at $start", start in minutes(20)..minutes(21))

        waitForTv("stop on the first TV") { livingRoom.playstateRequests.any { it.command == "Stop" } }

        // The app now shows, and remembers, the second TV.
        composeRule.waitForText("Fake TV 2")
        composeRule.waitFor(hasContentDescription("Pause"))
        assertEquals("jellyremote-fake-tv-2", runBlocking { remoteControl.selectedDeviceId.first() })
    }

    private fun minutes(n: Int) = n * 60 * TICKS_PER_SECOND
    private fun seconds(n: Int) = n * TICKS_PER_SECOND

    private companion object {
        const val TICKS_PER_SECOND = 10_000_000L

        /** What Emby for Android TV 2.5.03a logged when the server couldn't open an IPTV stream. */
        val EMBY_STREAM_ERROR_LOG = """
            12-15 18:21:22.818 13320 13320 I System.out: Adding request to queue: http://192.0.2.50:9096/emby/Items/12218593/PlaybackInfo?format=json
            12-15 18:21:25.025 13320 26337 E Volley  : [1242] BasicNetwork.performRequest: Unexpected response code 500 for http://192.0.2.50:9096/emby/Items/12218593/PlaybackInfo?format=json
            12-15 18:21:25.026 13320 13320 I System.out: VolleyError com.android.volley.ServerError: null
            12-15 18:21:25.026 13320 13320 I System.out: Error getting playback stream info
        """.trimIndent()
    }
}
