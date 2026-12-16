package dev.jellyremote.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.SemanticsMatcher
import org.junit.Assume.assumeTrue
import dev.jellyremote.data.livetv.Channel
import dev.jellyremote.data.livetv.LiveTvRepository
import dev.jellyremote.data.livetv.Program
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime

/**
 * The real server the end-to-end tests talk to, from environment variables:
 * JELLYFIN_TEST_ADDRESS, e.g. 192.168.1.20:8096, plus JELLYFIN_TEST_USER / JELLYFIN_TEST_PASSWORD
 * (EMBY_TEST_* for the Emby build).
 */
object TestServer {
    /** JELLYFIN_ or EMBY_, for the flavor under test. */
    private val prefix = dev.jellyremote.BuildConfig.FLAVOR_server.uppercase() + "_"
    val address: String? = System.getenv("${prefix}TEST_ADDRESS")?.takeIf { it.isNotBlank() }
    val user: String? = System.getenv("${prefix}TEST_USER")?.takeIf { it.isNotBlank() }
    val password: String = System.getenv("${prefix}TEST_PASSWORD").orEmpty()

    /** The address as typed, or with http:// when it has no scheme (e.g. 192.168.1.20:8096). */
    val baseUrl: String get() = requireNotNull(address).let { if ("://" in it) it.trimEnd('/') else "http://$it" }

    fun assumeAccount() {
        assumeTrue("${prefix}TEST_ADDRESS not set", address != null)
        assumeTrue("${prefix}TEST_USER not set", user != null)
    }
}

typealias ComposeRule = AndroidComposeTestRule<*, out ComponentActivity>

/** Waits for [matcher], printing the screen if it never shows up. */
fun ComposeRule.waitFor(matcher: SemanticsMatcher, timeoutMillis: Long = 30_000) {
    try {
        waitUntil(timeoutMillis) { onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) {
        // Every window, dialogs included.
        println(onAllNodes(isRoot(), useUnmergedTree = true).printToString())
        throw e
    }
}

fun ComposeRule.waitForText(text: String, substring: Boolean = false, timeoutMillis: Long = 30_000) =
    waitFor(hasText(text, substring = substring), timeoutMillis)

fun ComposeRule.clickText(text: String) =
    onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()

/** Connects to the test server and signs in, ending on the device list. */
fun ComposeRule.signInToTestServer() {
    TestServer.assumeAccount()
    onNodeWithText("Server address").performTextInput(TestServer.address!!)
    onNodeWithText("Connect").performClick()
    waitForText("Username")
    onNodeWithText("Username").performTextInput(TestServer.user!!)
    if (TestServer.password.isNotEmpty()) onNodeWithText("Password").performTextInput(TestServer.password)
    clickText("Sign in")
    waitFor(hasContentDescription("More options"))
}

/** A channel with a program on right now, which the test server's guide should have. */
fun LiveTvRepository.channelOnAir(): Pair<Channel, Program> = runBlocking {
    val channels = getChannels().getOrThrow()
    assumeTrue("the test account sees no live TV channels", channels.isNotEmpty())
    val now = LocalDateTime.now()
    val programs = getPrograms(now, now.plusHours(1)).getOrThrow()
    val match = channels.firstNotNullOfOrNull { channel ->
        // Skip channels whose name another channel contains, so filtering finds just one.
        if (channels.count { it.name.contains(channel.name, ignoreCase = true) } > 1) return@firstNotNullOfOrNull null
        programs[channel.id].orEmpty()
            .firstOrNull { it.isAiringAt(now) && it.end.isAfter(now.plusMinutes(2)) }
            ?.let { channel to it }
    }
    assumeTrue("nothing in the guide is on air right now", match != null)
    match!!
}
