package dev.jellyremote.ui.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jellyremote.data.library.LibraryRepository
import dev.jellyremote.data.library.LibraryType
import dev.jellyremote.data.library.MediaItem
import dev.jellyremote.ui.navigation.BrowseRoute
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R

data class BrowseUiState(
    val title: String,
    val items: List<MediaItem> = emptyList(),
    val totalCount: Int = 0,
    val isLoading: Boolean = false,
    val error: String? = null,
) {
    val hasMore: Boolean get() = items.size < totalCount
}

@HiltViewModel
class BrowseViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    private val library: LibraryRepository,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<BrowseRoute>()
    private val libraryType = runCatching { LibraryType.valueOf(route.libraryType) }.getOrDefault(LibraryType.Other)

    private val _uiState = MutableStateFlow(BrowseUiState(title = route.title))
    val uiState: StateFlow<BrowseUiState> = _uiState.asStateFlow()

    private var initialLoadDone = false

    init {
        loadMore()
    }

    /** Loads the next page. Safe to call repeatedly while scrolling. */
    fun loadMore() {
        val state = _uiState.value
        if (state.isLoading || (initialLoadDone && !state.hasMore)) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            library.getLibraryItems(route.libraryId, libraryType, startIndex = state.items.size, limit = PAGE_SIZE)
                .onSuccess { page ->
                    initialLoadDone = true
                    _uiState.update { it.copy(items = it.items + page.items, totalCount = page.totalCount) }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.userMessage(context)) } }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    private companion object {
        const val PAGE_SIZE = 60
    }
}
