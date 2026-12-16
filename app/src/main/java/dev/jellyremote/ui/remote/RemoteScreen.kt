package dev.jellyremote.ui.remote

import android.os.Build
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.jellyremote.R
import dev.jellyremote.data.library.PlayableMediaType
import dev.jellyremote.data.remote.MediaTrack
import dev.jellyremote.playback.SleepTimer
import dev.jellyremote.data.remote.NowPlaying
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.edition.LocalEdition
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import dev.jellyremote.ui.common.CenteredMessage
import dev.jellyremote.ui.common.FullScreenLoading
import dev.jellyremote.util.formatTicks
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource

private val CLOCK_TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemoteScreen(
    onBack: () -> Unit,
    onBrowse: () -> Unit,
    onMovedTo: (RemoteSession) -> Unit,
    viewModel: RemoteViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val extras = LocalEdition.current.rememberRemoteExtras(
        deviceId = viewModel.deviceId,
        deviceName = state.deviceName,
        session = state.session,
        positionTicks = { viewModel.uiState.value.positionTicks },
        showMessage = { message -> scope.launch { snackbarHostState.showSnackbar(message) } },
    )
    val currentExtras by rememberUpdatedState(extras)
    val currentOnMovedTo by rememberUpdatedState(onMovedTo)
    var showMoveDialog by rememberSaveable { mutableStateOf(false) }
    var trackDialog by rememberSaveable { mutableStateOf<TrackKind?>(null) }
    var showSleepDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is RemoteEvent.Message -> snackbarHostState.showSnackbar(event.text)
                is RemoteEvent.MovedTo -> currentOnMovedTo(event.session)
            }
        }
    }

    // The phone's volume buttons change the device's volume while this screen is open.
    DisposableEffect(viewModel) {
        val handler: (Int) -> Boolean = { delta -> currentExtras.adjustVolume(delta) || viewModel.adjustVolume(delta) }
        VolumeKeys.handler = handler
        onDispose { if (VolumeKeys.handler === handler) VolumeKeys.handler = null }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.deviceName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    extras.TopBarActions()
                    if (state.session?.nowPlaying != null) {
                        IconButton(onClick = { showMoveDialog = true }, enabled = state.movingTo == null) {
                            Icon(painterResource(R.drawable.ic_devices), contentDescription = stringResource(R.string.move_to_another_device))
                        }
                    }
                    IconButton(onClick = onBrowse) {
                        Icon(painterResource(R.drawable.ic_library), contentDescription = stringResource(R.string.browse_library))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val contentModifier = Modifier.fillMaxSize().padding(padding)
        val session = state.session
        when {
            state.isLoading -> FullScreenLoading(contentModifier)
            // The TV box's own remote still works when the Jellyfin app is closed: the app on the box
            // goes to the background while the TV shows a pairing code, for one.
            session == null && extras.showsWhileAppClosed -> Column(
                modifier = contentModifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                extras.Header()
                val canOpen = extras.canOpenApp
                CenteredMessage(
                    title = stringResource(R.string.remote_app_not_open_title, state.deviceName),
                    body = if (canOpen) {
                        stringResource(R.string.remote_app_not_open_can_open)
                    } else {
                        stringResource(R.string.remote_app_not_open_body)
                    },
                    modifier = Modifier.padding(top = 32.dp),
                    action = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (canOpen) {
                                extras.OpenAppButton()
                            }
                            // A server that turned off the TV app's sign-in style (Jellyfin 12) looks the same.
                            val helpUrl = stringResource(R.string.remote_app_not_open_help_url)
                            if (helpUrl.isNotEmpty()) {
                                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                                TextButton(onClick = { uriHandler.openUri(helpUrl) }) {
                                    Text(stringResource(R.string.remote_app_not_open_help))
                                }
                            }
                        }
                    },
                )
                extras.Footer(isTv = false)
                Spacer(Modifier.height(24.dp))
            }
            session == null -> CenteredMessage(
                title = stringResource(R.string.remote_offline_title, state.deviceName),
                body = stringResource(R.string.remote_offline_body),
                modifier = contentModifier,
                action = { OutlinedButton(onClick = onBack) { Text(stringResource(R.string.choose_device)) } },
            )
            else -> Box(contentModifier) {
              ArtworkBackdrop(session.nowPlaying?.takeUnless { it.isLive }?.imageUrl)
              Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                extras.Header()
                state.movingTo?.let { movingTo ->
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.remote_moving_to, movingTo), Modifier.padding(top = 8.dp))
                }
                Spacer(Modifier.height(16.dp))
                val nowPlaying = session.nowPlaying
                if (nowPlaying == null) {
                    NothingPlaying(onBrowse)
                } else {
                    Artwork(nowPlaying)
                    Spacer(Modifier.height(20.dp))
                    Titles(nowPlaying)
                    Spacer(Modifier.height(16.dp))
                    SeekBar(
                        nowPlaying = nowPlaying,
                        programProgress = state.programProgress,
                        positionTicks = state.positionTicks,
                        enabled = state.canSeek,
                        onSeek = viewModel::seekTo,
                    )
                    Spacer(Modifier.height(8.dp))
                    TransportControls(
                        session = session,
                        enabled = state.canControl,
                        canSeek = state.canSeek,
                        onPrevious = viewModel::previous,
                        onSkip = viewModel::skip,
                        onPlayPause = viewModel::playPause,
                        onNext = viewModel::next,
                    )
                    Spacer(Modifier.height(16.dp))
                    if (state.showVolumeSlider || state.showMute) {
                        VolumeControl(
                            volume = state.volume,
                            isMuted = session.isMuted,
                            showSlider = state.showVolumeSlider,
                            showMute = state.showMute,
                            onVolumeChange = viewModel::setVolume,
                            onToggleMute = viewModel::toggleMute,
                        )
                        Spacer(Modifier.height(8.dp))
                    } else if (state.showVolumeNote && !extras.handlesVolume) {
                        Text(
                            stringResource(R.string.remote_volume_note, session.deviceName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(onClick = viewModel::stop, enabled = state.canControl) {
                            Icon(painterResource(R.drawable.ic_stop), contentDescription = null, Modifier.size(18.dp))
                            Text(stringResource(R.string.stop), Modifier.padding(start = 8.dp))
                        }
                        FilledTonalButton(onClick = { showMoveDialog = true }, enabled = state.movingTo == null) {
                            Icon(painterResource(R.drawable.ic_devices), contentDescription = null, Modifier.size(18.dp))
                            Text(stringResource(R.string.move_to), Modifier.padding(start = 8.dp))
                        }
                    }
                    FlowRow(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                            SleepTimerButton(state.sleepTimer, enabled = state.canControl, onClick = { showSleepDialog = true })
                            extras.PlaybackButtons(enabled = state.canControl)
                            if (state.showAudioTracks) {
                                OutlinedButton(onClick = { trackDialog = TrackKind.Audio }) {
                                    Icon(painterResource(R.drawable.ic_audio_track), contentDescription = null, Modifier.size(18.dp))
                                    Text(stringResource(R.string.audio_track), Modifier.padding(start = 8.dp))
                                }
                            }
                            if (state.showSubtitleTracks) {
                                OutlinedButton(onClick = { trackDialog = TrackKind.Subtitles }) {
                                    Icon(painterResource(R.drawable.ic_subtitles), contentDescription = null, Modifier.size(18.dp))
                                    Text(stringResource(R.string.subtitles), Modifier.padding(start = 8.dp))
                                }
                            }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                extras.Footer(isTv = session.hasUnusableVolumeControl || session.looksLikeTvBox)
                Spacer(Modifier.height(24.dp))
              }
            }
        }
    }


    val playing = state.session?.nowPlaying
    when (trackDialog) {
        TrackKind.Audio -> if (playing != null) {
            TrackDialog(
                title = stringResource(R.string.choose_audio_track),
                tracks = playing.audioTracks,
                selected = state.audioTrackIndex,
                onPick = {
                    trackDialog = null
                    viewModel.setAudioTrack(it)
                },
                onDismiss = { trackDialog = null },
            )
        }
        TrackKind.Subtitles -> if (playing != null) {
            TrackDialog(
                title = stringResource(R.string.choose_subtitles),
                tracks = listOf(MediaTrack(MediaTrack.OFF, stringResource(R.string.subtitles_off))) + playing.subtitleTracks,
                selected = state.subtitleTrackIndex ?: MediaTrack.OFF,
                onPick = {
                    trackDialog = null
                    viewModel.setSubtitleTrack(it)
                },
                onDismiss = { trackDialog = null },
            )
        }
        null -> Unit
    }

    if (showSleepDialog && playing != null) {
        SleepTimerDialog(
            nowPlaying = playing,
            isSet = state.sleepTimer != null,
            onMinutes = {
                showSleepDialog = false
                viewModel.setSleepTimer(it)
            },
            onEndOfItem = {
                showSleepDialog = false
                viewModel.setSleepTimerEndOfItem()
            },
            onCancelTimer = {
                showSleepDialog = false
                viewModel.cancelSleepTimer()
            },
            onDismiss = { showSleepDialog = false },
        )
    }

    if (showMoveDialog) {
        MoveDialog(
            targets = state.moveTargets,
            onPick = { target ->
                showMoveDialog = false
                viewModel.moveTo(target)
            },
            onPickPhone = extras.moveToPhone?.let { moveToPhone ->
                {
                    showMoveDialog = false
                    moveToPhone()
                }
            },
            onDismiss = { showMoveDialog = false },
        )
    }
}

@Composable
internal fun NothingPlaying(onBrowse: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_play),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(48.dp),
            )
        }
        Text(
            stringResource(R.string.nothing_playing),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 20.dp, bottom = 16.dp),
        )
        Button(onClick = onBrowse) {
            Icon(painterResource(R.drawable.ic_library), contentDescription = null, Modifier.size(18.dp))
            Text(stringResource(R.string.browse_library), Modifier.padding(start = 8.dp))
        }
    }
}

/** The artwork, blurred and fading into the background behind the controls. Blur needs Android 12. */
@Composable
private fun ArtworkBackdrop(imageUrl: String?) {
    if (imageUrl == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val background = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxWidth().height(520.dp)) {
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize().blur(80.dp).alpha(0.6f),
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(0f to background.copy(alpha = 0.25f), 1f to background),
            ),
        )
    }
}

@Composable
internal fun Artwork(nowPlaying: NowPlaying) {
    Box(
        Modifier
            .heightIn(max = 320.dp)
            .widthIn(max = 480.dp)
            .aspectRatio(nowPlaying.imageAspectRatio)
            .shadow(24.dp, MaterialTheme.shapes.extraLarge)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (nowPlaying.imageUrl != null) {
            AsyncImage(
                model = nowPlaying.imageUrl,
                contentDescription = null,
                // Channel logos must be seen whole; posters and stills fill the frame.
                contentScale = if (nowPlaying.isLive) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize().padding(if (nowPlaying.isLive) 24.dp else 0.dp),
            )
        } else {
            Icon(
                painterResource(R.drawable.ic_tv),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(64.dp),
            )
        }
    }
}

@Composable
internal fun Titles(nowPlaying: NowPlaying) {
    Text(
        nowPlaying.title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    nowPlaying.subtitle?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SeekBar(
    nowPlaying: NowPlaying,
    programProgress: Float?,
    positionTicks: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    val runtime = nowPlaying.runtimeTicks
    if (nowPlaying.isLive || runtime == null) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = MaterialTheme.shapes.small,
        ) {
            Text(stringResource(R.string.live_badge), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
        }
        // How far through the program on air, from the guide. Live TV can't be seeked.
        val start = nowPlaying.programStart
        val end = nowPlaying.programEnd
        if (programProgress != null && start != null && end != null) {
            LinearProgressIndicator(
                progress = { programProgress },
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                drawStopIndicator = {},
            )
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(CLOCK_TIME.format(start), style = MaterialTheme.typography.labelMedium)
                Text(CLOCK_TIME.format(end), style = MaterialTheme.typography.labelMedium)
            }
        }
        return
    }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction ?: (positionTicks.toFloat() / runtime).coerceIn(0f, 1f)
    CommitSlider(
        value = fraction,
        enabled = enabled,
        description = stringResource(R.string.seek),
        onDrag = { dragFraction = it },
        onCommit = { onSeek((it * runtime).toLong()) },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTicks((fraction * runtime).toLong()), style = MaterialTheme.typography.labelMedium)
        Text("-" + formatTicks(runtime - (fraction * runtime).toLong()), style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * A 0–1 slider that follows [value] until the user drags it, reports the drag through [onDrag], and
 * calls [onCommit] once on release: a remote shouldn't flood the device with commands mid-drag.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommitSlider(
    value: Float,
    enabled: Boolean,
    description: String,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onDrag: (Float?) -> Unit = {},
) {
    val state = remember { SliderState(value = value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!dragging) state.value = value }
    Slider(
        state = state,
        onValueChange = {
            dragging = true
            state.value = it
            onDrag(it)
        },
        onValueChangeFinished = {
            dragging = false
            onDrag(null)
            onCommit(state.value)
        },
        enabled = enabled,
        modifier = modifier.semantics { contentDescription = description },
    )
}

@Composable
internal fun TransportControls(
    session: RemoteSession,
    enabled: Boolean,
    canSeek: Boolean,
    onPrevious: () -> Unit,
    onSkip: (Int) -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrevious, enabled = enabled && (session.hasPrevious || canSeek)) {
            Icon(painterResource(R.drawable.ic_skip_previous), contentDescription = stringResource(R.string.previous), Modifier.size(30.dp))
        }
        IconButton(onClick = { onSkip(-10) }, enabled = enabled && canSeek) {
            Icon(painterResource(R.drawable.ic_replay_10), contentDescription = stringResource(R.string.back_10_seconds), Modifier.size(28.dp))
        }
        FilledIconButton(onClick = onPlayPause, enabled = enabled, modifier = Modifier.size(80.dp)) {
            Icon(
                painterResource(if (session.isPaused) R.drawable.ic_play else R.drawable.ic_pause),
                contentDescription = if (session.isPaused) stringResource(R.string.play) else stringResource(R.string.pause),
                modifier = Modifier.size(36.dp),
            )
        }
        IconButton(onClick = { onSkip(30) }, enabled = enabled && canSeek) {
            Icon(painterResource(R.drawable.ic_forward_30), contentDescription = stringResource(R.string.forward_30_seconds), Modifier.size(28.dp))
        }
        IconButton(onClick = onNext, enabled = enabled && session.hasNext) {
            Icon(painterResource(R.drawable.ic_skip_next), contentDescription = stringResource(R.string.next), Modifier.size(30.dp))
        }
    }
}

@Composable
internal fun VolumeControl(
    volume: Int?,
    isMuted: Boolean,
    showSlider: Boolean,
    showMute: Boolean,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = onToggleMute, enabled = showMute) {
            Icon(
                painterResource(if (isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_up),
                contentDescription = if (isMuted) stringResource(R.string.unmute) else stringResource(R.string.mute),
            )
        }
        if (showSlider) {
            CommitSlider(
                value = (volume ?: 0) / 100f,
                enabled = true,
                description = stringResource(R.string.volume),
                onCommit = { onVolumeChange((it * 100).roundToInt()) },
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
        }
    }
}

private enum class TrackKind { Audio, Subtitles }

/** Shows the time left while a timer runs. */
@Composable
private fun SleepTimerButton(timer: SleepTimer.Mode?, enabled: Boolean, onClick: () -> Unit) {
    val label = when (timer) {
        is SleepTimer.Mode.At -> stringResource(R.string.sleep_timer_remaining, formatTicks(timer.remainingMillis() * 10_000L))
        is SleepTimer.Mode.EndOfItem -> stringResource(R.string.sleep_timer_end_of_item)
        null -> stringResource(R.string.sleep_timer)
    }
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        Icon(painterResource(R.drawable.ic_bedtime), contentDescription = null, Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 8.dp))
    }
    if (timer != null) {
        FilledTonalButton(onClick = onClick, enabled = enabled, content = content)
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, content = content)
    }
}

@Composable
private fun SleepTimerDialog(
    nowPlaying: NowPlaying,
    isSet: Boolean,
    onMinutes: (Int) -> Unit,
    onEndOfItem: () -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sleep_timer_title)) },
        text = {
            LazyColumn {
                items(SLEEP_TIMER_MINUTES) { minutes ->
                    ListItem(modifier = Modifier.clickable { onMinutes(minutes) }) {
                        Text(stringResource(R.string.sleep_timer_minutes, minutes))
                    }
                }
                // Live TV has no end to wait for.
                if (!nowPlaying.isLive) {
                    item {
                        ListItem(modifier = Modifier.clickable(onClick = onEndOfItem)) {
                            Text(
                                stringResource(
                                    when (nowPlaying.mediaType) {
                                        PlayableMediaType.Audio -> R.string.sleep_timer_end_of_track
                                        else -> if (nowPlaying.subtitle?.contains(EPISODE_MARK) == true) {
                                            R.string.sleep_timer_end_of_episode
                                        } else {
                                            R.string.sleep_timer_end_of_movie
                                        }
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isSet) TextButton(onClick = onCancelTimer) { Text(stringResource(R.string.sleep_timer_off)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private val SLEEP_TIMER_MINUTES = listOf(15, 30, 45, 60, 90)

/** Episodes' subtitles read "Series · S1E2". */
private val EPISODE_MARK = Regex("S\\d+E\\d+")

@Composable
private fun TrackDialog(
    title: String,
    tracks: List<MediaTrack>,
    selected: Int?,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn {
                items(tracks, key = { it.index }) { track ->
                    ListItem(
                        modifier = Modifier.clickable { onPick(track.index) },
                        leadingContent = { RadioButton(selected = track.index == selected, onClick = null) },
                    ) {
                        Text(track.title)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun MoveDialog(
    targets: List<RemoteSession>,
    onPick: (RemoteSession) -> Unit,
    onPickPhone: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.move_playback_to)) },
        text = {
                LazyColumn {
                    // The phone itself can take over, where the edition plays on the phone.
                    if (onPickPhone != null) item {
                        ListItem(
                            modifier = Modifier.clickable(onClick = onPickPhone),
                            leadingContent = { Icon(painterResource(R.drawable.ic_phone), contentDescription = null) },
                            supportingContent = { Text(stringResource(R.string.this_phone_hint)) },
                        ) {
                            Text(stringResource(R.string.this_phone))
                        }
                    }
                    if (targets.isEmpty() && onPickPhone == null) item {
                        Text(stringResource(R.string.move_no_targets), style = MaterialTheme.typography.bodyMedium)
                    }
                    items(targets, key = { it.sessionId }) { target ->
                        ListItem(
                            modifier = Modifier.clickable { onPick(target) },
                            leadingContent = { Icon(painterResource(R.drawable.ic_tv), contentDescription = null) },
                            supportingContent = {
                                val playing = target.nowPlaying
                                Text(if (playing != null) stringResource(R.string.devices_playing, playing.title) else target.client.orEmpty())
                            },
                        ) {
                            Text(target.deviceName)
                        }
                    }
                }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Whether the device is a TV the TV remote can drive. Its app's name says so for TV apps (Jellyfin's
 * "Android TV", Emby's "AndroidTv" and "Emby for Samsung"); a TV running a phone app ("Emby for
 * Android" on a Google TV) gives itself away by the device's name ("Living Room TV", "SHIELD").
 */
internal val RemoteSession.looksLikeTvBox: Boolean
    get() {
        val app = client.orEmpty().lowercase().replace(" ", "")
        if (TV_APP_NAMES.any { it in app }) return true
        val device = deviceName.lowercase()
        val words = device.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        return "tv" in words || TV_DEVICE_NAMES.any { it in device.replace(" ", "") }
    }

/** Words in a device's name that mean a TV or a TV box. */
private val TV_DEVICE_NAMES = listOf("googletv", "androidtv", "firetv", "firestick", "shield", "chromecast", "onn.", "streamer", "bravia")

private val TV_APP_NAMES = listOf("androidtv", "googletv", "firetv", "samsung", "tizen")
