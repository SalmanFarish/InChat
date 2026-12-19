package com.example.inchat.ui.settings

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.inchat.data.backup.BackupPreferences
import com.example.inchat.data.backup.ChatBackupManager
import com.example.inchat.data.backup.DriveAuthExpiredException
import com.example.inchat.data.backup.DriveAuthOutcome
import com.example.inchat.data.backup.DriveBackupFile
import com.example.inchat.data.backup.GoogleDriveAuthHelper
import com.example.inchat.data.backup.InvalidBackupPinException
import com.example.inchat.ui.components.inChatOutlinedTextFieldColors
import com.example.inchat.ui.theme.GoogleSansFlex
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RestoreBackupPromptSheet(
    uid: String,
    onDismiss: () -> Unit,
    onRestoreComplete: () -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val currentUser = remember(uid) { FirebaseAuth.getInstance().currentUser }
    val accountEmail = remember(currentUser) {
        currentUser?.email?.trim()?.takeIf { it.isNotBlank() }
    }
    val isBrandNewAccount = remember(currentUser) {
        val createdAt = currentUser?.metadata?.creationTimestamp ?: 0L
        createdAt > 0L && (System.currentTimeMillis() - createdAt) < 10 * 60 * 1000L
    }

    LaunchedEffect(isBrandNewAccount, uid) {
        if (isBrandNewAccount) {
            BackupPreferences.markRestorePromptDismissed(context, uid)
            onDismiss()
        }
    }
    if (isBrandNewAccount) return

    var busyStep by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var accessToken by remember { mutableStateOf<String?>(null) }
    var remoteBackup by remember { mutableStateOf<DriveBackupFile?>(null) }
    var cachedLegacyBackupBytes by remember { mutableStateOf<ByteArray?>(null) }
    var requiresLegacyPin by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinVisible by remember { mutableStateOf(false) }

    fun runRestore(token: String, pin: String) {
        scope.launch {
            busyStep = if (cachedLegacyBackupBytes != null) "Decrypting backup…" else "Downloading backup…"
            errorMessage = null
            try {
                ChatBackupManager.restoreFromDrive(
                    context = context,
                    uid = uid,
                    pin = pin,
                    accessToken = token,
                    preDownloadedBytes = cachedLegacyBackupBytes,
                    remoteFileHint = remoteBackup,
                    onStep = { step -> busyStep = step },
                )
                cachedLegacyBackupBytes = null
                onRestoreComplete()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: InvalidBackupPinException) {
                cachedLegacyBackupBytes = e.cachedEncryptedBytes ?: cachedLegacyBackupBytes
                requiresLegacyPin = true
                errorMessage = if (pin.isBlank()) null else e.message
            } catch (e: DriveAuthExpiredException) {
                accessToken = null
                remoteBackup = null
                cachedLegacyBackupBytes = null
                requiresLegacyPin = false
                errorMessage = e.message ?: "Google Drive session expired. Please reconnect."
            } catch (e: Exception) {
                cachedLegacyBackupBytes = null
                errorMessage = e.message ?: "Could not restore backup."
            } finally {
                busyStep = null
            }
        }
    }

    fun checkDriveForBackup(token: String) {
        accessToken = token
        scope.launch {
            busyStep = "Checking Google Drive for a backup…"
            errorMessage = null
            try {
                val found = ChatBackupManager.inspectDriveBackup(uid, token)
                if (found == null) {
                    errorMessage = "No InChat backup was found in this Google Drive account. Tap Restore again to try a different account."
                } else {
                    remoteBackup = found
                    busyStep = null
                    runRestore(token = token, pin = "")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                accessToken = null
                errorMessage = e.message ?: "Could not check Google Drive."
            } finally {
                if (busyStep == "Checking Google Drive for a backup…") {
                    busyStep = null
                }
            }
        }
    }

    val authLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val token = GoogleDriveAuthHelper.extractAccessToken(context, result.data)
            if (!token.isNullOrBlank()) {
                checkDriveForBackup(token)
            } else {
                errorMessage = "Google Drive did not grant access."
            }
        } else {
            errorMessage = "Google Drive connection was cancelled."
        }
    }

    fun connectDrive() {
        if (busyStep != null) return
        accessToken = null
        scope.launch {
            busyStep = "Connecting to Google Drive…"
            errorMessage = null
            try {
                when (val outcome = GoogleDriveAuthHelper.authorize(context)) {
                    is DriveAuthOutcome.Authorized -> {
                        busyStep = null
                        checkDriveForBackup(outcome.accessToken)
                    }
                    is DriveAuthOutcome.NeedsResolution -> {
                        busyStep = null
                        authLauncher.launch(
                            IntentSenderRequest.Builder(outcome.intentSender).build()
                        )
                    }
                    is DriveAuthOutcome.Failed -> {
                        busyStep = null
                        errorMessage = outcome.message
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                busyStep = null
                errorMessage = e.message ?: "Could not connect to Google Drive."
            }
        }
    }

    fun submitLegacyPinRestore() {
        val token = accessToken ?: return
        val pin = pinInput.trim()
        if (pin.isBlank()) {
            errorMessage = "Enter your backup PIN."
            return
        }
        runRestore(token = token, pin = pin)
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (busyStep == null) {
                BackupPreferences.markRestorePromptDismissed(context, uid)
                onDismiss()
            }
        },
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Restore your chat history?",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (accountEmail != null) {
                            "Choose the Google account you used to back up InChat (signed in as $accountEmail)."
                        } else {
                            "Choose the Google account you used to back up InChat."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            remoteBackup?.let { backup ->
                val dateText = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault())
                    .format(Date(backup.modifiedTimeMillis))
                Text(
                    text = "Found backup from $dateText",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (requiresLegacyPin) {
                    OutlinedTextField(
                        colors = inChatOutlinedTextFieldColors(),
                        value = pinInput,
                        onValueChange = {
                            pinInput = it
                            errorMessage = null
                        },
                        singleLine = true,
                        enabled = busyStep == null,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Enter backup PIN") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                if (busyStep == null) {
                                    submitLegacyPinRestore()
                                }
                            },
                        ),
                        visualTransformation = if (pinVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { pinVisible = !pinVisible },
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    imageVector = if (pinVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = null,
                                )
                            }
                        },
                    )
                }
            }

            busyStep?.let { step ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        strokeCap = StrokeCap.Round,
                    )
                    Text(
                        text = step,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = {
                    if (requiresLegacyPin && remoteBackup != null) {
                        submitLegacyPinRestore()
                    } else {
                        connectDrive()
                    }
                },
                enabled = busyStep == null,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(
                    text = if (requiresLegacyPin && remoteBackup != null) {
                        "Decrypt & restore"
                    } else {
                        "Restore from Google Drive"
                    },
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            OutlinedButton(
                onClick = {
                    BackupPreferences.markRestorePromptDismissed(context, uid)
                    onDismiss()
                },
                enabled = busyStep == null,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                Text(
                    text = "Skip for now",
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
