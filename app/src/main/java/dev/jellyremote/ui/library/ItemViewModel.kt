package dev.jellyremote.ui.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jellyremote.data.library.LibraryRepository
import dev.jellyremote.data.library.MediaItem
import dev.jellyremote.data.library.MediaKind
import dev.jellyremote.data.remote.PlayMode
import dev.jellyremote.data.remote.PlayOutcome
import dev.jellyremote.data.remote.PlaybackTarget
import dev.jellyremote.data.remote.PlaybackWaker
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.data.remote.currentTarget
import dev.jellyremote.data.remote.playOnSelectedDevice
import dev.jellyremote.review.ReviewPrompt
import dev.jellyremote.ui.navigation.ItemRoute
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R

data class ItemUiState(
    val title: String,
    val isLoading: Boolean = true,
    val item: MediaItem? = null,
    val children: List<MediaItem> = emptyList(),
    val target: PlaybackTarget? = null,
    val isStarting: Boolean = false,
    val error: String? = null,
) {
    /** Albums play their tracks; everything else plays itself if it's playable. */
    val canStartPlayback: Boolean
        get() = item != null && !isStarting &&
            (item.isPlayable || (item.kind == MediaKind.Album && children.isNotEmpty()))
}

sealed interface ItemEvent {
    /** Playback started; show the remote for this device. */
    data class PlaybackStarted(val session: RemoteSession) : ItemEvent
    data class Message(val text: String) : ItemEvent
}

@HiltViewModel
class ItemViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    private val library: LibraryRepository,
    private val remoteControl: RemoteControlRepository,
    private val waker: PlaybackWaker,
    private val reviewPrompt: ReviewPrompt = ReviewPrompt.None,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<ItemRoute>()

    private val _uiState = MutableStateFlow(ItemUiState(title = route.title))
    val uiState: StateFlow<ItemUiState> = _uiState.asStateFlow()

    private val _events = Channel<ItemEvent>(Channel.BUFFERED)
    val events: Flow<ItemEvent> = _events.receiveAsFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val target = async { remoteControl.currentTarget().getOrNull() }
            library.getItem(route.itemId)
                .onSuccess { item ->
                    val children = library.getChildren(item)
                    _uiState.update {
                        it.copy(
                            item = item,
                            title = item.name,
                            children = children.getOrDefault(emptyList()),
                            error = children.exceptionOrNull()?.userMessage(context),
                        )
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.userMessage(context)) } }
            _uiState.update { it.copy(isLoading = false, target = target.await()) }
        }
    }

    /** Plays this item (or this album), optionally resuming where the user left off. */
    fun play(mode: PlayMode = PlayMode.Now, resume: Boolean = false) {
        val state = _uiState.value
        val item = state.item ?: return
        if (item.kind == MediaKind.Album) {
            startPlayback(item, state.children.map { it.id }, startIndex = 0, startPositionTicks = null, mode = mode)
        } else {
            val position = if (resume && item.canResume) item.resumePositionTicks else null
            startPlayback(item, listOf(item.id), startIndex = 0, startPositionTicks = position, mode = mode)
        }
    }

    /** Plays an album from one of its tracks, keeping the rest of the album queued after it. */
    fun playTrack(index: Int) {
        val state = _uiState.value
        val album = state.item ?: return
        startPlayback(album, state.children.map { it.id }, startIndex = index, startPositionTicks = null, mode = PlayMode.Now)
    }

    private fun startPlayback(
        item: MediaItem,
        itemIds: List<String>,
        startIndex: Int,
        startPositionTicks: Long?,
        mode: PlayMode,
    ) {
        if (_uiState.value.isStarting || itemIds.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isStarting = true) }
            val outcome = remoteControl.playOnSelectedDevice(
                context,
                itemIds, item.playableMediaType, startIndex, startPositionTicks, mode, waker,
            )
            _uiState.update { it.copy(target = outcome.target ?: it.target) }
            val event = when (outcome) {
                is PlayOutcome.Failed -> ItemEvent.Message(outcome.message)
                is PlayOutcome.Started -> when (mode) {
                    PlayMode.Now -> ItemEvent.PlaybackStarted(outcome.session)
                    PlayMode.Next -> ItemEvent.Message(context.getString(R.string.playing_next_on, outcome.session.deviceName))
                    PlayMode.Last -> ItemEvent.Message(context.getString(R.string.added_to_queue_on, outcome.session.deviceName))
                }
            }
            _events.send(event)
            _uiState.update { it.copy(isStarting = false) }
            if (outcome is PlayOutcome.Started) reviewPrompt.recordWin()
        }
    }
}
