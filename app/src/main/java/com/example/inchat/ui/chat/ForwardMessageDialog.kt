package com.example.inchat.ui.chat

import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.EncryptedMediaSender
import com.example.inchat.data.media.toMediaEnvelope
import com.example.inchat.data.model.Conversation
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.data.repository.ChatRequestRepository
import com.example.inchat.data.repository.ChatRequestStatus
import com.example.inchat.data.repository.DirectE2eeMessageService
import com.example.inchat.data.repository.GroupChatRepository
import com.example.inchat.data.repository.ModerationRepository
import com.example.inchat.data.repository.SavedMessagesRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.components.CompactSearchField
import com.example.inchat.ui.components.InChatExpressiveBackButton
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private data class ForwardTarget(
    val chatId: String,
    val otherUserId: String,
    val isGroup: Boolean = false,
    val isSavedMessages: Boolean = false,
    val displayName: String,
    val subtitle: String,
    val photoUrl: String,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForwardMessageDialog(
    message: Message,
    currentUserId: String,
    currentNickname: String,
    excludedChatId: String,
    onDismiss: () -> Unit,
    onForwarded: (targetName: String) -> Unit,
    onError: (String) -> Unit,
) {
    ForwardMessageDialog(
        messages = listOf(message),
        currentUserId = currentUserId,
        currentNickname = currentNickname,
        excludedChatId = excludedChatId,
        onDismiss = onDismiss,
        onForwarded = onForwarded,
        onError = onError,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ForwardMessageDialog(
    messages: List<Message>,
    currentUserId: String,
    currentNickname: String,
    excludedChatId: String,
    onDismiss: () -> Unit,
    onForwarded: (targetName: String) -> Unit,
    onError: (String) -> Unit,
) {
    val orderedMessages = remember(messages) {
        messages.sortedWith(compareBy<Message> { it.timestamp }.thenBy { it.id })
    }
    if (orderedMessages.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val hasViewOnce = remember(orderedMessages) {
        orderedMessages.any { it.attachment?.viewOnce == true }
    }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val chatRepository = remember { ChatRepository() }
    val groupRepository = remember { GroupChatRepository() }
    val userRepository = remember { UserRepository() }

    var query by remember { mutableStateOf("") }
    var commentText by remember { mutableStateOf("") }
    var recentTargets by remember { mutableStateOf<List<ForwardTarget>>(emptyList()) }
    var directoryResults by remember { mutableStateOf<List<ForwardTarget>>(emptyList()) }
    var isLoadingRecent by remember { mutableStateOf(true) }
    var isSearchingDirectory by remember { mutableStateOf(false) }
    var selectedTargets by remember { mutableStateOf<Map<String, ForwardTarget>>(emptyMap()) }
    var isForwarding by remember { mutableStateOf(false) }
    var isSharingExternally by remember { mutableStateOf(false) }
    var forwardingChatIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var inlineError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedTargets.isEmpty()) {
        if (selectedTargets.isEmpty()) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    LaunchedEffect(currentUserId, excludedChatId) {
        if (currentUserId.isBlank()) {
            isLoadingRecent = false
            return@LaunchedEffect
        }
        isLoadingRecent = true
        chatRepository.getConversationsFlow(currentUserId)
            .map { conversations ->
                conversations.asSequence()
                    .filter { conv ->
                        conv.chatId != excludedChatId && (
                            (conv.chatType == "group" && conv.chatId.isNotBlank()) ||
                                (conv.chatType != "group" && conv.otherUserId.isNotBlank())
                            )
                    }
                    .sortedByDescending(Conversation::lastTimestamp)
                    .distinctBy { conv ->
                        if (conv.chatType == "group") "group:${conv.chatId}" else "dm:${conv.otherUserId}"
                    }
                    .take(30)
                    .toList()
            }
            .distinctUntilChanged()
            .catch {
                recentTargets = emptyList()
                isLoadingRecent = false
            }
            .collectLatest { conversations ->
                val dmIds = conversations.mapNotNull { conv ->
                    conv.otherUserId.takeIf { conv.chatType != "group" && it.isNotBlank() }
                }
                if (recentTargets.isEmpty()) {
                    val cachedTargets = conversations.mapNotNull { conv ->
                        if (conv.chatType == "group") {
                            ForwardTarget(
                                chatId = conv.chatId,
                                otherUserId = "",
                                isGroup = true,
                                displayName = conv.groupName.trim().ifBlank { "Group chat" },
                                subtitle = if (conv.memberCount > 0L) "Group · ${conv.memberCount} members" else "Group chat",
                                photoUrl = conv.groupPhotoUrl,
                            )
                        } else {
                            val cachedUser = userRepository.getCachedUser(conv.otherUserId) ?: return@mapNotNull null
                            val cleanUsername = cachedUser.username.trim().removePrefix("@")
                            val name = cachedUser.displayName.trim()
                                .ifBlank { cleanUsername }
                                .ifBlank { conv.otherUsername.trim().removePrefix("@") }
                                .ifBlank { "InChat user" }
                            ForwardTarget(
                                chatId = chatRepository.getChatRoomId(currentUserId, conv.otherUserId),
                                otherUserId = conv.otherUserId,
                                isGroup = false,
                                displayName = name,
                                subtitle = cleanUsername.takeIf(String::isNotBlank)?.let { "@$it" } ?: "Recent chat",
                                photoUrl = cachedUser.profilePhotoData.ifBlank { cachedUser.profilePhotoUrl },
                            )
                        }
                    }
                    if (cachedTargets.isNotEmpty()) {
                        recentTargets = cachedTargets
                        isLoadingRecent = false
                    }
                }
                recentTargets = coroutineScope {
                    val photoJob = async(Dispatchers.IO) {
                        if (dmIds.isNotEmpty()) {
                            ProfilePhotoCache.prewarmCacheForIds(dmIds)
                        }
                    }
                    val targets = conversations.map { conv ->
                        async(Dispatchers.IO) {
                            if (conv.chatType == "group") {
                                val name = conv.groupName.trim().ifBlank { "Group chat" }
                                val subtitle = if (conv.memberCount > 0L) {
                                    "Group · ${conv.memberCount} members"
                                } else {
                                    "Group chat"
                                }
                                ForwardTarget(
                                    chatId = conv.chatId,
                                    otherUserId = "",
                                    isGroup = true,
                                    displayName = name,
                                    subtitle = subtitle,
                                    photoUrl = conv.groupPhotoUrl,
                                )
                            } else {
                                val user: User? = runCatching {
                                    userRepository.getUserByIdFast(conv.otherUserId)
                                }.getOrNull()
                                val cleanUsername = user?.username?.trim()?.removePrefix("@")
                                    ?.ifBlank { conv.otherUsername.trim().removePrefix("@") }
                                    ?: conv.otherUsername.trim().removePrefix("@")
                                val name = user?.displayName?.trim()?.takeIf(String::isNotBlank)
                                    ?: cleanUsername.ifBlank { "InChat user" }
                                val usernameTag = cleanUsername.takeIf(String::isNotBlank)
                                    ?.let { "@$it" }
                                    .orEmpty()
                                val photo = user?.profilePhotoData?.ifBlank { user.profilePhotoUrl }
                                    .orEmpty()
                                ForwardTarget(
                                    chatId = chatRepository.getChatRoomId(currentUserId, conv.otherUserId),
                                    otherUserId = conv.otherUserId,
                                    isGroup = false,
                                    displayName = name,
                                    subtitle = usernameTag.ifBlank { "Recent chat" },
                                    photoUrl = photo,
                                )
                            }
                        }
                    }.awaitAll()
                    photoJob.await()
                    targets
                }
                isLoadingRecent = false
            }
    }

    LaunchedEffect(query, currentUserId, excludedChatId) {
        val cleanQuery = query.trim().removePrefix("@")
        if (cleanQuery.isBlank()) {
            directoryResults = emptyList()
            isSearchingDirectory = false
            return@LaunchedEffect
        }
        isSearchingDirectory = true
        delay(220L)
        try {
            val users = withContext(Dispatchers.IO) {
                val found = userRepository.searchUsersByUsernamePrefix(
                    prefix = cleanQuery,
                    currentUserId = currentUserId,
                    limit = 20,
                )
                ProfilePhotoCache.prewarmCacheForIds(found.map { it.uid })
                found
            }
            directoryResults = users
                .filter { user ->
                    user.uid.isNotBlank() &&
                        user.uid != currentUserId &&
                        chatRepository.getChatRoomId(currentUserId, user.uid) != excludedChatId
                }
                .map { user ->
                    val cleanUsername = user.username.trim().removePrefix("@")
                    val name = user.displayName.trim().ifBlank { cleanUsername.ifBlank { "InChat user" } }
                    val usernameTag = cleanUsername.takeIf(String::isNotBlank)?.let { "@$it" }.orEmpty()
                    ForwardTarget(
                        chatId = chatRepository.getChatRoomId(currentUserId, user.uid),
                        otherUserId = user.uid,
                        displayName = name,
                        subtitle = usernameTag,
                        photoUrl = user.profilePhotoData.ifBlank { user.profilePhotoUrl },
                    )
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            directoryResults = emptyList()
        }
        isSearchingDirectory = false
    }

    val cleanQuery = query.trim()
    val savedTarget = remember(currentUserId, excludedChatId) {
        val savedId = SavedMessagesRepository.savedChatId(currentUserId)
        if (currentUserId.isNotBlank() && excludedChatId != savedId) {
            ForwardTarget(
                chatId = savedId,
                otherUserId = currentUserId,
                isGroup = false,
                isSavedMessages = true,
                displayName = "Saved Messages",
                subtitle = "Save to your personal space",
                photoUrl = "",
            )
        } else {
            null
        }
    }
    val filteredRecent = remember(recentTargets, savedTarget, cleanQuery) {
        val includeSaved = savedTarget != null && (
            cleanQuery.isEmpty() ||
                "Saved Messages".contains(cleanQuery, ignoreCase = true)
            )
        val base = if (cleanQuery.isEmpty()) {
            recentTargets.take(5)
        } else {
            recentTargets.filter {
                it.displayName.contains(cleanQuery, ignoreCase = true) ||
                    it.subtitle.contains(cleanQuery, ignoreCase = true)
            }
        }
        if (includeSaved) listOf(savedTarget!!) + base else base
    }
    val suggestedTargets = remember(recentTargets, directoryResults, filteredRecent, cleanQuery) {
        if (cleanQuery.isEmpty()) {
            recentTargets.drop(5)
        } else {
            val recentChatIds = filteredRecent.mapTo(mutableSetOf()) { it.chatId }
            directoryResults.filterNot { it.chatId in recentChatIds }
        }
    }

    val previewSummary = remember(orderedMessages) {
        if (orderedMessages.size > 1) {
            "${orderedMessages.size} messages"
        } else {
            val single = orderedMessages.first()
            formatSharedLocationPreview(formatSharedProfilePreview(single.text.trim())).ifBlank {
                val attachment = single.attachment
                when {
                    attachment == null -> "Message"
                    attachment.type == "photo" -> "Photo"
                    attachment.type == "video" -> "Video"
                    attachment.type == "audio" -> "Voice message"
                    else -> attachment.fileName.takeIf { it.isNotBlank() } ?: "File"
                }
            }
        }
    }

    fun toggleTarget(target: ForwardTarget) {
        if (isForwarding) return
        inlineError = null
        selectedTargets = if (target.chatId in selectedTargets) {
            selectedTargets - target.chatId
        } else {
            selectedTargets + (target.chatId to target)
        }
    }

    fun forwardToSelected() {
        if (isForwarding || selectedTargets.isEmpty()) return
        val targets = selectedTargets.values.toList()
        if (hasViewOnce) {
            inlineError = "View-once media cannot be forwarded."
            return
        }
        inlineError = null
        isForwarding = true
        forwardingChatIds = targets.mapTo(mutableSetOf()) { it.chatId }
        scope.launch {
            try {
                val hasExternalChatTarget = targets.any { !it.isSavedMessages }
                val uploadedMediaByMessageId = buildMap {
                    if (hasExternalChatTarget) {
                        for (msg in orderedMessages) {
                            val attachment = msg.attachment ?: continue
                            val env = attachment.toMediaEnvelope()
                            val cached = env?.let {
                                withContext(Dispatchers.IO) {
                                    EncryptedMediaCache.getCachedIfPresent(context.applicationContext, it)
                                }
                            }
                            if (env == null || cached == null) {
                                inlineError = if (orderedMessages.size == 1) {
                                    "Download this media first before forwarding."
                                } else {
                                    "Download all selected media first before forwarding."
                                }
                                return@launch
                            }
                            val uploaded = if (env.kind == "audio") {
                                EncryptedMediaSender.prepareEncryptAndUploadAudio(
                                    context = context.applicationContext,
                                    audioFile = cached,
                                    mimeType = env.mimeType,
                                )
                            } else {
                                EncryptedMediaSender.prepareEncryptAndUploadFromUri(
                                    context = context.applicationContext,
                                    uri = Uri.fromFile(cached),
                                    viewOnce = false,
                                )
                            }
                            put(
                                msg.id,
                                uploaded.getOrElse { err ->
                                    inlineError = err.localizedMessage ?: "Could not forward media."
                                    return@launch
                                },
                            )
                        }
                    }
                }

                val forwardableMessages = if (hasExternalChatTarget) {
                    orderedMessages.filter { msg ->
                        msg.text.isNotBlank() || uploadedMediaByMessageId[msg.id] != null
                    }
                } else {
                    orderedMessages.filter { msg ->
                        msg.text.isNotBlank() || msg.attachment != null
                    }
                }

                if (forwardableMessages.isEmpty()) {
                    inlineError = if (orderedMessages.size == 1) {
                        "This message has no content to forward."
                    } else {
                        "Selected messages have no content to forward."
                    }
                    return@launch
                }

                val chatRequestRepository = ChatRequestRepository()
                val moderationRepo = ModerationRepository()
                val cleanComment = commentText.trim()
                val succeeded = mutableListOf<ForwardTarget>()
                val failures = mutableListOf<Pair<ForwardTarget, String>>()

                for (target in targets) {
                    val outcome: Result<*> = if (target.isSavedMessages) {
                        var lastResult: Result<*> = Result.success(Unit)
                        for (msg in forwardableMessages) {
                            val markAsForwarded = msg.forwarded ||
                                (msg.senderId.isNotBlank() && msg.senderId != currentUserId)
                            lastResult = SavedMessagesRepository.saveForwardedMessage(
                                context = context.applicationContext,
                                uid = currentUserId,
                                message = msg,
                                forwarded = markAsForwarded,
                            )
                            if (lastResult.isFailure) break
                        }
                        if (lastResult.isSuccess && cleanComment.isNotBlank()) {
                            SavedMessagesRepository.saveTextMessage(
                                uid = currentUserId,
                                text = cleanComment,
                            )
                        } else {
                            lastResult
                        }
                    } else if (target.isGroup) {
                        val group = withContext(Dispatchers.IO) {
                            runCatching { groupRepository.observeGroup(target.chatId).first() }.getOrNull()
                        }
                        if (group == null || currentUserId !in group.members.keys) {
                            Result.failure(IllegalStateException("You are no longer a member of ${target.displayName}."))
                        } else {
                            val memberUids = group.members.keys.toList()
                            var lastResult: Result<*> = Result.success(Unit)
                            for (msg in forwardableMessages) {
                                val markAsForwarded = msg.forwarded ||
                                    (msg.senderId.isNotBlank() && msg.senderId != currentUserId)
                                lastResult = DirectE2eeMessageService.sendGroupMessage(
                                    groupId = target.chatId,
                                    messageId = UUID.randomUUID().toString(),
                                    text = msg.text,
                                    senderId = currentUserId,
                                    senderNickname = currentNickname,
                                    memberUids = memberUids,
                                    mediaEnvelope = uploadedMediaByMessageId[msg.id],
                                    forwarded = markAsForwarded,
                                )
                                if (lastResult.isFailure) break
                            }
                            if (lastResult.isSuccess && cleanComment.isNotBlank()) {
                                DirectE2eeMessageService.sendGroupMessage(
                                    groupId = target.chatId,
                                    messageId = UUID.randomUUID().toString(),
                                    text = cleanComment,
                                    senderId = currentUserId,
                                    senderNickname = currentNickname,
                                    memberUids = memberUids,
                                    forwarded = false,
                                )
                            } else {
                                lastResult
                            }
                        }
                    } else {
                        val isBlocked = withContext(Dispatchers.IO) {
                            runCatching {
                                moderationRepo.isUserBlocked(currentUserId, target.otherUserId) ||
                                    moderationRepo.isUserBlocked(target.otherUserId, currentUserId)
                            }.getOrDefault(false)
                        }
                        if (isBlocked) {
                            Result.failure(IllegalStateException("Cannot forward messages to a blocked user."))
                        } else {
                            val requestState = withContext(Dispatchers.IO) {
                                runCatching {
                                    chatRequestRepository.getRequestState(currentUserId, target.otherUserId)
                                }.getOrNull()
                            }
                            when (requestState?.status) {
                                ChatRequestStatus.DECLINED -> {
                                    Result.failure(IllegalStateException("This message request was declined."))
                                }
                                ChatRequestStatus.PENDING_INCOMING -> {
                                    Result.failure(IllegalStateException("Accept this person's message request before forwarding."))
                                }
                                else -> {
                                    val ensureResult = chatRepository.ensureChat(
                                        currentUserId = currentUserId,
                                        otherUserId = target.otherUserId,
                                    )
                                    if (ensureResult.isFailure) {
                                        Result.failure(
                                            ensureResult.exceptionOrNull()
                                                ?: IllegalStateException("Could not open chat with ${target.displayName}.")
                                        )
                                    } else {
                                        var lastResult: Result<*> = Result.success(Unit)
                                        var markedPending = false
                                        for (msg in forwardableMessages) {
                                            val markAsForwarded = msg.forwarded ||
                                                (msg.senderId.isNotBlank() && msg.senderId != currentUserId)
                                            lastResult = DirectE2eeMessageService.sendDirectMessage(
                                                chatId = target.chatId,
                                                messageId = UUID.randomUUID().toString(),
                                                text = msg.text,
                                                senderId = currentUserId,
                                                senderNickname = currentNickname,
                                                receiverId = target.otherUserId,
                                                mediaEnvelope = uploadedMediaByMessageId[msg.id],
                                                forwarded = markAsForwarded,
                                            )
                                            if (lastResult.isFailure) break
                                            if (!markedPending &&
                                                (requestState == null || requestState.status == ChatRequestStatus.NONE)
                                            ) {
                                                markedPending = true
                                                chatRequestRepository.markPendingOnFirstMessageIfNeeded(
                                                    currentUserId = currentUserId,
                                                    otherUserId = target.otherUserId,
                                                )
                                            }
                                        }
                                        if (lastResult.isSuccess && cleanComment.isNotBlank()) {
                                            DirectE2eeMessageService.sendDirectMessage(
                                                chatId = target.chatId,
                                                messageId = UUID.randomUUID().toString(),
                                                text = cleanComment,
                                                senderId = currentUserId,
                                                senderNickname = currentNickname,
                                                receiverId = target.otherUserId,
                                                forwarded = false,
                                            )
                                        } else {
                                            lastResult
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (outcome.isSuccess) {
                        succeeded.add(target)
                    } else {
                        val errText = outcome.exceptionOrNull()?.localizedMessage ?: "Could not forward message."
                        failures.add(target to errText)
                    }
                    forwardingChatIds = forwardingChatIds - target.chatId
                }

                if (failures.isEmpty()) {
                    val summaryLabel = when (succeeded.size) {
                        1 -> succeeded.first().displayName
                        2 -> "${succeeded[0].displayName} & ${succeeded[1].displayName}"
                        else -> "${succeeded.size} chats"
                    }
                    onForwarded(summaryLabel)
                } else {
                    if (succeeded.isNotEmpty()) {
                        selectedTargets = selectedTargets - succeeded.map { it.chatId }.toSet()
                        inlineError = "Forwarded to ${succeeded.size}; failed for ${failures.joinToString { it.first.displayName }}."
                    } else {
                        val errText = if (failures.size == 1) {
                            failures.first().second
                        } else {
                            "Could not forward to ${failures.size} chats: ${failures.first().second}"
                        }
                        inlineError = errText
                        onError(errText)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (err: Exception) {
                inlineError = err.localizedMessage ?: "Could not forward message."
            } finally {
                isForwarding = false
                forwardingChatIds = emptySet()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isForwarding) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BackHandler(enabled = !isForwarding) {
            onDismiss()
        }

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        InChatExpressiveBackButton(
                            onClick = { if (!isForwarding) onDismiss() },
                            enabled = !isForwarding,
                        )
                    },
                    title = {
                        Column {
                            Text(
                                text = if (selectedTargets.isEmpty()) {
                                    "Forward to…"
                                } else {
                                    "Forward to ${selectedTargets.size} selected"
                                },
                                fontFamily = GoogleSansFlex,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = previewSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    CompactSearchField(
                        value = query,
                        onValueChange = {
                            query = it
                            inlineError = null
                        },
                        placeholder = "Search people or chats",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        onClear = {
                            query = ""
                            inlineError = null
                        },
                        onSearch = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                        },
                    )

                    AnimatedVisibility(
                        visible = inlineError != null,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = inlineError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { inlineError = null },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Dismiss error",
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            isLoadingRecent && filteredRecent.isEmpty() -> {
                                Box(modifier = Modifier.align(Alignment.Center)) {
                                    InChatLoadingIndicator(size = 28.dp)
                                }
                            }
                            filteredRecent.isEmpty() && suggestedTargets.isEmpty() && !isSearchingDirectory -> {
                                Text(
                                    text = if (cleanQuery.isEmpty()) "No recent chats found." else "No matching people or chats.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            }
                            else -> {
                                val listState = rememberLazyListState()
                                val listGraphicsLayer = rememberGraphicsLayer()
                                var listViewportHeightPx by remember { mutableIntStateOf(0) }
                                val showTopBlur by remember {
                                    derivedStateOf {
                                        listState.firstVisibleItemIndex > 0 ||
                                            listState.firstVisibleItemScrollOffset > 0
                                    }
                                }
                                val showBottomBlur by remember {
                                    derivedStateOf { listState.canScrollForward }
                                }
                                val topBlurAlpha by animateFloatAsState(
                                    targetValue = if (showTopBlur) 1f else 0f,
                                    animationSpec = InChatMotion.effects(180),
                                    label = "forwardTopBlurAlpha",
                                )
                                val bottomBlurAlpha by animateFloatAsState(
                                    targetValue = if (showBottomBlur) 1f else 0f,
                                    animationSpec = InChatMotion.effects(180),
                                    label = "forwardBottomBlurAlpha",
                                )
                                val surfaceBg = MaterialTheme.colorScheme.background

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .onSizeChanged { listViewportHeightPx = it.height },
                                ) {
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .drawWithContent {
                                                listGraphicsLayer.record {
                                                    this@drawWithContent.drawContent()
                                                }
                                                drawLayer(listGraphicsLayer)
                                            },
                                        contentPadding = PaddingValues(
                                            start = 12.dp,
                                            top = 6.dp,
                                            end = 12.dp,
                                            bottom = if (selectedTargets.isNotEmpty()) 136.dp else 96.dp,
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (filteredRecent.isNotEmpty()) {
                                            item(key = "header_recent") {
                                                Text(
                                                    text = "Recent chats",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                                )
                                            }
                                            items(filteredRecent, key = { "recent_${it.chatId}" }) { target ->
                                                ForwardTargetRow(
                                                    target = target,
                                                    isSelected = target.chatId in selectedTargets,
                                                    isSending = target.chatId in forwardingChatIds,
                                                    enabled = !isForwarding,
                                                    onClick = { toggleTarget(target) },
                                                )
                                            }
                                        }

                                        if (suggestedTargets.isNotEmpty() || isSearchingDirectory) {
                                            item(key = "header_suggested") {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Text(
                                                        text = "Suggested",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                    if (isSearchingDirectory) {
                                                        InChatLoadingIndicator(size = 14.dp)
                                                    }
                                                }
                                            }
                                            items(suggestedTargets, key = { "suggested_${it.chatId}" }) { target ->
                                                ForwardTargetRow(
                                                    target = target,
                                                    isSelected = target.chatId in selectedTargets,
                                                    isSending = target.chatId in forwardingChatIds,
                                                    enabled = !isForwarding,
                                                    onClick = { toggleTarget(target) },
                                                )
                                            }
                                        }
                                    }

                                    // Top progressive scroll blur
                                    if (topBlurAlpha > 0.01f) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopCenter)
                                                .fillMaxWidth()
                                                .height(26.dp)
                                                .clipToBounds()
                                                .graphicsLayer { alpha = topBlurAlpha },
                                        ) {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .blur(12.dp, BlurredEdgeTreatment.Rectangle)
                                                        .drawWithContent {
                                                            if (listGraphicsLayer.size.width > 0 && listGraphicsLayer.size.height > 0) {
                                                                drawLayer(listGraphicsLayer)
                                                            }
                                                        },
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(
                                                        Brush.verticalGradient(
                                                            colors = listOf(
                                                                surfaceBg.copy(alpha = 0.94f),
                                                                surfaceBg.copy(alpha = 0.55f),
                                                                Color.Transparent,
                                                            ),
                                                        ),
                                                    ),
                                            )
                                        }
                                    }

                                    // Bottom progressive scroll blur behind floating bar
                                    if (bottomBlurAlpha > 0.01f) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .height(104.dp)
                                                .clipToBounds()
                                                .graphicsLayer { alpha = bottomBlurAlpha },
                                        ) {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && listViewportHeightPx > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .blur(16.dp, BlurredEdgeTreatment.Rectangle)
                                                        .drawWithContent {
                                                            if (listGraphicsLayer.size.width > 0 && listGraphicsLayer.size.height > 0) {
                                                                val topOffset = -(listViewportHeightPx - size.height)
                                                                translate(top = topOffset) {
                                                                    drawLayer(listGraphicsLayer)
                                                                }
                                                            }
                                                        },
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(
                                                        Brush.verticalGradient(
                                                            colors = listOf(
                                                                Color.Transparent,
                                                                surfaceBg.copy(alpha = 0.55f),
                                                                surfaceBg.copy(alpha = 0.96f),
                                                            ),
                                                        ),
                                                    ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val showSharePill = selectedTargets.isEmpty() && orderedMessages.size == 1 && !hasViewOnce
                val showForwardBar = selectedTargets.isNotEmpty()
                val showFloatingBar = showSharePill || showForwardBar

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.navigationBars
                                .only(WindowInsetsSides.Bottom)
                                .exclude(WindowInsets.ime)
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    AnimatedVisibility(
                        visible = showFloatingBar,
                        enter = fadeIn(animationSpec = InChatMotion.effects(160)) +
                            scaleIn(initialScale = 0.90f, animationSpec = InChatMotion.contentSpring()) +
                            slideInVertically(
                                animationSpec = InChatMotion.contentSpring(),
                                initialOffsetY = { it / 2 },
                            ),
                        exit = fadeOut(animationSpec = InChatMotion.effects(120)) +
                            scaleOut(targetScale = 0.90f, animationSpec = InChatMotion.contentSpring()) +
                            slideOutVertically(
                                animationSpec = InChatMotion.contentSpring(),
                                targetOffsetY = { it / 2 },
                            ),
                    ) {
                        val barCorner by animateDpAsState(
                            targetValue = if (showForwardBar) 26.dp else 28.dp,
                            animationSpec = InChatMotion.contentSpring(),
                            label = "forwardFloatingCorner",
                        )
                        val barColor by animateColorAsState(
                            targetValue = if (showForwardBar) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            animationSpec = InChatMotion.effects(180),
                            label = "forwardFloatingColor",
                        )
                        val barShadow by animateDpAsState(
                            targetValue = if (showForwardBar) 8.dp else 6.dp,
                            animationSpec = InChatMotion.effects(180),
                            label = "forwardFloatingShadow",
                        )

                        Surface(
                            modifier = Modifier
                                .animateContentSize(animationSpec = InChatMotion.contentSpring())
                                .then(
                                    if (showForwardBar) Modifier.fillMaxWidth() else Modifier
                                ),
                            shape = RoundedCornerShape(barCorner),
                            color = barColor,
                            tonalElevation = 0.dp,
                            shadowElevation = barShadow,
                            border = BorderStroke(
                                width = 0.75.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.58f),
                            ),
                        ) {
                            AnimatedContent(
                                targetState = showForwardBar,
                                transitionSpec = {
                                    (fadeIn(animationSpec = InChatMotion.effects(170)) +
                                        scaleIn(
                                            initialScale = 0.96f,
                                            animationSpec = InChatMotion.contentSpring(),
                                        ))
                                        .togetherWith(
                                            fadeOut(animationSpec = InChatMotion.effects(110)) +
                                                scaleOut(
                                                    targetScale = 0.96f,
                                                    animationSpec = InChatMotion.effects(110),
                                                )
                                        )
                                        .using(
                                            SizeTransform(
                                                clip = false,
                                                sizeAnimationSpec = { _, _ ->
                                                    InChatMotion.contentSpring()
                                                },
                                            )
                                        )
                                },
                                label = "forwardFloatingMorphContent",
                            ) { expanded ->
                                if (!expanded) {
                                    FloatingExternalShareContent(
                                        enabled = !isForwarding && !isSharingExternally,
                                        onClick = {
                                            if (isSharingExternally) return@FloatingExternalShareContent
                                            isSharingExternally = true
                                            scope.launch {
                                                val res = shareMessageExternally(context, orderedMessages.first())
                                                isSharingExternally = false
                                                if (res.isSuccess) {
                                                    onDismiss()
                                                } else {
                                                    inlineError = res.exceptionOrNull()?.localizedMessage
                                                        ?: "Could not share message."
                                                }
                                            }
                                        },
                                    )
                                } else {
                                    FloatingForwardCommentContent(
                                        selectedNames = selectedTargets.values.joinToString(", ") { it.displayName },
                                        selectedCount = selectedTargets.size,
                                        commentText = commentText,
                                        onCommentChange = { commentText = it },
                                        isForwarding = isForwarding,
                                        onClearSelection = {
                                            if (!isForwarding) {
                                                selectedTargets = emptyMap()
                                            }
                                        },
                                        onForward = {
                                            focusManager.clearFocus(force = true)
                                            keyboardController?.hide()
                                            forwardToSelected()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingExternalShareContent(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(28.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Share,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(19.dp),
        )
        Text(
            text = "Share to other apps",
            fontFamily = GoogleSansFlex,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FloatingForwardCommentContent(
    selectedNames: String,
    selectedCount: Int,
    commentText: String,
    onCommentChange: (String) -> Unit,
    isForwarding: Boolean,
    onClearSelection: () -> Unit,
    onForward: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = selectedNames,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = if (selectedCount == 1) "1 chat" else "$selectedCount chats",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            IconButton(
                onClick = onClearSelection,
                enabled = !isForwarding,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape),
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear selection",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 0.dp,
            ) {
                BasicTextField(
                    value = commentText,
                    onValueChange = onCommentChange,
                    enabled = !isForwarding,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        keyboardType = KeyboardType.Text,
                    ),
                    singleLine = false,
                    maxLines = 4,
                    decorationBox = { innerTextField ->
                        if (commentText.isBlank()) {
                            Text(
                                text = "Add a comment…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            )
                        }
                        innerTextField()
                    },
                )
            }

            FilledIconButton(
                onClick = onForward,
                enabled = !isForwarding,
                modifier = Modifier.size(44.dp),
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                if (isForwarding) {
                    InChatLoadingIndicator(
                        size = 18.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Forward message",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ForwardTargetRow(
    target: ForwardTarget,
    isSelected: Boolean,
    isSending: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val rowColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.background
        },
        label = "forwardTargetRowColor",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (target.isSavedMessages) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.BookmarkBorder,
                    contentDescription = target.displayName,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }
        } else if (target.isGroup) {
            GroupAvatar(
                groupName = target.displayName,
                modifier = Modifier.size(44.dp),
                fontSize = 20.sp,
                groupPhotoUrl = target.photoUrl,
            )
        } else {
            InChatProfileAvatar(
                profilePhotoUrl = target.photoUrl,
                modifier = Modifier.size(44.dp),
                iconSize = 22.dp,
                contentDescription = target.displayName,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = target.displayName,
                fontFamily = GoogleSansFlex,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (target.subtitle.isNotBlank()) {
                Text(
                    text = target.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isSending) {
            InChatLoadingIndicator(size = 20.dp)
        } else if (isSelected) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "Selected ${target.displayName}",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .border(
                        width = 1.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                    ),
            )
        }
    }
}
