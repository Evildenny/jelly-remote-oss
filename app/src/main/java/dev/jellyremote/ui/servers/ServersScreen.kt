package dev.jellyremote.ui.servers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jellyremote.R
import dev.jellyremote.data.server.MediaServer
import dev.jellyremote.ui.common.ErrorBanner
import dev.jellyremote.ui.common.VersionFooter
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(
    onServerChosen: (MediaServer) -> Unit,
    viewModel: ServersViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.serverChosen.collect { onServerChosen(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.servers_title)) },
                actions = {
                    if (state.isScanning) {
                        CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = viewModel::scan) {
                            Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.servers_scan_again))
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
        ) {
            item { SectionHeader(stringResource(R.string.servers_on_network)) }

            if (state.discovered.isEmpty()) {
                item {
                    Text(
                        text = if (state.isScanning) {
                            stringResource(R.string.servers_looking)
                        } else {
                            stringResource(R.string.servers_none_found)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            items(state.discovered, key = { it.id ?: it.address }) { server ->
                ListItem(
                    supportingContent = { Text(server.address) },
                    leadingContent = { Icon(painterResource(R.drawable.ic_tv), contentDescription = null) },
                    modifier = Modifier.clickable { viewModel.chooseServer(server) },
                ) {
                    Text(server.name)
                }
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
                SectionHeader(stringResource(R.string.servers_enter_address))
                ManualAddressForm(
                    address = state.manualAddress,
                    isResolving = state.isResolving,
                    error = state.error,
                    onAddressChange = viewModel::onManualAddressChange,
                    onConnect = viewModel::connectToManualAddress,
                )
            }
            item { VersionFooter(Modifier.padding(top = 16.dp)) }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun ManualAddressForm(
    address: String,
    isResolving: Boolean,
    error: String?,
    onAddressChange: (String) -> Unit,
    onConnect: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = address,
            onValueChange = onAddressChange,
            label = { Text(stringResource(R.string.servers_address)) },
            placeholder = { Text("192.168.1.20:8096") },
            singleLine = true,
            enabled = !isResolving,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onConnect() }),
            modifier = Modifier.fillMaxWidth(),
        )
        if (error != null) ErrorBanner(error)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onConnect, enabled = address.isNotBlank() && !isResolving) {
                Text(stringResource(R.string.connect))
            }
            if (isResolving) {
                CircularProgressIndicator(modifier = Modifier.padding(start = 16.dp).size(24.dp), strokeWidth = 2.dp)
            }
        }
    }
}
