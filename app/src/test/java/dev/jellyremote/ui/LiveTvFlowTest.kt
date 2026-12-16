package dev.jellyremote.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.jellyremote.MainActivity
import dev.jellyremote.data.livetv.Channel
import dev.jellyremote.data.livetv.LiveTvRepository
import dev.jellyremote.data.livetv.Program
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import java.time.LocalDateTime
import javax.inject.Inject

/** The channel guide and "watch on device", end to end against the test server. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class LiveTvFlowTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var liveTv: LiveTvRepository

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

    private fun openLiveTv() {
        composeRule.onNode(hasContentDescription("Browse library")).performClick()
        composeRule.waitForText("Live TV")
        composeRule.clickText("Live TV")
        composeRule.waitForText("Filter channels")
    }

    @Test
    fun channelListShowsWhatIsOnAndFiltersChannels() {
        composeRule.signInToTestServer()
        val (channel, program) = liveTv.channelOnAir()

        openLiveTv()
        composeRule.onNode(hasText("Filter channels")).performTextInput(channel.name)
        composeRule.waitForText(program.name, substring = true)

        // Tapping the row (by what's on: the filter field holds the channel name too) shows its details.
        composeRule.onAllNodes(hasText(program.name, substring = true)).onFirst().performClick()
        composeRule.waitForText("On now", substring = true)
        composeRule.waitForText("Watch")
    }

    @Test
    fun watchingAChannelTunesTheDevice() {
        val (channel, program) = watchAChannel()
        val request = fakeTv!!.playRequests.first()
        assertEquals("PlayNow", request.playCommand)
        assertEquals(listOf(channel.id), request.itemIds)

        // The app hands over to the remote for that device, which shows it playing: the program on air
        // (looked up in the guide, not the server's snapshot from when the channel was tuned) and the channel.
        composeRule.waitFor(hasContentDescription("Pause"))
        composeRule.waitForText("LIVE")
        composeRule.waitForText(program.name)
        composeRule.waitForText(channel.name)
    }

    @Test
    fun aSlowTunerStillCountsAsStarted() {
        // A Samsung TV took 16 s to report a channel, while the server opened the tuner's stream.
        val (channel, _) = watchAChannel(ignoresPlay = true)
        val asked = System.currentTimeMillis()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodes(isRoot()).fetchSemanticsNodes()
            System.currentTimeMillis() - asked > 20_000
        }
        fakeTv!!.startPlaying(listOf(channel.id))
        composeRule.waitFor(hasContentDescription("Pause"), timeoutMillis = 30_000)
        assertEquals(0, composeRule.onAllNodes(hasText("didn't start the channel", substring = true)).fetchSemanticsNodes().size)
    }

    @Test
    fun aDeviceThatIgnoresTheChannelIsExplained() {
        // Emby for Android TV takes the command and does nothing: say so instead of a blank remote.
        watchAChannel(ignoresPlay = true)
        composeRule.waitForText("didn't start the channel", substring = true, timeoutMillis = 70_000)
        composeRule.waitForText("Watch")
        assertEquals(0, composeRule.onAllNodes(hasContentDescription("Pause")).fetchSemanticsNodes().size)
    }

    private fun watchAChannel(ignoresPlay: Boolean = false): Pair<Channel, Program> {
        TestServer.assumeAccount()
        fakeTv = FakeTv().also { it.ignoresPlay = ignoresPlay; it.start() }
        composeRule.signInToTestServer()
        val (channel, program) = liveTv.channelOnAir()

        composeRule.waitForText(FakeTv.NAME)
        composeRule.clickText(FakeTv.NAME)
        composeRule.waitForText("Browse library")
        composeRule.clickText("Browse library")
        composeRule.waitForText("Live TV")
        composeRule.clickText("Live TV")
        composeRule.waitForText("Plays on ${FakeTv.NAME}")

        composeRule.onNode(hasText("Filter channels")).performTextInput(channel.name)
        // The filter field holds the channel name too: tap the row by what's on.
        composeRule.waitForText(program.name, substring = true)
        composeRule.onAllNodes(hasText(program.name, substring = true)).onFirst().performClick()
        composeRule.waitForText("Watch")
        composeRule.clickText("Watch")

        try {
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodes(isRoot()).fetchSemanticsNodes()
                fakeTv!!.playRequests.isNotEmpty()
            }
        } catch (e: Throwable) {
            println(composeRule.onRoot(useUnmergedTree = true).printToString())
            throw e
        }
        return channel to program
    }
}
