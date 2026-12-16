package dev.jellyremote.ui.livetv

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import dev.jellyremote.ServerBrand
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jellyremote.data.library.PlayableMediaType
import dev.jellyremote.data.livetv.Channel
import dev.jellyremote.data.livetv.LiveTvRepository
import dev.jellyremote.data.livetv.Program
import dev.jellyremote.data.remote.PlayOutcome
import dev.jellyremote.data.remote.PlaybackTarget
import dev.jellyremote.data.remote.PlaybackWaker
import dev.jellyremote.review.ReviewPrompt
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.data.remote.currentTarget
import dev.jellyremote.data.remote.playOnSelectedDevice
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.channels.Channel as EventChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R

/** A channel with what's on it now and next, for the list view. */
data class ChannelRow(
    val channel: Channel,
    val now: Program?,
    val next: Program?,
)

/** The channel (and optionally one program on it) the user tapped. */
data class ChannelSelection(
    val channel: Channel,
    val program: Program?,
)

data class LiveTvUiState(
    val isLoading: Boolean = true,
    val query: String = "",
    val guideOnly: Boolean = false,
    val channels: List<Channel> = emptyList(),
    /** Guide entries by channel id. */
    val programs: Map<String, List<Program>> = emptyMap(),
    val windowStart: LocalDateTime,
    val windowEnd: LocalDateTime,
    val now: LocalDateTime,
    val target: PlaybackTarget? = null,
    val selection: ChannelSelection? = null,
    val isStarting: Boolean = false,
    val error: String? = null,
) {
    /** Channels matching the filter, in server order (favorites first). */
    val visibleChannels: List<Channel> by lazy {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        channels.filter { channel ->
            (!guideOnly || programs[channel.id].orEmpty().isNotEmpty()) &&
                terms.all { term ->
                    channel.name.contains(term, ignoreCase = true) || channel.number == term
                }
        }
    }

    val rows: List<ChannelRow> by lazy {
        visibleChannels.map { channel ->
            val programs = programs[channel.id].orEmpty()
            val nowIndex = programs.indexOfFirst { it.isAiringAt(now) }
            val next = if (nowIndex >= 0) programs.getOrNull(nowIndex + 1) else programs.firstOrNull { it.start.isAfter(now) }
            ChannelRow(channel, programs.getOrNull(nowIndex), next)
        }
    }

    val hasAnyGuide: Boolean get() = programs.isNotEmpty()
}

sealed interface LiveTvEvent {
    data class PlaybackStarted(val session: RemoteSession) : LiveTvEvent
    /** [succeeded] marks a finished action, for a confirming haptic. */
    data class Message(val text: String, val succeeded: Boolean = false) : LiveTvEvent
}

@HiltViewModel
class LiveTvViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val liveTv: LiveTvRepository,
    private val remoteControl: RemoteControlRepository,
    private val waker: PlaybackWaker,
    private val reviewPrompt: ReviewPrompt = ReviewPrompt.None,
) : ViewModel() {

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<LiveTvUiState> = _uiState.asStateFlow()

    private val _events = EventChannel<LiveTvEvent>(EventChannel.BUFFERED)
    val events: Flow<LiveTvEvent> = _events.receiveAsFlow()

    init {
        refresh()
        viewModelScope.launch {
            while (true) {
                delay(CLOCK_TICK_MS)
                val now = LocalDateTime.now()
                _uiState.update { it.copy(now = now) }
                // Keep the guide starting near the current time as the hours go by.
                if (Duration.between(_uiState.value.windowStart, now) > WINDOW_SLIDE) loadGuide()
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val target = async { remoteControl.currentTarget().getOrNull() }
            val guide = async { loadGuide() }
            liveTv.getChannels()
                .onSuccess { channels -> _uiState.update { it.copy(channels = channels) } }
                .onFailure { e -> _uiState.update { it.copy(error = e.userMessage(context)) } }
            guide.await()
            _uiState.update { it.copy(isLoading = false, target = target.await() ?: it.target) }
        }
    }

    private suspend fun loadGuide() {
        val now = LocalDateTime.now()
        val start = windowStartFor(now)
        val end = start.plus(WINDOW_LENGTH)
        // Without a guide the channels still play: show them and keep the failure quiet.
        liveTv.getPrograms(start, end).onSuccess { programs ->
            _uiState.update { state ->
                // Keep the open program in step, so it shows what was just scheduled.
                val selection = state.selection?.let { selected ->
                    val program = selected.program?.let { old -> programs[old.channelId]?.firstOrNull { it.id == old.id } ?: old }
                    selected.copy(program = program)
                }
                state.copy(programs = programs, windowStart = start, windowEnd = end, now = now, selection = selection)
            }
        }
    }

    /** Loads the guide again, to show what was just scheduled to record, say. Returns once it has. */
    suspend fun reloadGuide() = loadGuide()

    fun setQuery(query: String) = _uiState.update { it.copy(query = query) }

    fun setGuideOnly(guideOnly: Boolean) = _uiState.update { it.copy(guideOnly = guideOnly) }

    fun select(channel: Channel, program: Program? = null) {
        val state = _uiState.value
        val shown = program ?: state.programs[channel.id].orEmpty().firstOrNull { it.isAiringAt(state.now) }
        _uiState.update { it.copy(selection = ChannelSelection(channel, shown)) }
    }

    fun dismissSelection() = _uiState.update { it.copy(selection = null) }

    /** Tunes the selected device to [channel]. */
    fun watch(channel: Channel) {
        if (_uiState.value.isStarting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isStarting = true) }
            val current = (remoteControl.currentTarget().getOrNull() as? PlaybackTarget.Online)
            val before = current?.session?.nowPlaying?.itemId
            // The TV app's page for a channel has no buttons; the page for what's on it now has Play,
            // which tunes to the channel. With no guide for the channel there's nothing to open.
            val airing = _uiState.value.programs[channel.id].orEmpty().firstOrNull { it.isAiringAt(LocalDateTime.now()) }
            // An app known to ignore live TV from a remote (Emby for Android TV), where the waker can
            // open the program in it another way: do that straight away, rather than wait for nothing.
            val direct = current != null && airing != null && ServerBrand.ignoresRemoteLiveTv(current.session.client.orEmpty()) &&
                waker.openAndPlay(current.session.deviceId, airing.id)
            var outcome: PlayOutcome = if (direct) {
                val session = current!!.session
                when (val result = afterLink(session.deviceId, channel.id, before)) {
                    LinkResult.Tuned -> PlayOutcome.Started(current)
                    else -> PlayOutcome.Failed(current, result.message(session.deviceName))
                }
            } else {
                remoteControl.playOnSelectedDevice(context, listOf(channel.id), PlayableMediaType.Video, waker = waker)
            }
            // The server takes the command for any device, but some apps quietly ignore live TV from a
            // remote: wait for the device to say it's on the channel.
            if (!direct && outcome is PlayOutcome.Started && !tunedIn(outcome.session.deviceId, channel.id, before)) {
                // Where the waker can open what's on in the app another way, do that and play it.
                val session = outcome.session
                val opened = airing != null && waker.openAndPlay(session.deviceId, airing.id)
                val result = if (opened) afterLink(session.deviceId, channel.id, before) else null
                if (result != LinkResult.Tuned) {
                    outcome = PlayOutcome.Failed(
                        outcome.target,
                        result?.message(session.deviceName)
                            ?: context.getString(R.string.error_channel_not_started, session.deviceName, ServerBrand.NAME),
                    )
                }
            }
            _uiState.update {
                it.copy(
                    isStarting = false,
                    target = outcome.target ?: it.target,
                    selection = if (outcome is PlayOutcome.Started) null else it.selection,
                )
            }
            _events.send(
                when (outcome) {
                    is PlayOutcome.Started -> LiveTvEvent.PlaybackStarted(outcome.session)
                    is PlayOutcome.Failed -> LiveTvEvent.Message(outcome.message)
                },
            )
            if (outcome is PlayOutcome.Started) reviewPrompt.recordWin()
        }
    }

    /** How playback went once the waker opened the program. */
    private sealed interface LinkResult {
        data object Tuned : LinkResult
        data object NotTuned : LinkResult

        /** The TV app logged that the server couldn't give it a stream, with the HTTP status (0 if unknown). */
        data class StreamFailed(val status: Int) : LinkResult
    }

    private fun LinkResult.message(deviceName: String): String = when (this) {
        is LinkResult.StreamFailed -> context.getString(
            R.string.error_channel_stream,
            deviceName,
            if (status > 0) " (HTTP $status)" else "",
        )
        else -> context.getString(R.string.error_channel_opened_on_tv, deviceName)
    }

    /**
     * Waits for [deviceId] to report [channelId], while asking the waker whether the app reported a
     * stream the server couldn't open, so that's said at once, with why.
     */
    private suspend fun afterLink(deviceId: String, channelId: String, before: String?): LinkResult = coroutineScope {
        val tuned = async { if (tunedIn(deviceId, channelId, before)) LinkResult.Tuned else LinkResult.NotTuned }
        val failed = async {
            var status: Int? = null
            while (status == null) {
                delay(STREAM_CHECK_MS)
                status = waker.tvAppStreamError(deviceId)
            }
            LinkResult.StreamFailed(status)
        }
        select {
            tuned.onAwait { it }
            failed.onAwait { it }
        }.also { coroutineContext.cancelChildren() }
    }

    /** Whether [deviceId] reports playing [channelId] (or any newly started live TV) within [TUNE_TIMEOUT_MS]. */
    private suspend fun tunedIn(deviceId: String, channelId: String, before: String?): Boolean =
        withTimeoutOrNull(TUNE_TIMEOUT_MS) {
            remoteControl.observeSession(deviceId).first { session ->
                val playing = session?.nowPlaying
                playing != null && (playing.itemId == channelId || (playing.isLive && playing.itemId != before))
            }
        } != null

    private companion object {
        const val CLOCK_TICK_MS = 30_000L
        /**
         * How long a device gets to report the channel. The server opens the tuner's stream before the
         * device plays: 16 s for an IPTV channel on a Samsung TV, so allow plenty.
         */
        const val TUNE_TIMEOUT_MS = 45_000L

        /** How often the TV app's log is checked while waiting for it to tune. */
        const val STREAM_CHECK_MS = 2_000L
        val WINDOW_LENGTH: Duration = Duration.ofHours(8)
        val WINDOW_SLIDE: Duration = Duration.ofHours(1)

        /** The guide starts on the half hour before now, like a TV guide does. */
        fun windowStartFor(now: LocalDateTime): LocalDateTime {
            val hour = now.truncatedTo(ChronoUnit.HOURS)
            return if (now.minute >= 30) hour.plusMinutes(30) else hour
        }

        fun initialState(): LiveTvUiState {
            val now = LocalDateTime.now()
            val start = windowStartFor(now)
            return LiveTvUiState(windowStart = start, windowEnd = start.plus(WINDOW_LENGTH), now = now)
        }
    }
}
