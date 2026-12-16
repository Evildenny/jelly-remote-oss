package dev.jellyremote.ui.devices

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jellyremote.R
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.ui.common.CenteredMessage
import dev.jellyremote.ui.common.ErrorBanner
import dev.jellyremote.ui.common.VersionFooter
import dev.jellyremote.edition.LocalEdition
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    onDeviceChosen: (RemoteSession) -> Unit,
    onBrowse: () -> Unit,
    viewModel: DevicesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val extras = LocalEdition.current.rememberDevicesExtras(
        devices = state.devices,
        isLoading = state.isLoading,
        showMessage = { message -> scope.launch { snackbarHostState.showSnackbar(message) } },
        refresh = viewModel::refresh,
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.devices_title))
                        val subtitle = listOfNotNull(state.userName, state.serverName).joinToString(" @ ")
                        if (subtitle.isNotEmpty()) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onBrowse) {
                        Icon(painterResource(R.drawable.ic_library), contentDescription = stringResource(R.string.browse_library))
                    }
                    IconButton(onClick = viewModel::refresh) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.refresh))
                    }
                    TextButton(onClick = viewModel::signOut) { Text(stringResource(R.string.sign_out)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorBanner(it, Modifier.padding(16.dp)) }

            if (!state.isLoading && state.devices.isEmpty() && !extras.hasItems) {
                CenteredMessage(
                    title = stringResource(R.string.devices_none_title),
                    body = stringResource(R.string.devices_none_body),
                    action = { OutlinedButton(onClick = viewModel::refresh) { Text(stringResource(R.string.refresh)) } },
                )
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(state.devices, key = { it.sessionId }) { device ->
                        DeviceRow(
                            device = device,
                            isSelected = device.deviceId == state.selectedDeviceId,
                            onClick = {
                                viewModel.select(device)
                                onDeviceChosen(device)
                            },
                        )
                    }
                    with(extras) { items() }
                    item { VersionFooter() }
                }
            }
        }
    }
}

@Composable
internal fun DeviceRow(device: RemoteSession, isSelected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (isSelected) colors.primaryContainer.copy(alpha = 0.45f) else colors.surface,
        border = if (isSelected) BorderStroke(1.dp, colors.primary.copy(alpha = 0.6f)) else null,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            DeviceBadge(device, isSelected)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(
                    device.deviceName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(device.client, device.userName).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                device.nowPlaying?.let { item ->
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (device.isPaused) colors.onSurfaceVariant else colors.secondary),
                        )
                        Text(
                            stringResource(if (device.isPaused) R.string.devices_paused else R.string.devices_playing, item.title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (device.isPaused) colors.onSurfaceVariant else colors.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
            if (isSelected) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = stringResource(R.string.device_selected),
                    tint = colors.primary,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

/** What's playing on the device, or an icon for the kind of device it is. */
@Composable
private fun DeviceBadge(device: RemoteSession, isSelected: Boolean) {
    val colors = MaterialTheme.colorScheme
    val artwork = device.nowPlaying?.takeUnless { it.isLive }?.imageUrl
    Box(
        Modifier
            .size(52.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(if (isSelected) colors.primaryContainer else colors.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (artwork != null) {
            AsyncImage(model = artwork, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                painterResource(deviceIcon(device.client)),
                contentDescription = null,
                tint = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}

/** A TV for TV apps, a globe for browsers, a phone for phone and tablet apps. */
internal fun deviceIcon(client: String?): Int {
    val name = client.orEmpty().lowercase()
    return when {
        listOf("tv", "fire", "roku", "kodi", "tizen", "webos", "samsung", "infuse").any { it in name } -> R.drawable.ic_tv
        "web" in name || "browser" in name -> R.drawable.ic_web
        listOf("android", "ios", "iphone", "ipad", "mobile", "findroid", "swiftfin", "streamyfin").any { it in name } -> R.drawable.ic_phone
        else -> R.drawable.ic_tv
    }
}
