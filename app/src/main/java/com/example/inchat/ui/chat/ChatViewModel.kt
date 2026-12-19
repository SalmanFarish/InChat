package com.example.inchat.ui.chat

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.EncryptedMediaSender
import com.example.inchat.data.media.OptimisticMediaOutbox
import com.example.inchat.data.media.toAttachment
import java.io.File
import androidx.lifecycle.ViewModel
import java.util.concurrent.ConcurrentHashMap
import androidx.lifecycle.viewModelScope
import com.example.inchat.InChatApplication
import com.example.inchat.calls.CallHistoryStore
import com.example.inchat.crypto.DecryptedOlmMessage
import com.example.inchat.crypto.DeviceIdentityRepository
import com.example.inchat.crypto.DeviceKeyDirectoryRepository
import com.example.inchat.crypto.SimpleE2eeKeyManager
import com.example.inchat.data.repository.DirectE2eeMessageService
import com.example.inchat.crypto.EncryptedMessageDeliveryStatus
import com.example.inchat.crypto.EncryptedMessageDeliveryStatusRepository
import com.example.inchat.crypto.EncryptedOlmMessageRepository
import com.example.inchat.crypto.EncryptedMessageContentCodec
import com.example.inchat.crypto.EncryptedDirectPendingMessageRepository
import com.example.inchat.crypto.EncryptedDirectPendingMessageRetryLock
import com.example.inchat.crypto.OlmDeliveryQueue
import com.example.inchat.crypto.OlmDirectMessageSendCoordinatorFactory
import com.example.inchat.crypto.OlmPermanentDeliveryFailureException
import com.example.inchat.crypto.RoomOlmDeliveryQueueStore
import com.example.inchat.crypto.TrustedDeviceRepository
import com.example.inchat.crypto.toDelivery
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.worker.EncryptedOlmDeliveryWorker
import com.example.inchat.data.worker.EncryptedOlmDeviceWorkScheduler
import com.example.inchat.data.worker.EncryptedOlmForegroundDeliveryDispatcher
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.Presence
import com.example.inchat.data.model.ReplyTo
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.data.repository.ChatRequestRepository
import com.example.inchat.data.repository.ChatRequestState
import com.example.inchat.data.repository.ChatRequestStatus
import com.example.inchat.data.repository.CloudflareAttachmentRepository
import com.example.inchat.data.repository.ConversationPreferencesRepository
import com.example.inchat.data.repository.FirebaseServerClock
import com.example.inchat.data.repository.ModerationRepository
import com.example.inchat.data.repository.PresenceRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class BlockState {
    NONE,
    I_BLOCKED_THEM,
    THEY_BLOCKED_ME
}

class ChatViewModel : ViewModel() {

    private data class CachedDirectTimeline(
        val messages: List<Message>,
        val encryptedMessageIds: Set<String>,
        val pendingDirectMessageIds: Set<String>,
        val encryptedDeliveryStatuses: Map<String, EncryptedMessageDeliveryStatus>,
        val otherUserDeliveredTimestamp: Long,
        val otherUserReadTimestamp: Long,
    )

    private data class MergedDirectTimeline(
        val messages: List<Message>,
        val encryptedIds: Set<String>,
        val pendingDirectIds: Set<String>,
    )

    companion object {
        private const val CURSOR_PREFS_NAME = "inchat_direct_cursors"
        private val timelineCache = ConcurrentHashMap<String, CachedDirectTimeline>()
        private val deliveredCursorCache = ConcurrentHashMap<String, Long>()
        private val readCursorCache = ConcurrentHashMap<String, Long>()
        private val ownReadCursorCache = ConcurrentHashMap<String, Long>()
        private val requestStatusCache = ConcurrentHashMap<String, ChatRequestStatus>()

        fun clearTimelineCacheForUser(uid: String) {
            if (uid.isBlank()) return
            val prefix = "$uid:"
            timelineCache.keys.removeIf { it.startsWith(prefix) }
            deliveredCursorCache.keys.removeIf { it.startsWith(prefix) }
            readCursorCache.keys.removeIf { it.startsWith(prefix) }
            ownReadCursorCache.keys.removeIf { it.startsWith(prefix) }
            requestStatusCache.keys.removeIf { it.startsWith(prefix) }
        }

        fun invalidateTimelineCache(ownerUserId: String, chatId: String) {
            if (ownerUserId.isBlank() || chatId.isBlank()) return
            timelineCache.remove("$ownerUserId:$chatId")
        }

        suspend fun refreshTimelineCache(
            currentUserId: String,
            otherUserId: String,
            otherUserNickname: String,
        ) = withContext(Dispatchers.IO) {
            if (currentUserId.isBlank() || otherUserId.isBlank() || currentUserId == otherUserId) return@withContext
            val chatRepo = ChatRepository()
            val chatId = chatRepo.getChatRoomId(currentUserId, otherUserId)
            val key = "$currentUserId:$chatId"
            val appContext = InChatApplication.instance
            runCatching {
                val prefs = appContext.getSharedPreferences(CURSOR_PREFS_NAME, Context.MODE_PRIVATE)
                val delivered = deliveredCursorCache[key] ?: prefs.getLong("$key:delivered", 0L).also {
                    deliveredCursorCache[key] = it
                }
                val read = readCursorCache[key] ?: prefs.getLong("$key:read", 0L).also {
                    readCursorCache[key] = it
                }
                val db = LocalChatDatabase.getInstance(appContext)
                val encryptedRepo = EncryptedOlmMessageRepository(db.encryptedOlmMessageDao())
                val pendingRepo = EncryptedDirectPendingMessageRepository(db.encryptedDirectPendingMessageDao())
                val statusRepo = EncryptedMessageDeliveryStatusRepository(
                    queueDao = db.olmDeliveryQueueDao(),
                    receiptDao = db.olmDeliveryReceiptDao(),
                )
                val legacyMessages = chatRepo.getLocalMessagesFlow(chatId).first()
                val encryptedMessages = encryptedRepo.observeMessages(currentUserId, chatId).first()
                val pendingMessages = pendingRepo.observePendingOutgoingIntents(currentUserId, chatId, otherUserId).first()
                val statuses = statusRepo.observeConversation(currentUserId, otherUserId, chatId).first()
                val merged = mergeDirectTimeline(
                    currentUserId = currentUserId,
                    otherUserNickname = otherUserNickname,
                    legacyMessages = legacyMessages,
                    encryptedMessages = encryptedMessages,
                    pendingDirectMessages = pendingMessages,
                )
                timelineCache[key] = CachedDirectTimeline(
                    messages = merged.messages,
                    encryptedMessageIds = merged.encryptedIds,
                    pendingDirectMessageIds = merged.pendingDirectIds,
                    encryptedDeliveryStatuses = statuses,
                    otherUserDeliveredTimestamp = delivered,
                    otherUserReadTimestamp = read,
                )
            }
        }

        suspend fun prewarmConversation(
            currentUserId: String,
            otherUserId: String,
            otherUserNickname: String,
        ) = withContext(Dispatchers.IO) {
            if (currentUserId.isBlank() || otherUserId.isBlank() || currentUserId == otherUserId) return@withContext
            val chatRepo = ChatRepository()
            val chatId = chatRepo.getChatRoomId(currentUserId, otherUserId)
            val key = "$currentUserId:$chatId"
            val appContext = InChatApplication.instance
            runCatching {
                DisappearingMessagesStore.getTimer(appContext, currentUserId, chatId)
                ChatMuteStore.loadForUser(appContext, currentUserId)
                StarredMessagesStore.loadForChat(appContext, currentUserId, chatId)
                CallHistoryStore.loadForChat(appContext, currentUserId, otherUserId)
                UserRepository().getUserByIdFast(otherUserId)
                ProfilePhotoCache.prewarmCacheForIds(listOf(otherUserId, currentUserId))
            }
            if (timelineCache.containsKey(key)) return@withContext
            runCatching {
                val prefs = appContext.getSharedPreferences(CURSOR_PREFS_NAME, Context.MODE_PRIVATE)
                val delivered = deliveredCursorCache[key] ?: prefs.getLong("$key:delivered", 0L).also {
                    deliveredCursorCache[key] = it
                }
                val read = readCursorCache[key] ?: prefs.getLong("$key:read", 0L).also {
                    readCursorCache[key] = it
                }
                if (!requestStatusCache.containsKey(key)) {
                    prefs.getString("$key:requestStatus", null)?.let { raw ->
                        runCatching { ChatRequestStatus.valueOf(raw) }.getOrNull()?.let {
                            requestStatusCache[key] = it
                        }
                    }
                }
                val db = LocalChatDatabase.getInstance(InChatApplication.instance)
                val encryptedRepo = EncryptedOlmMessageRepository(db.encryptedOlmMessageDao())
                val pendingRepo = EncryptedDirectPendingMessageRepository(db.encryptedDirectPendingMessageDao())
                val statusRepo = EncryptedMessageDeliveryStatusRepository(
                    queueDao = db.olmDeliveryQueueDao(),
                    receiptDao = db.olmDeliveryReceiptDao(),
                )
                val legacyMessages = chatRepo.getLocalMessagesFlow(chatId).first()
                val encryptedMessages = encryptedRepo.observeMessages(currentUserId, chatId).first()
                val pendingMessages = pendingRepo.observePendingOutgoingIntents(currentUserId, chatId, otherUserId).first()
                val statuses = statusRepo.observeConversation(currentUserId, otherUserId, chatId).first()
                val merged = mergeDirectTimeline(
                    currentUserId = currentUserId,
                    otherUserNickname = otherUserNickname,
                    legacyMessages = legacyMessages,
                    encryptedMessages = encryptedMessages,
                    pendingDirectMessages = pendingMessages,
                )
                timelineCache.putIfAbsent(
                    key,
                    CachedDirectTimeline(
                        messages = merged.messages,
                        encryptedMessageIds = merged.encryptedIds,
                        pendingDirectMessageIds = merged.pendingDirectIds,
                        encryptedDeliveryStatuses = statuses,
                        otherUserDeliveredTimestamp = delivered,
                        otherUserReadTimestamp = read,
                    ),
                )
            }
        }

        private fun mergeDirectTimeline(
            currentUserId: String,
            otherUserNickname: String,
            legacyMessages: List<Message>,
            encryptedMessages: List<DecryptedOlmMessage>,
            pendingDirectMessages: List<com.example.inchat.crypto.PendingDirectMessageIntent>,
        ): MergedDirectTimeline {
            val encryptedIds = encryptedMessages.mapTo(mutableSetOf()) { it.messageId }
            val pendingIds = pendingDirectMessages.mapTo(mutableSetOf()) { it.messageId }
            val encryptedTimelineMessages = encryptedMessages.map { encrypted ->
                val content = EncryptedMessageContentCodec.decode(encrypted.text)
                val sysEvent = when (content.controlType) {
                    "disappearing_timer" -> "disappearing_messages"
                    "pin_message" -> "pin_message"
                    else -> ""
                }
                Message(
                    id = encrypted.messageId,
                    senderId = encrypted.senderUserId,
                    senderNickname = if (encrypted.senderUserId == currentUserId) "You" else otherUserNickname,
                    text = content.text,
                    timestamp = encrypted.sentAtMillis,
                    replyTo = content.replyTo,
                    attachment = content.media?.toAttachment(),
                    systemEvent = sysEvent,
                )
            }
            val pendingTimelineMessages = pendingDirectMessages
                .filterNot { it.messageId in encryptedIds }
                .map { pending ->
                    val content = EncryptedMessageContentCodec.decode(pending.plaintext)
                    Message(
                        id = pending.messageId,
                        senderId = currentUserId,
                        senderNickname = "You",
                        text = content.text,
                        timestamp = pending.sentAtMillis,
                        replyTo = content.replyTo,
                        attachment = content.media?.toAttachment(),
                    )
                }
            val hiddenLegacyIds = encryptedIds + pendingIds
            val messages = (legacyMessages.filterNot { it.id in hiddenLegacyIds } +
                encryptedTimelineMessages +
                pendingTimelineMessages)
                .sortedWith(compareBy<Message> { it.timestamp }.thenBy { it.id })
            return MergedDirectTimeline(
                messages = messages,
                encryptedIds = encryptedIds,
                pendingDirectIds = pendingIds,
            )
        }
    }

    private fun timelineCacheKey(ownerUserId: String, chatId: String): String =
        "$ownerUserId:$chatId"

    private fun cursorPrefs() =
        InChatApplication.instance.getSharedPreferences(CURSOR_PREFS_NAME, Context.MODE_PRIVATE)

    private fun readSavedDeliveredCursor(ownerUserId: String, chatId: String): Long {
        val key = timelineCacheKey(ownerUserId, chatId)
        return deliveredCursorCache[key] ?: cursorPrefs().getLong("$key:delivered", 0L).also {
            deliveredCursorCache[key] = it
        }
    }

    private fun readSavedReadCursor(ownerUserId: String, chatId: String): Long {
        val key = timelineCacheKey(ownerUserId, chatId)
        return readCursorCache[key] ?: cursorPrefs().getLong("$key:read", 0L).also {
            readCursorCache[key] = it
        }
    }

    private fun saveDeliveredCursor(ownerUserId: String, chatId: String, timestamp: Long) {
        val key = timelineCacheKey(ownerUserId, chatId)
        deliveredCursorCache[key] = timestamp
        cursorPrefs().edit().putLong("$key:delivered", timestamp).apply()
    }

    private fun saveReadCursor(ownerUserId: String, chatId: String, timestamp: Long) {
        val key = timelineCacheKey(ownerUserId, chatId)
        readCursorCache[key] = timestamp
        cursorPrefs().edit().putLong("$key:read", timestamp).apply()
    }

    private fun readSavedOwnReadCursor(ownerUserId: String, chatId: String): Long {
        val key = timelineCacheKey(ownerUserId, chatId)
        return ownReadCursorCache[key] ?: cursorPrefs().getLong("$key:ownRead", 0L).also {
            ownReadCursorCache[key] = it
        }
    }

    private fun saveOwnReadCursor(ownerUserId: String, chatId: String, timestamp: Long) {
        if (timestamp <= 0L) return
        val key = timelineCacheKey(ownerUserId, chatId)
        ownReadCursorCache[key] = timestamp
        cursorPrefs().edit().putLong("$key:ownRead", timestamp).apply()
    }

    private fun readSavedRequestStatus(ownerUserId: String, chatId: String): ChatRequestStatus? {
        val key = timelineCacheKey(ownerUserId, chatId)
        requestStatusCache[key]?.let { return it }
        val raw = cursorPrefs().getString("$key:requestStatus", null) ?: return null
        return runCatching { ChatRequestStatus.valueOf(raw) }.getOrNull()?.also {
            requestStatusCache[key] = it
        }
    }

    private fun saveRequestStatus(ownerUserId: String, chatId: String, status: ChatRequestStatus) {
        val key = timelineCacheKey(ownerUserId, chatId)
        requestStatusCache[key] = status
        cursorPrefs().edit().putString("$key:requestStatus", status.name).apply()
    }

    private fun updateTimelineCache(
        ownerUserId: String,
        chatId: String,
    ) {
        if (ownerUserId.isBlank() || chatId.isBlank()) return
        timelineCache[timelineCacheKey(ownerUserId, chatId)] = CachedDirectTimeline(
            messages = _messages.value,
            encryptedMessageIds = _encryptedMessageIds.value,
            pendingDirectMessageIds = _pendingDirectMessageIds.value,
            encryptedDeliveryStatuses = _encryptedDeliveryStatuses.value,
            otherUserDeliveredTimestamp = _otherUserDeliveredTimestamp.value,
            otherUserReadTimestamp = _otherUserReadTimestamp.value,
        )
    }

    private val chatRepository =
        ChatRepository()

    // Incoming Olm messages are persisted separately from the legacy plaintext
    // cache. Observe that encrypted store directly so authenticated E2EE messages
    // can appear in the same conversation timeline without being copied to it.
    private val localChatDatabase by lazy {
        LocalChatDatabase.getInstance(InChatApplication.instance)
    }

    private val encryptedOlmMessageRepository by lazy {
        EncryptedOlmMessageRepository(localChatDatabase.encryptedOlmMessageDao())
    }

    private val encryptedDirectPendingMessageRepository by lazy {
        EncryptedDirectPendingMessageRepository(localChatDatabase.encryptedDirectPendingMessageDao())
    }

    private val encryptedMessageDeliveryStatusRepository by lazy {
        EncryptedMessageDeliveryStatusRepository(
            queueDao = localChatDatabase.olmDeliveryQueueDao(),
            receiptDao = localChatDatabase.olmDeliveryReceiptDao(),
        )
    }

    private val moderationRepository =
        ModerationRepository()

    private val chatRequestRepository =
        ChatRequestRepository()

    private val conversationPreferencesRepository =
        ConversationPreferencesRepository()

    private val userRepository =
        UserRepository()

    private val database =
        FirebaseDatabase.getInstance()

    var currentChatId: String = ""
        private set

    private var currentOtherUserId: String = ""

    private val _messages =
        MutableStateFlow<List<Message>>(
            emptyList()
        )

    private val _pendingDeleteForMeIds = MutableStateFlow<Set<String>>(emptySet())
    private val deleteCommitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _mergedMessages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _mergedMessages.asStateFlow()

    private fun computeMergedMessages(
        chatId: String = currentChatId,
        timeline: List<Message> = _messages.value,
        hiddenIds: Set<String> = _pendingDeleteForMeIds.value,
    ): List<Message> {
        val merged = OptimisticMediaOutbox.mergeWith(chatId, timeline)
        return if (hiddenIds.isEmpty()) merged else merged.filterNot { it.id in hiddenIds }
    }

    // IDs currently sourced from the authenticated encrypted Room timeline.
    // Feature handlers use this to avoid sending those IDs to plaintext RTDB APIs.
    private val _encryptedMessageIds = MutableStateFlow<Set<String>>(emptySet())
    val encryptedMessageIds: StateFlow<Set<String>> =
        _encryptedMessageIds.asStateFlow()

    private val _encryptedDeliveryStatuses =
        MutableStateFlow<Map<String, EncryptedMessageDeliveryStatus>>(emptyMap())
    val encryptedDeliveryStatuses: StateFlow<Map<String, EncryptedMessageDeliveryStatus>> =
        _encryptedDeliveryStatuses.asStateFlow()

    fun isEncryptedMessageForActions(messageId: String): Boolean =
        messageId.isNotBlank() && (
            messageId in _encryptedMessageIds.value ||
                messageId in _pendingDirectMessageIds.value
            )

    private val _messagesLoaded =
        MutableStateFlow(false)

    val messagesLoaded:
            StateFlow<Boolean> =
        _messagesLoaded.asStateFlow()

    // Snapshot of the user's read cursor when this conversation becomes visible.
    // The shared message list uses it only to draw a temporary NEW divider.
    private val _newMessagesAfterTimestamp = MutableStateFlow<Long?>(null)
    val newMessagesAfterTimestamp: StateFlow<Long?> =
        _newMessagesAfterTimestamp.asStateFlow()

    private var readCursorRefreshJob: Job? = null
    private var isReadCursorCapturePending = false
    private var readMarkIssuedForCursorCapture = false

    private val _hasOlderMessages = MutableStateFlow(false)
    val hasOlderMessages: StateFlow<Boolean> = _hasOlderMessages.asStateFlow()

    private val _isLoadingOlderMessages = MutableStateFlow(false)
    val isLoadingOlderMessages: StateFlow<Boolean> =
        _isLoadingOlderMessages.asStateFlow()

    private var hasRequestedOlderMessages = false
    private var isChatVisible = false
    private var activeTypingUserId = ""

    private val _chatReady =
        MutableStateFlow(false)

    val chatReady: StateFlow<Boolean> =
        _chatReady.asStateFlow()

    private val _chatInitializationError =
        MutableStateFlow<String?>(null)

    val chatInitializationError: StateFlow<String?> =
        _chatInitializationError.asStateFlow()

    // A ready flag must be tied to the conversation that was initialized.
    private val _readyChatId = MutableStateFlow("")

    val readyChatId: StateFlow<String> =
        _readyChatId.asStateFlow()

    private val _otherUserDeliveredTimestamp =
        MutableStateFlow(0L)

    val otherUserDeliveredTimestamp: StateFlow<Long> =
        _otherUserDeliveredTimestamp.asStateFlow()

    private val _otherUserReadTimestamp = MutableStateFlow(0L)

    private val _readReceiptsEnabled =
        MutableStateFlow(true)

    val readReceiptsEnabled:
            StateFlow<Boolean> =
        _readReceiptsEnabled.asStateFlow()

    val otherUserReadTimestamp:
            StateFlow<Long> =
        _otherUserReadTimestamp
            .asStateFlow()

    private val _otherUserPresence =
        MutableStateFlow(
            Presence()
        )

    val otherUserPresence:
            StateFlow<Presence> =
        _otherUserPresence
            .asStateFlow()

    private val _otherUserTyping =
        MutableStateFlow(false)

    private val _typingIndicatorEnabled =
        MutableStateFlow(true)

    val typingIndicatorEnabled:
            StateFlow<Boolean> =
        _typingIndicatorEnabled.asStateFlow()

    val otherUserTyping:
            StateFlow<Boolean> =
        _otherUserTyping.asStateFlow()

    private val _blockState =
        MutableStateFlow(
            BlockState.NONE
        )

    val blockState:
            StateFlow<BlockState> =
        _blockState.asStateFlow()

    private val _requestState =
        MutableStateFlow(
            ChatRequestState()
        )

    val requestState:
            StateFlow<ChatRequestState> =
        _requestState.asStateFlow()

    /*
     * =========================================================
     * CONNECTION STATE
     * =========================================================
     *
     * Firebase provides /.info/connected specifically for
     * knowing whether this client currently has a realtime
     * database connection.
     */
    private val _isConnected =
        MutableStateFlow(false)

    val isConnected:
            StateFlow<Boolean> =
        _isConnected.asStateFlow()

    private val _legacyPendingMessageIds = MutableStateFlow<Set<String>>(emptySet())
    private val _pendingDirectMessageIds = MutableStateFlow<Set<String>>(emptySet())
    private val _failedDirectMessageIds = MutableStateFlow<Set<String>>(emptySet())
    private val _pendingMessageIds = MutableStateFlow<Set<String>>(emptySet())

    val pendingMessageIds: StateFlow<Set<String>> = _pendingMessageIds.asStateFlow()

    private var connectionListenerJob:
            Job? = null

    /*
     * =========================================================
     * REPLY STATE
     * =========================================================
     */
    private val _replyingTo =
        MutableStateFlow<Message?>(
            null
        )

    val replyingTo:
            StateFlow<Message?> =
        _replyingTo.asStateFlow()

    /*
     * =========================================================
     * EDIT STATE
     * =========================================================
     */
    private val _editingMessage =
        MutableStateFlow<Message?>(
            null
        )

    val editingMessage:
            StateFlow<Message?> =
        _editingMessage.asStateFlow()

    private var initializationJob:
            Job? = null

    private var deliveryListenerJob:
            Job? = null

    private var listenerJob:
            Job? = null

    private var encryptedDeliveryStatusJob: Job? = null

    private var encryptedTrustRetryJob: Job? = null

    private var localMessagesJob:
            Job? = null

    private var pendingMessagesJob:
            Job? = null

    private var readListenerJob:
            Job? = null

    private var readReceiptPreferenceJob:
            Job? = null

    private var presenceJob:
            Job? = null

    private var typingListenerJob:
            Job? = null

    private var typingPreferenceJob:
            Job? = null

    private var typingResetJob:
            Job? = null

    private var blockListenerJob:
            Job? = null

    private var requestStateJob:
            Job? = null

    private var initializedChatId =
        ""

    private var initializedChatOwnerUserId =
        ""

    private var initializingChatId =
        ""

    private var initializingChatOwnerUserId =
        ""

    private var lastMarkedReadTimestamp =
        0L

    // Avoid writing the same delivered cursor on every Room/Firebase emission.
    private var lastMarkedDeliveredTimestamp =
        0L

    init {
        startConnectionListener()
        viewModelScope.launch {
            combine(_messages, OptimisticMediaOutbox.entries, _pendingDeleteForMeIds) { timeline, _, hiddenIds ->
                computeMergedMessages(currentChatId, timeline, hiddenIds)
            }.collect { merged ->
                _mergedMessages.value = merged
            }
        }
    }

    /*
     * =========================================================
     * CONNECTION LISTENER
     * =========================================================
     */
    private fun startConnectionListener() {

        connectionListenerJob?.cancel()

        connectionListenerJob =
            viewModelScope.launch {

                val connectedRef =
                    database
                        .getReference(
                            ".info/connected"
                        )

                val listener =
                    object :
                        ValueEventListener {

                        override fun onDataChange(
                            snapshot:
                            DataSnapshot
                        ) {

                            val connected = snapshot.getValue(Boolean::class.java) ?: false
                            val wasConnected = _isConnected.value
                            _isConnected.value = connected
                            if (connected && !wasConnected) {
                                val ownerUserId = FirebaseAuth.getInstance().currentUser?.uid
                                if (!ownerUserId.isNullOrBlank()) {
                                    viewModelScope.launch(Dispatchers.IO) {
                                        try {
                                            EncryptedOlmDeviceWorkScheduler.scheduleImmediateRecovery(
                                                InChatApplication.instance,
                                                ownerUserId,
                                            )
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (error: Exception) {
                                            Log.w(
                                                "ChatViewModel",
                                                "Encrypted outbox could not be woken after reconnect.",
                                                error,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        override fun onCancelled(
                            error:
                            DatabaseError
                        ) {

                            Log.e(
                                "ChatViewModel",
                                "Connection listener cancelled",
                                error.toException()
                            )

                            _isConnected.value =
                                false
                        }
                    }

                connectedRef
                    .addValueEventListener(
                        listener
                    )

                try {

                    awaitCancellation()

                } finally {

                    connectedRef
                        .removeEventListener(
                            listener
                        )
                }
            }
    }

    /*
     * =========================================================
     * START LISTENING
     * =========================================================
     */
    fun startListening(
        currentUserId: String,
        otherUserId: String,
        otherUserNickname: String = "User"
    ) {
        if (
            currentUserId.isBlank() ||
            otherUserId.isBlank() ||
            currentUserId == otherUserId
        ) {
            Log.e(
                "ChatViewModel",
                "Invalid participants"
            )
            _chatReady.value = false
            _readyChatId.value = ""
            _chatInitializationError.value = "Invalid chat participants."
            return
        }

        val chatId =
            chatRepository.getChatRoomId(
                currentUserId,
                otherUserId
            )

        // A conversation ID is shared by both participants. Include the
        // authenticated owner in the listener identity so switching accounts
        // cannot reuse the previous account's initialized chat state.
        if (
            (initializedChatId == chatId && initializedChatOwnerUserId == currentUserId) ||
            (initializingChatId == chatId && initializingChatOwnerUserId == currentUserId)
        ) {
            return
        }

        if (currentChatId.isNotBlank() && activeTypingUserId.isNotBlank()) {
            clearTypingState(activeTypingUserId, currentChatId)
        }
        hasRequestedOlderMessages = false
        _hasOlderMessages.value = false
        _isLoadingOlderMessages.value = false

        // Stop any previous conversation listeners before switching chats.
        initializationJob?.cancel()
        listenerJob?.cancel()
        encryptedDeliveryStatusJob?.cancel()
        encryptedTrustRetryJob?.cancel()
        _encryptedDeliveryStatuses.value = emptyMap()
        localMessagesJob?.cancel()
        pendingMessagesJob?.cancel()
        deliveryListenerJob?.cancel()
        readListenerJob?.cancel()
        readReceiptPreferenceJob?.cancel()
        presenceJob?.cancel()
        typingListenerJob?.cancel()
        typingPreferenceJob?.cancel()
        typingResetJob?.cancel()
        blockListenerJob?.cancel()
        requestStateJob?.cancel()
        val savedRequestStatus = readSavedRequestStatus(currentUserId, chatId)
        val cachedTimeline = timelineCache[timelineCacheKey(currentUserId, chatId)]
        val cachedLegacy = if (cachedTimeline == null) chatRepository.getCachedMessages(chatId) else null
        val initialRequestStatus = savedRequestStatus
            ?: if (
                (cachedTimeline != null && cachedTimeline.messages.isNotEmpty()) ||
                (cachedLegacy != null && cachedLegacy.isNotEmpty())
            ) {
                ChatRequestStatus.ACCEPTED
            } else {
                ChatRequestStatus.NONE
            }
        _requestState.value = ChatRequestState(status = initialRequestStatus)

        currentChatId = chatId
        currentOtherUserId = otherUserId
        readCursorRefreshJob?.cancel()
        readCursorRefreshJob = null
        _newMessagesAfterTimestamp.value = readSavedOwnReadCursor(currentUserId, chatId).takeIf { it > 0L }
        isReadCursorCapturePending = true
        readMarkIssuedForCursorCapture = false
        _encryptedMessageIds.value = emptySet()
        _encryptedDeliveryStatuses.value = emptyMap()
        _legacyPendingMessageIds.value = emptySet()
        _pendingDirectMessageIds.value = emptySet()
        _failedDirectMessageIds.value = emptySet()
        _pendingMessageIds.value = emptySet()
        _pendingDeleteForMeIds.value = emptySet()

        // Restore the per-chat pending indicators from the legacy and encrypted local outboxes.
        pendingMessagesJob = viewModelScope.launch {
            try {
                chatRepository.observePendingMessageIds(chatId).collect { pendingIds ->
                    if (currentChatId == chatId) {
                        _legacyPendingMessageIds.value = pendingIds
                        _pendingMessageIds.value = pendingIds + _pendingDirectMessageIds.value
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ChatViewModel", "Pending message state could not be observed", e)
            }
        }

        initializedChatId = ""
        initializedChatOwnerUserId = ""
        initializingChatId = chatId
        initializingChatOwnerUserId = currentUserId
        _chatReady.value = false
        _readyChatId.value = ""
        _chatInitializationError.value = null

        lastMarkedReadTimestamp = 0L
        lastMarkedDeliveredTimestamp = 0L

        // Populate synchronously from the in-memory decrypted timeline cache (or
        // legacy cache) and saved read/delivery cursors so messages and green/grey
        // check marks render on frame 0 without waiting for Room or RTDB.
        if (cachedTimeline != null) {
            _messages.value = cachedTimeline.messages
            _encryptedMessageIds.value = cachedTimeline.encryptedMessageIds
            _pendingDirectMessageIds.value = cachedTimeline.pendingDirectMessageIds
            _pendingMessageIds.value = _legacyPendingMessageIds.value + cachedTimeline.pendingDirectMessageIds
            _encryptedDeliveryStatuses.value = cachedTimeline.encryptedDeliveryStatuses
            _otherUserDeliveredTimestamp.value = cachedTimeline.otherUserDeliveredTimestamp
            _otherUserReadTimestamp.value = cachedTimeline.otherUserReadTimestamp
            _messagesLoaded.value = true
            _readyChatId.value = chatId
            _chatReady.value = true
        } else {
            _messages.value = cachedLegacy ?: emptyList()
            _messagesLoaded.value = !cachedLegacy.isNullOrEmpty()
            _otherUserDeliveredTimestamp.value = readSavedDeliveredCursor(currentUserId, chatId)
            _otherUserReadTimestamp.value = readSavedReadCursor(currentUserId, chatId)
            if ((cachedLegacy != null && cachedLegacy.isNotEmpty()) || savedRequestStatus != null) {
                _readyChatId.value = chatId
                _chatReady.value = true
            }
        }
        _hasOlderMessages.value = false
        _mergedMessages.value = computeMergedMessages(chatId = chatId, timeline = _messages.value)

        // Pre-warm our published public key and refresh the peer's public key
        // in the background so reinstalls/key rotations are picked up automatically.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                SimpleE2eeKeyManager.ensureMyPublicKeyPublished(currentUserId)
                SimpleE2eeKeyManager.getPeerPublicKeyBase64(otherUserId, forceRefresh = true)
            }
        }

        // Read Room immediately (legacy + encrypted + pending), independently of
        // the Firebase ensureChat() network check, so opening a chat has 0 network wait.
        localMessagesJob = viewModelScope.launch {
            try {
                combine(
                    chatRepository.getLocalMessagesFlow(chatId),
                    encryptedOlmMessageRepository.observeMessages(
                        ownerUserId = currentUserId,
                        conversationId = chatId,
                    ),
                    encryptedDirectPendingMessageRepository.observePendingOutgoingIntents(
                        ownerUserId = currentUserId,
                        conversationId = chatId,
                        peerUserId = otherUserId,
                    ),
                ) { legacyMessages, encryptedMessages, pendingDirectMessages ->
                    mergeDirectTimeline(
                        currentUserId = currentUserId,
                        otherUserNickname = otherUserNickname,
                        legacyMessages = legacyMessages,
                        encryptedMessages = encryptedMessages,
                        pendingDirectMessages = pendingDirectMessages,
                    )
                }.distinctUntilChanged().flowOn(Dispatchers.IO).collect { merged ->
                    if (currentChatId == chatId) {
                        _encryptedMessageIds.value = merged.encryptedIds
                        _pendingDirectMessageIds.value = merged.pendingDirectIds
                        _pendingMessageIds.value = _legacyPendingMessageIds.value + merged.pendingDirectIds
                        val localMessages = merged.messages
                        _messages.value = localMessages
                        _messagesLoaded.value = true
                        if (!hasRequestedOlderMessages) {
                            _hasOlderMessages.value = false
                        }
                        updateTimelineCache(currentUserId, chatId)
                        if (
                            isChatVisible &&
                            !isReadCursorCapturePending &&
                            _chatReady.value &&
                            _readyChatId.value == chatId
                        ) {
                            val newestIncoming = localMessages
                                .asSequence()
                                .filter { it.senderId != currentUserId && it.timestamp > 0L }
                                .maxOfOrNull { it.timestamp }
                                ?: 0L
                            if (newestIncoming > lastMarkedReadTimestamp) {
                                lastMarkedReadTimestamp = newestIncoming
                                markConversationRead(currentUserId)
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ChatViewModel", "Local message cache could not be observed", e)
            }
        }

        // Start Room delivery-status observation immediately alongside messages so
        // check marks render in the same frame instead of popping in after ensureChat().
        encryptedDeliveryStatusJob = viewModelScope.launch {
            try {
                combine(
                    encryptedMessageDeliveryStatusRepository.observeConversation(
                        ownerUserId = currentUserId,
                        recipientUserId = otherUserId,
                        conversationId = chatId,
                    ),
                    _failedDirectMessageIds,
                ) { statuses, failedIds ->
                    if (failedIds.isEmpty()) {
                        statuses
                    } else {
                        statuses.toMutableMap().apply {
                            failedIds.forEach { failedId ->
                                val current = this[failedId]
                                if (
                                    current == null ||
                                    current == EncryptedMessageDeliveryStatus.NOT_TRACKED ||
                                    current == EncryptedMessageDeliveryStatus.WAITING ||
                                    current == EncryptedMessageDeliveryStatus.SENDING
                                ) {
                                    this[failedId] = EncryptedMessageDeliveryStatus.FAILED
                                }
                            }
                        }
                    }
                }.collect { statuses ->
                    if (
                        currentChatId == chatId &&
                        FirebaseAuth.getInstance().currentUser?.uid == currentUserId
                    ) {
                        _encryptedDeliveryStatuses.value = statuses
                        updateTimelineCache(currentUserId, chatId)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (currentChatId == chatId) {
                    _encryptedDeliveryStatuses.value = emptyMap()
                }
                Log.e(
                    "ChatViewModel",
                    "Encrypted direct-message delivery state could not be observed",
                    error,
                )
            }
        }

        _readReceiptsEnabled.value = true
        _otherUserTyping.value = false
        _typingIndicatorEnabled.value = true
        _otherUserPresence.value = Presence()
        _blockState.value = BlockState.NONE
        _replyingTo.value = null
        _editingMessage.value = null

        // Start independent user-level listeners immediately without waiting
        // for ensureChat()'s network round-trip.
        startReadReceiptPreferenceListener(currentUserId = currentUserId)
        startPresenceListener(otherUserId = otherUserId)
        startTypingPreferenceListener(currentUserId = currentUserId)
        startBlockListener(currentUserId = currentUserId, otherUserId = otherUserId)

        /*
         * Create/confirm the direct-chat record BEFORE starting
         * listeners that are protected by participant-based RTDB rules.
         * Otherwise the first theme/message reads can be denied while
         * the chat node does not exist yet.
         */
        initializationJob =
            viewModelScope.launch {
                try {
                    Log.d(
                        "ChatViewModel",
                        "Ensuring direct chat exists: $chatId"
                    )

                    val result =
                        chatRepository.ensureChat(
                            currentUserId = currentUserId,
                            otherUserId = otherUserId
                        )

                    if (result.isFailure) {
                        throw result.exceptionOrNull()
                            ?: IllegalStateException(
                                "Could not initialize this conversation."
                            )
                    }

                    if (
                        initializingChatId != chatId ||
                        initializingChatOwnerUserId != currentUserId
                    ) {
                        return@launch
                    }

                    // Capture the prior cursor asynchronously. Message delivery and
                    // chat readiness must not wait for this UI-only lookup.
                    // The read-mark paths stay gated until the snapshot completes.

                    // The Firebase chat node now exists, so participant-only
                    // message, receipt, typing and theme reads are authorized.
                    initializedChatId = chatId
                    initializedChatOwnerUserId = currentUserId
                    initializingChatId = ""
                    initializingChatOwnerUserId = ""
                    captureConversationReadCursor(currentUserId, chatId)

                    // Preference listeners below deliver these settings asynchronously.
                    // They must not delay the chat becoming send-ready.

                    startMessageListener(
                        chatId = chatId,
                        currentUserId = currentUserId,
                        otherUserId = otherUserId,
                        otherUserNickname = otherUserNickname
                    )

                    // Encrypted Room outbox workers own delivery recovery.
                    startDeliveryListener(
                        chatId = chatId,
                        otherUserId = otherUserId
                    )

                    startReadListener(
                        chatId = chatId,
                        otherUserId = otherUserId
                    )

                    startTypingListener(
                        chatId = chatId,
                        otherUserId = otherUserId
                    )

                    startRequestStateListener(
                        chatId = chatId,
                        currentUserId = currentUserId,
                        otherUserId = otherUserId
                    )

                    _readyChatId.value = chatId
                    _chatReady.value = true

                    if (
                        isChatVisible &&
                        !isReadCursorCapturePending &&
                        !readMarkIssuedForCursorCapture
                    ) {
                        markVisibleConversationRead(currentUserId)
                    }

                    Log.d(
                        "ChatViewModel",
                        "Direct chat is ready: $chatId"
                    )
                } catch (
                    e: kotlinx.coroutines.CancellationException
                ) {
                    throw e
                } catch (e: Exception) {
                    Log.e(
                        "ChatViewModel",
                        "Direct chat initialization failed: $chatId",
                        e
                    )

                    // A cancelled/late initialization from the previous account
                    // must not overwrite the new account's chat-ready state.
                    val stillOwnsInitialization =
                        (initializingChatId == chatId &&
                            initializingChatOwnerUserId == currentUserId) ||
                            (initializedChatId == chatId &&
                                initializedChatOwnerUserId == currentUserId)
                    if (stillOwnsInitialization) {
                        if (
                            initializingChatId == chatId &&
                            initializingChatOwnerUserId == currentUserId
                        ) {
                            initializingChatId = ""
                            initializingChatOwnerUserId = ""
                        }

                        if (
                            initializedChatId == chatId &&
                            initializedChatOwnerUserId == currentUserId
                        ) {
                            initializedChatId = ""
                            initializedChatOwnerUserId = ""
                        }

                        if (_readyChatId.value == chatId) {
                            _readyChatId.value = ""
                        }
                        isReadCursorCapturePending = false
                        _chatReady.value = false
                        _chatInitializationError.value =
                            e.localizedMessage ?: "Could not initialize this conversation."
                        _messagesLoaded.value = true
                    }
                } finally {
                    if (
                        initializingChatId == chatId &&
                        initializingChatOwnerUserId == currentUserId
                    ) {
                        initializingChatId = ""
                        initializingChatOwnerUserId = ""
                    }
                }
            }
    }

    /*
     * =========================================================
     * MESSAGE LISTENER
     * =========================================================
     */
    private fun retryFailedDirectDeliveriesForTrustedDevices(
        ownerUserId: String,
        recipientUserId: String,
        conversationId: String,
    ) {
        if (
            currentChatId != conversationId ||
            FirebaseAuth.getInstance().currentUser?.uid != ownerUserId
        ) return

        viewModelScope.launch {
            try {
                val appContext = InChatApplication.instance
                val identityAndTrustedDevices = withContext(Dispatchers.IO) {
                    val senderDeviceId = DeviceIdentityRepository(appContext)
                        .existingDeviceIdForDelivery()
                        ?: return@withContext null
                    val trust = TrustedDeviceRepository(appContext)
                    val trustedDeviceIds = DeviceKeyDirectoryRepository()
                        .getUserDevices(recipientUserId)
                        .filter { device ->
                            trust.isVerified(
                                peerUserId = recipientUserId,
                                peerDeviceId = device.deviceId,
                                peerEd25519IdentityKey = device.ed25519IdentityKey,
                            )
                        }
                        .map { it.deviceId }
                    senderDeviceId to trustedDeviceIds
                } ?: return@launch

                val senderDeviceId = identityAndTrustedDevices.first
                val trustedDeviceIds = identityAndTrustedDevices.second
                if (
                    trustedDeviceIds.isEmpty() ||
                    currentChatId != conversationId ||
                    FirebaseAuth.getInstance().currentUser?.uid != ownerUserId
                ) return@launch

                val dao = localChatDatabase.olmDeliveryQueueDao()
                val queue = OlmDeliveryQueue(
                    RoomOlmDeliveryQueueStore(
                        database = localChatDatabase,
                        dao = dao,
                    ),
                )
                val retriedCount = withContext(Dispatchers.IO) {
                    val failed = dao.getFailedDirectDeliveriesForTrustedDevices(
                        ownerUserId = ownerUserId,
                        senderDeviceId = senderDeviceId,
                        recipientUserId = recipientUserId,
                        conversationId = conversationId,
                        trustedRecipientDeviceIds = trustedDeviceIds,
                    )
                    val now = System.currentTimeMillis()
                    failed.count { delivery ->
                        queue.retryFailed(delivery.toDelivery(), now)
                    }
                }
                if (
                    retriedCount > 0 &&
                    currentChatId == conversationId &&
                    FirebaseAuth.getInstance().currentUser?.uid == ownerUserId
                ) {
                    EncryptedOlmDeliveryWorker.scheduleRecoveryAfterTrustChange(
                        context = appContext,
                        ownerUserId = ownerUserId,
                        senderDeviceId = senderDeviceId,
                    )
                    Log.i(
                        "ChatViewModel",
                        "Requeued $retriedCount original encrypted delivery(s) after recipient SAS trust changed.",
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(
                    "ChatViewModel",
                    "Could not recover failed encrypted deliveries after trust changed.",
                    error,
                )
            }
        }
    }

    private fun startMessageListener(
        chatId: String,
        currentUserId: String,
        otherUserId: String,
        otherUserNickname: String
    ) {
        encryptedTrustRetryJob?.cancel()
        encryptedTrustRetryJob = viewModelScope.launch {
            try {
                TrustedDeviceRepository(InChatApplication.instance)
                    .observeTrustChanges()
                    .onStart { emit(Unit) }
                    .collect {
                        if (
                            currentChatId == chatId &&
                            FirebaseAuth.getInstance().currentUser?.uid == currentUserId
                        ) {
                            retryFailedDirectDeliveriesForTrustedDevices(
                                ownerUserId = currentUserId,
                                recipientUserId = otherUserId,
                                conversationId = chatId,
                            )
                        }
                    }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(
                    "ChatViewModel",
                    "Direct-message trust-change retry observer stopped.",
                    error,
                )
            }
        }

        localMessagesJob?.cancel()
        localMessagesJob = null
        listenerJob?.cancel()

        listenerJob =
            viewModelScope.launch {
                // Sync encrypted RTDB messages directly into Room in real time (~150 ms).
                launch {
                    DirectE2eeMessageService
                        .observeAndSyncDirectMessages(
                            chatId = chatId,
                            currentUserId = currentUserId,
                            peerUserId = otherUserId,
                            otherUserNickname = otherUserNickname,
                        )
                        .collect()
                }

                try {

                    combine(
                        chatRepository.getMessagesFlow(chatId),
                        encryptedOlmMessageRepository.observeMessages(
                            ownerUserId = currentUserId,
                            conversationId = chatId
                        ),
                        encryptedDirectPendingMessageRepository.observePendingOutgoingIntents(
                            ownerUserId = currentUserId,
                            conversationId = chatId,
                            peerUserId = otherUserId,
                        ),
                    ) { legacyMessages, encryptedMessages, pendingDirectMessages ->
                        mergeDirectTimelineMessages(
                            chatId = chatId,
                            currentUserId = currentUserId,
                            otherUserNickname = otherUserNickname,
                            legacyMessages = legacyMessages,
                            encryptedMessages = encryptedMessages,
                            pendingDirectMessages = pendingDirectMessages,
                        )
                    }
                        .distinctUntilChanged()
                        .collect { messageList ->

                            _messages.value =
                                messageList

                            _messagesLoaded.value = true

                            if (!hasRequestedOlderMessages) {
                                _hasOlderMessages.value = false
                            }
                            updateTimelineCache(currentUserId, chatId)

                            // One pass finds the newest incoming message for both
                            // delivery and read cursors. The old code scanned the
                            // same list twice and wrote the delivery cursor on every
                            // local-cache and Firebase snapshot emission.
                            val newestOtherMessage = messageList
                                .asSequence()
                                .filter {
                                    it.senderId != currentUserId &&
                                        it.timestamp > 0L
                                }
                                .maxOfOrNull { it.timestamp }
                                ?: 0L

                            if (newestOtherMessage > lastMarkedDeliveredTimestamp) {
                                lastMarkedDeliveredTimestamp = newestOtherMessage
                                markDelivered(
                                    currentUserId = currentUserId,
                                    timestamp = newestOtherMessage
                                )
                            }

                            if (
                                isChatVisible &&
                                newestOtherMessage > lastMarkedReadTimestamp
                            ) {
                                if (!isReadCursorCapturePending) {
                                    lastMarkedReadTimestamp = newestOtherMessage
                                    readMarkIssuedForCursorCapture = true
                                    markConversationRead(currentUserId)
                                } else if (_readReceiptsEnabled.value) {
                                    viewModelScope.launch {
                                        chatRepository.markReadReceiptImmediately(
                                            currentUserId = currentUserId,
                                            chatId = chatId,
                                            sendReadReceipt = true,
                                        )
                                    }
                                }
                            }

                            val currentEditingId =
                                _editingMessage
                                    .value
                                    ?.id

                            if (
                                currentEditingId != null &&
                                messageList.none {
                                    it.id ==
                                            currentEditingId
                                }
                            ) {

                                _editingMessage.value =
                                    null
                            }

                            Log.d(
                                "ChatViewModel",
                                "Messages received: " +
                                        messageList.size
                            )
                        }

                } catch (
                    e:
                    kotlinx.coroutines.CancellationException
                ) {

                    throw e

                } catch (e: Exception) {

                    Log.e(
                        "ChatViewModel",
                        "Message listener failed",
                        e
                    )

                    _messagesLoaded.value =
                        true
                }
            }
    }

    private fun startDeliveryListener(
        chatId: String,
        otherUserId: String
    ) {
        deliveryListenerJob?.cancel()

        deliveryListenerJob =
            viewModelScope.launch {
                try {
                    chatRepository
                        .getOtherUserDeliveredTimestampFlow(chatId, otherUserId)
                        .collect { timestamp ->
                            _otherUserDeliveredTimestamp.value = timestamp
                            val ownerId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                            if (ownerId.isNotBlank()) {
                                saveDeliveredCursor(ownerId, chatId, timestamp)
                                if (currentChatId == chatId) {
                                    updateTimelineCache(ownerId, chatId)
                                }
                            }
                        }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("ChatViewModel", "Delivery listener failed", e)
                }
            }
    }

    private fun markDelivered(
        currentUserId: String,
        timestamp: Long
    ) {
        val chatId = currentChatId
        if (chatId.isBlank()) return
        viewModelScope.launch {
            val result = chatRepository.markConversationDelivered(
                currentUserId = currentUserId,
                chatId = chatId,
                timestamp = timestamp
            )
            if (result.isFailure) {
                if (currentChatId == chatId && lastMarkedDeliveredTimestamp == timestamp) {
                    lastMarkedDeliveredTimestamp = 0L
                }
                Log.w(
                    "ChatViewModel",
                    "Could not update delivery cursor for $chatId",
                    result.exceptionOrNull()
                )
            }
        }
    }

    /*
     * =========================================================
     * READ RECEIPT LISTENER
     * =========================================================
     */
    private fun startReadListener(
        chatId: String,
        otherUserId: String
    ) {
        readListenerJob?.cancel()
        readListenerJob = viewModelScope.launch {
            try {
                combine(
                    userRepository.observeReadReceiptsVisible(otherUserId),
                    blockState
                ) { visible, block -> visible && block == BlockState.NONE }
                    .collectLatest { canObserve ->
                        val ownerId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                        if (!canObserve) {
                            _otherUserReadTimestamp.value = 0L
                            if (ownerId.isNotBlank()) {
                                saveReadCursor(ownerId, chatId, 0L)
                                if (currentChatId == chatId) {
                                    updateTimelineCache(ownerId, chatId)
                                }
                            }
                        } else {
                            chatRepository
                                .getOtherUserReadTimestampFlow(chatId, otherUserId)
                                .collect { timestamp ->
                                    _otherUserReadTimestamp.value = timestamp
                                    if (ownerId.isNotBlank()) {
                                        saveReadCursor(ownerId, chatId, timestamp)
                                        if (currentChatId == chatId) {
                                            updateTimelineCache(ownerId, chatId)
                                        }
                                    }
                                }
                        }
                    }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ChatViewModel", "Read listener failed", e)
            }
        }
    }

    /*
     * =========================================================
     * READ RECEIPT PREFERENCE LISTENER
     * =========================================================
     */
    private fun startReadReceiptPreferenceListener(
        currentUserId: String
    ) {

        readReceiptPreferenceJob?.cancel()

        readReceiptPreferenceJob =
            viewModelScope.launch {

                try {

                    userRepository
                        .observeReadReceiptsVisible(
                            currentUserId
                        )
                        .collect { enabled ->

                            _readReceiptsEnabled.value =
                                enabled

                            if (!enabled) {
                                val chatId = currentChatId
                                viewModelScope.launch {
                                    chatRepository.clearReadReceipt(
                                        currentUserId,
                                        chatId
                                    )
                                }
                            } else if (
                                isChatVisible &&
                                !isReadCursorCapturePending &&
                                _chatReady.value &&
                                _readyChatId.value == currentChatId
                            ) {
                                readMarkIssuedForCursorCapture = true
                                markConversationRead(currentUserId)
                            }
                        }

                } catch (
                    e:
                    kotlinx.coroutines.CancellationException
                ) {

                    throw e

                } catch (e: Exception) {

                    Log.e(
                        "ChatViewModel",
                        "Read receipt preference listener failed",
                        e
                    )
                }
            }
    }

    /*
     * =========================================================
     * TYPING PREFERENCE LISTENER
     * =========================================================
     */
    private fun startTypingPreferenceListener(
        currentUserId: String
    ) {

        typingPreferenceJob?.cancel()

        typingPreferenceJob =
            viewModelScope.launch {

                try {

                    userRepository
                        .observeTypingIndicatorVisible(
                            currentUserId
                        )
                        .collect { enabled ->

                            _typingIndicatorEnabled.value =
                                enabled

                            if (!enabled) {

                                typingResetJob?.cancel()

                                database
                                    .getReference(
                                        "typing"
                                    )
                                    .child(
                                        currentChatId
                                    )
                                    .child(
                                        currentUserId
                                    )
                                    .setValue(
                                        false
                                    )
                            }
                        }

                } catch (
                    e:
                    kotlinx.coroutines.CancellationException
                ) {

                    throw e

                } catch (e: Exception) {

                    Log.e(
                        "ChatViewModel",
                        "Typing preference listener failed",
                        e
                    )
                }
            }
    }

    /*
     * =========================================================
     * PRESENCE LISTENER
     * =========================================================
     */
    private fun startPresenceListener(
        otherUserId: String
    ) {

        presenceJob?.cancel()

        presenceJob =
            viewModelScope.launch {

                try {

                    PresenceRepository
                        .observePresence(
                            otherUserId
                        )
                        .collect { presence ->

                            _otherUserPresence
                                .value =
                                presence
                        }

                } catch (
                    e:
                    kotlinx.coroutines.CancellationException
                ) {

                    throw e

                } catch (e: Exception) {

                    Log.e(
                        "ChatViewModel",
                        "Presence listener failed",
                        e
                    )
                }
            }
    }

    /*
     * =========================================================
     * BLOCK LISTENER
     * =========================================================
     */
    private fun startBlockListener(
        currentUserId: String,
        otherUserId: String
    ) {

        blockListenerJob?.cancel()

        blockListenerJob =
            viewModelScope.launch {

                val myBlockRef =
                    database
                        .getReference(
                            "blockedUsers"
                        )
                        .child(
                            currentUserId
                        )
                        .child(
                            otherUserId
                        )

                val theirBlockRef =
                    database
                        .getReference(
                            "blockedUsers"
                        )
                        .child(
                            otherUserId
                        )
                        .child(
                            currentUserId
                        )



                var iBlockedThem =
                    false

                var theyBlockedMe =
                    false

                fun updateBlockState() {

                    _blockState.value =
                        when {

                            iBlockedThem ->
                                BlockState.I_BLOCKED_THEM

                            theyBlockedMe ->
                                BlockState.THEY_BLOCKED_ME

                            else ->
                                BlockState.NONE
                        }

                    if (
                        iBlockedThem ||
                        theyBlockedMe
                    ) {

                        typingResetJob?.cancel()

                        _otherUserTyping.value =
                            false

                        _replyingTo.value =
                            null

                        _editingMessage.value =
                            null

                        database
                            .getReference(
                                "typing"
                            )
                            .child(
                                currentChatId
                            )
                            .child(
                                currentUserId
                            )
                            .setValue(
                                false
                            )
                    }
                }

                val myBlockListener =
                    object :
                        ValueEventListener {

                        override fun onDataChange(
                            snapshot:
                            DataSnapshot
                        ) {

                            iBlockedThem =
                                snapshot.exists()

                            updateBlockState()
                        }

                        override fun onCancelled(
                            error:
                            DatabaseError
                        ) {

                            Log.e(
                                "ChatViewModel",
                                "Own block listener cancelled",
                                error.toException()
                            )
                        }
                    }

                val theirBlockListener =
                    object :
                        ValueEventListener {

                        override fun onDataChange(
                            snapshot:
                            DataSnapshot
                        ) {

                            theyBlockedMe =
                                snapshot.exists()

                            updateBlockState()
                        }

                        override fun onCancelled(
                            error:
                            DatabaseError
                        ) {

                            Log.e(
                                "ChatViewModel",
                                "Incoming block listener cancelled",
                                error.toException()
                            )
                        }
                    }

                myBlockRef
                    .addValueEventListener(
                        myBlockListener
                    )

                theirBlockRef
                    .addValueEventListener(
                        theirBlockListener
                    )

                try {

                    awaitCancellation()

                } finally {

                    myBlockRef
                        .removeEventListener(
                            myBlockListener
                        )

                    theirBlockRef
                        .removeEventListener(
                            theirBlockListener
                        )
                }
            }
    }

    /*
     * =========================================================
     * TYPING LISTENER
     * =========================================================
     */
    private fun startTypingListener(
        chatId: String,
        otherUserId: String
    ) {

        typingListenerJob?.cancel()

        typingListenerJob =
            viewModelScope.launch {

                val typingRef =
                    database
                        .getReference(
                            "typing"
                        )
                        .child(
                            chatId
                        )
                        .child(
                            otherUserId
                        )


                val listener =
                    object :
                        ValueEventListener {

                        override fun onDataChange(
                            snapshot:
                            DataSnapshot
                        ) {

                            if (
                                _blockState.value !=
                                BlockState.NONE
                            ) {

                                _otherUserTyping.value =
                                    false

                                return
                            }

                            _otherUserTyping.value =
                                snapshot.getValue(
                                    Boolean::class.java
                                ) ?: false
                        }

                        override fun onCancelled(
                            error:
                            DatabaseError
                        ) {

                            Log.e(
                                "ChatViewModel",
                                "Typing listener cancelled",
                                error.toException()
                            )
                        }
                    }

                typingRef
                    .addValueEventListener(
                        listener
                    )

                try {

                    awaitCancellation()

                } finally {

                    typingRef
                        .removeEventListener(
                            listener
                        )
                }
            }
    }

    /*
     * =========================================================
     * REPLY SELECTION
     * =========================================================
     */
    fun setReplyingTo(
        message: Message
    ) {

        if (
            _blockState.value !=
            BlockState.NONE
        ) {

            return
        }

        if (
            _editingMessage.value != null
        ) {

            return
        }

        if (
            message.id.isBlank() ||
            message.senderId.isBlank() ||
            message.senderNickname.isBlank() ||
            (message.text.isBlank() && message.attachment == null)
        ) {

            return
        }

        _replyingTo.value =
            message
    }

    fun clearReplyingTo() {

        _replyingTo.value =
            null
    }

    /*
     * =========================================================
     * EDIT SELECTION
     * =========================================================
     */
    fun setEditingMessage(
        message: Message,
        currentUserId: String
    ) {

        if (
            _blockState.value !=
            BlockState.NONE
        ) {

            return
        }

        if (
            currentUserId.isBlank()
        ) {

            return
        }

        if (
            message.id.isBlank() ||
            message.text.isBlank()
        ) {

            return
        }

        if (message.id in _encryptedMessageIds.value) {
            return
        }

        if (
            message.senderId !=
            currentUserId
        ) {

            return
        }

        _replyingTo.value =
            null

        _editingMessage.value =
            message
    }

    fun clearEditingMessage() {

        _editingMessage.value =
            null
    }

    /*
     * =========================================================
     * EDIT MESSAGE
     * =========================================================
     */
    fun editMessage(
        messageId: String,
        newText: String,
        currentUserId: String,
        onResult:
            (Boolean, String?) -> Unit
    ) {

        val cleanText =
            newText.trim()

        if (
            currentChatId.isBlank() ||
            messageId.isBlank() ||
            currentUserId.isBlank()
        ) {

            onResult(
                false,
                "Invalid message data"
            )

            return
        }

        if (messageId in _encryptedMessageIds.value) {
            onResult(false, "Editing encrypted messages is not supported yet.")
            return
        }

        if (
            cleanText.isBlank()
        ) {

            onResult(
                false,
                "Message cannot be empty"
            )

            return
        }

        if (
            cleanText.length > 5000
        ) {

            onResult(
                false,
                "Message is too long"
            )

            return
        }

        val editingMessage =
            _editingMessage.value

        if (
            editingMessage == null ||
            editingMessage.id != messageId
        ) {

            onResult(
                false,
                "No message is being edited"
            )

            return
        }

        if (
            editingMessage.senderId !=
            currentUserId
        ) {

            onResult(
                false,
                "You can only edit your own messages"
            )

            return
        }

        val editChatId = currentChatId
        val editingMessageId = messageId

        viewModelScope.launch {

            try {

                chatRepository
                    .editMessage(
                        chatId =
                            editChatId,

                        messageId =
                            messageId,

                        userId =
                            currentUserId,

                        newText =
                            cleanText
                    )
                    .onSuccess {

                        if (
                            currentChatId == editChatId &&
                            _editingMessage.value?.id == editingMessageId
                        ) {
                            _editingMessage.value = null
                            onResult(true, null)
                        }

                        Log.d(
                            "ChatViewModel",
                            "Message edited successfully: $messageId"
                        )
                    }
                    .onFailure { error ->

                        Log.e(
                            "ChatViewModel",
                            "Message edit failed",
                            error
                        )

                        if (currentChatId == editChatId) {
                            onResult(
                                false,
                                error.message ?: "Could not edit message"
                            )
                        }
                    }

            } catch (
                e:
                kotlinx.coroutines.CancellationException
            ) {

                throw e

            } catch (e: Exception) {

                Log.e(
                    "ChatViewModel",
                    "Unexpected edit error",
                    e
                )

                onResult(
                    false,
                    e.message
                        ?: "Could not edit message"
                )
            }
        }
    }

    /*
     * =========================================================
     * REACTIONS
     * =========================================================
     */
    fun toggleReaction(
        messageId: String,
        reaction: String,
        currentUserId: String,
        onResult:
        ((Boolean, String?) -> Unit)? = null
    ) {

        val chatId = currentChatId
        val otherUserId = currentOtherUserId
        if (
            chatId.isBlank() ||
            otherUserId.isBlank() ||
            messageId.isBlank() ||
            currentUserId.isBlank() ||
            reaction.isBlank()
        ) {
            onResult?.invoke(false, "Invalid reaction data")
            return
        }

        if (_blockState.value != BlockState.NONE) {
            onResult?.invoke(false, "You cannot react while blocked.")
            return
        }

        if (
            _requestState.value.status == ChatRequestStatus.PENDING_INCOMING ||
            _requestState.value.status == ChatRequestStatus.DECLINED
        ) {
            onResult?.invoke(false, "Accept the message request to react.")
            return
        }

        val targetMessage = _messages.value.firstOrNull { it.id == messageId }
        if (
            targetMessage == null ||
            targetMessage.systemEvent.isNotBlank() ||
            messageId in _pendingDirectMessageIds.value ||
            messageId in _legacyPendingMessageIds.value ||
            targetMessage.attachment?.viewOnce == true ||
            targetMessage.text == "Unable to decrypt message"
        ) {
            onResult?.invoke(false, "You cannot react to this message.")
            return
        }

        viewModelScope.launch {
            try {
                val result = DirectE2eeMessageService.toggleDirectReaction(
                    chatId = chatId,
                    messageId = messageId,
                    reaction = reaction,
                    currentUserId = currentUserId,
                    peerUserId = otherUserId,
                )

                result
                    .onSuccess { isActive ->
                        onResult?.invoke(isActive, null)
                    }
                    .onFailure { error ->
                        Log.e("ChatViewModel", "Encrypted reaction update failed", error)
                        onResult?.invoke(
                            false,
                            error.message ?: "Could not update reaction"
                        )
                    }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ChatViewModel", "Unexpected reaction error", e)
                onResult?.invoke(
                    false,
                    e.message ?: "Could not update reaction"
                )
            }
        }
    }

    private fun isTypingIndicatorEnabled(): Boolean =
        _typingIndicatorEnabled.value

    /*
     * =========================================================
     * TYPING
     * =========================================================
     */
    fun onTypingChanged(
        currentUserId: String,
        isTyping: Boolean
    ) {

        if (
            !_chatReady.value ||
            currentChatId.isBlank() ||
            currentUserId.isBlank() ||
            _blockState.value !=
            BlockState.NONE
        ) {

            return
        }

        if (
            _editingMessage.value != null
        ) {

            return
        }

        if (!isTypingIndicatorEnabled()) {

            typingResetJob?.cancel()

            database
                .getReference(
                    "typing"
                )
                .child(
                    currentChatId
                )
                .child(
                    currentUserId
                )
                .setValue(
                    false
                )

            return
        }

        activeTypingUserId = currentUserId

        val typingRef =
            database
                .getReference(
                    "typing"
                )
                .child(
                    currentChatId
                )
                .child(
                    currentUserId
                )

        typingResetJob?.cancel()

        if (
            !isTyping
        ) {

            typingRef.setValue(
                false
            )

            return
        }

        typingRef.setValue(
            true
        )

        typingResetJob =
            viewModelScope.launch {

                delay(
                    3000
                )

                if (
                    _blockState.value ==
                    BlockState.NONE &&
                    _editingMessage.value == null
                ) {

                    typingRef.setValue(
                        false
                    )
                }
            }
    }

    /*
     * =========================================================
     * BLOCK USER
     * =========================================================
     */
    fun blockUser(
        currentUserId: String,
        otherUserId: String,
        otherUsername: String,
        onResult:
            (Boolean, String?) -> Unit
    ) {

        if (
            currentUserId.isBlank() ||
            otherUserId.isBlank()
        ) {

            onResult(
                false,
                "Invalid user"
            )

            return
        }

        viewModelScope.launch {

            moderationRepository
                .blockUser(
                    currentUserId =
                        currentUserId,

                    userIdToBlock =
                        otherUserId,

                    usernameToBlock =
                        otherUsername
                )
                .onSuccess {

                    _blockState.value =
                        BlockState.I_BLOCKED_THEM

                    _otherUserTyping.value =
                        false

                    _replyingTo.value =
                        null

                    _editingMessage.value =
                        null

                    onTypingChanged(
                        currentUserId =
                            currentUserId,

                        isTyping =
                            false
                    )

                    onResult(
                        true,
                        null
                    )
                }
                .onFailure { error ->

                    Log.e(
                        "ChatViewModel",
                        "Block user failed",
                        error
                    )

                    onResult(
                        false,
                        error.message
                            ?: "Could not block user"
                    )
                }
        }
    }

    /*
     * =========================================================
     * UNBLOCK USER
     * =========================================================
     */
    fun unblockUser(
        currentUserId: String,
        otherUserId: String,
        onResult:
            (Boolean, String?) -> Unit
    ) {

        viewModelScope.launch {

            moderationRepository
                .unblockUser(
                    currentUserId =
                        currentUserId,

                    userIdToUnblock =
                        otherUserId
                )
                .onSuccess {

                    _blockState.value =
                        BlockState.NONE

                    onResult(
                        true,
                        null
                    )
                }
                .onFailure { error ->

                    Log.e(
                        "ChatViewModel",
                        "Unblock user failed",
                        error
                    )

                    onResult(
                        false,
                        error.message
                            ?: "Could not unblock user"
                    )
                }
        }
    }

    /*
     * =========================================================
     * REPORT USER
     * =========================================================
     */
    fun reportUser(
        reporterId: String,
        reportedUserId: String,
        reason: String,
        onResult:
            (Boolean, String?) -> Unit
    ) {

        viewModelScope.launch {

            moderationRepository
                .reportUser(
                    reporterId =
                        reporterId,

                    reportedUserId =
                        reportedUserId,

                    reason =
                        reason
                )
                .onSuccess {

                    onResult(
                        true,
                        null
                    )
                }
                .onFailure { error ->

                    Log.e(
                        "ChatViewModel",
                        "Report user failed",
                        error
                    )

                    onResult(
                        false,
                        error.message
                            ?: "Could not submit report"
                    )
                }
        }
    }

    /*
     * =========================================================
     * MARK CONVERSATION READ
     * =========================================================
     */
    fun markConversationRead(
        currentUserId: String
    ) {

        if (
            currentUserId.isBlank() ||
            currentChatId.isBlank() ||
            _blockState.value !=
            BlockState.NONE
        ) {

            return
        }

        val chatId = currentChatId

        viewModelScope.launch {

            chatRepository
                .markConversationRead(
                    currentUserId =
                        currentUserId,

                    chatId =
                        chatId,

                    sendReadReceipt =
                        _readReceiptsEnabled.value
                )
                .onFailure { error ->
                    if (currentChatId == chatId) {
                        lastMarkedReadTimestamp = 0L
                    }
                    Log.e(
                        "ChatViewModel",
                        "Mark read failed",
                        error
                    )
                }
        }
    }

    /*
     * =========================================================
     * SEND MESSAGE
     * =========================================================
     *
     * Important:
     *
     * The pending ID is added BEFORE the Firebase write starts.
     *
     * Firebase Realtime Database triggers local listener events
     * immediately, so the new message can appear in the UI even
     * while the actual server write is still waiting.
     *
     * The coroutine remains suspended until Firebase confirms the
     * write. At that moment the message becomes "Sent".
     */
    fun sendMessage(
        text: String,
        currentUserId: String,
        senderNickname: String,
        otherUserId: String,
        otherUserNickname: String,
        replyOverride: Message? = null,
        onQueued: () -> Unit,
        onResult: (success: Boolean, error: String?) -> Unit
    ) {

        val cleanText = text.trim()
        val chatId = currentChatId

        if (cleanText.isEmpty()) {
            onResult(false, "Message cannot be empty.")
            return
        }

        if (
            !_chatReady.value ||
            _readyChatId.value != chatId ||
            chatId.isBlank() ||
            currentUserId.isBlank() ||
            otherUserId.isBlank()
        ) {
            onResult(false, "This chat is still connecting. Please wait and try again.")
            return
        }

        if (_blockState.value != BlockState.NONE) {
            Log.d("ChatViewModel", "Message prevented: blocked relationship")
            onResult(false, "Messages cannot be sent because this conversation is blocked.")
            return
        }

        if (_requestState.value.status == ChatRequestStatus.DECLINED) {
            onResult(false, "This message request was declined.")
            return
        }

        if (replyOverride == null && _editingMessage.value != null) {
            Log.d("ChatViewModel", "Normal send ignored while editing a message")
            onResult(false, "Finish editing the current message first.")
            return
        }

        onTypingChanged(
            currentUserId = currentUserId,
            isTyping = false
        )

        val messageId = chatRepository.generateMessageId(chatId)
        if (messageId == null) {
            Log.e("ChatViewModel", "Could not generate message ID")
            onResult(false, "Could not prepare this message. Please try again.")
            return
        }

        val sentAtMillis = FirebaseServerClock.now()
        val replyTarget = (replyOverride ?: _replyingTo.value)?.let { message ->
            com.example.inchat.data.model.ReplyTo(
                messageId = message.id,
                senderId = message.senderId,
                senderNickname = if (message.senderId == currentUserId || message.senderNickname == "You") {
                    senderNickname
                } else {
                    message.senderNickname.ifBlank { otherUserNickname }
                },
                text = message.replyQuoteText(),
            )
        }

        viewModelScope.launch {
            if (_requestState.value.status == ChatRequestStatus.NONE) {
                launch {
                    chatRequestRepository.markPendingOnFirstMessageIfNeeded(
                        currentUserId = currentUserId,
                        otherUserId = otherUserId,
                    )
                }
            }
            val result = DirectE2eeMessageService.sendDirectMessage(
                chatId = chatId,
                messageId = messageId,
                text = cleanText,
                senderId = currentUserId,
                senderNickname = senderNickname,
                receiverId = otherUserId,
                replyTo = replyTarget,
                sentAtMillis = sentAtMillis,
                onQueued = {
                    onQueued()
                    if (replyOverride == null) {
                        _replyingTo.value = null
                    }
                    onResult(true, null)
                },
            )
            result.onFailure { error ->
                Log.e("ChatViewModel", "Direct E2EE send failed for $messageId", error)
                onResult(true, error.localizedMessage ?: "Message could not be sent. Tap the message to retry.")
            }
        }
    }

    fun sendDisappearingTimerUpdate(
        timer: DisappearingTimer,
        currentUserId: String,
        senderNickname: String,
        otherUserId: String,
    ) {
        val chatId = currentChatId
        if (chatId.isBlank() || currentUserId.isBlank() || otherUserId.isBlank()) return
        if (_blockState.value != BlockState.NONE) return
        val messageId = chatRepository.generateMessageId(chatId) ?: return
        val fallbackText = if (timer == DisappearingTimer.OFF) {
            "Disappearing messages were turned off."
        } else {
            "Disappearing messages set to ${timer.label.lowercase()}."
        }
        val payload = EncryptedMessageContentCodec.encodeDisappearingTimer(
            timerMs = timer.durationMs,
            fallbackText = fallbackText,
        )
        viewModelScope.launch {
            DirectE2eeMessageService.sendDirectMessage(
                chatId = chatId,
                messageId = messageId,
                text = payload,
                senderId = currentUserId,
                senderNickname = senderNickname,
                receiverId = otherUserId,
                sentAtMillis = FirebaseServerClock.now(),
            )
        }
    }

    fun sendPinMessageUpdate(
        targetMessageId: String,
        currentUserId: String,
        senderNickname: String,
        otherUserId: String,
    ) {
        val chatId = currentChatId
        if (chatId.isBlank() || currentUserId.isBlank() || otherUserId.isBlank()) return
        if (_blockState.value != BlockState.NONE) return
        val messageId = chatRepository.generateMessageId(chatId) ?: return
        val fallbackText = if (targetMessageId.isBlank()) {
            "Unpinned a message."
        } else {
            "Pinned a message."
        }
        val payload = EncryptedMessageContentCodec.encodePinMessage(
            targetMessageId = targetMessageId,
            fallbackText = fallbackText,
        )
        viewModelScope.launch {
            DirectE2eeMessageService.sendDirectMessage(
                chatId = chatId,
                messageId = messageId,
                text = payload,
                senderId = currentUserId,
                senderNickname = senderNickname,
                receiverId = otherUserId,
                sentAtMillis = FirebaseServerClock.now(),
            )
        }
    }

    fun retryPendingMessage(
        message: Message,
        currentUserId: String,
        senderNickname: String,
        otherUserId: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val chatId = currentChatId
        if (chatId.isBlank() || currentUserId.isBlank() || otherUserId.isBlank() || message.id.isBlank()) {
            onResult(false, "Cannot retry this message right now.")
            return
        }
        viewModelScope.launch {
            val result = DirectE2eeMessageService.sendDirectMessage(
                chatId = chatId,
                messageId = message.id,
                text = message.text,
                senderId = currentUserId,
                senderNickname = senderNickname,
                receiverId = otherUserId,
                replyTo = message.replyTo,
                sentAtMillis = message.timestamp,
            )
            result
                .onSuccess { onResult(true, null) }
                .onFailure { error ->
                    onResult(false, error.message ?: "Could not resend message.")
                }
        }
    }
    fun stageDeleteForMe(messageIds: Set<String>): String? {
        if (currentChatId.isBlank() || messageIds.isEmpty()) {
            return "No messages selected."
        }
        if (messageIds.any { it in _pendingDirectMessageIds.value }) {
            return "A message is still waiting for encrypted delivery. Try again after it is sent."
        }
        if (_replyingTo.value?.id in messageIds) {
            _replyingTo.value = null
        }
        if (_editingMessage.value?.id in messageIds) {
            _editingMessage.value = null
        }
        _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value + messageIds
        return null
    }

    fun undoDeleteForMe(messageIds: Set<String>) {
        if (messageIds.isEmpty()) return
        _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value - messageIds
    }

    fun deleteMessagesForMe(
        messageIds: Set<String>,
        onResult: (Boolean, String?) -> Unit
    ) {
        val chatId = currentChatId
        if (chatId.isBlank() || messageIds.isEmpty()) {
            _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value - messageIds
            onResult(false, "No messages selected.")
            return
        }

        val ownerUserId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (ownerUserId.isBlank()) {
            _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value - messageIds
            onResult(false, "You are not authenticated.")
            return
        }

        if (messageIds.any { it in _pendingDirectMessageIds.value }) {
            _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value - messageIds
            onResult(false, "A message is still waiting for encrypted delivery. Try again after it is sent.")
            return
        }

        val targetMessages = _messages.value.filter { it.id in messageIds }
        val encryptedIdsSnapshot = _encryptedMessageIds.value
        deleteCommitScope.launch {
            for (messageId in messageIds) {
                if (messageId in encryptedIdsSnapshot) {
                    try {
                        encryptedOlmMessageRepository.deleteMessageForMe(
                            ownerUserId = ownerUserId,
                            conversationId = chatId,
                            messageId = messageId,
                        )
                    } catch (error: Exception) {
                        _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value - messageIds
                        withContext(Dispatchers.Main) {
                            onResult(false, error.localizedMessage ?: "Could not delete encrypted message for you.")
                        }
                        return@launch
                    }
                } else {
                    val result = chatRepository.deleteMessageForMe(chatId, messageId)
                    if (result.isFailure) {
                        _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value - messageIds
                        withContext(Dispatchers.Main) {
                            onResult(false, result.exceptionOrNull()?.message ?: "Could not delete message for you.")
                        }
                        return@launch
                    }
                }
            }
            _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value - messageIds
            withContext(Dispatchers.Main) {
                onResult(true, null)
            }
            delay(350L)
            EncryptedMediaCache.deleteMediaForMessages(
                InChatApplication.instance,
                targetMessages,
            )
        }
    }

    private fun Message.replyQuoteText(): String =
        text.trim().ifBlank {
            val isViewOnce = attachment?.viewOnce == true
            when (attachment?.type) {
                "photo" -> if (isViewOnce) "View once photo" else "Photo"
                "video" -> if (isViewOnce) "View once video" else "Video"
                "audio" -> "Voice message"
                else -> ""
            }
        }

    fun deleteMessagesForEveryone(
        messageIds: Set<String>,
        currentUserId: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val chatId = currentChatId
        if (chatId.isBlank() || messageIds.isEmpty()) {
            onResult(false, "No messages selected.")
            return
        }
        if (messageIds.any { it in _encryptedMessageIds.value || it in _pendingDirectMessageIds.value }) {
            onResult(false, "Encrypted messages cannot be deleted for everyone yet.")
            return
        }

        val selectedMessages = _messages.value.filter { it.id in messageIds }
        if (
            selectedMessages.size != messageIds.size ||
            selectedMessages.any { it.senderId != currentUserId }
        ) {
            onResult(false, "You can only delete your own messages for everyone.")
            return
        }
        val now = FirebaseServerClock.now()
        if (selectedMessages.any { it.timestamp <= 0L || (now - it.timestamp).coerceAtLeast(0L) >= DELETE_FOR_EVERYONE_WINDOW_MS }) {
            onResult(false, "Messages older than 7 days can no longer be deleted for everyone.")
            return
        }
        if (_replyingTo.value?.id in messageIds) {
            _replyingTo.value = null
        }
        if (_editingMessage.value?.id in messageIds) {
            _editingMessage.value = null
        }

        viewModelScope.launch {
            val result = DirectE2eeMessageService.deleteMessagesForEveryone(
                chatId = chatId,
                messageIds = selectedMessages.map { it.id },
                senderId = currentUserId,
            )
            if (result.isFailure) {
                onResult(false, result.exceptionOrNull()?.message ?: "Could not delete messages for everyone.")
                return@launch
            }
            val attachmentRepo = CloudflareAttachmentRepository()
            for (msg in selectedMessages) {
                val mediaId = msg.attachment?.storageKey
                if (!mediaId.isNullOrBlank() && !mediaId.startsWith("uploading_")) {
                    launch(Dispatchers.IO) {
                        runCatching { attachmentRepo.deleteEncryptedMedia(mediaId) }
                    }
                }
            }
            onResult(true, null)
            delay(350L)
            EncryptedMediaCache.deleteMediaForMessages(InChatApplication.instance, selectedMessages)
        }
    }

    fun clearChatForMe(onResult: (Boolean, String?) -> Unit) {
        val chatId = currentChatId
        if (chatId.isBlank()) {
            onResult(false, "No chat is open.")
            return
        }
        val pendingIds = _pendingMessageIds.value
        val ownerUserId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (ownerUserId.isBlank()) {
            onResult(false, "You are not authenticated.")
            return
        }

        viewModelScope.launch {
            _pendingDeleteForMeIds.value = emptySet()
            _replyingTo.value = null
            _editingMessage.value = null
            val result = chatRepository.clearChatForMe(chatId, pendingIds)
            if (result.isFailure) {
                onResult(false, result.exceptionOrNull()?.message)
                return@launch
            }
            try {
                encryptedOlmMessageRepository.deleteConversationForMe(
                    ownerUserId = ownerUserId,
                    conversationId = chatId,
                )
                encryptedDirectPendingMessageRepository.deleteConversationForMe(
                    ownerUserId = ownerUserId,
                    conversationId = chatId,
                )
                if (currentChatId == chatId) {
                    _pendingDirectMessageIds.value = emptySet()
                    _failedDirectMessageIds.value = emptySet()
                    _pendingMessageIds.value = _legacyPendingMessageIds.value
                }
                val snapshotMessages = _messages.value
                onResult(true, null)
                delay(350L)
                EncryptedMediaCache.deleteMediaForMessages(InChatApplication.instance, snapshotMessages)
            } catch (error: Exception) {
                onResult(
                    false,
                    error.localizedMessage ?: "Legacy history was cleared, but encrypted local history could not be cleared.",
                )
            }
        }
    }

    private fun mergeDirectTimelineMessages(
        chatId: String,
        currentUserId: String,
        otherUserNickname: String,
        legacyMessages: List<Message>,
        encryptedMessages: List<DecryptedOlmMessage>,
        pendingDirectMessages: List<com.example.inchat.crypto.PendingDirectMessageIntent>,
    ): List<Message> {
        val encryptedIds = encryptedMessages.mapTo(mutableSetOf()) { it.messageId }
        val pendingIds = pendingDirectMessages.mapTo(mutableSetOf()) { it.messageId }
        if (currentChatId == chatId) {
            _encryptedMessageIds.value = encryptedIds
            _pendingDirectMessageIds.value = pendingIds
            _pendingMessageIds.value = _legacyPendingMessageIds.value + pendingIds
        }

        val encryptedTimelineMessages = encryptedMessages.map { encrypted ->
            encrypted.toTimelineMessage(
                currentUserId = currentUserId,
                otherUserNickname = otherUserNickname,
            )
        }
        val pendingTimelineMessages = pendingDirectMessages
            .filterNot { it.messageId in encryptedIds }
            .map { pending ->
                val content = EncryptedMessageContentCodec.decode(pending.plaintext)
                Message(
                    id = pending.messageId,
                    senderId = currentUserId,
                    senderNickname = "You",
                    text = content.text,
                    timestamp = pending.sentAtMillis,
                    replyTo = content.replyTo,
                    attachment = content.media?.toAttachment(),
                )
            }
        val hiddenLegacyIds = encryptedIds + pendingIds
        return (legacyMessages.filterNot { it.id in hiddenLegacyIds } +
            encryptedTimelineMessages +
            pendingTimelineMessages)
            .sortedWith(compareBy<Message> { it.timestamp }.thenBy { it.id })
    }

    /**
     * Project authenticated Olm plaintext into the existing display model only
     * in memory. The source row remains AES-GCM encrypted in Room.
     */
    private fun DecryptedOlmMessage.toTimelineMessage(
        currentUserId: String,
        otherUserNickname: String
    ): Message {
        val content = EncryptedMessageContentCodec.decode(text)
        val sysEvent = when (content.controlType) {
            "disappearing_timer" -> "disappearing_messages"
            "pin_message" -> "pin_message"
            else -> ""
        }
        return Message(
            id = messageId,
            senderId = senderUserId,
            senderNickname = if (senderUserId == currentUserId) "You" else otherUserNickname,
            text = content.text,
            timestamp = sentAtMillis,
            replyTo = content.replyTo,
            attachment = content.media?.toAttachment(),
            systemEvent = sysEvent,
        )
    }

    fun sendMediaFromUri(
        context: Context,
        uri: Uri,
        caption: String = "",
        viewOnce: Boolean = false,
        currentUserId: String,
        senderNickname: String,
        otherUserId: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val chatId = currentChatId
        if (chatId.isBlank() || currentUserId.isBlank() || otherUserId.isBlank()) {
            onResult(false, "Chat is not ready yet.")
            return
        }
        if (_blockState.value != BlockState.NONE) {
            onResult(false, "Cannot send media in a blocked chat.")
            return
        }
        if (_requestState.value.status == ChatRequestStatus.DECLINED) {
            onResult(false, "This message request was declined.")
            return
        }
        val reply = _replyingTo.value?.let {
            ReplyTo(
                messageId = it.id,
                senderId = it.senderId,
                senderNickname = if (it.senderId == currentUserId || it.senderNickname == "You") {
                    senderNickname
                } else {
                    it.senderNickname
                },
                text = it.replyQuoteText(),
            )
        }
        _replyingTo.value = null
        val cleanCaption = caption.trim()
        val messageId = database.getReference("chats").child(chatId).child("messages").push().key
            ?: "media_${System.currentTimeMillis()}"
        val sentAtMillis = FirebaseServerClock.now()
        val optimisticMessage = Message(
            id = messageId,
            senderId = currentUserId,
            senderNickname = "You",
            text = cleanCaption,
            timestamp = sentAtMillis,
            replyTo = reply,
            attachment = OptimisticMediaOutbox.buildOptimisticAttachment(
                context = context.applicationContext,
                uri = uri,
                messageId = messageId,
                viewOnce = viewOnce,
            ),
        )
        OptimisticMediaOutbox.add(chatId, optimisticMessage)

        viewModelScope.launch {
            val uploaded = withContext(Dispatchers.IO) {
                EncryptedMediaSender.prepareEncryptAndUploadFromUri(
                    context = context.applicationContext,
                    uri = uri,
                    viewOnce = viewOnce,
                )
            }
            val envelope = uploaded.getOrElse { error ->
                OptimisticMediaOutbox.remove(chatId, messageId)
                onResult(false, error.localizedMessage ?: "Could not upload encrypted media.")
                return@launch
            }
            val sendResult = DirectE2eeMessageService.sendDirectMessage(
                chatId = chatId,
                messageId = messageId,
                text = cleanCaption,
                senderId = currentUserId,
                senderNickname = senderNickname,
                receiverId = otherUserId,
                replyTo = reply,
                sentAtMillis = sentAtMillis,
                mediaEnvelope = envelope,
            )
            OptimisticMediaOutbox.remove(chatId, messageId)
            if (sendResult.isSuccess) {
                if (_requestState.value.status == ChatRequestStatus.NONE) {
                    chatRequestRepository.markPendingOnFirstMessageIfNeeded(
                        currentUserId = currentUserId,
                        otherUserId = otherUserId,
                    )
                }
                onResult(true, null)
            } else {
                onResult(false, sendResult.exceptionOrNull()?.localizedMessage ?: "Media send failed.")
            }
        }
    }

    fun sendVoiceNote(
        context: Context,
        audioFile: File,
        currentUserId: String,
        senderNickname: String,
        otherUserId: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val chatId = currentChatId
        if (chatId.isBlank() || currentUserId.isBlank() || otherUserId.isBlank()) {
            onResult(false, "Chat is not ready yet.")
            return
        }
        if (_blockState.value != BlockState.NONE) {
            onResult(false, "Cannot send voice note in a blocked chat.")
            return
        }
        if (_requestState.value.status == ChatRequestStatus.DECLINED) {
            onResult(false, "This message request was declined.")
            return
        }
        val reply = _replyingTo.value?.let {
            ReplyTo(
                messageId = it.id,
                senderId = it.senderId,
                senderNickname = if (it.senderId == currentUserId || it.senderNickname == "You") {
                    senderNickname
                } else {
                    it.senderNickname
                },
                text = it.replyQuoteText(),
            )
        }
        _replyingTo.value = null
        val messageId = database.getReference("chats").child(chatId).child("messages").push().key
            ?: "voice_${System.currentTimeMillis()}"
        val sentAtMillis = FirebaseServerClock.now()
        val optimisticMessage = Message(
            id = messageId,
            senderId = currentUserId,
            senderNickname = "You",
            text = "",
            timestamp = sentAtMillis,
            replyTo = reply,
            attachment = OptimisticMediaOutbox.buildOptimisticAudioAttachment(audioFile, messageId),
        )
        OptimisticMediaOutbox.add(chatId, optimisticMessage)

        viewModelScope.launch {
            val uploaded = withContext(Dispatchers.IO) {
                EncryptedMediaSender.prepareEncryptAndUploadAudio(context.applicationContext, audioFile)
            }
            audioFile.delete()
            val envelope = uploaded.getOrElse { error ->
                OptimisticMediaOutbox.remove(chatId, messageId)
                onResult(false, error.localizedMessage ?: "Could not upload voice note.")
                return@launch
            }
            val sendResult = DirectE2eeMessageService.sendDirectMessage(
                chatId = chatId,
                messageId = messageId,
                text = "",
                senderId = currentUserId,
                senderNickname = senderNickname,
                receiverId = otherUserId,
                replyTo = reply,
                sentAtMillis = sentAtMillis,
                mediaEnvelope = envelope,
            )
            OptimisticMediaOutbox.remove(chatId, messageId)
            if (sendResult.isSuccess) {
                if (_requestState.value.status == ChatRequestStatus.NONE) {
                    chatRequestRepository.markPendingOnFirstMessageIfNeeded(
                        currentUserId = currentUserId,
                        otherUserId = otherUserId,
                    )
                }
                onResult(true, null)
            } else {
                onResult(false, sendResult.exceptionOrNull()?.localizedMessage ?: "Voice note send failed.")
            }
        }
    }

    /*
     * =========================================================
     * DELETE MESSAGE
     * =========================================================
     */
    fun deleteMessage(
        messageId: String
    ) {

        if (
            currentChatId.isEmpty() ||
            messageId.isEmpty()
        ) {

            return
        }

        if (messageId in _encryptedMessageIds.value || messageId in _pendingDirectMessageIds.value) {
            Log.w("ChatViewModel", "Delete-for-everyone is unavailable for an encrypted direct message.")
            return
        }

        if (
            _replyingTo.value?.id ==
            messageId
        ) {

            _replyingTo.value =
                null
        }

        if (
            _editingMessage.value?.id ==
            messageId
        ) {

            _editingMessage.value =
                null
        }

        _pendingMessageIds.value =
            _pendingMessageIds.value -
                    messageId

        viewModelScope.launch {

            try {

                chatRepository
                    .deleteMessage(
                        currentChatId,
                        messageId
                    )
                    .onSuccess {

                        Log.d(
                            "ChatViewModel",
                            "Message deleted successfully"
                        )
                    }
                    .onFailure { error ->

                        Log.e(
                            "ChatViewModel",
                            "DELETE MESSAGE FAILED",
                            error
                        )
                    }

            } catch (e: Exception) {

                Log.e(
                    "ChatViewModel",
                    "Unexpected delete error",
                    e
                )
            }
        }
    }

    /*
     * =========================================================
     * CLEAR CHAT STATE
     * =========================================================
     */
    private fun captureConversationReadCursor(
        currentUserId: String,
        chatId: String
    ) {
        readCursorRefreshJob?.cancel()
        isReadCursorCapturePending = true
        readMarkIssuedForCursorCapture = false
        val cachedOwnRead = readSavedOwnReadCursor(currentUserId, chatId).takeIf { it > 0L }
        if (_newMessagesAfterTimestamp.value == null && cachedOwnRead != null) {
            _newMessagesAfterTimestamp.value = cachedOwnRead
        }

        readCursorRefreshJob = viewModelScope.launch {
            if (isChatVisible && _blockState.value == BlockState.NONE) {
                launch {
                    chatRepository.markReadReceiptImmediately(
                        currentUserId = currentUserId,
                        chatId = chatId,
                        sendReadReceipt = _readReceiptsEnabled.value,
                    )
                }
            }
            val previousReadTimestamp = try {
                kotlinx.coroutines.withTimeoutOrNull(2_500L) {
                    chatRepository.getConversationReadTimestamp(
                        currentUserId = currentUserId,
                        chatId = chatId
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(
                    "ChatViewModel",
                    "Previous read cursor unavailable; NEW divider will be omitted.",
                    e
                )
                null
            }

            if (currentChatId == chatId) {
                if (previousReadTimestamp != null) {
                    saveOwnReadCursor(currentUserId, chatId, previousReadTimestamp)
                    _newMessagesAfterTimestamp.value = previousReadTimestamp.takeIf { it > 0L }
                }
                isReadCursorCapturePending = false

                if (
                    isChatVisible &&
                    _chatReady.value &&
                    _readyChatId.value == chatId &&
                    !readMarkIssuedForCursorCapture
                ) {
                    markVisibleConversationRead(currentUserId)
                }
            }
        }
    }

    private fun markVisibleConversationRead(currentUserId: String) {
        if (readMarkIssuedForCursorCapture) return

        val newestIncomingTimestamp = _messages.value
            .asSequence()
            .filter { it.senderId != currentUserId && it.timestamp > 0L }
            .maxOfOrNull { it.timestamp }
            ?: 0L

        if (newestIncomingTimestamp > lastMarkedReadTimestamp) {
            lastMarkedReadTimestamp = newestIncomingTimestamp
        }
        saveOwnReadCursor(
            currentUserId,
            currentChatId,
            maxOf(newestIncomingTimestamp, FirebaseServerClock.now()),
        )
        readMarkIssuedForCursorCapture = true
        markConversationRead(currentUserId)
    }

    fun setChatVisible(
        currentUserId: String,
        visible: Boolean
    ) {
        isChatVisible = visible
        if (currentChatId.isBlank()) return

        if (visible) {
            if (_chatReady.value && _readyChatId.value == currentChatId) {
                captureConversationReadCursor(currentUserId, currentChatId)
            }
        } else {
            isReadCursorCapturePending = false
            readMarkIssuedForCursorCapture = false
            readCursorRefreshJob?.cancel()
            readCursorRefreshJob = null
            clearChatState()
        }
    }

    private fun clearTypingState(currentUserId: String, chatId: String) {
        typingResetJob?.cancel()
        typingResetJob = null
        if (currentUserId.isNotBlank() && chatId.isNotBlank()) {
            database.getReference("typing")
                .child(chatId).child(currentUserId).setValue(false)
        }
        if (activeTypingUserId == currentUserId) activeTypingUserId = ""
    }

    fun clearChatState() {
        if (activeTypingUserId.isNotBlank() && currentChatId.isNotBlank()) {
            clearTypingState(activeTypingUserId, currentChatId)
        }
        _replyingTo.value = null
        _editingMessage.value = null
        // The active chat listeners remain attached while this screen is hidden.
        // Keep their encrypted IDs/statuses so reopening this same chat is consistent.
        _otherUserTyping.value = false
    }

    fun loadOlderMessages() {
        val chatId = currentChatId
        if (chatId.isBlank() || !_hasOlderMessages.value ||
            _isLoadingOlderMessages.value
        ) return

        val oldestTimestamp = _messages.value
            .firstOrNull { it.timestamp > 0L }?.timestamp ?: return

        hasRequestedOlderMessages = true
        _isLoadingOlderMessages.value = true
        viewModelScope.launch {
            try {
                chatRepository.getOlderMessages(
                    chatId = chatId,
                    beforeTimestamp = oldestTimestamp
                ).onSuccess { olderMessages ->
                    if (currentChatId == chatId) {
                        _messages.value =
                            // The Firebase page ends strictly before the
                            // oldest loaded timestamp, so these IDs cannot overlap.
                            olderMessages + _messages.value
                        _hasOlderMessages.value = false
                    }
                }.onFailure { error ->
                    Log.e("ChatViewModel", "Could not load earlier messages", error)
                }
            } finally {
                _isLoadingOlderMessages.value = false
            }
        }
    }

    /*
     * =========================================================
     * CLEANUP
     * =========================================================
     */
    override fun onCleared() {
        if (activeTypingUserId.isNotBlank() && currentChatId.isNotBlank()) {
            clearTypingState(activeTypingUserId, currentChatId)
        }

        connectionListenerJob?.cancel()
        initializationJob?.cancel()
        localMessagesJob?.cancel()
        deliveryListenerJob?.cancel()

        listenerJob?.cancel()
        encryptedDeliveryStatusJob?.cancel()
        encryptedTrustRetryJob?.cancel()
        readListenerJob?.cancel()
        readReceiptPreferenceJob?.cancel()
        presenceJob?.cancel()
        typingListenerJob?.cancel()
        typingPreferenceJob?.cancel()
        typingResetJob?.cancel()
        blockListenerJob?.cancel()
        requestStateJob?.cancel()
        chatRepository.clearOlderMessagePages(currentChatId)

        super.onCleared()
    }

    private fun startRequestStateListener(
        chatId: String,
        currentUserId: String,
        otherUserId: String,
    ) {
        requestStateJob?.cancel()
        requestStateJob = viewModelScope.launch {
            chatRequestRepository
                .observeRequestState(
                    currentUserId = currentUserId,
                    otherUserId = otherUserId,
                )
                .collect { state ->
                    saveRequestStatus(currentUserId, chatId, state.status)
                    if (currentChatId == chatId) {
                        _requestState.value = state
                    }
                }
        }
    }

    fun acceptChatRequest(
        currentUserId: String,
        otherUserId: String,
        onResult: (Boolean, String?) -> Unit = { _, _ -> },
    ) {
        viewModelScope.launch {
            chatRequestRepository
                .acceptRequest(
                    currentUserId = currentUserId,
                    otherUserId = otherUserId,
                )
                .onSuccess { onResult(true, null) }
                .onFailure { error ->
                    onResult(false, error.localizedMessage ?: "Could not accept message request.")
                }
        }
    }

    fun declineChatRequest(
        currentUserId: String,
        otherUserId: String,
        onResult: (Boolean, String?) -> Unit = { _, _ -> },
    ) {
        val chatId = chatRepository.getChatRoomId(currentUserId, otherUserId)
        viewModelScope.launch {
            chatRequestRepository
                .declineRequest(
                    currentUserId = currentUserId,
                    otherUserId = otherUserId,
                )
                .onSuccess {
                    conversationPreferencesRepository.setHidden(
                        currentUserId = currentUserId,
                        chatId = chatId,
                        hidden = true,
                    )
                    onResult(true, null)
                }
                .onFailure { error ->
                    onResult(false, error.localizedMessage ?: "Could not decline message request.")
                }
        }
    }
}
