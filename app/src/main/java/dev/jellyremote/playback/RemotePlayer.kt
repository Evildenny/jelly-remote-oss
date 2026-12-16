package dev.jellyremote.playback

import android.net.Uri
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dev.jellyremote.data.remote.PlaybackCommand
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.remote.RemoteSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * A Media3 [Player] that doesn't play anything itself: it mirrors what the selected Jellyfin device is
 * playing and turns Play, Pause, Seek, Next, Previous and volume changes into remote commands. Handing it
 * to a MediaSession gives the app a media notification, lock-screen controls, and lets the phone's
 * volume buttons change the device's volume (as a remote playback session).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@UnstableApi
class RemotePlayer(
    private val remoteControl: RemoteControlRepository,
    private val scope: CoroutineScope,
    /** What to mirror. Defaults to the device the user picked. */
    target: Flow<RemoteSession?>? = null,
    looper: Looper = Looper.getMainLooper(),
    /** "on Living Room TV", after what's playing in the notification. */
    private val onDevice: (deviceName: String) -> String = { "on $it" },
) : SimpleBasePlayer(looper) {

    private var session: RemoteSession? = null

    /** Commands waiting for the device to report back, so controls don't flicker in between. */
    private val awaitingUpdate = mutableListOf<SettableFuture<Unit>>()

    private val job: Job = scope.launch {
        val sessions = target ?: remoteControl.selectedDeviceId.flatMapLatest { deviceId ->
            if (deviceId == null) flowOf(null) else remoteControl.observeSession(deviceId)
        }
        sessions.collect { update ->
            session = update
            if (awaitingUpdate.isEmpty()) {
                invalidateState()
            } else {
                // Completing a command's future makes the player read the new state.
                awaitingUpdate.toList().forEach { it.set(Unit) }
                awaitingUpdate.clear()
            }
        }
    }

    override fun getState(): State {
        val current = session
        val playing = current?.nowPlaying
        if (current == null || playing == null) {
            return State.Builder()
                .setAvailableCommands(Player.Commands.EMPTY)
                .setPlaybackState(STATE_IDLE)
                .setPlaylist(emptyList())
                .build()
        }

        // A position outside the queue (Emby reports both loosely while a device switches items)
        // would make the player's state invalid: show just what's playing until it settles.
        val queueFits = current.queueIndex in 0 until current.queueLength
        val queue = when {
            !queueFits -> listOf(playing.itemId)
            current.queueItemIds.size == current.queueLength -> current.queueItemIds
            // Emby reports only the queue's length and position: stand-ins for the other items.
            else -> List(current.queueLength) { i -> if (i == current.queueIndex) playing.itemId else "queue-$i" }
        }
        val currentIndex = if (queueFits) current.queueIndex else 0
        val metadata = MediaMetadata.Builder()
            .setTitle(playing.title)
            .setArtist(listOfNotNull(playing.subtitle, onDevice(current.deviceName)).joinToString(" · "))
            .setArtworkUri(playing.imageUrl?.let(Uri::parse))
            .setIsPlayable(true)
            .build()
        val playlist = queue.mapIndexed { index, itemId ->
            val isCurrent = index == currentIndex
            val item = MediaItem.Builder()
                .setMediaId(itemId)
                .apply { if (isCurrent) setMediaMetadata(metadata) }
                .build()
            MediaItemData.Builder("$index:$itemId")
                .setMediaItem(item)
                .apply {
                    if (isCurrent) {
                        setMediaMetadata(metadata)
                        setIsSeekable(current.canSeek)
                        playing.runtimeTicks?.let { setDurationUs(it / TICKS_PER_US) }
                        if (playing.isLive) setLiveConfiguration(MediaItem.LiveConfiguration.Builder().build())
                    }
                }
                .build()
        }

        val canSeek = current.canSeek && playing.runtimeTicks != null
        // Only devices that report a level really have their volume controlled: see hasVolumeControl.
        val reportsVolume = current.hasVolumeControl && current.supportsVolume
        val commands = Player.Commands.Builder()
            .addAll(
                COMMAND_PLAY_PAUSE,
                COMMAND_STOP,
                COMMAND_GET_CURRENT_MEDIA_ITEM,
                COMMAND_GET_METADATA,
                COMMAND_GET_TIMELINE,
            )
            .addIf(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, canSeek)
            .addIf(COMMAND_SEEK_BACK, canSeek)
            .addIf(COMMAND_SEEK_FORWARD, canSeek)
            .addIf(COMMAND_SEEK_TO_PREVIOUS, canSeek || current.hasPrevious)
            .addIf(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, current.hasPrevious)
            .addIf(COMMAND_SEEK_TO_NEXT, current.hasNext)
            .addIf(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, current.hasNext)
            .addIf(COMMAND_GET_DEVICE_VOLUME, reportsVolume)
            .addIf(COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, reportsVolume)
            .addIf(COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS, current.hasVolumeControl)
            .build()

        val isPlaying = !current.isPaused
        val positionMs = current.positionTicksAt() / TICKS_PER_MS
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaybackState(STATE_READY)
            .setPlayWhenReady(isPlaying, PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(currentIndex)
            .setContentPositionMs(
                if (isPlaying && !playing.isLive) {
                    PositionSupplier.getExtrapolating(positionMs, 1f)
                } else {
                    PositionSupplier.getConstant(positionMs)
                },
            )
            .setSeekBackIncrementMs(SEEK_BACK_MS)
            .setSeekForwardIncrementMs(SEEK_FORWARD_MS)
            .setDeviceInfo(REMOTE_DEVICE)
            .setDeviceVolume(current.volume ?: 0)
            .setIsDeviceMuted(current.isMuted)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> =
        send(if (playWhenReady) PlaybackCommand.Play else PlaybackCommand.Pause)

    override fun handleStop(): ListenableFuture<*> = send(PlaybackCommand.Stop)

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (session == null) return Futures.immediateVoidFuture()
        // Compare with the player's own position in the queue, which already includes skips the device
        // hasn't confirmed yet: "next" then "previous" must stay next-then-previous.
        val currentIndex = currentMediaItemIndex
        return send(
            when {
                mediaItemIndex > currentIndex -> PlaybackCommand.Next
                mediaItemIndex < currentIndex -> PlaybackCommand.Previous
                else -> PlaybackCommand.SeekTo(positionMs.coerceAtLeast(0L) * TICKS_PER_MS)
            },
        )
    }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> =
        send(PlaybackCommand.SetVolume(deviceVolume))

    override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> =
        session?.volume?.let { send(PlaybackCommand.SetVolume(it + VOLUME_STEP)) } ?: Futures.immediateVoidFuture()

    override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> =
        session?.volume?.let { send(PlaybackCommand.SetVolume(it - VOLUME_STEP)) } ?: Futures.immediateVoidFuture()

    override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> =
        send(PlaybackCommand.SetMuted(muted))

    override fun handleRelease(): ListenableFuture<*> {
        job.cancel()
        return Futures.immediateVoidFuture()
    }

    /** Sends [command]; the returned future completes when the device next reports its state. */
    private fun send(command: PlaybackCommand): ListenableFuture<*> {
        val sessionId = session?.sessionId ?: return Futures.immediateVoidFuture()
        val update = SettableFuture.create<Unit>()
        awaitingUpdate += update
        scope.launch {
            remoteControl.send(sessionId, command)
                .onFailure { Log.w(TAG, "Couldn't send $command", it) }
            // Don't hold the controls forever if the device never answers.
            delay(UPDATE_TIMEOUT_MS)
            if (awaitingUpdate.remove(update)) update.set(Unit)
        }
        return update
    }

    private companion object {
        const val TAG = "RemotePlayer"
        const val TICKS_PER_MS = 10_000L
        const val TICKS_PER_US = 10L
        const val SEEK_BACK_MS = 10_000L
        const val SEEK_FORWARD_MS = 30_000L
        const val VOLUME_STEP = 5
        const val UPDATE_TIMEOUT_MS = 3_000L

        val REMOTE_DEVICE: DeviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
            .setMinVolume(0)
            .setMaxVolume(100)
            .build()
    }
}
