package dev.jellyremote.ui.login

import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jellyremote.data.auth.AuthRepository
import dev.jellyremote.data.server.MediaServer
import dev.jellyremote.ui.navigation.LoginRoute
import dev.jellyremote.util.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jellyremote.R

data class LoginUiState(
    val serverName: String,
    val serverAddress: String,
    val username: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
) {
    val canSubmit: Boolean get() = username.isNotBlank() && !isLoading
}

@HiltViewModel
class LoginViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<LoginRoute>()

    private val _uiState = MutableStateFlow(
        LoginUiState(serverName = route.serverName, serverAddress = route.serverAddress),
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    /** Held as TextFieldState because secure text fields only accept state, not value/onValueChange. */
    val password = TextFieldState()

    fun onUsernameChange(value: String) = _uiState.update { it.copy(username = value, error = null) }

    /** On success the app's auth state flips to signed in, which navigates away from this screen. */
    fun login() {
        val state = _uiState.value
        if (!state.canSubmit) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val server = MediaServer(id = null, name = state.serverName, address = state.serverAddress)
            authRepository.login(server, state.username.trim(), password.text.toString())
                .onFailure { e ->
                    Log.w(TAG, "Login to ${state.serverAddress} failed", e)
                    _uiState.update { it.copy(error = e.userMessage(context)) }
                }
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    private companion object {
        const val TAG = "LoginViewModel"
    }
}
