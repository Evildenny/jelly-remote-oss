package dev.jellyremote.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.jellyremote.BuildConfig
import dev.jellyremote.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

/**
 * End-to-end check of "type an address, tap Connect" against a real server.
 * Set JELLYFIN_TEST_ADDRESS (EMBY_TEST_ADDRESS for the Emby build) to run it; it is skipped otherwise.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ManualConnectTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val address: String? = TestServer.address
    private val testUser: String? = TestServer.user
    private val testPassword: String = TestServer.password

    @Before
    fun setUp() {
        ShadowLog.stream = System.out
        hiltRule.inject()
    }

    @Test
    fun serverScreenShowsTheAppVersion() {
        val label = "${dev.jellyremote.ServerBrand.APP_NAME} ${BuildConfig.VERSION_NAME}"
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(label))
        composeRule.onNodeWithText(label).assertExists()
        assertTrue("debug builds are marked", BuildConfig.VERSION_NAME.matches(Regex("\\d+\\.\\d+\\.\\d+-debug")))
    }

    @Test
    fun connectingToTypedAddressOpensSignIn() {
        assumeTrue("test server address not set", !address.isNullOrBlank())
        connectAndExpectSignIn(address!!)
    }

    /** Typing only the host must still find a server on a non-default port (e.g. TrueNAS's 30013). */
    @Test
    fun connectingToHostWithoutPortOpensSignIn() {
        assumeTrue("test server address not set", !address.isNullOrBlank())
        connectAndExpectSignIn(address!!.substringBefore(':'))
    }

    /** A wrong password must produce a clear "not authorized" message, not a generic error. */
    @Test
    fun wrongPasswordShowsNotAuthorized() {
        assumeTrue("test server address not set", !address.isNullOrBlank())
        connectAndExpectSignIn(address!!)

        composeRule.onNodeWithText("Username").performTextInput("jellyremote-test-no-such-user")
        composeRule.onNodeWithText("Password").performTextInput("wrong-password")
        composeRule.onAllNodes(hasText("Sign in") and hasClickAction()).onFirst().performClick()

        try {
            composeRule.waitUntil(timeoutMillis = 30_000) {
                composeRule.onAllNodes(hasText("Not authorized", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            println(composeRule.onRoot(useUnmergedTree = true).printToString())
            throw e
        }
    }

    /** Signs in with a real account (JELLYFIN_TEST_USER / JELLYFIN_TEST_PASSWORD) and expects the device list. */
    @Test
    fun signingInShowsDeviceList() {
        assumeTrue("test server address not set", !address.isNullOrBlank())
        assumeTrue("test user not set", !testUser.isNullOrBlank())
        connectAndExpectSignIn(address!!)

        composeRule.onNodeWithText("Username").performTextInput(testUser!!)
        if (testPassword.isNotEmpty()) composeRule.onNodeWithText("Password").performTextInput(testPassword)
        composeRule.onAllNodes(hasText("Sign in") and hasClickAction()).onFirst().performClick()

        try {
            // The device list has loaded when either devices or the empty-state message are shown.
            composeRule.waitUntil(timeoutMillis = 30_000) {
                composeRule.onAllNodes(hasText("Play on", substring = true)).fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodes(hasContentDescription("More options")).fetchSemanticsNodes().isNotEmpty()
            }
            // Give the first sessions poll time to finish, then make sure it didn't fail.
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodes(hasText("No devices to control")).fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodes(hasText("Something went wrong", substring = true)).fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodes(hasText("Playing:", substring = true)).fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodes(hasText("·", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Something went wrong", substring = true).assertDoesNotExist()
        } finally {
            println(composeRule.onRoot(useUnmergedTree = true).printToString())
        }
    }

    private fun connectAndExpectSignIn(input: String) {
        composeRule.onNodeWithText("Server address").performTextInput(input)
        composeRule.onNodeWithText("Connect").performClick()

        try {
            composeRule.waitUntil(timeoutMillis = 30_000) {
                composeRule.onAllNodes(hasText("Username")).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            println(composeRule.onRoot(useUnmergedTree = true).printToString())
            throw e
        }
        composeRule.onNodeWithText("Password").assertExists()
    }
}
