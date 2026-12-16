package dev.jellyremote.ui.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jellyremote.data.server.MediaServer
import dev.jellyremote.data.server.ServerRepository
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R

data class ServersUiState(
    val discovered: List<MediaServer> = emptyList(),
    val isScanning: Boolean = false,
    val manualAddress: String = "",
    val isResolving: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class ServersViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val serverRepository: ServerRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ServersUiState())
    val uiState: StateFlow<ServersUiState> = _uiState.asStateFlow()

    private val _serverChosen = Channel<MediaServer>(Channel.BUFFERED)
    /** One-shot: the user picked a server and should continue to login. */
    val serverChosen: Flow<MediaServer> = _serverChosen.receiveAsFlow()

    private var scanJob: Job? = null

    init {
        scan()
    }

    fun scan() {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, discovered = emptyList()) }
            try {
                serverRepository.discoverLocalServers()
                    .catch { /* No usable network interface etc.: just show nothing found. */ }
                    .collect { server ->
                        _uiState.update { state ->
                            val known = state.discovered.any { it.id == server.id || it.address == server.address }
                            if (known) state else state.copy(discovered = state.discovered + server)
                        }
                    }
            } finally {
                _uiState.update { it.copy(isScanning = false) }
            }
        }
    }

    fun onManualAddressChange(value: String) {
        _uiState.update { it.copy(manualAddress = value, error = null) }
    }

    fun connectToManualAddress() {
        val input = _uiState.value.manualAddress.trim()
        if (input.isEmpty() || _uiState.value.isResolving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isResolving = true, error = null) }
            serverRepository.resolveAddress(input)
                .onSuccess { _serverChosen.send(it) }
                .onFailure { e -> _uiState.update { it.copy(error = e.userMessage(context)) } }
            _uiState.update { it.copy(isResolving = false) }
        }
    }

    fun chooseServer(server: MediaServer) {
        viewModelScope.launch { _serverChosen.send(server) }
    }
}
