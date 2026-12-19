package com.example.inchat.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.data.repository.UsernameChangeCooldownException
import com.example.inchat.data.repository.UsernameChangeRateLimitStatus
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private sealed interface UsernameAvailabilityState {
    data object Unchanged : UsernameAvailabilityState
    data object Checking : UsernameAvailabilityState
    data object Available : UsernameAvailabilityState
    data object Taken : UsernameAvailabilityState
    data class Invalid(val message: String) : UsernameAvailabilityState
    data class Error(val message: String) : UsernameAvailabilityState
}

private fun formatCooldownRemaining(remainingMs: Long): String {
    val totalMinutes = ((remainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
    val days = totalMinutes / (24L * 60L)
    val hours = (totalMinutes % (24L * 60L)) / 60L
    val minutes = totalMinutes % 60L
    return when {
        days > 0L && hours > 0L -> "${days}d ${hours}h"
        days > 0L -> "${days}d"
        hours > 0L -> "${hours}h"
        else -> "${minutes}m"
    }
}

@Composable
private fun editProfileFieldColors(): TextFieldColors {
    return TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        errorContainerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f),
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
        cursorColor = MaterialTheme.colorScheme.primary,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditProfileScreen(
    username: String,
    uid: String,
    currentDisplayName: String,
    currentBio: String,
    onBackClick: () -> Unit,
    onProfileSaved: (String, String, String) -> Unit,
    onProfilePhotoClick: () -> Unit = {},
) {
    val repository = remember { UserRepository() }
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val profilePhoto by remember(uid) {
        repository.observeUserPhoto(uid)
    }.collectAsState(initial = repository.getCachedPhotoForUser(uid))

    val currentUsernameKey = remember(username) {
        username.trim().lowercase(Locale.ROOT)
    }
    var usernameInput by remember {
        mutableStateOf(currentUsernameKey)
    }
    var displayName by remember {
        mutableStateOf(currentDisplayName)
    }
    var bio by remember {
        mutableStateOf(currentBio)
    }
    var hasEditedUsername by remember { mutableStateOf(false) }
    var hasEditedName by remember { mutableStateOf(false) }
    var hasEditedBio by remember { mutableStateOf(false) }
    var rateLimitStatus by remember(uid) {
        mutableStateOf<UsernameChangeRateLimitStatus?>(null)
    }
    var usernameAvailability by remember {
        mutableStateOf<UsernameAvailabilityState>(UsernameAvailabilityState.Unchanged)
    }
    var saving by remember { mutableStateOf(false) }
    var showUsernameConfirmDialog by remember { mutableStateOf(false) }
    var showDiscardChangesDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(currentUsernameKey) {
        if (!hasEditedUsername) {
            usernameInput = currentUsernameKey
        }
    }
    LaunchedEffect(currentDisplayName) {
        if (!hasEditedName) {
            displayName = currentDisplayName
        }
    }
    LaunchedEffect(currentBio) {
        if (!hasEditedBio) {
            bio = currentBio
        }
    }
    LaunchedEffect(uid) {
        if (uid.isNotBlank()) {
            rateLimitStatus = repository.getUsernameChangeRateLimitStatus(uid)
        }
    }

    val cleanUsername = usernameInput.trim().lowercase(Locale.ROOT)
    val usernameChanged = cleanUsername != currentUsernameKey
    val usernameRegex = remember { Regex("^[a-z0-9_.]{3,20}$") }
    val isUsernameValidFormat = usernameRegex.matches(cleanUsername)
    val canChangeUsername = rateLimitStatus?.canChange != false

    LaunchedEffect(cleanUsername, currentUsernameKey, canChangeUsername) {
        if (!canChangeUsername || cleanUsername == currentUsernameKey) {
            usernameAvailability = UsernameAvailabilityState.Unchanged
            return@LaunchedEffect
        }
        if (!usernameRegex.matches(cleanUsername)) {
            usernameAvailability = UsernameAvailabilityState.Invalid(
                "3–20 characters · letters, numbers, _ or ."
            )
            return@LaunchedEffect
        }
        usernameAvailability = UsernameAvailabilityState.Checking
        delay(350)
        usernameAvailability = try {
            if (repository.isUsernameAvailable(cleanUsername)) {
                UsernameAvailabilityState.Available
            } else {
                UsernameAvailabilityState.Taken
            }
        } catch (_: Exception) {
            UsernameAvailabilityState.Error("Could not check availability right now.")
        }
    }

    val cleanName = displayName.trim()
    val cleanBio = bio.trim()
    val previewUsername = cleanUsername.ifBlank { currentUsernameKey }
    val hasChanges = usernameChanged ||
        cleanName != currentDisplayName.trim() ||
        cleanBio != currentBio.trim()

    BackHandler(enabled = hasChanges && !saving) {
        showDiscardChangesDialog = true
    }

    val canSave = !saving &&
        hasChanges &&
        cleanName.length <= 30 &&
        cleanBio.length <= 160 &&
        (
            !usernameChanged ||
                (
                    canChangeUsername &&
                        isUsernameValidFormat &&
                        usernameAvailability is UsernameAvailabilityState.Available
                    )
            )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Edit profile",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(
                        onClick = {
                            if (!saving) {
                                if (hasChanges) {
                                    showDiscardChangesDialog = true
                                } else {
                                    onBackClick()
                                }
                            }
                        },
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 10.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Live identity preview hero card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InChatProfileAvatar(
                        profilePhotoUrl = profilePhoto,
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !saving, onClick = onProfilePhotoClick),
                        iconSize = 30.dp,
                        contentDescription = "Change profile photo",
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = cleanName.ifBlank { "@$previewUsername" },
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = GoogleSansFlex,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 20.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "@$previewUsername",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = GoogleSansFlex,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (cleanBio.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = cleanBio,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    FilledTonalIconButton(
                        onClick = onProfilePhotoClick,
                        enabled = !saving,
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(44.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = "Change profile photo",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Handle card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val isUsernameError = usernameChanged && (
                        usernameAvailability is UsernameAvailabilityState.Invalid ||
                            usernameAvailability is UsernameAvailabilityState.Taken
                        )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Username",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = GoogleSansFlex,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val remainingCount = rateLimitStatus?.remainingChangesInWindow
                        if (remainingCount != null) {
                            Text(
                                text = "$remainingCount of ${UserRepository.USERNAME_CHANGE_MAX_PER_WINDOW} changes left",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = GoogleSansFlex,
                                ),
                                color = if (remainingCount > 0) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                        }
                    }
                    TextField(
                        colors = editProfileFieldColors(),
                        value = usernameInput,
                        onValueChange = { raw ->
                            val normalized = raw
                                .removePrefix("@")
                                .lowercase(Locale.ROOT)
                            if (normalized.length <= 20) {
                                hasEditedUsername = true
                                usernameInput = normalized
                                errorMessage = null
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isUsernameError) {
                                    Modifier.border(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.error,
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                        singleLine = true,
                        prefix = { Text("@") },
                        placeholder = { Text("username") },
                        isError = isUsernameError,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Next,
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) }
                        ),
                        trailingIcon = {
                            if (usernameChanged && canChangeUsername) {
                                when (usernameAvailability) {
                                    UsernameAvailabilityState.Checking -> {
                                        InChatLoadingIndicator(
                                            size = 18.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    UsernameAvailabilityState.Available -> {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = "Available",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    UsernameAvailabilityState.Taken,
                                    is UsernameAvailabilityState.Invalid -> {
                                        Icon(
                                            imageVector = Icons.Rounded.ErrorOutline,
                                            contentDescription = "Unavailable",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    UsernameAvailabilityState.Unchanged,
                                    is UsernameAvailabilityState.Error -> Unit
                                }
                            }
                        },
                        supportingText = {
                            val currentLimit = rateLimitStatus
                            val message = when {
                                currentLimit != null && !currentLimit.canChange ->
                                    "You can change your username again in ${formatCooldownRemaining(currentLimit.remainingMs)} (2 changes per 7 days)."
                                !usernameChanged && currentLimit != null && currentLimit.remainingChangesInWindow == 1 ->
                                    "1 username change remaining (resets in ${formatCooldownRemaining(currentLimit.remainingMs)})."
                                !usernameChanged ->
                                    "Up to 2 username changes every 7 days."
                                usernameAvailability is UsernameAvailabilityState.Checking ->
                                    "Checking availability…"
                                usernameAvailability is UsernameAvailabilityState.Available ->
                                    "@$cleanUsername is available"
                                usernameAvailability is UsernameAvailabilityState.Taken ->
                                    "@$cleanUsername is already taken"
                                usernameAvailability is UsernameAvailabilityState.Invalid ->
                                    (usernameAvailability as UsernameAvailabilityState.Invalid).message
                                usernameAvailability is UsernameAvailabilityState.Error ->
                                    (usernameAvailability as UsernameAvailabilityState.Error).message
                                else -> "3–20 characters · letters, numbers, _ or ."
                            }
                            Text(text = message)
                        },
                        shape = RoundedCornerShape(16.dp),
                        enabled = !saving && canChangeUsername,
                    )
                }
            }

            // Public details card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Display name",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextField(
                        colors = editProfileFieldColors(),
                        value = displayName,
                        onValueChange = {
                            if (it.length <= 30) {
                                hasEditedName = true
                                displayName = it
                                errorMessage = null
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("Your name") },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next,
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) }
                        ),
                        supportingText = {
                            Text(
                                text = "${displayName.length}/30",
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.End,
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        enabled = !saving,
                    )

                    Text(
                        text = "Bio",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextField(
                        colors = editProfileFieldColors(),
                        value = bio,
                        onValueChange = {
                            if (it.length <= 160) {
                                hasEditedBio = true
                                bio = it
                                errorMessage = null
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp),
                        placeholder = { Text("Add a short bio") },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                        ),
                        supportingText = {
                            Text(
                                text = "${bio.length}/160",
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.End,
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        enabled = !saving,
                        maxLines = 5,
                    )
                }
            }

            if (errorMessage != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            fun commitSave() {
                saving = true
                errorMessage = null
                coroutineScope.launch {
                    if (usernameChanged) {
                        repository.updateUsernameAndProfile(
                            uid = uid,
                            newUsername = cleanUsername,
                            displayName = cleanName,
                            bio = cleanBio,
                        ).onSuccess { savedUsername ->
                            saving = false
                            onProfileSaved(savedUsername, cleanName, cleanBio)
                        }.onFailure { error ->
                            saving = false
                            if (error is UsernameChangeCooldownException) {
                                rateLimitStatus = UsernameChangeRateLimitStatus(
                                    canChange = false,
                                    remainingChangesInWindow = 0,
                                    nextChangeAtMs = null,
                                    remainingMs = error.remainingMs,
                                )
                            }
                            errorMessage = error.message ?: "Could not save your profile."
                        }
                    } else {
                        repository.updateProfile(
                            uid = uid,
                            displayName = cleanName,
                            bio = cleanBio,
                        ).onSuccess {
                            saving = false
                            onProfileSaved(currentUsernameKey, cleanName, cleanBio)
                        }.onFailure { error ->
                            saving = false
                            errorMessage = error.message ?: "Could not save your profile."
                        }
                    }
                }
            }

            Button(
                onClick = {
                    if (cleanName.length > 30) {
                        errorMessage = "Your name can be up to 30 characters."
                        return@Button
                    }
                    if (cleanBio.length > 160) {
                        errorMessage = "Your bio can be up to 160 characters."
                        return@Button
                    }
                    if (uid.isBlank()) {
                        errorMessage = "Account could not be found."
                        return@Button
                    }

                    if (usernameChanged) {
                        showUsernameConfirmDialog = true
                    } else {
                        commitSave()
                    }
                },
                enabled = canSave,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                if (saving) {
                    InChatLoadingIndicator(
                        size = 22.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = "Save changes",
                        fontFamily = GoogleSansFlex,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (showUsernameConfirmDialog) {
                val remainingChanges = rateLimitStatus?.remainingChangesInWindow ?: UserRepository.USERNAME_CHANGE_MAX_PER_WINDOW
                val limitNote = if (remainingChanges >= 2) {
                    "You will retain 1 additional username change within the current 7-day window in case of a typographical error."
                } else {
                    val cooldownText = formatCooldownRemaining(
                        (rateLimitStatus?.remainingMs ?: UserRepository.USERNAME_CHANGE_COOLDOWN_MS)
                            .coerceAtLeast(60_000L)
                    )
                    "This is your last username change until your 7-day limit resets in $cooldownText."
                }
                InChatActionDialog(
                    title = "Confirm username change",
                    description = "Change your username from @$currentUsernameKey to @$cleanUsername?\n\n$limitNote",
                    confirmLabel = "Confirm",
                    confirmIcon = Icons.Outlined.Check,
                    confirmDestructive = false,
                    cancelLabel = "Review",
                    onConfirm = {
                        showUsernameConfirmDialog = false
                        commitSave()
                    },
                    onDismiss = { if (!saving) showUsernameConfirmDialog = false },
                )
            }

            if (showDiscardChangesDialog) {
                InChatActionDialog(
                    title = "Discard changes?",
                    description = "You have unsaved edits to your profile.",
                    confirmLabel = "Discard",
                    confirmIcon = Icons.Outlined.DeleteOutline,
                    confirmDestructive = true,
                    cancelLabel = "Keep editing",
                    onConfirm = {
                        showDiscardChangesDialog = false
                        onBackClick()
                    },
                    onDismiss = { showDiscardChangesDialog = false },
                )
            }
        }
    }
}
