package dev.jellyremote.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jellyremote.data.library.Library
import dev.jellyremote.data.library.LibraryRepository
import dev.jellyremote.data.library.MediaItem
import dev.jellyremote.data.remote.PlaybackTarget
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.remote.currentTarget
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R

data class LibraryHomeUiState(
    val isLoading: Boolean = true,
    val libraries: List<Library> = emptyList(),
    val resumeItems: List<MediaItem> = emptyList(),
    val target: PlaybackTarget? = null,
    val error: String? = null,
)

@HiltViewModel
class LibraryHomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val remoteControl: RemoteControlRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryHomeUiState())
    val uiState: StateFlow<LibraryHomeUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val libraries = async { library.getLibraries() }
            val resume = async { library.getResumeItems() }
            val target = async { remoteControl.currentTarget() }

            val librariesResult = libraries.await()
            _uiState.update { state ->
                state.copy(
                    isLoading = false,
                    libraries = librariesResult.getOrDefault(state.libraries),
                    // Continue watching is a nice-to-have: hide it rather than fail the screen.
                    resumeItems = resume.await().getOrDefault(emptyList()),
                    target = target.await().getOrNull(),
                    error = librariesResult.exceptionOrNull()?.userMessage(context),
                )
            }
        }
    }
}
