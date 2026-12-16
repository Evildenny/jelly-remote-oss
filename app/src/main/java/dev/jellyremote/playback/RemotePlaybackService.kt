package dev.jellyremote.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.util.UnstableApi
import android.os.Bundle
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.time.Duration
import androidx.media3.session.MediaSessionService
import dagger.hilt.android.AndroidEntryPoint
import dev.jellyremote.R
import dev.jellyremote.MainActivity
import dev.jellyremote.data.remote.RemoteControlRepository
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import javax.inject.Inject

/**
 * Shows what the selected device is playing in a media notification and on the lock screen, with
 * play/pause, seek and skip buttons, and routes the phone's volume buttons to the device. Media3 keeps
 * the service in the foreground while the device plays and lets it go once playback stops.
 */
@UnstableApi
@AndroidEntryPoint
class RemotePlaybackService : MediaSessionService() {

    @Inject lateinit var remoteControl: RemoteControlRepository
    @Inject lateinit var sleepTimer: SleepTimer

    private val scope = MainScope()
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        mediaSession = MediaSession.Builder(this, RemotePlayer(remoteControl, scope, onDevice = { getString(R.string.notification_on_device, it) }))
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .setMediaButtonPreferences(listOf(sleepButton(timerOn = false)))
            .build()
        // The sleep timer's button says what it will do: set one, or turn the running one off.
        sleepTimer.active
            .map { it != null }
            .distinctUntilChanged()
            .onEach { on -> mediaSession?.setMediaButtonPreferences(listOf(sleepButton(on))) }
            .launchIn(scope)
    }

    private fun sleepButton(timerOn: Boolean): CommandButton =
        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(R.drawable.ic_bedtime)
            .setDisplayName(getString(if (timerOn) R.string.notification_sleep_off else R.string.notification_sleep_30))
            .setSessionCommand(SLEEP_COMMAND)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

    /** Toggles the sleep timer for the device the notification shows. */
    internal fun toggleSleepTimer() {
        scope.launch {
            if (sleepTimer.active.value != null) {
                sleepTimer.cancel()
            } else {
                val deviceId = remoteControl.selectedDeviceId.first() ?: return@launch
                sleepTimer.startFor(deviceId, Duration.ofMinutes(NOTIFICATION_SLEEP_MINUTES))
            }
        }
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(SLEEP_COMMAND).build(),
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != SLEEP_ACTION) return super.onCustomCommand(session, controller, customCommand, args)
            toggleSleepTimer()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private companion object {
        const val SLEEP_ACTION = "dev.jellyremote.SLEEP_TIMER"
        val SLEEP_COMMAND = SessionCommand(SLEEP_ACTION, Bundle.EMPTY)
        const val NOTIFICATION_SLEEP_MINUTES = 30L
    }

    /** The session's own, for tests. */
    internal val session: MediaSession? get() = mediaSession

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Media3's default pauses the player here, which would pause the TV. Leave the device alone:
        // keep the notification while it plays, and simply stop otherwise.
        if (!isPlaybackOngoing) stopSelf()
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        scope.cancel()
        super.onDestroy()
    }
}
