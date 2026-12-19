package com.example.inchat.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.util.Log
import com.example.inchat.crypto.DeviceIdentityRepository
import com.example.inchat.crypto.DeviceIdentityTransferCoordinator
import com.example.inchat.crypto.DeviceKeyDirectoryRepository
import com.example.inchat.crypto.DevicePairingProtocol
import com.example.inchat.crypto.FirebaseDeviceTransferTransport
import com.example.inchat.data.worker.EncryptedOlmDeviceWorkScheduler
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.components.inChatOutlinedTextFieldColors
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

private enum class TransferMode {
    CHOOSE,
    SOURCE_START,
    SOURCE_REQUEST,
    SOURCE_COMPARE,
    SOURCE_WAITING,
    SOURCE_DONE,
    DESTINATION_START,
    DESTINATION_RESPONSE,
    DESTINATION_CONFIRMATION,
    DESTINATION_IMPORTED,
    DESTINATION_DONE,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DeviceTransferScreen(
    uid: String,
    onBackClick: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val identityRepository = remember(context) { DeviceIdentityRepository(context) }
    val directoryRepository = remember { DeviceKeyDirectoryRepository() }
    val coordinator = remember(identityRepository, directoryRepository) {
        DeviceIdentityTransferCoordinator(identityRepository, directoryRepository)
    }
    val transport = remember { FirebaseDeviceTransferTransport() }
    val sourceProtocol = remember(context) { DevicePairingProtocol(context = context) }
    val destinationProtocol = remember(context) { DevicePairingProtocol(context = context) }

    var mode by remember { mutableStateOf(TransferMode.CHOOSE) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var sourceDeviceId by remember { mutableStateOf<String?>(null) }
    var targetDeviceId by remember { mutableStateOf<String?>(null) }
    var transactionId by remember { mutableStateOf<String?>(null) }
    var requestQr by remember { mutableStateOf<String?>(null) }
    var scannedCode by remember { mutableStateOf("") }
    var responseQr by remember { mutableStateOf<String?>(null) }
    var confirmationQr by remember { mutableStateOf<String?>(null) }
    var pairingPreview by remember { mutableStateOf<DevicePairingProtocol.PairingPreview?>(null) }
    var verifiedPairing by remember { mutableStateOf<DevicePairingProtocol.VerifiedPairing?>(null) }

    LaunchedEffect(uid) {
        try {
            val pending = withContext(Dispatchers.IO) {
                check(directoryRepository.authenticatedUserId == uid) {
                    "The signed-in account changed."
                }
                identityRepository.pendingIdentityTransfer()
            }
            if (pending != null && pending.ownerUserId == uid) {
                sourceDeviceId = pending.sourceDeviceId
                targetDeviceId = pending.targetDeviceId
                transactionId = pending.transactionId
                when {
                    pending.retired -> {
                        mode = TransferMode.SOURCE_DONE
                        notice = "This phone's identity was already retired by a completed transfer."
                    }
                    pending.exported -> {
                        mode = TransferMode.SOURCE_WAITING
                        notice = "Recovered a pending source transfer. Check the destination acknowledgement before doing anything else."
                    }
                    else -> {
                        withContext(Dispatchers.IO) {
                            identityRepository.cancelIdentityTransfer()
                        }
                        notice = "An interrupted pairing that had not exported any identity data was safely cancelled. You can start again."
                    }
                }
            } else {
                val recovery = withContext(Dispatchers.IO) {
                    destinationProtocol.pendingDestinationRecovery()
                }
                if (recovery != null && recovery.targetDeviceId == identityRepository.currentDeviceId()) {
                    val imported = recovery.identityImported ||
                        (recovery.importStarted && withContext(Dispatchers.IO) {
                            identityRepository.hasLocalIdentityState()
                        })
                    if (imported && !recovery.identityImported) {
                        withContext(Dispatchers.IO) {
                            destinationProtocol.markDestinationIdentityImported(recovery.transactionId)
                        }
                    }
                    sourceDeviceId = recovery.sourceDeviceId
                    targetDeviceId = recovery.targetDeviceId
                    transactionId = recovery.transactionId
                    requestQr = recovery.request
                    responseQr = recovery.response
                    confirmationQr = recovery.confirmation
                    scannedCode = ""
                    pairingPreview = DevicePairingProtocol.PairingPreview(
                        targetDeviceId = recovery.targetDeviceId,
                        sasCode = recovery.sasCode,
                        expiresAtMillis = recovery.expiresAtMillis,
                    )
                    mode = when {
                        imported -> TransferMode.DESTINATION_IMPORTED
                        recovery.confirmation != null -> TransferMode.DESTINATION_CONFIRMATION
                        else -> TransferMode.DESTINATION_RESPONSE
                    }
                    notice = if (imported) {
                        "Recovered the imported identity. Publish the acknowledgement to finish the transfer."
                    } else {
                        "Recovered the pending pairing. Continue on this phone to complete the transfer."
                    }
                }
            }
        } catch (failure: Exception) {
            error = failure.message ?: "Could not check for a pending device transfer."
        }
    }

    fun scanQr(): String {
        val value = scannedCode.trim()
        require(value.isNotEmpty()) { "Enter the pairing code from your other phone." }
        require(value.length <= 4096) { "Pairing code is too large" }
        return value
    }

    fun runTask(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            notice = null
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "The device transfer could not continue."
            } finally {
                busy = false
            }
        }
    }

    val pairingSessionMustStayOpen = mode == TransferMode.SOURCE_REQUEST ||
        mode == TransferMode.SOURCE_COMPARE ||
        mode == TransferMode.DESTINATION_RESPONSE ||
        mode == TransferMode.DESTINATION_CONFIRMATION ||
        mode == TransferMode.DESTINATION_IMPORTED

    BackHandler(enabled = pairingSessionMustStayOpen) {
        error = "Keep this screen open until the transfer is complete. Cancel only before you confirm the new phone."
    }

    fun resetFlow() {
        transactionId?.let { tx ->
            sourceProtocol.clearEphemeralSession(tx)
            destinationProtocol.clearEphemeralSession(tx)
        }
        requestQr = null
        scannedCode = ""
        responseQr = null
        confirmationQr = null
        pairingPreview = null
        verifiedPairing = null
        sourceDeviceId = null
        targetDeviceId = null
        transactionId = null
        mode = TransferMode.CHOOSE
        error = null
        notice = null
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Transfer to a new phone",
                        fontFamily = GoogleSansFlex,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(
                        onClick = {
                            if (pairingSessionMustStayOpen) {
                                error = "Keep this screen open until pairing and transfer are complete."
                            } else {
                                onBackClick()
                            }
                        },
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Sign in to the same account on both phones and keep them nearby until finished.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (mode) {
                TransferMode.CHOOSE -> {
                    ActionCard(
                        title = "This is the old phone",
                        description = "Generate a pairing code to move your keys to the new phone.",
                        buttonText = "Transfer from this phone",
                        enabled = !busy,
                        onClick = { mode = TransferMode.SOURCE_START },
                    )
                    ActionCard(
                        title = "This is the new phone",
                        description = "Enter the pairing code from your old phone and verify the safety code.",
                        buttonText = "Receive on this phone",
                        enabled = !busy,
                        onClick = { mode = TransferMode.DESTINATION_START },
                    )
                    InfoCard(
                        "Your old phone keeps its keys until the new phone confirms the transfer.",
                    )
                }

                TransferMode.SOURCE_START -> {
                    Text("Start on the old phone", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Your current phone must be listed in your account before you can transfer its identity.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            runTask {
                                check(directoryRepository.authenticatedUserId == uid) {
                                    "The signed-in account changed. Sign in to the same account on both phones."
                                }
                                val bundle = withContext(Dispatchers.IO) {
                                    identityRepository.ensurePublicKeyBundle()
                                }
                                withContext(Dispatchers.IO) {
                                    directoryRepository.publishMyDevice(bundle)
                                    identityRepository.markPublicKeyBundlePublished()
                                }
                                if (directoryRepository.authenticatedUserId == uid) {
                                    runCatching {
                                        EncryptedOlmDeviceWorkScheduler.schedule(
                                            context = context,
                                            ownerUserId = uid,
                                            deviceId = bundle.deviceId,
                                        )
                                    }.onFailure { failure ->
                                        Log.e(
                                            "DeviceTransfer",
                                            "Published source device, but encrypted delivery/push jobs could not be scheduled.",
                                            failure,
                                        )
                                    }
                                }
                                val tx = UUID.randomUUID().toString().replace("-", "")
                                val request = withContext(Dispatchers.IO) {
                                    sourceProtocol.createRequest(bundle.deviceId, tx)
                                }
                                sourceDeviceId = bundle.deviceId
                                transactionId = tx
                                requestQr = request
                                mode = TransferMode.SOURCE_REQUEST
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) InChatLoadingIndicator(size = 18.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Create pairing code")
                    }
                }

                TransferMode.SOURCE_REQUEST -> {
                    StepLabel("1 of 4 · Share this pairing code with the new phone")
                    CodePanel(requireNotNull(requestQr), "Copy this pairing code and paste it on the new phone")
                    Text(
                        "This code contains temporary public pairing information only. It does not contain your identity private keys or the transfer secret.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CodeInputField(scannedCode, { scannedCode = it }, "Paste response code from new phone")
                    OutlinedButton(
                        onClick = { resetFlow() },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Cancel pairing") }
                    OutlinedButton(
                        onClick = {
                            runTask {
                                val scanned = scanQr()
                                val request = requireNotNull(requestQr)
                                val source = requireNotNull(sourceDeviceId)
                                val tx = requireNotNull(transactionId)
                                val preview = withContext(Dispatchers.IO) {
                                    sourceProtocol.inspectResponse(request, scanned, source, tx)
                                }
                                responseQr = scanned
                                pairingPreview = preview
                                targetDeviceId = preview.targetDeviceId
                                mode = TransferMode.SOURCE_COMPARE
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Check the response code from your new phone")
                    }
                }

                TransferMode.SOURCE_COMPARE -> {
                    StepLabel("2 of 4 · Compare the safety code")
                    SasPanel(requireNotNull(pairingPreview).sasCode)
                    Text(
                        "The new phone must display exactly the same six-digit code. If the codes differ, cancel and start again. Never approve a mismatch.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CodeInputField(scannedCode, { scannedCode = it }, "Enter the final confirmation code from your new phone")
                    Button(
                        onClick = {
                            runTask {
                                val scanned = scanQr()
                                val preview = requireNotNull(pairingPreview)
                                val request = requireNotNull(requestQr)
                                val response = requireNotNull(responseQr)
                                val source = requireNotNull(sourceDeviceId)
                                val tx = requireNotNull(transactionId)
                                val verified = withContext(Dispatchers.IO) {
                                    sourceProtocol.verifyConfirmation(
                                        encodedRequest = request,
                                        encodedResponse = response,
                                        encodedConfirmation = scanned,
                                        expectedSourceDeviceId = source,
                                        expectedTransactionId = tx,
                                        confirmedSasCode = preview.sasCode,
                                    )
                                }
                                verifiedPairing = verified
                                withContext(Dispatchers.IO) {
                                    coordinator.beginTransfer(verified, preview.sasCode)
                                    coordinator.exportPairedIdentityToRelay(
                                        sourceProtocol,
                                        verified,
                                        transport,
                                    )
                                }
                                mode = TransferMode.SOURCE_WAITING
                                notice = "Your secure identity has been sent. Your old phone will stay locked until your new phone confirms the transfer."
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) InChatLoadingIndicator(size = 18.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Codes match · check the final code")
                    }
                    OutlinedButton(
                        onClick = { resetFlow() },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Cancel pairing") }
                }

                TransferMode.SOURCE_WAITING -> {
                    StepLabel("3 of 4 · Waiting for the new phone")
                    InfoCard(
                        "Your secure identity has been sent. On your new phone, choose Receive identity and follow the steps to confirm the transfer. Your old phone will keep its identity until that confirmation is verified.",
                    )
                    Text(
                        "New phone: " + targetDeviceId.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            runTask {
                                val removed = withContext(Dispatchers.IO) {
                                    transport.discardUnreadyUpload(
                                        requireNotNull(targetDeviceId),
                                        requireNotNull(transactionId),
                                    )
                                }
                                if (removed) {
                                    withContext(Dispatchers.IO) {
                                        identityRepository.cancelUnpublishedIdentityTransfer(
                                            requireNotNull(targetDeviceId),
                                            requireNotNull(transactionId),
                                        )
                                    }
                                    resetFlow()
                                    notice = "The incomplete transfer was removed. Start the pairing process again."
                                } else {
                                    notice = "The transfer may already be complete or may not be safe to remove. Do not change this phone. Continue on your new phone."
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Start again if the transfer did not finish") }
                    Button(
                        onClick = {
                            runTask {
                                val completed = withContext(Dispatchers.IO) {
                                    coordinator.acknowledgeAndRetireSourceFromRelay(
                                        targetDeviceId = requireNotNull(targetDeviceId),
                                        transactionId = requireNotNull(transactionId),
                                        transport = transport,
                                    )
                                }
                                if (completed) {
                                    sourceProtocol.clearEphemeralSession(requireNotNull(transactionId))
                                    mode = TransferMode.SOURCE_DONE
                                    notice = "Your new phone confirmed the transfer. The old identity on this phone has been turned off."
                                } else {
                                    notice = "Your new phone has not confirmed the transfer yet. Keep both phones connected and check again."
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) InChatLoadingIndicator(size = 18.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Check transfer confirmation")
                    }
                }

                TransferMode.SOURCE_DONE -> {
                    StepLabel("4 of 4 · Transfer complete")
                    InfoCard(
                        "Your old device identity has been retired. Continue using InChat on the new phone. Device setup and messaging work automatically.",
                    )
                    Button(
                        onClick = onBackClick,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Done")
                    }
                }

                TransferMode.DESTINATION_START -> {
                    Text("Start on the new phone", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Enter the code from your old phone. The code expires in two minutes, so keep both screens ready.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CodeInputField(
                        scannedCode,
                        { scannedCode = it },
                        "Enter pairing code from old phone",
                    )
                    Button(
                        onClick = {
                            runTask {
                                check(directoryRepository.authenticatedUserId == uid) {
                                    "Sign in to the same InChat account on both phones."
                                }
                                val scanned = scanQr()
                                require(scanned.length <= 4096) { "Pairing QR is too large" }
                                val source = JSONObject(scanned).getString("sourceDeviceId")
                                val tx = JSONObject(scanned).getString("transactionId")
                                val target = withContext(Dispatchers.IO) {
                                    check(!identityRepository.hasLocalIdentityState()) {
                                        "This phone already has an InChat identity and cannot receive another one."
                                    }
                                    identityRepository.currentDeviceId()
                                }
                                val response = withContext(Dispatchers.IO) {
                                    destinationProtocol.respondToRequest(scanned, target)
                                }
                                sourceDeviceId = source
                                targetDeviceId = target
                                transactionId = tx
                                requestQr = scanned
                                responseQr = response.encoded
                                pairingPreview = DevicePairingProtocol.PairingPreview(
                                    targetDeviceId = target,
                                    sasCode = response.sasCode,
                                    expiresAtMillis = JSONObject(scanned).getLong("expiresAt"),
                                )
                                mode = TransferMode.DESTINATION_RESPONSE
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) InChatLoadingIndicator(size = 18.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else {
                            Text("Verify old phone's pairing code")
                        }
                    }
                }

                TransferMode.DESTINATION_RESPONSE -> {
                    StepLabel("1 of 4 · Compare this code on both phones")
                    SasPanel(requireNotNull(pairingPreview).sasCode)
                    CodePanel(requireNotNull(responseQr), "Copy this response code and paste it on the old phone")
                    Text(
                        "Check that the six digits match the old phone before confirming. The old phone must verify this response code first.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            runTask {
                                val confirmation = withContext(Dispatchers.IO) {
                                    destinationProtocol.confirmResponse(
                                        encodedResponse = requireNotNull(responseQr),
                                        targetDeviceId = requireNotNull(targetDeviceId),
                                        confirmedSasCode = requireNotNull(pairingPreview).sasCode,
                                    )
                                }
                                confirmationQr = confirmation
                                mode = TransferMode.DESTINATION_CONFIRMATION
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("The codes match · confirm this phone") }
                    OutlinedButton(
                        onClick = { resetFlow() },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Cancel pairing") }
                }

                TransferMode.DESTINATION_CONFIRMATION -> {
                    StepLabel("2 of 4 · Share the confirmation code with the old phone")
                    CodePanel(requireNotNull(confirmationQr), "Copy this confirmation code and paste it on the old phone")
                    InfoCard(
                        "Keep this screen open. After the old phone uploads the encrypted identity, return here and receive it.",
                    )
                    Button(
                        onClick = {
                            runTask {
                                val imported = withContext(Dispatchers.IO) {
                                    coordinator.importPairedIdentityFromRelay(
                                        pairingProtocol = destinationProtocol,
                                        sourceDeviceId = requireNotNull(sourceDeviceId),
                                        transactionId = requireNotNull(transactionId),
                                        transport = transport,
                                    )
                                }
                                if (imported) {
                                    mode = TransferMode.DESTINATION_IMPORTED
                                    notice = "Encrypted identity imported successfully. Publish the acknowledgement next."
                                } else {
                                    notice = "The old phone has not uploaded the encrypted identity yet. Try again shortly."
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) InChatLoadingIndicator(size = 18.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Receive encrypted identity")
                    }
                }

                TransferMode.DESTINATION_IMPORTED -> {
                    StepLabel("3 of 4 · Publish destination and acknowledge")
                    InfoCard(
                        "The identity is imported locally. The next action publishes this phone's public identity and sends a signed acknowledgement to the old phone. The old phone remains locked until it verifies that acknowledgement.",
                    )
                    Button(
                        onClick = {
                            runTask {
                                withContext(Dispatchers.IO) {
                                    coordinator.publishDestinationAcknowledgementToRelay(
                                        sourceDeviceId = requireNotNull(sourceDeviceId),
                                        ownerUserId = uid,
                                        transactionId = requireNotNull(transactionId),
                                        transport = transport,
                                    )
                                }
                                if (directoryRepository.authenticatedUserId == uid) {
                                    runCatching {
                                        EncryptedOlmDeviceWorkScheduler.schedule(
                                            context = context,
                                            ownerUserId = uid,
                                            deviceId = requireNotNull(targetDeviceId),
                                        )
                                    }.onFailure { failure ->
                                        Log.e(
                                            "DeviceTransfer",
                                            "Destination identity was published, but encrypted delivery/push jobs could not be scheduled.",
                                            failure,
                                        )
                                    }
                                }
                                destinationProtocol.clearEphemeralSession(requireNotNull(transactionId))
                                mode = TransferMode.DESTINATION_DONE
                                notice = "Destination published and signed acknowledgement sent. Return to the old phone to finish retirement."
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) InChatLoadingIndicator(size = 18.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Publish identity and send acknowledgement")
                    }
                }

                TransferMode.DESTINATION_DONE -> {
                    StepLabel("4 of 4 · Destination ready")
                    InfoCard(
                        "This phone now holds the transferred identity and has sent its signed acknowledgement. Return to the old phone and check the acknowledgement to complete retirement.",
                    )
                    Button(onClick = onBackClick, modifier = Modifier.fillMaxWidth()) {
                        Text("Done")
                    }
                }
            }

            if (busy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InChatLoadingIndicator(size = 18.dp)
                    Spacer(Modifier.size(10.dp))
                    Text("Securing your transfer…", style = MaterialTheme.typography.bodySmall)
                }
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            notice?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionCard(
    title: String,
    description: String,
    buttonText: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = GoogleSansFlex,
                fontWeight = FontWeight.SemiBold
            )
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(
                onClick = onClick,
                enabled = enabled,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(buttonText)
            }
        }
    }
}

@Composable
private fun InfoCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Text(
            message,
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StepLabel(value: String) {
    Text(
        value,
        style = MaterialTheme.typography.titleMedium,
        fontFamily = GoogleSansFlex,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun SasPanel(code: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Safety code", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                code.chunked(3).joinToString(" "),
                fontFamily = GoogleSansFlex,
                fontSize = 32.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 5.sp,
                textAlign = TextAlign.Center,
            )
            Text("Both phones must show the same six digits.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CodePanel(content: String, description: String) {
    val clipboard = LocalClipboardManager.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(description, style = MaterialTheme.typography.bodySmall)
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(content, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(
                onClick = { clipboard.setText(AnnotatedString(content)) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Copy pairing code") }
        }
    }
}

@Composable
private fun CodeInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
) {
    OutlinedTextField(
        colors = inChatOutlinedTextFieldColors(),
        value = value,
        onValueChange = { if (it.length <= 4096) onValueChange(it) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        minLines = 3,
        maxLines = 6,
        shape = RoundedCornerShape(14.dp),
    )
}
