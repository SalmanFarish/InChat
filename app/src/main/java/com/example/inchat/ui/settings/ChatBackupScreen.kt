package com.example.inchat.ui.settings

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.backup.AutoChatBackupWorker
import com.example.inchat.data.backup.BackupPreferences
import com.example.inchat.data.backup.BackupSchedule
import com.example.inchat.data.backup.ChatBackupManager
import com.example.inchat.data.backup.DriveAuthOutcome
import com.example.inchat.data.backup.DriveBackupFile
import com.example.inchat.data.backup.GoogleDriveAuthHelper
import com.example.inchat.data.backup.InvalidBackupPinException
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.inChatOutlinedTextFieldColors
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PendingDriveOperation {
    BACKUP,
    RESTORE_INSPECT,
    DELETE,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatBackupScreen(
    uid: String,
    onBackClick: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backupState by BackupPreferences.state.collectAsState()

    var localMessageCount by remember { mutableIntStateOf(0) }
    var busyStep by remember { mutableStateOf<String?>(null) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var pendingOperation by remember { mutableStateOf<PendingDriveOperation?>(null) }
    var pendingScheduleOnBackup by remember { mutableStateOf<BackupSchedule?>(null) }
    var dialogAccessToken by remember { mutableStateOf<String?>(null) }

    var remoteBackupForRestore by remember { mutableStateOf<DriveBackupFile?>(null) }
    var cachedLegacyBackupBytes by remember { mutableStateOf<ByteArray?>(null) }
    var showRestorePinDialog by remember { mutableStateOf(false) }
    var restorePinInput by remember { mutableStateOf("") }
    var restorePinVisible by remember { mutableStateOf(false) }
    var restorePinError by remember { mutableStateOf<String?>(null) }

    var showDeleteBackupDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uid) {
        BackupPreferences.load(context, uid)
        localMessageCount = withContext(Dispatchers.IO) {
            LocalChatDatabase.getInstance(context.applicationContext)
                .messageDao()
                .countSettledMessages(uid)
        }
    }

    fun runBackupUpload(token: String) {
        scope.launch {
            busyStep = "Preparing keys and messages…"
            errorMessage = null
            statusNotice = null
            try {
                pendingScheduleOnBackup?.let { schedule ->
                    BackupPreferences.setSchedule(context, uid, schedule)
                    AutoChatBackupWorker.syncSchedule(context, uid, schedule)
                    pendingScheduleOnBackup = null
                }
                val summary = ChatBackupManager.createAndUploadBackup(
                    context = context,
                    uid = uid,
                    accessToken = token,
                    onStep = { step -> busyStep = step },
                )
                statusNotice = "Backed up ${summary.messageCount} messages (${formatBackupBytes(summary.sizeBytes)})."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                errorMessage = e.message ?: "Backup failed. Please try again."
            } finally {
                pendingScheduleOnBackup = null
                dialogAccessToken = null
                busyStep = null
            }
        }
    }

    fun runRestore(pin: String, token: String) {
        scope.launch {
            busyStep = if (cachedLegacyBackupBytes != null) "Decrypting backup…" else "Downloading backup…"
            errorMessage = null
            statusNotice = null
            var keepTokenForLegacyPin = false
            try {
                val summary = ChatBackupManager.restoreFromDrive(
                    context = context,
                    uid = uid,
                    pin = pin,
                    accessToken = token,
                    preDownloadedBytes = cachedLegacyBackupBytes,
                    remoteFileHint = remoteBackupForRestore,
                    onStep = { step -> busyStep = step },
                )
                cachedLegacyBackupBytes = null
                localMessageCount = withContext(Dispatchers.IO) {
                    LocalChatDatabase.getInstance(context.applicationContext)
                        .messageDao()
                        .countSettledMessages(uid)
                }
                statusNotice = "Restored ${summary.messageCount} messages and ${summary.groupKeyCount} group keys."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: InvalidBackupPinException) {
                keepTokenForLegacyPin = true
                cachedLegacyBackupBytes = e.cachedEncryptedBytes ?: cachedLegacyBackupBytes
                dialogAccessToken = token
                restorePinError = if (pin.isBlank()) null else e.message
                showRestorePinDialog = true
            } catch (e: Exception) {
                cachedLegacyBackupBytes = null
                errorMessage = e.message ?: "Could not restore backup."
            } finally {
                if (!keepTokenForLegacyPin) {
                    dialogAccessToken = null
                }
                busyStep = null
            }
        }
    }

    fun executeWithAccessToken(token: String, operation: PendingDriveOperation) {
        when (operation) {
            PendingDriveOperation.BACKUP -> {
                runBackupUpload(token)
            }
            PendingDriveOperation.RESTORE_INSPECT -> {
                scope.launch {
                    busyStep = "Checking Google Drive…"
                    errorMessage = null
                    statusNotice = null
                    try {
                        val file = ChatBackupManager.inspectDriveBackup(uid, token)
                        if (file == null) {
                            dialogAccessToken = null
                            errorMessage = "No InChat backup found in your Google Drive."
                        } else {
                            remoteBackupForRestore = file
                            restorePinInput = ""
                            restorePinError = null
                            busyStep = null
                            runRestore(pin = "", token = token)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        dialogAccessToken = null
                        errorMessage = e.message ?: "Could not check Google Drive."
                    } finally {
                        if (busyStep == "Checking Google Drive…") {
                            busyStep = null
                        }
                    }
                }
            }
            PendingDriveOperation.DELETE -> {
                dialogAccessToken = token
                showDeleteBackupDialog = true
            }
        }
    }

    val driveAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val op = pendingOperation
        pendingOperation = null
        if (result.resultCode == Activity.RESULT_OK) {
            val token = GoogleDriveAuthHelper.extractAccessToken(context, result.data)
            if (!token.isNullOrBlank() && op != null) {
                executeWithAccessToken(token, op)
            } else {
                pendingScheduleOnBackup = null
                errorMessage = "Google Drive did not return permission."
            }
        } else {
            pendingScheduleOnBackup = null
            errorMessage = "Google Drive permission was cancelled."
        }
    }

    fun startDriveOperation(operation: PendingDriveOperation) {
        if (busyStep != null) return
        errorMessage = null
        statusNotice = null
        dialogAccessToken = null
        scope.launch {
            busyStep = "Connecting to Google Drive…"
            try {
                when (val outcome = GoogleDriveAuthHelper.authorize(context)) {
                    is DriveAuthOutcome.Authorized -> {
                        busyStep = null
                        executeWithAccessToken(outcome.accessToken, operation)
                    }
                    is DriveAuthOutcome.NeedsResolution -> {
                        busyStep = null
                        pendingOperation = operation
                        driveAuthLauncher.launch(
                            IntentSenderRequest.Builder(outcome.intentSender).build()
                        )
                    }
                    is DriveAuthOutcome.Failed -> {
                        busyStep = null
                        pendingScheduleOnBackup = null
                        errorMessage = outcome.message
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                busyStep = null
                pendingScheduleOnBackup = null
                errorMessage = e.message ?: "Could not connect to Google Drive."
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Chat backup",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(
                        onClick = onBackClick,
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Hero status card
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (backupState.lastBackupAtMillis > 0L) {
                                        Icons.Outlined.CloudDone
                                    } else {
                                        Icons.Outlined.CloudUpload
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Google Drive backup",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Encrypted backup stored privately in your Google Drive",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        val hasBackup = backupState.lastBackupAtMillis > 0L
                        val isBackedUpRecently = hasBackup &&
                            (System.currentTimeMillis() - backupState.lastBackupAtMillis) < 24L * 60L * 60L * 1000L
                        val newMessagesSinceBackup = if (hasBackup) {
                            (localMessageCount - backupState.lastBackupMessageCount).coerceAtLeast(0)
                        } else {
                            0
                        }
                        val isBackupUpToDate = isBackedUpRecently && newMessagesSinceBackup == 0

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            tonalElevation = 0.dp,
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                val lastText = if (hasBackup) {
                                    formatBackupTimestamp(backupState.lastBackupAtMillis)
                                } else {
                                    "No backup yet"
                                }
                                Text(
                                    text = if (isBackupUpToDate) {
                                        "Backup is up to date · $lastText"
                                    } else {
                                        "Last backup: $lastText"
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = if (isBackupUpToDate) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                Text(
                                    text = when {
                                        isBackupUpToDate && backupState.lastBackupSizeBytes > 0L ->
                                            "Already backed up recently · All $localMessageCount messages saved (${formatBackupBytes(backupState.lastBackupSizeBytes)})"
                                        isBackupUpToDate ->
                                            "Already backed up recently · All $localMessageCount messages saved"
                                        hasBackup && newMessagesSinceBackup > 0 && backupState.lastBackupSizeBytes > 0L ->
                                            "$localMessageCount messages on device ($newMessagesSinceBackup new) · Last upload ${formatBackupBytes(backupState.lastBackupSizeBytes)}"
                                        backupState.lastBackupSizeBytes > 0L ->
                                            "$localMessageCount messages on device · Last upload ${formatBackupBytes(backupState.lastBackupSizeBytes)}"
                                        else ->
                                            "$localMessageCount messages on device ready to back up"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = busyStep != null,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            Column(modifier = Modifier.padding(top = 14.dp)) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    strokeCap = StrokeCap.Round,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = busyStep.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        val backgroundError = backupState.lastBackupError
                        val displayedNotice = errorMessage ?: statusNotice ?: backgroundError
                        val isErrorNotice = errorMessage != null ||
                            (statusNotice == null && !backgroundError.isNullOrBlank())
                        AnimatedVisibility(
                            visible = !displayedNotice.isNullOrBlank(),
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            Text(
                                text = displayedNotice.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isErrorNotice) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }

                        Spacer(Modifier.height(16.dp))

                        if (isBackupUpToDate) {
                            OutlinedButton(
                                onClick = {
                                    errorMessage = null
                                    statusNotice = "Your backup is already done (${formatBackupTimestamp(backupState.lastBackupAtMillis)})."
                                },
                                enabled = busyStep == null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CloudDone,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Already backed up",
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            TextButton(
                                onClick = { startDriveOperation(PendingDriveOperation.BACKUP) },
                                enabled = busyStep == null,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .padding(top = 4.dp),
                            ) {
                                Text(
                                    text = "Back up again",
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        } else {
                            Button(
                                onClick = { startDriveOperation(PendingDriveOperation.BACKUP) },
                                enabled = busyStep == null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CloudUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Back up now",
                                    fontFamily = GoogleSansFlex,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            // Automatic backup schedule
            item {
                Text(
                    text = "Automatic backup",
                    modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = GoogleSansFlex,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Back up over Wi-Fi",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Saves your encryption keys and message history automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BackupSchedule.entries.forEach { option ->
                                val selected = backupState.schedule == option
                                val bgColor by animateColorAsState(
                                    targetValue = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    label = "backupScheduleBg_${option.name}",
                                )
                                val fgColor by animateColorAsState(
                                    targetValue = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    label = "backupScheduleFg_${option.name}",
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(bgColor)
                                        .clickable(enabled = busyStep == null) {
                                            if (option != BackupSchedule.OFF && backupState.lastBackupAtMillis == 0L) {
                                                pendingScheduleOnBackup = option
                                                startDriveOperation(PendingDriveOperation.BACKUP)
                                            } else {
                                                pendingScheduleOnBackup = null
                                                BackupPreferences.setSchedule(context, uid, option)
                                                AutoChatBackupWorker.syncSchedule(context, uid, option)
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = GoogleSansFlex,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = fgColor,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Restore & Delete
            item {
                Text(
                    text = "Restore & manage",
                    modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = GoogleSansFlex,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = busyStep == null) {
                                    startDriveOperation(PendingDriveOperation.RESTORE_INSPECT)
                                }
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Restore from Google Drive",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Recover your encryption key and older messages.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = busyStep == null) {
                                    startDriveOperation(PendingDriveOperation.DELETE)
                                }
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Delete Google Drive backup",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    text = "Removes the encrypted backup stored in your Drive.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRestorePinDialog) {
        val remote = remoteBackupForRestore
        val details = if (remote != null) {
            "Backup from ${formatBackupTimestamp(remote.modifiedTimeMillis)} (${formatBackupBytes(remote.sizeBytes)}). Enter your backup PIN to restore."
        } else {
            "Enter your backup PIN to restore your encryption key and messages."
        }
        InChatActionDialog(
            title = "Restore backup",
            description = details,
            titleIcon = Icons.Outlined.CloudDownload,
            confirmLabel = "Restore",
            confirmIcon = Icons.Outlined.CloudDownload,
            confirmDestructive = false,
            onConfirm = {
                val trimmed = restorePinInput.trim()
                val token = dialogAccessToken
                when {
                    trimmed.isBlank() -> restorePinError = "Enter your backup PIN."
                    token.isNullOrBlank() -> restorePinError = "Google Drive session expired."
                    else -> {
                        showRestorePinDialog = false
                        dialogAccessToken = null
                        runRestore(trimmed, token)
                    }
                }
            },
            onDismiss = {
                showRestorePinDialog = false
                dialogAccessToken = null
                cachedLegacyBackupBytes = null
            },
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        colors = inChatOutlinedTextFieldColors(),
                        value = restorePinInput,
                        onValueChange = {
                            restorePinInput = it
                            restorePinError = null
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Backup PIN") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                val trimmed = restorePinInput.trim()
                                val token = dialogAccessToken
                                when {
                                    trimmed.isBlank() -> restorePinError = "Enter your backup PIN."
                                    token.isNullOrBlank() -> restorePinError = "Google Drive session expired."
                                    else -> {
                                        showRestorePinDialog = false
                                        dialogAccessToken = null
                                        runRestore(trimmed, token)
                                    }
                                }
                            },
                        ),
                        visualTransformation = if (restorePinVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { restorePinVisible = !restorePinVisible },
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    imageVector = if (restorePinVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = null,
                                )
                            }
                        },
                    )
                    restorePinError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
        )
    }

    if (showDeleteBackupDialog) {
        InChatActionDialog(
            title = "Delete Drive backup?",
            description = "This permanently deletes your encrypted backup from Google Drive. Messages on this phone will stay.",
            titleIcon = Icons.Outlined.DeleteOutline,
            confirmLabel = "Delete",
            confirmIcon = Icons.Outlined.DeleteOutline,
            onConfirm = {
                val token = dialogAccessToken
                showDeleteBackupDialog = false
                dialogAccessToken = null
                if (!token.isNullOrBlank()) {
                    scope.launch {
                        busyStep = "Deleting backup from Google Drive…"
                        errorMessage = null
                        statusNotice = null
                        try {
                            ChatBackupManager.deleteDriveBackup(context, uid, token)
                            BackupPreferences.setSchedule(context, uid, BackupSchedule.OFF)
                            AutoChatBackupWorker.syncSchedule(context, uid, BackupSchedule.OFF)
                            statusNotice = "Google Drive backup deleted."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            errorMessage = e.message ?: "Could not delete backup."
                        } finally {
                            busyStep = null
                        }
                    }
                }
            },
            onDismiss = {
                showDeleteBackupDialog = false
                dialogAccessToken = null
            },
        )
    }
}

private fun formatBackupTimestamp(millis: Long): String {
    if (millis <= 0L) return "Unknown date"
    val formatter = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault())
    return formatter.format(Date(millis))
}

private fun formatBackupBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    return String.format(Locale.US, "%.1f MB", kb / 1024.0)
}
