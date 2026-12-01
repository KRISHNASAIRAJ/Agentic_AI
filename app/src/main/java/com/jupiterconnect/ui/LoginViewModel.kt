package com.jupiterconnect.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jupiterconnect.auth.AuthRepository
import com.jupiterconnect.auth.AuthResult
import com.jupiterconnect.auth.SupabaseAuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    val signedIn: Boolean = false,
    /** Incremented on every failed submit so the screen can shake once. */
    val shake: Int = 0,
)

class LoginViewModel(
    private val auth: AuthRepository = SupabaseAuthRepository(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun onEmailChange(value: String) {
        _uiState.value = _uiState.value.copy(email = value, emailError = null, error = null)
    }

    fun onPasswordChange(value: String) {
        _uiState.value = _uiState.value.copy(password = value, passwordError = null, error = null)
    }

    fun submit() {
        val current = _uiState.value
        if (current.isLoading) return
        val emailError = when {
            current.email.isBlank() -> "Email is required"
            !EMAIL_REGEX.matches(current.email.trim()) -> "Enter a valid email address"
            else -> null
        }
        val passwordError = if (current.password.isEmpty()) "Password is required" else null
        if (emailError != null || passwordError != null) {
            _uiState.value = current.copy(
                emailError = emailError,
                passwordError = passwordError,
                shake = current.shake + 1,
            )
            return
        }
        _uiState.value = current.copy(isLoading = true, error = null)
        viewModelScope.launch {
            when (val result = auth.signIn(current.email, current.password)) {
                AuthResult.Success ->
                    _uiState.value = _uiState.value.copy(isLoading = false, signedIn = true)
                is AuthResult.Failure -> _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = friendly(result.message),
                    shake = _uiState.value.shake + 1,
                )
            }
        }
    }

    private fun friendly(message: String): String = when {
        message.contains("network", true) ->
            "No internet connection. Check your connection and try again."
        message.contains("invalid", true) || message.contains("credential", true) ||
            message.contains("password", true) || message.contains("unauthorized", true) ->
            "Wrong email or password. Please try again."
        message.contains("confirm", true) || message.contains("verify", true) ->
            "Please verify your email before signing in."
        else -> message
    }

    companion object {
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }
}
