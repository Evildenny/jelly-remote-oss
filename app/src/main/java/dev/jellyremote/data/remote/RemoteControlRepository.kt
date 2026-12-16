package dev.jellyremote.data.remote

import android.util.Log
import dev.jellyremote.data.auth.LoginStore
import dev.jellyremote.data.library.PlayableMediaType
import dev.jellyremote.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transformLatest
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import dev.jellyremote.R
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context

/** A Jellyfin client (TV app, web browser, phone...) that we can send commands to. */
data class RemoteSession(
    /** Changes every time the client reconnects. Use it to send commands, not to remember a device. */
    val sessionId: String,
    /** Stable across reconnects. Use it to remember the user's chosen device. */
    val deviceId: String,
    val deviceName: String,
    val client: String?,
    val userName: String?,
    val nowPlaying: NowPlaying?,
    val isPaused: Boolean,
    /** What the device accepts "play this" commands for. Empty means it only takes pause/stop and the like. */
    val playableMediaTypes: Set<PlayableMediaType>,
    val canSeek: Boolean = false,
    /** 0–100, or null when the device doesn't report its volume. */
    val volume: Int? = null,
    val isMuted: Boolean = false,
    /** The device says it takes "set volume to N". */
    val supportsVolume: Boolean = false,
    val supportsMute: Boolean = false,
    /** The device's play queue, as item ids, and where the current item is in it (-1 if it isn't). */
    val queueItemIds: List<String> = emptyList(),
    val queueIndex: Int = -1,
    /** How long the queue is. Emby reports only this and [queueIndex], not the item ids. */
    val queueLength: Int = queueItemIds.size,
    /** The address the device reaches the server from, as the server sees it. */
    val address: String? = null,
    /** The device takes "switch to audio track N" and "switch to subtitle track N". */
    val supportsAudioTracks: Boolean = false,
    val supportsSubtitleTracks: Boolean = false,
    /** The device takes text for its focused text field, such as its search box. */
    val supportsText: Boolean = false,
) {
    fun canPlay(type: PlayableMediaType?): Boolean = type != null && type in playableMediaTypes

    /**
     * Volume commands can be trusted to do something. Some players (the Jellyfin app on Google TV boxes)
     * advertise volume commands but only change the box's own fixed HDMI output, which does nothing you
     * can hear; those never report a level. Players that really control their volume report it.
     */
    val hasVolumeControl: Boolean get() = volume != null && (supportsVolume || supportsMute)

    /** Advertises volume commands that, per [hasVolumeControl], probably won't do anything. */
    val hasUnusableVolumeControl: Boolean get() = volume == null && (supportsVolume || supportsMute)

    val hasNext: Boolean get() = queueIndex >= 0 && queueIndex < queueLength - 1
    val hasPrevious: Boolean get() = queueIndex in 1 until queueLength

    /** Where playback is now, counting time since the server's last report while it's playing. */
    fun positionTicksAt(nanoTime: Long = System.nanoTime()): Long {
        val playing = nowPlaying ?: return 0L
        if (isPaused || playing.isLive) return playing.positionTicks
        val elapsedTicks = (nanoTime - playing.reportedAtNanos).coerceAtLeast(0L) / NANOS_PER_TICK
        val position = playing.positionTicks + elapsedTicks
        return playing.runtimeTicks?.let { position.coerceAtMost(it) } ?: position
    }

    private companion object {
        const val NANOS_PER_TICK = 100L
    }
}

data class NowPlaying(
    val itemId: String,
    val title: String,
    val subtitle: String?,
    val imageUrl: String?,
    /** Width / height of [imageUrl]. */
    val imageAspectRatio: Float,
    val mediaType: PlayableMediaType?,
    /** Live TV: no seeking, no fixed length. [title] is then the program on air, [subtitle] the channel. */
    val isLive: Boolean,
    /** For live TV: the channel's name, and when the program on air started and ends. */
    val channelName: String? = null,
    val programStart: LocalDateTime? = null,
    val programEnd: LocalDateTime? = null,
    val positionTicks: Long,
    val runtimeTicks: Long?,
    /** [System.nanoTime] when [positionTicks] was received. */
    val reportedAtNanos: Long = System.nanoTime(),
    val audioTracks: List<MediaTrack> = emptyList(),
    val subtitleTracks: List<MediaTrack> = emptyList(),
    /** The track playing, by [MediaTrack.index]; null when the device doesn't say. */
    val audioTrackIndex: Int? = null,
    /** The subtitles showing, by [MediaTrack.index]; [MediaTrack.OFF] when none are. */
    val subtitleTrackIndex: Int? = null,
)

/** An audio or subtitle track of the item playing. */
data class MediaTrack(
    /** The server's stream index, which the track commands take. */
    val index: Int,
    /** As the server words it, e.g. "English - Dolby Digital+ - 5.1 - Default". */
    val title: String,
    val isDefault: Boolean = false,
) {
    companion object {
        /** The subtitle index that turns subtitles off. */
        const val OFF = -1
    }
}

/** App-level commands, so UI code doesn't depend on SDK types. */
sealed interface PlaybackCommand {
    data object PlayPause : PlaybackCommand
    data object Play : PlaybackCommand
    data object Pause : PlaybackCommand
    data object Stop : PlaybackCommand
    data object Next : PlaybackCommand
    data object Previous : PlaybackCommand
    data class SeekTo(val positionTicks: Long) : PlaybackCommand
    data class SetVolume(val volume: Int) : PlaybackCommand
    data class SetMuted(val muted: Boolean) : PlaybackCommand
    data class SetAudioTrack(val index: Int) : PlaybackCommand
    /** [MediaTrack.OFF] turns subtitles off. */
    data class SetSubtitleTrack(val index: Int) : PlaybackCommand
    /** Types into the device's focused text field. */
    data class SendText(val text: String) : PlaybackCommand
}

/** Where new items go relative to what the device is already playing. */
enum class PlayMode { Now, Next, Last }

interface RemoteControlRepository {
    val selectedDeviceId: Flow<String?>

    suspend fun selectDevice(deviceId: String?)

    /**
     * Sessions the signed-in user may control, excluding this phone, kept up to date by the server
     * (about once a second). Empty while signed out.
     */
    val sessions: Flow<List<RemoteSession>>

    /** Live state of one device; null while it's offline. */
    fun observeSession(deviceId: String): Flow<RemoteSession?>

    /** Sessions the signed-in user may control, excluding this phone. Playing devices first. */
    suspend fun getControllableSessions(): Result<List<RemoteSession>>

    /** The current session for [deviceId], or null if that device is offline. */
    suspend fun getSession(deviceId: String): Result<RemoteSession?>

    suspend fun send(sessionId: String, command: PlaybackCommand): Result<Unit>

    /**
     * Plays [itemIds] on the device, starting with the item at [startIndex].
     * [startPositionTicks] resumes the first item part way through.
     */
    suspend fun play(
        sessionId: String,
        itemIds: List<String>,
        startIndex: Int = 0,
        startPositionTicks: Long? = null,
        mode: PlayMode = PlayMode.Now,
    ): Result<Unit>

    /**
     * Moves what [from] is playing to [to]: starts it there at the same position (with the rest of the
     * queue), then stops [from], and makes [to] the selected device.
     */
    suspend fun transfer(from: RemoteSession, to: RemoteSession): Result<Unit>
}

class TransferException(val reason: Reason, val deviceName: String) : IllegalStateException("$reason: $deviceName") {
    enum class Reason { NothingPlaying, CantPlay }
}

/** "192.168.1.40", "192.168.1.40:5000", "::ffff:192.168.1.40" or "[fe80::1]:5000" → just the host. */
internal fun hostOf(endPoint: String): String? {
    var host = endPoint.trim()
    if (host.startsWith("[")) host = host.substringAfter('[').substringBefore(']')
    else if (host.count { it == ':' } == 1) host = host.substringBefore(':')
    host = host.removePrefix("::ffff:")
    return host.takeIf { it.isNotEmpty() }
}
