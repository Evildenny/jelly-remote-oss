package dev.jellyremote.ui.livetv

import dev.jellyremote.data.livetv.CATEGORY_KIDS
import dev.jellyremote.data.livetv.CATEGORY_MOVIE
import dev.jellyremote.data.livetv.CATEGORY_NEWS
import dev.jellyremote.data.livetv.CATEGORY_SPORTS
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.jellyremote.R
import dev.jellyremote.data.livetv.Channel
import dev.jellyremote.data.livetv.Program
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.ui.common.CenteredMessage
import dev.jellyremote.ui.common.ErrorBanner
import dev.jellyremote.ui.library.TargetBanner
import dev.jellyremote.edition.LocalEdition
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveTvScreen(
    onBack: () -> Unit,
    onPlaybackStarted: (RemoteSession) -> Unit,
    onChooseDevice: () -> Unit,
    viewModel: LiveTvViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val extras = LocalEdition.current.rememberLiveTvExtras(
        isLoading = state.isLoading,
        onGuideChanged = viewModel::reloadGuide,
        showMessage = { message -> scope.launch { snackbarHostState.showSnackbar(message) } },
    )
    val currentOnPlaybackStarted by rememberUpdatedState(onPlaybackStarted)

    val haptics = dev.jellyremote.ui.common.rememberHaptics()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is LiveTvEvent.PlaybackStarted -> currentOnPlaybackStarted(event.session)
                is LiveTvEvent.Message -> {
                    if (event.succeeded) haptics.confirm()
                    snackbarHostState.showSnackbar(event.text)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.live_tv)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    extras.TopBarActions()
                    IconButton(onClick = viewModel::refresh) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.refresh))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.isLoading || state.isStarting) LinearProgressIndicator(Modifier.fillMaxWidth())
            TargetBanner(state.target, onChooseDevice, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            state.error?.let { ErrorBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            FilterBar(
                query = state.query,
                onQueryChange = viewModel::setQuery,
                guideOnly = state.guideOnly,
                onGuideOnlyChange = viewModel::setGuideOnly,
                showGuideFilter = state.hasAnyGuide,
            )

            when {
                state.visibleChannels.isEmpty() && !state.isLoading -> CenteredMessage(
                    title = if (state.channels.isEmpty()) stringResource(R.string.livetv_no_channels) else stringResource(R.string.livetv_no_matching),
                    body = if (state.channels.isEmpty()) stringResource(R.string.livetv_no_channels_body) else null,
                )

                extras.showsGuide -> extras.Guide(state, viewModel::select)

                else -> ChannelList(
                    rows = state.rows,
                    now = state.now,
                    onSelect = { viewModel.select(it) },
                )
            }
        }
    }

    state.selection?.let { selection ->
        ChannelDialog(
            selection = selection,
            now = state.now,
            isStarting = state.isStarting,
            programActions = { extras.ProgramActions(it) },
            onWatch = { viewModel.watch(selection.channel) },
            onDismiss = viewModel::dismissSelection,
        )
    }
}

@Composable
private fun FilterBar(
    query: String,
    onQueryChange: (String) -> Unit,
    guideOnly: Boolean,
    onGuideOnlyChange: (Boolean) -> Unit,
    showGuideFilter: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text(stringResource(R.string.filter_channels)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.clear_filter))
                    }
                }
            } else {
                null
            },
            modifier = Modifier.weight(1f),
        )
        if (showGuideFilter) {
            FilterChip(
                selected = guideOnly,
                onClick = { onGuideOnlyChange(!guideOnly) },
                label = { Text(stringResource(R.string.has_guide)) },
            )
        }
    }
}

@Composable
private fun ChannelList(
    rows: List<ChannelRow>,
    now: LocalDateTime,
    onSelect: (Channel) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(rows, key = { it.channel.id }) { row ->
            ListItem(
                modifier = Modifier.clickable { onSelect(row.channel) },
                leadingContent = { ChannelLogo(row.channel, Modifier.width(64.dp).height(40.dp)) },
                supportingContent = {
                    Column {
                        val nowProgram = row.now
                        if (nowProgram != null) {
                            Text(
                                "${nowProgram.name} · ${timeRange(nowProgram)}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LinearProgressIndicator(
                                progress = { nowProgram.progressAt(now) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                drawStopIndicator = {},
                            )
                        } else if (row.next == null) {
                            Text(stringResource(R.string.no_guide_info))
                        }
                        row.next?.let { next ->
                            Text(
                                stringResource(R.string.livetv_next_at, next.name, formatTime(next.start)),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
            ) {
                Text(channelTitle(row.channel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ChannelDialog(
    selection: ChannelSelection,
    now: LocalDateTime,
    isStarting: Boolean,
    programActions: @Composable (Program) -> Unit,
    onWatch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val program = selection.program
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(channelTitle(selection.channel)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (program == null) {
                    Text(stringResource(R.string.livetv_no_guide_for_channel))
                } else {
                    val whenText = when {
                        program.isAiringAt(now) -> stringResource(R.string.livetv_on_now, timeRange(program))
                        program.end.isAfter(now) -> stringResource(R.string.livetv_later, timeRange(program))
                        else -> stringResource(R.string.livetv_ended, timeRange(program))
                    }
                    Text(
                        listOfNotNull(whenText, program.category?.let { categoryLabel(it) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(program.name, style = MaterialTheme.typography.titleMedium)
                    program.episodeTitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    program.overview?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    if (program.start.isAfter(now)) {
                        Text(
                            stringResource(R.string.livetv_watch_hint),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    programActions(program)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onWatch, enabled = !isStarting) { Text(stringResource(R.string.watch)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}

/** The channel's logo, or its initials when it has none. */
@Composable
internal fun ChannelLogo(channel: Channel, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (channel.imageUrl != null) {
            AsyncImage(
                model = channel.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(2.dp),
            )
        } else {
            Text(
                channelInitials(channel.name),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

internal fun formatTime(time: LocalDateTime): String = TIME_FORMAT.format(time)

internal fun timeRange(program: Program): String = "${formatTime(program.start)} – ${formatTime(program.end)}"

internal fun channelTitle(channel: Channel): String =
    if (channel.number != null) "${channel.number}  ${channel.name}" else channel.name

/** "(US) (CX) Hallmark Channel (East)" → "HC": provider tags in brackets say nothing about the channel. */
internal fun channelInitials(name: String): String {
    val words = name.replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotEmpty() }
    return when (words.size) {
        0 -> name.take(2)
        // "CNN" stays "CNN"; "Discovery" becomes "DI".
        1 -> words[0].let { if (it.length <= 4) it else it.take(2) }.uppercase()
        else -> words.take(3).joinToString("") { it.take(1).uppercase() }
    }
}

/** A guide category key ([CATEGORY_MOVIE] and so on) in the user's language. */
@Composable
internal fun categoryLabel(category: String): String = when (category) {
    CATEGORY_MOVIE -> stringResource(R.string.category_movie)
    CATEGORY_NEWS -> stringResource(R.string.category_news)
    CATEGORY_SPORTS -> stringResource(R.string.category_sports)
    CATEGORY_KIDS -> stringResource(R.string.category_kids)
    else -> category
}
