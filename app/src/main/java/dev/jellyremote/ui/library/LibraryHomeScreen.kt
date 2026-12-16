package dev.jellyremote.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jellyremote.R
import dev.jellyremote.data.library.Library
import dev.jellyremote.data.library.LibraryType
import dev.jellyremote.data.library.MediaItem
import dev.jellyremote.ui.common.CenteredMessage
import dev.jellyremote.ui.common.ErrorBanner
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryHomeScreen(
    onBack: () -> Unit,
    onOpenLibrary: (Library) -> Unit,
    onOpenItem: (MediaItem) -> Unit,
    onSearch: () -> Unit,
    onChooseDevice: () -> Unit,
    viewModel: LibraryHomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.library)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = onSearch) {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.search))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    TargetBanner(state.target, onChooseDevice, Modifier.padding(16.dp))
                    state.error?.let { ErrorBanner(it, Modifier.padding(horizontal = 16.dp)) }
                }
                if (state.resumeItems.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.continue_watching)) }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(state.resumeItems, key = { it.id }) { item ->
                                MediaCard(item, onClick = { onOpenItem(item) }, width = 200.dp)
                            }
                        }
                    }
                }
                if (state.libraries.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.libraries)) }
                    items(state.libraries, key = { it.id }) { library ->
                        ListItem(
                            modifier = Modifier.clickable { onOpenLibrary(library) },
                            leadingContent = {
                                val icon = when (library.type) {
                                    LibraryType.Movies -> R.drawable.ic_movie
                                    LibraryType.Shows -> R.drawable.ic_tv_gen
                                    LibraryType.Music -> R.drawable.ic_music_note
                                    LibraryType.LiveTv -> R.drawable.ic_live_tv
                                    LibraryType.Other -> R.drawable.ic_folder
                                }
                                Icon(painterResource(icon), contentDescription = null)
                            },
                        ) {
                            Text(library.name)
                        }
                    }
                } else if (!state.isLoading && state.error == null) {
                    item { CenteredMessage(title = stringResource(R.string.no_libraries), body = stringResource(R.string.no_libraries_body)) }
                }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}
