package dev.jellyremote.playback

import android.content.ComponentName
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.jellyremote.MainActivity
import org.junit.Assert.assertEquals
import javax.inject.Inject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app starts the media-notification service on launch, so the service must come up cleanly. */
@UnstableApi
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class RemotePlaybackServiceTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Test
    fun launchingTheAppStartsTheService() {
        ActivityScenario.launch(MainActivity::class.java).use {
            val app = ApplicationProvider.getApplicationContext<HiltTestApplication>()
            val started = shadowOf(app).nextStartedService
            assertEquals(ComponentName(app, RemotePlaybackService::class.java), started.component)
        }
    }

    @Inject lateinit var sleepTimer: SleepTimer
    @Inject lateinit var remoteControl: dev.jellyremote.data.remote.RemoteControlRepository

    @Test
    fun notificationHasASleepTimerButton() {
        hiltRule.inject()
        kotlinx.coroutines.runBlocking { remoteControl.selectDevice("living-room-tv") }
        val controller = Robolectric.buildService(RemotePlaybackService::class.java).create()
        val service = controller.get()
        fun label() = service.session!!.mediaButtonPreferences.single().displayName.toString()
        assertEquals("Sleep timer: 30 minutes", label())

        service.toggleSleepTimer()
        waitFor { sleepTimer.active.value?.deviceId == "living-room-tv" }
        waitFor { label() == "Turn off sleep timer" }

        service.toggleSleepTimer()
        waitFor { sleepTimer.active.value == null }
        waitFor { label() == "Sleep timer: 30 minutes" }
        controller.destroy()
    }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    @Test
    fun serviceStartsAndStopsCleanly() {
        val controller = Robolectric.buildService(RemotePlaybackService::class.java).create().startCommand(0, 1)
        controller.get().onTaskRemoved(null)
        controller.destroy()
    }
}
