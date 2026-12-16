package dev.jellyremote.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jellyremote.R
import dev.jellyremote.data.library.MediaItem
import dev.jellyremote.data.library.MediaKind
import dev.jellyremote.data.library.PlayableMediaType
import dev.jellyremote.data.remote.PlaybackTarget
import dev.jellyremote.util.formatRuntime
import dev.jellyremote.util.formatTicks
import androidx.compose.ui.res.stringResource

@Composable
fun PosterImage(
    url: String?,
    aspectRatio: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .aspectRatio(aspectRatio)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                painterResource(R.drawable.ic_library),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A poster with a title under it, for grids and carousels. */
@Composable
fun MediaCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
) {
    Column(
        modifier = modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        PosterImage(item.imageUrl, item.imageAspectRatio, Modifier.fillMaxWidth())
        item.resumeProgress?.let { progress ->
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        Text(
            item.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        item.subtitle?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A list row with a small thumbnail, for episodes, tracks and search results. */
@Composable
fun MediaRow(
    item: MediaItem,
    onClick: () -> Unit,
    showKind: Boolean = false,
    leadingNumber: Boolean = false,
) {
    val details = buildList {
        if (showKind) add(item.kind.label)
        item.subtitle?.let(::add)
        item.runtimeTicks?.let { add(if (item.kind == MediaKind.Track) formatTicks(it) else formatRuntime(it)) }
    }.joinToString(" · ")
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            if (leadingNumber && item.indexNumber != null) {
                Text(
                    "${item.indexNumber}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.width(32.dp),
                )
            } else {
                PosterImage(
                    item.imageUrl,
                    item.imageAspectRatio,
                    Modifier.size(width = if (item.imageAspectRatio > 1f) 96.dp else 48.dp, height = 54.dp),
                )
            }
        },
        supportingContent = if (details.isNotEmpty()) {
            { Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else {
            null
        },
        trailingContent = item.resumeProgress?.let { progress ->
            { LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(40.dp)) }
        },
    ) {
        val title = if (item.kind == MediaKind.Episode && item.indexNumber != null && !showKind) {
            "${item.indexNumber}. ${item.name}"
        } else {
            item.name
        }
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

val MediaKind.label: String
    @Composable get() = when (this) {
        MediaKind.Movie -> stringResource(R.string.kind_movie)
        MediaKind.Series -> stringResource(R.string.kind_series)
        MediaKind.Season -> stringResource(R.string.kind_season)
        MediaKind.Episode -> stringResource(R.string.kind_episode)
        MediaKind.Album -> stringResource(R.string.kind_album)
        MediaKind.Track -> stringResource(R.string.kind_track)
        MediaKind.Video -> stringResource(R.string.kind_video)
        MediaKind.Collection -> stringResource(R.string.kind_collection)
        MediaKind.Folder -> stringResource(R.string.kind_folder)
        MediaKind.Other -> stringResource(R.string.kind_other)
    }

/** "Plays on Living Room TV", or why playing won't work, with a way to fix it. */
@Composable
fun TargetBanner(
    target: PlaybackTarget?,
    onChooseDevice: () -> Unit,
    modifier: Modifier = Modifier,
    mediaType: PlayableMediaType? = null,
) {
    val (text, isProblem) = when (target) {
        null -> return
        PlaybackTarget.NoneSelected -> stringResource(R.string.target_none_selected) to true
        is PlaybackTarget.Offline -> stringResource(R.string.error_device_offline) to true
        is PlaybackTarget.Online -> {
            val session = target.session
            when {
                session.playableMediaTypes.isEmpty() ->
                    stringResource(R.string.target_no_play_commands, session.deviceName) to true
                mediaType != null && !session.canPlay(mediaType) ->
                    stringResource(
                        if (mediaType == PlayableMediaType.Audio) R.string.target_cant_play_music else R.string.target_cant_play_video,
                        session.deviceName,
                    ) to true
                else -> stringResource(R.string.target_plays_on, session.deviceName) to false
            }
        }
    }
    if (!isProblem) {
        // Where things will play: a plain row, not a box.
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_tv), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 12.dp),
            )
            TextButton(onClick = onChooseDevice) { Text(stringResource(R.string.change)) }
        }
        return
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onChooseDevice, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(R.string.choose_device))
            }
        }
    }
}
