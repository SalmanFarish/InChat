package com.example.inchat.ui.auth

import com.example.inchat.ui.components.inChatOutlinedTextFieldColors

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import com.example.inchat.ui.components.InChatLoadingIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private enum class AuthMode {
    Login,
    Register
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoginScreen(
    authViewModel: AuthViewModel,
    onForgotPasswordClick: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    var mode by rememberSaveable { mutableStateOf(AuthMode.Login) }
    var emailInput by remember { mutableStateOf("") }
    var usernameInput by remember { mutableStateOf("") }
    var usernameInvalidHint by remember { mutableStateOf<String?>(null) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(usernameInvalidHint) {
        if (usernameInvalidHint != null) {
            delay(2_200L)
            usernameInvalidHint = null
        }
    }

    fun clearMessages() {
        errorMessage = null
    }

    fun submitAuth() {
        if (isLoading) return
        focusManager.clearFocus()
        keyboardController?.hide()
        if (emailInput.isBlank() || passwordInput.isBlank()) {
            errorMessage = if (mode == AuthMode.Login) {
                "Enter your email or username and password."
            } else {
                "Enter your email address and password."
            }
            return
        }

        if (
            mode == AuthMode.Register &&
            usernameInput.isBlank()
        ) {
            errorMessage = "Choose a username."
            return
        }

        isLoading = true
        errorMessage = null

        if (mode == AuthMode.Login) {
            authViewModel.login(
                rawEmail = emailInput,
                password = passwordInput
            ) { error ->
                isLoading = false
                errorMessage = error
            }
        } else {
            authViewModel.register(
                rawEmail = emailInput,
                rawUsername = usernameInput,
                password = passwordInput
            ) { error ->
                isLoading = false
                errorMessage = error
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp)
                .padding(top = 32.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = when (mode) {
                        AuthMode.Login -> "Sign in to InChat"
                        AuthMode.Register -> "Create account"
                    },
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 29.sp,
                        lineHeight = 35.sp
                    ),
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Spacer(Modifier.height(8.dp))

                Text(
                    text = when (mode) {
                        AuthMode.Login ->
                            "Sign in to continue your conversations."
                        AuthMode.Register ->
                            "Enter a valid email address, username, and password to create your account."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(24.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(24.dp)
                    ),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        colors = inChatOutlinedTextFieldColors(),
                        value = emailInput,
                        onValueChange = {
                            emailInput = it
                            clearMessages()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !isLoading,
                        label = {
                            Text(
                                if (mode == AuthMode.Login) "Email or username" else "Email address"
                            )
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) },
                        ),
                        shape = RoundedCornerShape(14.dp)
                    )

                    if (mode == AuthMode.Register) {
                        OutlinedTextField(
                            colors = inChatOutlinedTextFieldColors(),
                            value = usernameInput,
                            onValueChange = { raw ->
                                val stripped = raw.removePrefix("@").lowercase(Locale.ROOT)
                                val hasInvalid = stripped.any {
                                    it !in 'a'..'z' && it !in '0'..'9' && it != '_' && it != '.'
                                }
                                if (hasInvalid) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    usernameInvalidHint = if (stripped.contains(' ')) {
                                        "No spaces in usernames"
                                    } else {
                                        "Only letters, numbers, _ and . are allowed"
                                    }
                                } else {
                                    usernameInvalidHint = null
                                }
                                usernameInput = stripped
                                    .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '.' }
                                    .take(20)
                                errorMessage = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !isLoading,
                            isError = usernameInvalidHint != null,
                            label = { Text("Choose a username") },
                            supportingText = {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = when {
                                            usernameInvalidHint != null -> usernameInvalidHint.orEmpty()
                                            usernameInput.length in 1..2 -> "At least 3 characters"
                                            else -> "3–20 characters: a–z, 0–9, _ or ."
                                        },
                                        modifier = Modifier.weight(1f),
                                        color = if (usernameInvalidHint != null) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Text(
                                        text = "${usernameInput.length}/20",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Next,
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) },
                            ),
                            shape = RoundedCornerShape(14.dp)
                        )
                    }

                        OutlinedTextField(
                            colors = inChatOutlinedTextFieldColors(),
                            value = passwordInput,
                            onValueChange = {
                                passwordInput = it
                                errorMessage = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !isLoading,
                            label = { Text("Password") },
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        passwordVisible = !passwordVisible
                                    },
                                    enabled = !isLoading,
                                    shapes = IconButtonDefaults.shapes(),
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) {
                                            Icons.Outlined.VisibilityOff
                                        } else {
                                            Icons.Outlined.Visibility
                                        },
                                        contentDescription = if (passwordVisible) {
                                            "Hide password"
                                        } else {
                                            "Show password"
                                        },
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { submitAuth() },
                            ),
                            shape = RoundedCornerShape(14.dp)
                        )

                        if (mode == AuthMode.Login) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = {
                                        clearMessages()
                                        passwordInput = ""
                                        passwordVisible = false
                                        onForgotPasswordClick(emailInput.trim())
                                    },
                                    enabled = !isLoading
                                ) {
                                    Text(
                                        text = "Forgot password?",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }

                    if (errorMessage != null) {
                        Text(
                            text = errorMessage.orEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Start
                        )
                    }

                    Button(
                        onClick = { submitAuth() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        enabled = !isLoading,
                        shapes = ButtonDefaults.shapes()
                    ) {
                        if (isLoading) {
                            InChatLoadingIndicator(
                                size = 21.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(
                                text = when (mode) {
                                    AuthMode.Login -> "Log in"
                                    AuthMode.Register -> "Create account"
                                },
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(21.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )

                    Text(
                        text = "OR",
                        modifier = Modifier.padding(horizontal = 14.dp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = GoogleSansFlex,
                            letterSpacing = 1.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                }

                Spacer(Modifier.height(17.dp))

                OutlinedButton(
                    onClick = {
                        if (!isLoading) {
                            isLoading = true
                            errorMessage = null

                            coroutineScope.launch {
                                try {
                                    val idToken = GoogleSignInHelper.getIdToken(context)
                                    authViewModel.signInWithGoogle(idToken) { error ->
                                        isLoading = false
                                        errorMessage = error
                                    }
                                } catch (e: Exception) {
                                    isLoading = false
                                    val message = e.message
                                        ?: "Google sign-in failed. Please try again."

                                    errorMessage = if (
                                        message.contains("cancel", ignoreCase = true)
                                    ) {
                                        "Google sign-in was cancelled."
                                    } else {
                                        message
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    enabled = !isLoading,
                    shapes = ButtonDefaults.shapes(),
                    border = BorderStroke(
                        width = 0.9.dp,
                        color = MaterialTheme.colorScheme.outline
                    )
                ) {
                    Text(
                        text = "Continue with Google",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (mode == AuthMode.Login) {
                    Spacer(Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = {
                            if (!isLoading) {
                                isLoading = true
                                errorMessage = null
                                coroutineScope.launch {
                                    try {
                                        val customToken = PasskeyHelper.signInWithPasskey(context)
                                        authViewModel.signInWithPasskeyCustomToken(customToken) { error ->
                                            isLoading = false
                                            errorMessage = error
                                        }
                                    } catch (e: Exception) {
                                        isLoading = false
                                        errorMessage = e.message ?: "Passkey sign-in failed. Please try again."
                                    }
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        enabled = !isLoading,
                        shapes = ButtonDefaults.shapes(),
                        border = BorderStroke(
                            width = 0.9.dp,
                            color = MaterialTheme.colorScheme.outline
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Key,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Sign in with passkey",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(Modifier.height(13.dp))

                TextButton(
                    onClick = {
                        mode = if (mode == AuthMode.Login) {
                            AuthMode.Register
                        } else {
                            AuthMode.Login
                        }
                        clearMessages()
                        passwordInput = ""
                        passwordVisible = false
                    },
                    enabled = !isLoading
                ) {
                    Text(
                        text = if (mode == AuthMode.Login) {
                            "New to InChat? Create an account"
                        } else {
                            "Already have an account? Sign in"
                        },
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
        }
    }
}
