package dev.jellyremote.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jellyremote.data.library.LibraryRepository
import dev.jellyremote.data.library.MediaItem
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R

data class SearchUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val results: List<MediaItem> = emptyList(),
    /** The query [results] belong to, so "no results" isn't shown for a query still being typed. */
    val searchedQuery: String = "",
    val error: String? = null,
)

private data class SearchResult(
    val query: String,
    val isSearching: Boolean,
    val items: List<MediaItem> = emptyList(),
    val error: String? = null,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: LibraryRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")

    private val results = query
        .map { it.trim() }
        .distinctUntilChanged()
        .debounce(DEBOUNCE_MS)
        .transformLatest { text ->
            if (text.length < MIN_QUERY_LENGTH) {
                emit(SearchResult(query = text, isSearching = false))
                return@transformLatest
            }
            emit(SearchResult(query = text, isSearching = true))
            library.search(text).fold(
                onSuccess = { emit(SearchResult(query = text, isSearching = false, items = it)) },
                onFailure = { emit(SearchResult(query = text, isSearching = false, error = it.userMessage(context))) },
            )
        }

    val uiState: StateFlow<SearchUiState> = combine(query, flow { emit(SearchResult("", false)); emitAll(results) }) { text, result ->
        SearchUiState(
            query = text,
            isSearching = result.isSearching,
            results = result.items,
            searchedQuery = result.query,
            error = result.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    fun onQueryChange(text: String) {
        query.value = text
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
        const val MIN_QUERY_LENGTH = 2
    }
}
