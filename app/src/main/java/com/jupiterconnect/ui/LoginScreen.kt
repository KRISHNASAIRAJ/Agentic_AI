package com.jupiterconnect.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

private val Background = Color(0xFF000000)
private val Card = Color(0xFF121216)
private val Brand = Color(0xFFEB0028)
private val White = Color(0xFFFFFFFF)
private val Grey = Color(0xFF8A8A8A)
private val Border = Color(0xFF3A3A3A)

/** Scooter line art reused from the splash, drawn small in brand red. */
@Composable
private fun ScooterMark() {
    Canvas(Modifier.size(76.dp, 46.dp)) {
        val s = 0.30f
        translate(size.width / 2f - 11f * s, size.height - 6f) {
            drawScooter(s, s, 0f, speedAlpha = 0f, alpha = 1f)
        }
    }
}

@Composable
private fun LoginField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    leading: androidx.compose.ui.graphics.vector.ImageVector,
    error: String?,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    passwordVisible: Boolean = false,
    onTogglePassword: () -> Unit = {},
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: () -> Unit = {},
    focusRequester: FocusRequester? = null,
) {
    val fieldModifier = if (focusRequester != null) modifier.focusRequester(focusRequester) else modifier
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = Grey, fontSize = 13.sp) },
        leadingIcon = { Icon(leading, label, tint = if (error != null) Brand else Grey) },
        trailingIcon = if (password) {
            {
                IconButton(onClick = onTogglePassword) {
                    Icon(
                        if (passwordVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        if (passwordVisible) "Hide password" else "Show password",
                        tint = Grey,
                    )
                }
            }
        } else null,
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        visualTransformation = if (password && !passwordVisible)
            PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onNext = if (imeAction == ImeAction.Next) ({ onImeAction() }) else null,
            onDone = if (imeAction == ImeAction.Done) ({ onImeAction() }) else null,
        ),
        isError = error != null,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Card,
            unfocusedContainerColor = Card,
            disabledContainerColor = Card,
            errorContainerColor = Card,
            focusedBorderColor = Brand,
            unfocusedBorderColor = Border,
            errorBorderColor = Brand,
            focusedTextColor = White,
            unfocusedTextColor = White,
            cursorColor = Brand,
            focusedLeadingIconColor = Grey,
            unfocusedLeadingIconColor = Grey,
            focusedTrailingIconColor = Grey,
            unfocusedTrailingIconColor = Grey,
        ),
        modifier = fieldModifier.fillMaxWidth(),
    )
    if (error != null) {
        Text(error, color = Brand, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp))
    }
}

@Composable
private fun LoginContent(
    state: LoginUiState,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onForgotPassword: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val passwordFocus = remember { FocusRequester() }
    var passwordVisible by remember { mutableStateOf(false) }

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val reduced = rememberReducedMotion()
    val introMs = if (reduced) 1 else 400
    val shown = entered || reduced
    val logoAlpha by animateFloatAsState(if (shown) 1f else 0f, tween(introMs))
    val headingAlpha by animateFloatAsState(
        if (shown) 1f else 0f, tween(introMs, delayMillis = if (reduced) 0 else 80))
    val formAlpha by animateFloatAsState(
        if (shown) 1f else 0f, tween(introMs, delayMillis = if (reduced) 0 else 160))
    val formOffset by animateDpAsState(
        if (shown) 0.dp else 18.dp, tween(introMs, delayMillis = if (reduced) 0 else 160))
    val formOffsetPx = with(androidx.compose.ui.platform.LocalDensity.current) { formOffset.toPx() }

    val shake = remember { Animatable(0f) }
    LaunchedEffect(state.shake) {
        if (state.shake > 0 && !reduced) {
            shake.animateTo(-10f, tween(80))
            shake.animateTo(10f, tween(80))
            shake.animateTo(-6f, tween(80))
            shake.animateTo(0f, tween(80))
        }
    }

    Box(Modifier.fillMaxSize().background(Background)) {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberPersistentScrollState())
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer { alpha = logoAlpha }) {
                ScooterMark()
                Spacer(Modifier.height(10.dp))
                Text("JUPITER CONNECT", color = White, fontSize = 20.sp,
                    fontWeight = FontWeight.Medium, letterSpacing = 4.sp)
                Text("JUPITER 125 · SMARTXONNECT", color = Grey, fontSize = 11.sp,
                    letterSpacing = 2.sp)
            }
            Spacer(Modifier.height(36.dp))
            Column(
                Modifier.fillMaxWidth()
                    .graphicsLayer {
                        alpha = formAlpha
                        translationY = formOffsetPx
                        translationX = shake.value
                    },
            ) {
                Column(modifier = Modifier.graphicsLayer { alpha = headingAlpha }) {
                    Text("Welcome back", color = White, fontSize = 28.sp,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("Sign in to connect your scooter", color = Grey, fontSize = 14.sp)
                }
                Spacer(Modifier.height(24.dp))
                LoginField(
                    value = state.email,
                    onValueChange = onEmailChange,
                    label = "Email",
                    leading = Icons.Rounded.Email,
                    error = state.emailError,
                    keyboardType = KeyboardType.Email,
                    focusRequester = remember { FocusRequester() },
                    onImeAction = { passwordFocus.requestFocus() },
                )
                Spacer(Modifier.height(12.dp))
                LoginField(
                    value = state.password,
                    onValueChange = onPasswordChange,
                    label = "Password",
                    leading = Icons.Rounded.Lock,
                    error = state.passwordError,
                    password = true,
                    passwordVisible = passwordVisible,
                    onTogglePassword = { passwordVisible = !passwordVisible },
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                    onImeAction = { focusManager.clearFocus(); onSubmit() },
                    focusRequester = passwordFocus,
                )
                Spacer(Modifier.height(8.dp))
                // 48dp touch target around the text-sized visual label.
                Box(
                    Modifier.align(Alignment.End).heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { onForgotPassword() }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Forgot password?",
                        color = Brand,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (state.error != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(state.error, color = Brand, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSubmit()
                    },
                    enabled = !state.isLoading,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Brand,
                        disabledContainerColor = Brand.copy(alpha = 0.5f),
                        contentColor = White,
                    ),
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(color = White, strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(if (state.isLoading) "Signing in..." else "Sign in", fontSize = 16.sp)
                }
            }
        }
    }
}

/** Simple sign-in screen: no reveal animation, no social or sign-up options. */
@Composable
fun LoginScreen(
    onSuccess: () -> Unit,
    viewModel: LoginViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(state.signedIn) {
        if (state.signedIn) onSuccess()
    }
    LoginContent(
        state = state,
        onEmailChange = viewModel::onEmailChange,
        onPasswordChange = viewModel::onPasswordChange,
        onSubmit = viewModel::submit,
        onForgotPassword = { /* handled on the web account page */ },
    )
}

@Preview(showBackground = true, name = "Login default")
@Composable
private fun PreviewLoginDefault() {
    LoginContent(
        state = LoginUiState(),
        onEmailChange = {}, onPasswordChange = {}, onSubmit = {}, onForgotPassword = {},
    )
}

@Preview(showBackground = true, name = "Login error")
@Composable
private fun PreviewLoginError() {
    LoginContent(
        state = LoginUiState(
            email = "rider@example.com",
            password = "secret",
            emailError = "Enter a valid email address",
            error = "Wrong email or password. Please try again.",
            shake = 1,
        ),
        onEmailChange = {}, onPasswordChange = {}, onSubmit = {}, onForgotPassword = {},
    )
}

@Preview(showBackground = true, name = "Login loading")
@Composable
private fun PreviewLoginLoading() {
    LoginContent(
        state = LoginUiState(
            email = "rider@example.com", password = "secret", isLoading = true,
        ),
        onEmailChange = {}, onPasswordChange = {}, onSubmit = {}, onForgotPassword = {},
    )
}
