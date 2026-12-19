package com.example.inchat.ui.profile

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.inchat.calls.CallHistoryStore
import com.example.inchat.calls.CallLogEntry
import com.example.inchat.calls.CallOutcome
import com.example.inchat.calls.InChatCallCoordinator
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.auth.AuthViewModel
import com.example.inchat.ui.components.InChatActionDialog
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatSnackbarHost
import com.example.inchat.ui.components.showInChatFeedback
import com.example.inchat.ui.theme.GoogleSansFlex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CallLogActionTarget(
    val entry: CallLogEntry,
    val resolvedName: String,
    val resolvedPhoto: String,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CallHistoryScreen(
    uid: String,
    username: String,
    authViewModel: AuthViewModel,
    onBackClick: () -> Unit,
    onOpenChat: (peerUid: String, peerName: String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val repository = remember { UserRepository() }
    val currentDisplayName by authViewModel.displayName.collectAsState()
    val displayName = currentDisplayName.trim().ifBlank { username }

    var profilePhotoData by remember(uid) {
        mutableStateOf(repository.getCachedPhotoForUser(uid))
    }
    LaunchedEffect(uid) {
        if (uid.isBlank()) return@LaunchedEffect
        CallHistoryStore.loadAllForOwner(context, uid)
        val user = repository.getUserByIdFast(uid)
        if (user != null) {
            profilePhotoData = user.profilePhotoData.ifBlank { user.profilePhotoUrl }
        }
    }

    val callHistoryMap by CallHistoryStore.historyByChatKey.collectAsState()
    val allCallLogs = remember(uid, callHistoryMap) {
        val prefix = "$uid:"
        callHistoryMap.entries
            .filter { it.key.startsWith(prefix) }
            .flatMap { it.value }
            .sortedByDescending { it.timestampMs }
    }

    val missedCount = remember(allCallLogs) {
        allCallLogs.count {
            !it.isOutgoing && (it.outcome == CallOutcome.MISSED || it.outcome == CallOutcome.NO_ANSWER)
        }
    }

    var selectedFilter by rememberSaveable { mutableStateOf("All") }
    val filteredLogs = remember(allCallLogs, selectedFilter) {
        when (selectedFilter) {
            "Missed" -> allCallLogs.filter {
                !it.isOutgoing && (it.outcome == CallOutcome.MISSED || it.outcome == CallOutcome.NO_ANSWER)
            }
            "Outgoing" -> allCallLogs.filter { it.isOutgoing }
            "Incoming" -> allCallLogs.filter {
                !it.isOutgoing && it.outcome != CallOutcome.MISSED && it.outcome != CallOutcome.NO_ANSWER
            }
            else -> allCallLogs
        }
    }

    var pendingCallbackTarget by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var selectedCallActionTarget by remember { mutableStateOf<CallLogActionTarget?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    fun showFeedback(message: String) {
        coroutineScope.launch {
            snackbarHostState.showInChatFeedback(message)
        }
    }

    val callbackMicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val target = pendingCallbackTarget
        pendingCallbackTarget = null
        if (granted && target != null) {
            InChatCallCoordinator.startOutgoingCall(
                context = context,
                callerUid = uid,
                callerName = displayName,
                callerPhotoUrl = profilePhotoData,
                calleeUid = target.first,
                calleeName = target.second.ifBlank { "InChat user" },
                calleePhotoUrl = target.third,
            )
        } else if (!granted) {
            showFeedback("Microphone permission is required for audio calls.")
        }
    }

    fun startCallback(peerUid: String, resolvedName: String, resolvedPhoto: String) {
        if (peerUid.isBlank()) return
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            InChatCallCoordinator.startOutgoingCall(
                context = context,
                callerUid = uid,
                callerName = displayName,
                callerPhotoUrl = profilePhotoData,
                calleeUid = peerUid,
                calleeName = resolvedName.ifBlank { "InChat user" },
                calleePhotoUrl = resolvedPhoto,
            )
        } else {
            pendingCallbackTarget = Triple(peerUid, resolvedName, resolvedPhoto)
            callbackMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun openChatIfPeerExists(peerUid: String, resolvedName: String) {
        if (peerUid.isBlank()) {
            showFeedback("This account is no longer available")
            return
        }
        coroutineScope.launch {
            val resolvedUser = withContext(Dispatchers.IO) {
                runCatching { repository.getUserByIdFast(peerUid) }.getOrNull()
            }
            if (resolvedUser == null) {
                showFeedback("This account is no longer available")
            } else {
                val safeName = resolvedUser.username.ifBlank { resolvedName.ifBlank { "InChat user" } }
                onOpenChat(peerUid, safeName)
            }
        }
    }

    selectedCallActionTarget?.let { target ->
        CallHistoryEntryActionsDialog(
            target = target,
            onCallBack = {
                selectedCallActionTarget = null
                coroutineScope.launch {
                    val resolvedUser = withContext(Dispatchers.IO) {
                        runCatching { repository.getUserByIdFast(target.entry.peerUid) }.getOrNull()
                    }
                    if (resolvedUser == null) {
                        showFeedback("This account is no longer available")
                    } else {
                        startCallback(
                            peerUid = target.entry.peerUid,
                            resolvedName = resolvedUser.displayName.trim().ifBlank {
                                resolvedUser.username.ifBlank { target.resolvedName }
                            },
                            resolvedPhoto = resolvedUser.profilePhotoData.ifBlank {
                                resolvedUser.profilePhotoUrl.ifBlank { target.resolvedPhoto }
                            },
                        )
                    }
                }
            },
            onOpenChat = {
                selectedCallActionTarget = null
                openChatIfPeerExists(
                    peerUid = target.entry.peerUid,
                    resolvedName = target.resolvedName,
                )
            },
            onDelete = {
                selectedCallActionTarget = null
                CallHistoryStore.deleteCall(
                    context = context,
                    ownerUid = uid,
                    peerUid = target.entry.peerUid,
                    callId = target.entry.id,
                )
                showFeedback("Call log deleted")
            },
            onDismiss = { selectedCallActionTarget = null },
        )
    }

    if (showClearConfirm) {
        InChatActionDialog(
            title = "Clear call history?",
            description = "All local call logs for this account will be removed.",
            titleIcon = Icons.Outlined.DeleteOutline,
            confirmLabel = "Clear",
            confirmIcon = Icons.Outlined.DeleteOutline,
            confirmDestructive = true,
            onConfirm = {
                showClearConfirm = false
                CallHistoryStore.clearAllForOwner(context, uid)
                showFeedback("Call history cleared")
            },
            onDismiss = { showClearConfirm = false },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { InChatSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Call logs",
                        fontFamily = GoogleSansFlex,
                        fontWeight = FontWeight.Medium,
                        fontSize = 20.sp,
                    )
                },
                navigationIcon = {
                    InChatExpressiveBackButton(onClick = onBackClick)
                },
                actions = {
                    if (allCallLogs.isNotEmpty()) {
                        TextButton(onClick = { showClearConfirm = true }) {
                            Text(
                                text = "Clear",
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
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
                .padding(innerPadding),
        ) {
            AnimatedVisibility(
                visible = allCallLogs.isNotEmpty(),
                enter = expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                    fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                CallHistoryFilterBar(
                    selectedFilter = selectedFilter,
                    missedCount = missedCount,
                    onFilterSelected = { selectedFilter = it },
                )
            }

            if (filteredLogs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (allCallLogs.isEmpty()) "No calls yet" else "No ${selectedFilter.lowercase()} calls",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(
                        items = filteredLogs,
                        key = { _, entry -> entry.id },
                    ) { _, entry ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp)),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shadowElevation = 0.dp,
                        ) {
                            ProfileCallHistoryRow(
                                entry = entry,
                                repository = repository,
                                onCallBack = { resolvedName, resolvedPhoto ->
                                    startCallback(
                                        peerUid = entry.peerUid,
                                        resolvedName = resolvedName,
                                        resolvedPhoto = resolvedPhoto,
                                    )
                                },
                                onCardClick = { resolvedName, resolvedPhoto ->
                                    selectedCallActionTarget = CallLogActionTarget(
                                        entry = entry,
                                        resolvedName = resolvedName,
                                        resolvedPhoto = resolvedPhoto,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CallHistoryFilterBar(
    selectedFilter: String,
    missedCount: Int,
    onFilterSelected: (String) -> Unit,
) {
    val filters = remember { listOf("All", "Missed", "Outgoing", "Incoming") }
    val density = LocalDensity.current
    val horizontalPadPx = with(density) { 16.dp.roundToPx() }
    val gapPx = with(density) { 2.dp.roundToPx() }
    val segmentHeightPx = with(density) { 38.dp.roundToPx() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        val viewportWidthPx = with(density) { maxWidth.roundToPx() }
        val availableWidthPx = (viewportWidthPx - horizontalPadPx * 2).coerceAtLeast(0)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Layout(
                content = {
                    filters.forEachIndexed { index, filter ->
                        val selected = selectedFilter == filter
                        val isFirst = index == 0
                        val isLast = index == filters.lastIndex

                        val startCorner by animateDpAsState(
                            targetValue = if (selected || isFirst) 19.dp else 6.dp,
                            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                            label = "call_filter_start_$filter",
                        )
                        val endCorner by animateDpAsState(
                            targetValue = if (selected || isLast) 19.dp else 6.dp,
                            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                            label = "call_filter_end_$filter",
                        )
                        val shape = RoundedCornerShape(
                            topStart = startCorner,
                            bottomStart = startCorner,
                            topEnd = endCorner,
                            bottomEnd = endCorner,
                        )

                        val containerColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            label = "call_filter_bg_$filter",
                        )
                        val contentColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                            label = "call_filter_fg_$filter",
                        )

                        Surface(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(shape)
                                .semantics {
                                    role = Role.Tab
                                    this.selected = selected
                                }
                                .clickable { onFilterSelected(filter) },
                            shape = shape,
                            color = containerColor,
                            shadowElevation = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = filter,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = GoogleSansFlex,
                                        fontSize = 12.5.sp,
                                    ),
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (filter == "Missed" && missedCount > 0) {
                                    Spacer(Modifier.width(6.dp))
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        },
                                        shadowElevation = 0.dp,
                                    ) {
                                        Text(
                                            text = if (missedCount > 99) "99+" else missedCount.toString(),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = GoogleSansFlex,
                                                fontSize = 10.5.sp,
                                                lineHeight = 13.sp,
                                            ),
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
            ) { measurables, _ ->
                if (measurables.isEmpty()) {
                    return@Layout layout(0, segmentHeightPx) {}
                }
                val naturalWidths = measurables.map {
                    it.maxIntrinsicWidth(segmentHeightPx).coerceAtLeast(1)
                }
                val totalGapPx = gapPx * (measurables.size - 1)
                val totalNaturalWidth = naturalWidths.sum() + totalGapPx

                val finalWidths = if (totalNaturalWidth < availableWidthPx) {
                    val extra = availableWidthPx - totalNaturalWidth
                    val baseExtra = extra / measurables.size
                    val remainder = extra % measurables.size
                    naturalWidths.mapIndexed { index, width ->
                        width + baseExtra + if (index < remainder) 1 else 0
                    }
                } else {
                    naturalWidths
                }

                val placeables = measurables.mapIndexed { index, measurable ->
                    measurable.measure(Constraints.fixed(finalWidths[index], segmentHeightPx))
                }
                val totalLayoutWidth = horizontalPadPx * 2 + finalWidths.sum() + totalGapPx

                layout(totalLayoutWidth, segmentHeightPx) {
                    var x = horizontalPadPx
                    placeables.forEachIndexed { index, placeable ->
                        placeable.placeRelative(x, 0)
                        x += placeable.width + if (index < placeables.lastIndex) gapPx else 0
                    }
                }
            }
        }
    }
}

@Composable
private fun CallHistoryEntryActionsDialog(
    target: CallLogActionTarget,
    onCallBack: () -> Unit,
    onOpenChat: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val displayTitle = target.resolvedName.ifBlank { "InChat user" }
    val statusLabel = when {
        !target.entry.isOutgoing &&
            (target.entry.outcome == CallOutcome.MISSED || target.entry.outcome == CallOutcome.NO_ANSWER) -> "Missed call"
        target.entry.outcome == CallOutcome.DECLINED -> "Declined"
        target.entry.outcome == CallOutcome.NO_ANSWER -> "No answer"
        target.entry.outcome == CallOutcome.CANCELLED -> "Cancelled"
        target.entry.isOutgoing -> "Outgoing call"
        else -> "Incoming call"
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(min = 240.dp, max = 320.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(
                width = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            ),
        ) {
            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 14.sp,
                        ),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = GoogleSansFlex,
                            fontSize = 11.5.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                CallHistoryActionCardRow(
                    icon = Icons.Outlined.Call,
                    label = "Call back",
                    destructive = false,
                    onClick = onCallBack,
                )

                if (target.entry.peerUid.isNotBlank()) {
                    CallHistoryActionCardRow(
                        icon = Icons.Outlined.ChatBubbleOutline,
                        label = "Open chat",
                        destructive = false,
                        onClick = onOpenChat,
                    )
                }

                CallHistoryActionCardRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "Delete call log",
                    destructive = true,
                    onClick = onDelete,
                )
            }
        }
    }
}

@Composable
private fun CallHistoryActionCardRow(
    icon: ImageVector,
    label: String,
    destructive: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (destructive) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (destructive) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            Spacer(Modifier.width(11.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 13.sp,
                ),
                fontWeight = FontWeight.Medium,
                color = if (destructive) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
