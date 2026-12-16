package dev.jellyremote.ui.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jellyremote.data.auth.AuthRepository
import dev.jellyremote.data.auth.AuthState
import dev.jellyremote.data.remote.RemoteControlRepository
import dev.jellyremote.data.remote.RemoteSession
import dev.jellyremote.util.pollingTicks
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext

data class DevicesUiState(
    val isLoading: Boolean = true,
    val devices: List<RemoteSession> = emptyList(),
    val selectedDeviceId: String? = null,
    val error: String? = null,
    val serverName: String? = null,
    val userName: String? = null,
)

@HiltViewModel
class DevicesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val remoteControl: RemoteControlRepository,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val refreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val sessions = pollingTicks(POLL_INTERVAL_MS, refreshRequests)
        .map { remoteControl.getControllableSessions() }
        // Keep showing the last good list if a poll fails.
        .runningFold(DevicesUiState()) { previous, result ->
            result.fold(
                onSuccess = { previous.copy(isLoading = false, devices = it, error = null) },
                onFailure = { previous.copy(isLoading = false, error = it.userMessage(context)) },
            )
        }

    val uiState: StateFlow<DevicesUiState> = combine(
        sessions,
        remoteControl.selectedDeviceId,
        authRepository.authState,
    ) { state, selectedId, auth ->
        val login = (auth as? AuthState.LoggedIn)?.login
        state.copy(selectedDeviceId = selectedId, serverName = login?.serverName, userName = login?.userName)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DevicesUiState())

    fun refresh() {
        refreshRequests.tryEmit(Unit)
    }

    fun select(device: RemoteSession) {
        viewModelScope.launch { remoteControl.selectDevice(device.deviceId) }
    }

    fun signOut() {
        viewModelScope.launch { authRepository.logout() }
    }

    private companion object {
        const val POLL_INTERVAL_MS = 5_000L
    }
}
