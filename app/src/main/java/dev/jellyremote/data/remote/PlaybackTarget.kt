package dev.jellyremote.data.remote

import dev.jellyremote.data.library.PlayableMediaType
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import dev.jellyremote.R
import android.content.Context

/** The device that library "Play" buttons send to: the one the user last picked. */
sealed interface PlaybackTarget {
    data object NoneSelected : PlaybackTarget
    data class Offline(val deviceId: String) : PlaybackTarget
    data class Online(val session: RemoteSession) : PlaybackTarget
}

suspend fun RemoteControlRepository.currentTarget(): Result<PlaybackTarget> {
    val deviceId = selectedDeviceId.first() ?: return Result.success(PlaybackTarget.NoneSelected)
    return getSession(deviceId).map { session ->
        if (session != null) PlaybackTarget.Online(session) else PlaybackTarget.Offline(deviceId)
    }
}

/**
 * Gets a device ready to take a play command, where the app can reach it another way. The
 * open-source edition has none ([None]).
 */
fun interface PlaybackWaker {
    /** Brings Jellyfin to the front on [deviceId], starting it if need be; true if it had to. */
    suspend fun wake(deviceId: String): Boolean

    /**
     * Opens [itemId]'s page in the server's app on [deviceId] another way, then plays it; false if
     * that can't be done for this device or app.
     */
    suspend fun openAndPlay(deviceId: String, itemId: String): Boolean = false

    /**
     * Whether the app on [deviceId] reported a failed stream since the last [openAndPlay]: the
     * server's HTTP status (0 if it didn't say), or null if not, or if that can't be told.
     */
    suspend fun tvAppStreamError(deviceId: String): Int? = null

    companion object {
        val None = PlaybackWaker { false }
    }
}

/** How long a woken Jellyfin gets to come back to the server, and to settle once it has. */
private const val WAKE_RECONNECT_MS = 20_000L
private const val WAKE_POLL_MS = 1_000L
private const val WAKE_SETTLE_MS = 2_000L

/** What happened when the app tried to play something on the selected device. */
sealed interface PlayOutcome {
    /** The device as it was found while trying, if it could be looked up. */
    val target: PlaybackTarget?

    data class Started(override val target: PlaybackTarget.Online) : PlayOutcome {
        val session: RemoteSession get() = target.session
    }

    data class Failed(override val target: PlaybackTarget?, val message: String) : PlayOutcome
}

/**
 * Sends [itemIds] to the device the user picked. The device is looked up again first: its session id
 * changes whenever the client reconnects.
 */
suspend fun RemoteControlRepository.playOnSelectedDevice(
    context: Context,
    itemIds: List<String>,
    mediaType: PlayableMediaType?,
    startIndex: Int = 0,
    startPositionTicks: Long? = null,
    mode: PlayMode = PlayMode.Now,
    waker: PlaybackWaker = PlaybackWaker.None,
): PlayOutcome {
    var target = currentTarget().getOrElse { return PlayOutcome.Failed(null, it.userMessage(context)) }
    val deviceId = when (val t = target) {
        is PlaybackTarget.Offline -> t.deviceId
        is PlaybackTarget.Online -> t.session.deviceId
        PlaybackTarget.NoneSelected -> null
    }
    if (deviceId != null && waker.wake(deviceId)) {
        // Jellyfin just came to the front or started: give it time to (re)connect, then look it up
        // again, since a reconnect brings a new session id.
        delay(WAKE_SETTLE_MS)
        withTimeoutOrNull(WAKE_RECONNECT_MS) {
            var session = getSession(deviceId).getOrNull()
            while (session == null) {
                delay(WAKE_POLL_MS)
                session = getSession(deviceId).getOrNull()
            }
            session
        }?.let { session ->
            if (target is PlaybackTarget.Offline) delay(WAKE_SETTLE_MS)
            target = PlaybackTarget.Online(session)
        }
    }
    return when (val target = target) {
        PlaybackTarget.NoneSelected -> PlayOutcome.Failed(target, context.getString(R.string.error_choose_device_first))
        is PlaybackTarget.Offline -> PlayOutcome.Failed(target, context.getString(R.string.error_device_offline))
        is PlaybackTarget.Online -> {
            val session = target.session
            if (!session.canPlay(mediaType)) {
                PlayOutcome.Failed(target, context.getString(R.string.error_cant_play_this, session.deviceName))
            } else {
                play(session.sessionId, itemIds, startIndex, startPositionTicks, mode).fold(
                    onSuccess = { PlayOutcome.Started(target) },
                    onFailure = { PlayOutcome.Failed(target, it.userMessage(context)) },
                )
            }
        }
    }
}
