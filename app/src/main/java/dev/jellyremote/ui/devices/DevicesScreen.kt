package dev.jellyremote.ui.devices

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import dev.jellyremote.ui.common.rememberHaptics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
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
                    var showMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.more_options))
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sign_out)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_logout), contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    viewModel.signOut()
                                },
                            )
                        }
                    }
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
    val haptics = rememberHaptics()
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (isSelected) colors.primaryContainer else Color.Transparent)
            .clickable {
                haptics.select()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
            DeviceBadge(device, isSelected)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(
                    device.deviceName,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(device.client, device.userName).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                device.nowPlaying?.let { item ->
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painterResource(if (device.isPaused) R.drawable.ic_pause else R.drawable.ic_equalizer),
                            contentDescription = null,
                            tint = if (device.isPaused) colors.onSurfaceVariant else colors.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            stringResource(if (device.isPaused) R.string.devices_paused else R.string.devices_playing, item.title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp),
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

/** What's playing on the device, or an icon for the kind of device it is. */
@Composable
private fun DeviceBadge(device: RemoteSession, isSelected: Boolean) {
    val colors = MaterialTheme.colorScheme
    val artwork = device.nowPlaying?.takeUnless { it.isLive }?.imageUrl
    Box(
        Modifier
            .size(52.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(colors.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (artwork != null) {
            AsyncImage(model = artwork, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                painterResource(deviceIcon(device.client)),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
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
