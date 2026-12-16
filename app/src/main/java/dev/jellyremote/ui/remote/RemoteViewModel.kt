package dev.jellyremote.ui.remote

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jellyremote.data.remote.PlaybackCommand
import dev.jellyremote.playback.SleepTimer
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.ui.navigation.RemoteRoute
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import javax.inject.Inject
import kotlin.math.abs
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext

data class RemoteUiState(
    val deviceName: String,
    val isLoading: Boolean = true,
    /** Null once loaded means the device went offline. */
    val session: RemoteSession? = null,
    /** Where playback is right now, moving smoothly between the server's reports. */
    val positionTicks: Long = 0L,
    /** The volume to show: what was just set, until the device reports it back. */
    val volume: Int? = null,
    /** Other devices that can take over what's playing. */
    val moveTargets: List<RemoteSession> = emptyList(),
    /** Live TV: how far through the program on air, from 0 to 1, when the guide knows. */
    val programProgress: Float? = null,
    val movingTo: String? = null,
    /** The tracks to show as chosen: what was just picked, until the device reports it back. */
    val audioTrackIndex: Int? = null,
    val subtitleTrackIndex: Int? = null,
    /** The sleep timer, when one is set for this device. */
    val sleepTimer: SleepTimer.Mode? = null,
) {
    val isOffline: Boolean get() = !isLoading && session == null
    val canControl: Boolean get() = session?.nowPlaying != null && movingTo == null
    val canSeek: Boolean get() = canControl && session?.canSeek == true && session.nowPlaying?.runtimeTicks != null

    /** Volume controls only for devices that report their level: see [RemoteSession.hasVolumeControl]. */
    val showVolumeSlider: Boolean get() = session?.hasVolumeControl == true && session.supportsVolume
    val showMute: Boolean get() = session?.hasVolumeControl == true && session.supportsMute

    /** The device claims volume control but apps can't really change it: point to the TV's remote. */
    val showVolumeNote: Boolean get() = session?.hasUnusableVolumeControl == true

    /** A choice of audio only when there is more than one track. */
    val showAudioTracks: Boolean
        get() = canControl && session?.supportsAudioTracks == true && session.nowPlaying!!.audioTracks.size > 1
    val showSubtitleTracks: Boolean
        get() = canControl && session?.supportsSubtitleTracks == true && session.nowPlaying!!.subtitleTracks.isNotEmpty()
}

sealed interface RemoteEvent {
    data class Message(val text: String) : RemoteEvent

    /** Playback moved; show the remote for the new device. */
    data class MovedTo(val session: RemoteSession) : RemoteEvent
}

/** A value the user just set, shown until the device confirms it or a few seconds pass. */
private data class Pending<T>(val value: T, val setAtNanos: Long = System.nanoTime()) {
    val isFresh: Boolean get() = System.nanoTime() - setAtNanos < PENDING_TIMEOUT_NANOS

    private companion object {
        const val PENDING_TIMEOUT_NANOS = 4_000_000_000L
    }
}

private data class LocalState(
    val pendingSeek: Pending<Long>? = null,
    val pendingVolume: Pending<Int>? = null,
    val movingTo: String? = null,
    val pendingAudioTrack: Pending<Int>? = null,
    val pendingSubtitleTrack: Pending<Int>? = null,
)

@HiltViewModel
class RemoteViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    private val remoteControl: RemoteControlRepository,
    private val sleepTimer: SleepTimer,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<RemoteRoute>()

    /** The device this remote controls. */
    val deviceId: String get() = route.deviceId
    private val local = MutableStateFlow(LocalState())

    private val _events = Channel<RemoteEvent>(Channel.BUFFERED)
    val events: Flow<RemoteEvent> = _events.receiveAsFlow()

    private val clock = flow {
        while (true) {
            emit(Unit)
            delay(CLOCK_TICK_MS)
        }
    }

    val uiState: StateFlow<RemoteUiState> = combine(
        remoteControl.sessions,
        local,
        sleepTimer.active,
        clock,
    ) { sessions, localState, timer, _ ->
        val session = sessions.firstOrNull { it.deviceId == route.deviceId }
        val reported = session?.positionTicksAt() ?: 0L
        val pendingSeek = localState.pendingSeek
            ?.takeIf { it.isFresh && abs(reported - it.value) > SEEK_CONFIRM_TOLERANCE_TICKS }
        val pendingVolume = localState.pendingVolume?.takeIf { it.isFresh && session?.volume != it.value }
        val mediaType = session?.nowPlaying?.mediaType
        val reportedAudio = session?.nowPlaying?.audioTrackIndex
        val reportedSubtitle = session?.nowPlaying?.subtitleTrackIndex
        val pendingAudio = localState.pendingAudioTrack?.takeIf { it.isFresh && reportedAudio != it.value }
        val pendingSubtitle = localState.pendingSubtitleTrack?.takeIf { it.isFresh && reportedSubtitle != it.value }
        RemoteUiState(
            deviceName = session?.deviceName ?: route.deviceName,
            isLoading = false,
            session = session,
            positionTicks = pendingSeek?.value ?: reported,
            volume = pendingVolume?.value ?: session?.volume,
            moveTargets = sessions.filter { it.deviceId != route.deviceId && it.canPlay(mediaType) },
            programProgress = session?.nowPlaying?.let { programProgress(it.programStart, it.programEnd) },
            movingTo = localState.movingTo,
            audioTrackIndex = pendingAudio?.value ?: reportedAudio,
            subtitleTrackIndex = pendingSubtitle?.value ?: reportedSubtitle,
            sleepTimer = timer?.takeIf { it.deviceId == route.deviceId }?.mode,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RemoteUiState(deviceName = route.deviceName))

    fun playPause() = send(PlaybackCommand.PlayPause)

    fun stop() = send(PlaybackCommand.Stop)

    fun next() = send(PlaybackCommand.Next)

    fun previous() = send(PlaybackCommand.Previous)

    fun seekTo(positionTicks: Long) {
        val runtime = uiState.value.session?.nowPlaying?.runtimeTicks ?: return
        val target = positionTicks.coerceIn(0L, runtime)
        local.update { it.copy(pendingSeek = Pending(target)) }
        send(PlaybackCommand.SeekTo(target))
    }

    /** Jumps by [seconds], backwards if negative. */
    fun skip(seconds: Int) = seekTo(uiState.value.positionTicks + seconds * TICKS_PER_SECOND)

    fun setVolume(volume: Int) {
        val clamped = volume.coerceIn(0, 100)
        local.update { it.copy(pendingVolume = Pending(clamped)) }
        send(PlaybackCommand.SetVolume(clamped))
    }

    /** For the phone's volume buttons. Returns false when this device's volume can't be changed. */
    fun adjustVolume(delta: Int): Boolean {
        val state = uiState.value
        // Otherwise the buttons keep changing the phone's own volume.
        if (!state.showVolumeSlider) return false
        setVolume((state.volume ?: 0) + delta)
        return true
    }

    fun setAudioTrack(index: Int) {
        local.update { it.copy(pendingAudioTrack = Pending(index)) }
        send(PlaybackCommand.SetAudioTrack(index))
    }

    /** [dev.jellyremote.data.remote.MediaTrack.OFF] turns subtitles off. */
    fun setSubtitleTrack(index: Int) {
        local.update { it.copy(pendingSubtitleTrack = Pending(index)) }
        send(PlaybackCommand.SetSubtitleTrack(index))
    }

    fun setSleepTimer(minutes: Int) {
        sleepTimer.startFor(route.deviceId, Duration.ofMinutes(minutes.toLong()))
    }

    /** Pauses once the device moves on from what it's playing now. */
    fun setSleepTimerEndOfItem() {
        val itemId = uiState.value.session?.nowPlaying?.itemId ?: return
        sleepTimer.startEndOfItem(route.deviceId, itemId)
    }

    fun cancelSleepTimer() = sleepTimer.cancel()

    fun toggleMute() {
        val session = uiState.value.session ?: return
        send(PlaybackCommand.SetMuted(!session.isMuted))
    }

    fun moveTo(target: RemoteSession) {
        val from = uiState.value.session ?: return
        if (local.value.movingTo != null) return
        viewModelScope.launch {
            local.update { it.copy(movingTo = target.deviceName) }
            remoteControl.transfer(from, target)
                .onSuccess { _events.send(RemoteEvent.MovedTo(target)) }
                .onFailure { _events.send(RemoteEvent.Message(it.userMessage(context))) }
            local.update { it.copy(movingTo = null) }
        }
    }

    private fun send(command: PlaybackCommand) {
        val session = uiState.value.session ?: return
        viewModelScope.launch {
            remoteControl.send(session.sessionId, command)
                .onFailure { _events.send(RemoteEvent.Message(it.userMessage(context))) }
        }
    }

    private companion object {
        const val CLOCK_TICK_MS = 500L
        const val TICKS_PER_SECOND = 10_000_000L
        const val SEEK_CONFIRM_TOLERANCE_TICKS = 5 * TICKS_PER_SECOND

        fun programProgress(start: LocalDateTime?, end: LocalDateTime?): Float? {
            if (start == null || end == null) return null
            val total = Duration.between(start, end).seconds.toFloat()
            if (total <= 0f) return null
            return (Duration.between(start, LocalDateTime.now()).seconds / total).coerceIn(0f, 1f)
        }
    }
}
