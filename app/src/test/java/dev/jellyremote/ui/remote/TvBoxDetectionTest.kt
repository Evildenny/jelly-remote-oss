package dev.jellyremote.ui.remote

import dev.jellyremote.data.remote.RemoteSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which devices are offered the TV remote, by the app name they report to the server. */
class TvBoxDetectionTest {
    private fun session(client: String?, deviceName: String = "Pixel 9") = RemoteSession(
        sessionId = "s", deviceId = "d", deviceName = deviceName, client = client, userName = "u", nowPlaying = null,
        isPaused = false, playableMediaTypes = emptySet(),
    )

    @Test
    fun tvAppsAreTvBoxes() {
        listOf("Jellyfin Android TV", "AndroidTv", "Emby for Samsung", "Jellyfin for Samsung (Tizen)", "Emby for Fire TV", "Google TV")
            .forEach { assertTrue(it, session(it).looksLikeTvBox) }
    }

    @Test
    fun aTvRunningAPhoneAppIsKnownByItsName() {
        listOf("New Living Room TV", "SHIELD", "onn. 4K Streaming Box", "Chromecast", "Bedroom Fire TV", "Den TV-2", "Google TV Streamer")
            .forEach { assertTrue(it, session("Emby for Android", deviceName = it).looksLikeTvBox) }
    }

    @Test
    fun phonesAndBrowsersAreNot() {
        listOf("Pixel 11 Pro XL", "Galaxy S23 Ultra", "Chrome", "Mattv's phone", "Steve's iPad")
            .forEach { assertFalse(it, session("Emby for Android", deviceName = it).looksLikeTvBox) }
    }

    @Test
    fun otherAppsAreNot() {
        listOf("Emby Web", "Jellyfin Web", "Jellyfin Android", "Emby for Android", "Emby Theater", null)
            .forEach { assertFalse(it.toString(), session(it).looksLikeTvBox) }
    }
}
