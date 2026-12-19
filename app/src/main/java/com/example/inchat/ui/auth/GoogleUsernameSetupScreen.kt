package com.example.inchat.ui.auth

import com.example.inchat.ui.components.inChatOutlinedTextFieldColors

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.components.InChatLoadingIndicator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Locale

private enum class UsernameAvailability {
    Idle,
    Checking,
    Available,
    Taken,
    Error
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GoogleUsernameSetupScreen(
    state: AuthUiState.NeedsUsernameSetup,
    authViewModel: AuthViewModel
) {

    val userRepository = remember { UserRepository() }

    var username by remember(state.uid) {
        mutableStateOf(
            state.suggestedUsername
                .lowercase(Locale.ROOT)
                .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '.' }
                .take(20)
        )
    }

    var usernameInvalidHint by remember {
        mutableStateOf<String?>(null)
    }

    var availability by remember {
        mutableStateOf(UsernameAvailability.Idle)
    }

    var errorMessage by remember {
        mutableStateOf<String?>(null)
    }

    var isLoading by remember {
        mutableStateOf(false)
    }

    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(usernameInvalidHint) {
        if (usernameInvalidHint != null) {
            delay(2_200L)
            usernameInvalidHint = null
        }
    }

    LaunchedEffect(username) {
        if (username.length < 3 || !username.matches(Regex("^[a-z0-9_.]{3,20}$"))) {
            availability = UsernameAvailability.Idle
            return@LaunchedEffect
        }
        availability = UsernameAvailability.Checking
        delay(400L)
        availability = try {
            val isFree = userRepository.isUsernameAvailable(username)
            if (isFree) UsernameAvailability.Available else UsernameAvailability.Taken
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            UsernameAvailability.Error
        }
    }

    Surface(
        modifier =
            Modifier.fillMaxSize(),

        color =
            MaterialTheme.colorScheme.background
    ) {

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .imePadding()
                    .verticalScroll(
                        rememberScrollState()
                    )
                    .padding(24.dp),

            verticalArrangement =
                Arrangement.Center,

            horizontalAlignment =
                Alignment.CenterHorizontally
        ) {

            Text(
                text =
                    "Choose your InChat username",

                fontSize =
                    28.sp,

                fontWeight =
                    FontWeight.Normal,

                color =
                    MaterialTheme.colorScheme.onBackground,

                textAlign =
                    TextAlign.Center
            )

            Spacer(
                modifier =
                    Modifier.height(12.dp)
            )

            Text(
                text =
                    "Google account: ${state.email}\nYour username is how other people find you on InChat.",

                style =
                    MaterialTheme.typography.bodyMedium,

                color =
                    MaterialTheme.colorScheme.onSurfaceVariant,

                textAlign =
                    TextAlign.Center
            )

            Spacer(
                modifier =
                    Modifier.height(28.dp)
            )

            OutlinedTextField(
                colors = inChatOutlinedTextFieldColors(),
                value = username,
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
                    username = stripped
                        .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '.' }
                        .take(20)

                    errorMessage = null
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !isLoading,
                isError = usernameInvalidHint != null || availability == UsernameAvailability.Taken,
                label = {
                    Text("InChat username")
                },
                trailingIcon = {
                    when (availability) {
                        UsernameAvailability.Checking -> InChatLoadingIndicator(
                            size = 18.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        UsernameAvailability.Available -> Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = "Username available",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        UsernameAvailability.Taken -> Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = "Username taken",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        else -> Unit
                    }
                },
                supportingText = {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = when {
                                usernameInvalidHint != null -> usernameInvalidHint.orEmpty()
                                username.length in 1..2 -> "At least 3 characters"
                                availability == UsernameAvailability.Available -> "Username is available"
                                availability == UsernameAvailability.Taken -> "That username is already taken"
                                else -> "3–20 characters · a–z, 0–9, _ or ."
                            },
                            modifier = Modifier.weight(1f),
                            color = when {
                                usernameInvalidHint != null || availability == UsernameAvailability.Taken ->
                                    MaterialTheme.colorScheme.error
                                availability == UsernameAvailability.Available ->
                                    MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = "${username.length}/20",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { focusManager.clearFocus() }
                ),
                shape = RoundedCornerShape(14.dp)
            )

            if (errorMessage != null) {

                Spacer(
                    modifier =
                        Modifier.height(8.dp)
                )

                Text(
                    text =
                        errorMessage.orEmpty(),

                    style =
                        MaterialTheme.typography.bodySmall,

                    color =
                        MaterialTheme.colorScheme.error,

                    textAlign =
                        TextAlign.Center
                )
            }

            Spacer(
                modifier =
                    Modifier.height(20.dp)
            )

            Button(
                onClick = {

                    isLoading =
                        true

                    errorMessage =
                        null

                    authViewModel
                        .completeGoogleRegistration(
                            username
                        ) { error ->

                            isLoading =
                                false

                            errorMessage =
                                error
                        }
                },

                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                shapes = ButtonDefaults.shapes(),

                enabled =
                    !isLoading &&
                        username.length >= 3 &&
                        availability != UsernameAvailability.Taken
            ) {

                if (isLoading) {

                    InChatLoadingIndicator(
                        size = 21.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )

                } else {

                    Text(
                        text =
                            "Create InChat profile",

                        fontWeight =
                            FontWeight.Normal
                    )
                }
            }

            Spacer(
                modifier =
                    Modifier.height(8.dp)
            )

            TextButton(
                onClick = {
                    authViewModel
                        .cancelGoogleRegistration()
                },
                shapes = ButtonDefaults.shapes(),
                enabled =
                    !isLoading
            ) {

                Text(
                    "Use a different Google account"
                )
            }
        }
    }
}
