package dev.jellyremote.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jellyremote.R
import dev.jellyremote.data.library.MediaItem
import dev.jellyremote.data.library.MediaKind
import dev.jellyremote.data.remote.PlayMode
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.ui.common.ErrorBanner
import dev.jellyremote.util.formatRuntime
import dev.jellyremote.util.formatTicks
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemScreen(
    onBack: () -> Unit,
    onOpenItem: (MediaItem) -> Unit,
    onPlaybackStarted: (RemoteSession) -> Unit,
    onChooseDevice: () -> Unit,
    viewModel: ItemViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val currentOnPlaybackStarted by rememberUpdatedState(onPlaybackStarted)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ItemEvent.PlaybackStarted -> currentOnPlaybackStarted(event.session)
                is ItemEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.isLoading || state.isStarting) LinearProgressIndicator(Modifier.fillMaxWidth())
            val item = state.item
            LazyColumn(Modifier.fillMaxSize()) {
                state.error?.let { error -> item { ErrorBanner(error, Modifier.padding(16.dp)) } }
                if (item != null) {
                    item { Header(item) }
                    val playsSomething = item.isPlayable || item.kind == MediaKind.Album
                    if (playsSomething) {
                        item {
                            TargetBanner(
                                state.target,
                                onChooseDevice,
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                mediaType = item.playableMediaType,
                            )
                            PlayButtons(
                                item = item,
                                enabled = state.canStartPlayback,
                                isStarting = state.isStarting,
                                onPlay = viewModel::play,
                            )
                        }
                    }
                    item.overview?.let { overview ->
                        item {
                            Text(
                                overview,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                    if (state.children.isNotEmpty()) {
                        item { SectionTitle(childrenTitle(item.kind)) }
                        itemsIndexed(state.children, key = { _, child -> child.id }) { index, child ->
                            MediaRow(
                                item = child,
                                leadingNumber = child.kind == MediaKind.Track,
                                onClick = {
                                    if (child.kind == MediaKind.Track) viewModel.playTrack(index) else onOpenItem(child)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(item: MediaItem) {
    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        PosterImage(
            item.imageUrl,
            item.imageAspectRatio,
            Modifier.width(if (item.imageAspectRatio > 1f) 180.dp else 120.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleLarge)
            item.subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val facts = listOfNotNull(
                item.productionYear?.toString()?.takeIf { item.subtitle != it },
                item.officialRating,
                item.runtimeTicks?.let(::formatRuntime),
            ).joinToString(" · ")
            if (facts.isNotEmpty()) {
                Text(facts, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (item.isPlayed) {
                Text(stringResource(R.string.watched), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun PlayButtons(
    item: MediaItem,
    enabled: Boolean,
    isStarting: Boolean,
    onPlay: (mode: PlayMode, resume: Boolean) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item.canResume) {
                Button(onClick = { onPlay(PlayMode.Now, true) }, enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null, Modifier.size(18.dp))
                    Text(stringResource(R.string.resume_from, formatTicks(item.resumePositionTicks)), Modifier.padding(start = 8.dp))
                }
                OutlinedButton(onClick = { onPlay(PlayMode.Now, false) }, enabled = enabled) {
                    Text(stringResource(R.string.from_start))
                }
            } else {
                Button(onClick = { onPlay(PlayMode.Now, false) }, enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_play), contentDescription = null, Modifier.size(18.dp))
                    Text(if (item.kind == MediaKind.Album) stringResource(R.string.play_album) else stringResource(R.string.play), Modifier.padding(start = 8.dp))
                }
            }
            if (isStarting) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onPlay(PlayMode.Next, false) }, enabled = enabled) { Text(stringResource(R.string.play_next)) }
            TextButton(onClick = { onPlay(PlayMode.Last, false) }, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_queue), contentDescription = null, Modifier.size(18.dp))
                Text(stringResource(R.string.add_to_queue), Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun childrenTitle(kind: MediaKind): String = when (kind) {
    MediaKind.Series -> stringResource(R.string.seasons)
    MediaKind.Season -> stringResource(R.string.episodes)
    MediaKind.Album -> stringResource(R.string.tracks)
    else -> stringResource(R.string.contents)
}
