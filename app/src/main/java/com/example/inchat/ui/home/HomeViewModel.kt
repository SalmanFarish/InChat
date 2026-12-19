package com.example.inchat.ui.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.inchat.InChatApplication
import com.example.inchat.crypto.EncryptedDirectPendingMessageRepository
import com.example.inchat.crypto.EncryptedGroupMessageRepository
import com.example.inchat.crypto.EncryptedMessageContentCodec
import com.example.inchat.crypto.EncryptedOlmMessageRepository
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.local.toCachedEntity
import com.example.inchat.data.media.toAttachment
import com.example.inchat.data.model.Attachment
import com.example.inchat.data.model.Conversation
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.data.repository.ChatRequestRepository
import com.example.inchat.data.repository.ChatRequestState
import com.example.inchat.data.repository.ConversationPreference
import com.example.inchat.data.repository.ConversationPreferencesRepository
import com.example.inchat.data.repository.DirectE2eeMessageService
import com.example.inchat.data.repository.GroupChatRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.shortcuts.LauncherShortcutsManager
import com.example.inchat.ui.chat.ChatLockStore
import com.example.inchat.ui.chat.ChatViewModel
import com.example.inchat.ui.chat.DisappearingMessagesStore
import com.example.inchat.ui.chat.GroupChatViewModel
import com.example.inchat.ui.chat.formatSharedLocationPreview
import com.example.inchat.ui.chat.formatSharedProfilePreview
import com.example.inchat.ui.profile.ProfilePhotoCache
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A message preview decrypted from this account's local encrypted message store.
 * The text is held only in memory for rendering; it is never written to Firebase.
 */
data class LocalConversationPreview(
    val text: String,
    val senderUserId: String,
    val timestamp: Long,
    val senderNickname: String = "",
    val isPending: Boolean = false
)

data class ConversationReceiptSnapshots(
    val deliveredTimestamps: Map<String, Long> = emptyMap(),
    val readTimestamps: Map<String, Long> = emptyMap()
)

data class HomeMessageSearchResult(
    val chatId: String,
    val messageId: String,
    val text: String,
    val timestamp: Long,
    val conversation: Conversation
)

class HomeViewModel : ViewModel() {

    private val chatRepository =
        ChatRepository()

    private val groupChatRepository =
        GroupChatRepository()

    private val conversationPreferencesRepository =
        ConversationPreferencesRepository()

    private val chatRequestRepository =
        ChatRequestRepository()

    private val userRepository =
        UserRepository()

    private val localChatDatabase by lazy {
        LocalChatDatabase.getInstance(InChatApplication.instance)
    }

    private val cachedConversationDao by lazy {
        localChatDatabase.cachedConversationDao()
    }

    private val encryptedOlmMessageRepository by lazy {
        EncryptedOlmMessageRepository(localChatDatabase.encryptedOlmMessageDao())
    }

    private val encryptedDirectPendingMessageRepository by lazy {
        EncryptedDirectPendingMessageRepository(
            localChatDatabase.encryptedDirectPendingMessageDao()
        )
    }

    private val encryptedGroupMessageRepository by lazy {
        EncryptedGroupMessageRepository(localChatDatabase.encryptedGroupMessageDao())
    }

    private val _conversationPreferences =
        MutableStateFlow<Map<String, ConversationPreference>>(emptyMap())

    private val _chatRequestStates =
        MutableStateFlow<Map<String, ChatRequestState>>(emptyMap())

    val chatRequestStates: StateFlow<Map<String, ChatRequestState>> =
        _chatRequestStates.asStateFlow()

    private val requestObserverJobs = mutableMapOf<String, Job>()
    private val prewarmedChatIds = ConcurrentHashMap.newKeySet<String>()
    private val syncedChatSignatures = ConcurrentHashMap<String, String>()
    private val inFlightSyncChats = ConcurrentHashMap.newKeySet<String>()

    private val _conversations =
        MutableStateFlow<List<Conversation>>(
            emptyList()
        )

    // Keep already-decrypted previews in this ViewModel so navigating away from
    // Home and returning does not briefly replace them with encrypted placeholders.
    // Plaintext remains memory-only and scoped to the authenticated account.
    private val _localPreviewCache =
        MutableStateFlow<Map<String, LocalConversationPreview>>(emptyMap())

    val localPreviewCache: StateFlow<Map<String, LocalConversationPreview>> =
        _localPreviewCache.asStateFlow()

    // Keep latest delivered/read timestamps in memory (and backed by SharedPreferences
    // so cold-start / release builds show seen marks immediately without waiting on RTDB).
    private val _receiptCache =
        MutableStateFlow<Map<String, ConversationReceiptSnapshots>>(
            loadReceiptCacheFromPrefs(InChatApplication.instance)
        )

    val receiptCache: StateFlow<Map<String, ConversationReceiptSnapshots>> =
        _receiptCache.asStateFlow()

    private val _localLatestTimestamps =
        MutableStateFlow<Map<String, Long>>(emptyMap())

    private val _messageSearchResults =
        MutableStateFlow<List<HomeMessageSearchResult>>(emptyList())

    val messageSearchResults: StateFlow<List<HomeMessageSearchResult>> =
        _messageSearchResults.asStateFlow()

    private val _isSearchingMessages =
        MutableStateFlow(false)

    val isSearchingMessages: StateFlow<Boolean> =
        _isSearchingMessages.asStateFlow()

    private var messageSearchJob: Job? = null

    fun searchLocalMessages(
        currentUserId: String,
        rawQuery: String
    ) {
        messageSearchJob?.cancel()
        val needle = rawQuery.trim()
        if (currentUserId.isBlank() || needle.length < 2) {
            _isSearchingMessages.value = false
            _messageSearchResults.value = emptyList()
            return
        }
        _isSearchingMessages.value = true
        messageSearchJob = viewModelScope.launch {
            try {
                delay(150)
                val convMap = _conversations.value.associateBy { it.chatId }
                val results = withContext(Dispatchers.IO) {
                    val cached = runCatching {
                        localChatDatabase.messageDao().searchMessages(
                            ownerUserId = currentUserId,
                            query = needle,
                            limit = 30
                        )
                    }.getOrDefault(emptyList()).mapNotNull { entity ->
                        val conv = convMap[entity.chatId] ?: return@mapNotNull null
                        HomeMessageSearchResult(
                            chatId = entity.chatId,
                            messageId = entity.messageId,
                            text = formatSharedLocationPreview(formatSharedProfilePreview(entity.text)),
                            timestamp = entity.timestamp,
                            conversation = conv
                        )
                    }

                    val olm = runCatching {
                        encryptedOlmMessageRepository.searchRecentMessages(
                            ownerUserId = currentUserId,
                            query = needle,
                            limit = 25
                        )
                    }.getOrDefault(emptyList()).mapNotNull { msg ->
                        val conv = convMap[msg.conversationId] ?: return@mapNotNull null
                        val body = EncryptedMessageContentCodec.decode(msg.text).text
                        if (body.isBlank()) return@mapNotNull null
                        HomeMessageSearchResult(
                            chatId = msg.conversationId,
                            messageId = msg.messageId,
                            text = formatSharedLocationPreview(formatSharedProfilePreview(body)),
                            timestamp = msg.sentAtMillis,
                            conversation = conv
                        )
                    }

                    val group = runCatching {
                        encryptedGroupMessageRepository.searchRecentMessages(
                            ownerUserId = currentUserId,
                            query = needle,
                            limit = 25
                        )
                    }.getOrDefault(emptyList()).mapNotNull { msg ->
                        val conv = convMap[msg.groupId] ?: return@mapNotNull null
                        val body = EncryptedMessageContentCodec.decode(msg.text).text
                        if (body.isBlank()) return@mapNotNull null
                        HomeMessageSearchResult(
                            chatId = msg.groupId,
                            messageId = msg.messageId,
                            text = formatSharedLocationPreview(formatSharedProfilePreview(body)),
                            timestamp = msg.sentAtMillis,
                            conversation = conv
                        )
                    }

                    (cached + olm + group)
                        .filterNot { item ->
                            DisappearingMessagesStore.isPreviewExpired(
                                context = InChatApplication.instance,
                                ownerUid = currentUserId,
                                chatId = item.chatId,
                                timestampMs = item.timestamp,
                            )
                        }
                        .distinctBy { it.chatId to it.messageId }
                        .sortedByDescending { it.timestamp }
                        .take(30)
                }
                _messageSearchResults.value = results
            } finally {
                _isSearchingMessages.value = false
            }
        }
    }

    fun localPreviewCacheKey(ownerUserId: String, conversationId: String): String =
        "$ownerUserId:$conversationId"

    fun syncLocalPreview(
        ownerUserId: String,
        conversationId: String,
        preview: LocalConversationPreview?
    ) {
        if (ownerUserId.isBlank() || conversationId.isBlank()) return
        val key = localPreviewCacheKey(ownerUserId, conversationId)
        val current = _localPreviewCache.value[key]
        if (preview == null || preview.text.isBlank()) {
            if (current != null) {
                _localPreviewCache.value = _localPreviewCache.value - key
                publishConversations()
            }
            return
        }
        if (current != preview) {
            val updated = _localPreviewCache.value + (key to preview)
            _localPreviewCache.value = if (updated.size <= 50) {
                updated
            } else {
                updated.entries
                    .sortedByDescending { it.value.timestamp }
                    .take(50)
                    .associate { it.key to it.value }
            }
            if (current == null || preview.timestamp != current.timestamp) {
                publishConversations()
            }
        }
    }

    fun cacheLocalPreview(
        ownerUserId: String,
        conversationId: String,
        preview: LocalConversationPreview
    ) {
        syncLocalPreview(ownerUserId, conversationId, preview)
    }

    val conversations:
            StateFlow<List<Conversation>> =
        _conversations.asStateFlow()

    /*
     * The Home inbox is intentionally cache-first.
     *
     * Direct conversations are the primary Home data source and are
     * allowed to populate the UI as soon as Firebase's local/server
     * listener emits. Group conversations are merged in independently
     * so a slow group sync can never block the normal chat list.
     */
    private val _directConversations =
        MutableStateFlow<List<Conversation>>(
            emptyList()
        )

    private val _groupConversations =
        MutableStateFlow<List<Conversation>>(
            emptyList()
        )

    private val _directConversationsLoaded =
        MutableStateFlow(false)

    private val _groupConversationsLoaded =
        MutableStateFlow(false)

    private val _conversationsLoaded =
        MutableStateFlow(false)

    private val _preferencesLoaded =
        MutableStateFlow(false)

    val conversationsLoaded:
            StateFlow<Boolean> =
        _conversationsLoaded.asStateFlow()

    private var conversationsJob:
            Job? = null

    private var receiptPersistJob: Job? = null

    private var lastShortcutSignature = ""

    private var lastPersistedRoomSignature = 0

    private var listeningUserId =
        ""

    /*
     * =========================================================
     * CONVERSATION LISTENER
     * =========================================================
     */
    fun startConversationListener(
        currentUserId: String
    ) {

        if (
            currentUserId.isBlank()
        ) {

            _conversations.value =
                emptyList()

            _directConversations.value =
                emptyList()

            _groupConversations.value =
                emptyList()

            _conversationPreferences.value =
                emptyMap()

            _chatRequestStates.value = emptyMap()
            requestObserverJobs.values.forEach { it.cancel() }
            requestObserverJobs.clear()

            _localPreviewCache.value = emptyMap()

            _receiptCache.value = emptyMap()

            _localLatestTimestamps.value = emptyMap()

            prewarmedChatIds.clear()
            syncedChatSignatures.clear()
            inFlightSyncChats.clear()

            messageSearchJob?.cancel()

            messageSearchJob = null

            receiptPersistJob?.cancel()
            receiptPersistJob = null
            lastShortcutSignature = ""
            lastPersistedRoomSignature = 0

            _isSearchingMessages.value = false

            _messageSearchResults.value = emptyList()

            _directConversationsLoaded.value =
                false

            _groupConversationsLoaded.value =
                false

            _preferencesLoaded.value =
                false

            _conversationsLoaded.value =
                false

            listeningUserId =
                ""

            conversationsJob?.cancel()

            conversationsJob =
                null

            LauncherShortcutsManager.clearDynamicShortcuts(InChatApplication.instance)

            return
        }

        if (
            listeningUserId ==
            currentUserId &&
            conversationsJob?.isActive == true
        ) {

            return
        }

        val previousUserId = listeningUserId
        listeningUserId =
            currentUserId

        if (previousUserId != currentUserId) {
            _localPreviewCache.value = emptyMap()
            _localLatestTimestamps.value = emptyMap()
            prewarmedChatIds.clear()
            syncedChatSignatures.clear()
            inFlightSyncChats.clear()
            lastShortcutSignature = ""
            lastPersistedRoomSignature = 0
        }

        conversationsJob?.cancel()

        _conversations.value =
            emptyList()

        _directConversations.value =
            emptyList()

        _groupConversations.value =
            emptyList()

        _conversationPreferences.value =
            emptyMap()

        _chatRequestStates.value = emptyMap()
        requestObserverJobs.values.forEach { it.cancel() }
        requestObserverJobs.clear()

        _directConversationsLoaded.value =
            false

        _groupConversationsLoaded.value =
            false

        _preferencesLoaded.value =
            false

        _conversationsLoaded.value =
            false

        conversationsJob =
            viewModelScope.launch {

                /*
                 * Emit locally cached conversation summaries immediately on launch
                 * so the chat list renders in its final pinned/sorted order without
                 * waiting for Firebase network sync or re-arranging when direct,
                 * group, and preference streams arrive separately.
                 */
                launch {
                    val cached = runCatching {
                        withContext(Dispatchers.IO) {
                            cachedConversationDao.getCachedConversations(currentUserId)
                                .map { it.toConversation() }
                        }
                    }.getOrDefault(emptyList())

                    if (
                        listeningUserId == currentUserId &&
                        cached.isNotEmpty()
                    ) {
                        if (!_preferencesLoaded.value && _conversationPreferences.value.isEmpty()) {
                            _conversationPreferences.value = cached.associate {
                                it.chatId to ConversationPreference(
                                    isPinned = it.isPinned,
                                    isHidden = it.isHidden,
                                    isFavorite = it.isFavorite
                                )
                            }
                        }
                        if (!_directConversationsLoaded.value) {
                            _directConversations.value = cached.filter { it.chatType != "group" }
                        }
                        if (!_groupConversationsLoaded.value) {
                            _groupConversations.value = cached.filter { it.chatType == "group" }
                        }
                        publishConversations()
                        _conversationsLoaded.value = true

                        launch(Dispatchers.IO) {
                            runCatching {
                                val topList = cached.take(25)
                                val photoKeys = topList.mapNotNull { conv ->
                                    if (conv.chatType == "group") {
                                        GroupChatRepository.groupPhotoCacheKey(conv.chatId)
                                    } else {
                                        conv.otherUserId.takeIf { it.isNotBlank() }
                                    }
                                }
                                coroutineScope {
                                    val photoJob = async {
                                        ProfilePhotoCache.prewarmCacheForIds(photoKeys)
                                    }
                                    val userProfileJobs = topList
                                        .take(15)
                                        .filter { conv ->
                                            conv.chatType != "group" &&
                                                conv.otherUserId.isNotBlank() &&
                                                userRepository.getCachedUser(conv.otherUserId) == null
                                        }
                                        .map { conv ->
                                            async {
                                                runCatching {
                                                    userRepository.getUserByIdFast(conv.otherUserId)
                                                }
                                            }
                                        }
                                    val previewEntries = topList
                                        .filter { it.chatId.isNotBlank() && (it.chatType == "group" || it.otherUserId.isNotBlank()) }
                                        .map { conv ->
                                            async {
                                                val olmPreview = if (conv.chatType != "group") {
                                                    runCatching {
                                                        encryptedOlmMessageRepository
                                                            .observeLatestMessage(currentUserId, conv.chatId)
                                                            .firstOrNull()
                                                    }.getOrNull()?.let { msg ->
                                                        val content = EncryptedMessageContentCodec.decode(msg.text)
                                                        val text = formatPreviewText(content.text, content.media?.toAttachment())
                                                        LocalConversationPreview(text, msg.senderUserId, msg.sentAtMillis)
                                                    }
                                                } else {
                                                    runCatching {
                                                        encryptedGroupMessageRepository
                                                            .observeMessages(currentUserId, conv.chatId)
                                                            .firstOrNull()
                                                            ?.lastOrNull()
                                                    }.getOrNull()?.let { msg ->
                                                        val content = EncryptedMessageContentCodec.decode(msg.text)
                                                        val text = formatPreviewText(content.text, content.media?.toAttachment())
                                                        LocalConversationPreview(text, msg.senderUserId, msg.sentAtMillis)
                                                    }
                                                }
                                                val legacyPreview = runCatching {
                                                    chatRepository.getLocalMessagesFlow(conv.chatId)
                                                        .firstOrNull()
                                                        ?.maxByOrNull { it.timestamp }
                                                }.getOrNull()?.let { msg ->
                                                    val text = formatPreviewText(msg.text, msg.attachment)
                                                    LocalConversationPreview(text, msg.senderId, msg.timestamp, msg.senderNickname)
                                                }
                                                val best = newestPreview(olmPreview, legacyPreview)
                                                if (best != null && best.text.isNotBlank() &&
                                                    !DisappearingMessagesStore.isPreviewExpired(
                                                        context = InChatApplication.instance,
                                                        ownerUid = currentUserId,
                                                        chatId = conv.chatId,
                                                        timestampMs = best.timestamp,
                                                    )
                                                ) {
                                                    localPreviewCacheKey(currentUserId, conv.chatId) to best
                                                } else {
                                                    null
                                                }
                                            }
                                        }
                                        .awaitAll()
                                        .filterNotNull()
                                        .toMap()
                                    photoJob.await()
                                    userProfileJobs.awaitAll()
                                    if (previewEntries.isNotEmpty() && listeningUserId == currentUserId) {
                                        withContext(Dispatchers.Main) {
                                            if (listeningUserId == currentUserId) {
                                                _localPreviewCache.value = previewEntries + _localPreviewCache.value
                                                publishConversations()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                /*
                 * Keep direct chats independent from group sync, while seeding
                 * group summaries already present in userChats/{uid} so group
                 * chats appear alongside 1:1 chats without waiting for all
                 * per-group membership listeners to settle.
                 */
                launch {

                    chatRepository
                        .getConversationsFlow(
                            currentUserId
                        )
                        .distinctUntilChanged()
                        .collect { list ->
                            val directList = list.filter { it.chatType != "group" }
                            val groupListFromUserChats = list.filter { it.chatType == "group" }

                            _directConversations.value =
                                directList

                            _directConversationsLoaded.value =
                                true

                            if (!_groupConversationsLoaded.value && groupListFromUserChats.isNotEmpty()) {
                                _groupConversations.value = groupListFromUserChats
                            }

                            syncDirectRequestObservers(
                                currentUserId = currentUserId,
                                directConversations = directList,
                            )

                            publishConversations()
                        }
                }

                /*
                 * Groups arrive independently and are merged into the
                 * already-visible direct chat list.
                 */
                launch {

                    groupChatRepository
                        .observeGroupConversations(
                            currentUserId
                        )
                        .distinctUntilChanged()
                        .collect { list ->

                            _groupConversations.value =
                                list

                            _groupConversationsLoaded.value =
                                true

                            publishConversations()
                        }
                }

                launch {
                    conversationPreferencesRepository
                        .observePreferences(currentUserId)
                        .catch {
                            emit(emptyMap())
                        }
                        .distinctUntilChanged()
                        .collect { preferences ->
                            _conversationPreferences.value = preferences
                            _preferencesLoaded.value = true
                            publishConversations()
                        }
                }

                launch {
                    localChatDatabase.messageDao()
                        .observeLatestTimestampsByChat(currentUserId)
                        .catch { emit(emptyList()) }
                        .distinctUntilChanged()
                        .collect { rows ->
                            _localLatestTimestamps.value = rows.associate { it.chatId to it.maxTimestamp }
                            publishConversations()
                        }
                }

                launch {
                    ChatLockStore.lockedChatIdsByUid
                        .map { it[currentUserId].orEmpty() }
                        .distinctUntilChanged()
                        .collect { lockedIds ->
                            val current = _conversations.value
                            if (current.isNotEmpty() && listeningUserId == currentUserId) {
                                updateDynamicShortcutsIfNeeded(
                                    uid = currentUserId,
                                    conversations = current,
                                    lockedChatIds = lockedIds
                                )
                            }
                        }
                }
            }
    }

    private fun publishConversations() {

        val merged =
            (
                _directConversations.value +
                        _groupConversations.value
                )
                .distinctBy {
                    it.chatId
                }
                .map { conversation ->
                    val preference = _conversationPreferences.value[conversation.chatId]
                    val clearedAt = preference?.clearedAt ?: 0L
                    val localLatestTs = _localLatestTimestamps.value[conversation.chatId] ?: 0L
                    val cachedPreview = _localPreviewCache.value[
                        localPreviewCacheKey(listeningUserId, conversation.chatId)
                    ]?.takeUnless {
                        DisappearingMessagesStore.isPreviewExpired(
                            context = InChatApplication.instance,
                            ownerUid = listeningUserId,
                            chatId = conversation.chatId,
                            timestampMs = it.timestamp,
                        )
                    }
                    val hasUnread = conversation.unreadCount > 0L &&
                        conversation.lastSenderId != listeningUserId &&
                        cachedPreview?.senderUserId != listeningUserId
                    val hasUnsyncedNewerUnread = hasUnread &&
                        cachedPreview != null &&
                        (
                            conversation.lastTimestamp > cachedPreview.timestamp + 2_000L ||
                                (
                                    conversation.lastSenderId != listeningUserId &&
                                        cachedPreview.senderUserId == listeningUserId &&
                                        conversation.lastTimestamp >= cachedPreview.timestamp
                                    )
                            )
                    val latestKnownTimestamp = maxOf(
                        conversation.lastTimestamp,
                        localLatestTs,
                        cachedPreview?.timestamp ?: 0L
                    )
                    val historyWasCleared = clearedAt > 0L &&
                        clearedAt >= latestKnownTimestamp
                    val effectiveLastTimestamp = when {
                        historyWasCleared -> clearedAt
                        hasUnsyncedNewerUnread -> conversation.lastTimestamp
                        cachedPreview != null && cachedPreview.timestamp > 0L -> cachedPreview.timestamp
                        else -> maxOf(conversation.lastTimestamp, localLatestTs)
                    }
                    conversation.copy(
                        lastMessage = if (historyWasCleared) "No messages yet" else conversation.lastMessage,
                        lastTimestamp = effectiveLastTimestamp,
                        lastSenderId = if (historyWasCleared) "" else conversation.lastSenderId,
                        lastSenderNickname = if (historyWasCleared) "" else conversation.lastSenderNickname,
                        unreadCount = if (historyWasCleared) 0L else conversation.unreadCount,
                        isPinned = preference?.isPinned ?: false,
                        isHidden = preference?.isHidden ?: false,
                        isFavorite = preference?.isFavorite ?: false
                    )
                }
                .sortedWith(
                    compareBy<Conversation> { it.isHidden }
                        .thenByDescending { it.isPinned }
                        .thenByDescending { it.lastTimestamp }
                )
                .take(50)

        _conversations.value =
            merged

        val currentOwnerId = listeningUserId
        if (currentOwnerId.isNotBlank() && merged.isNotEmpty()) {
            val lockedIds = ChatLockStore.lockedChatIdsByUid.value[currentOwnerId].orEmpty()
            updateDynamicShortcutsIfNeeded(
                uid = currentOwnerId,
                conversations = merged,
                lockedChatIds = lockedIds
            )
            val topConvs = merged.take(15)
            val toPrewarm = topConvs.filter { conv ->
                prewarmedChatIds.add("$currentOwnerId:${conv.chatId}")
            }
            if (toPrewarm.isNotEmpty()) {
                viewModelScope.launch(Dispatchers.IO) {
                    coroutineScope {
                        toPrewarm.map { conv ->
                            async {
                                if (conv.chatType == "group") {
                                    GroupChatViewModel.prewarmGroup(
                                        currentUserId = currentOwnerId,
                                        groupId = conv.chatId,
                                    )
                                } else if (conv.otherUserId.isNotBlank()) {
                                    ChatViewModel.prewarmConversation(
                                        currentUserId = currentOwnerId,
                                        otherUserId = conv.otherUserId,
                                        otherUserNickname = conv.otherUsername.ifBlank { "User" },
                                    )
                                }
                            }
                        }.awaitAll()
                    }
                }
            }

            // Proactively sync & decrypt newly arrived messages in the background
            // while on Home so messages and timelineCache are ready before the user opens a chat.
            val toSync = topConvs.filter { conv ->
                if (conv.isHidden || conv.chatId.isBlank()) return@filter false
                val localTs = _localLatestTimestamps.value[conv.chatId] ?: 0L
                val sig = "${conv.lastTimestamp}:${conv.unreadCount}:$localTs"
                val key = "$currentOwnerId:${conv.chatId}"
                val prev = syncedChatSignatures[key]
                if (prev == sig) {
                    false
                } else {
                    val needsSync = prev != null || conv.unreadCount > 0L || conv.lastTimestamp > localTs
                    if (!needsSync) {
                        syncedChatSignatures[key] = sig
                    }
                    needsSync && inFlightSyncChats.add(key)
                }
            }
            if (toSync.isNotEmpty()) {
                viewModelScope.launch(Dispatchers.IO) {
                    coroutineScope {
                        toSync.map { conv ->
                            async {
                                val key = "$currentOwnerId:${conv.chatId}"
                                try {
                                    if (conv.chatType == "group") {
                                        val memberUids = groupChatRepository.getCachedGroup(conv.chatId)
                                            ?.members?.keys?.toList().orEmpty()
                                        val synced = DirectE2eeMessageService.syncGroupMessagesOnce(
                                            groupId = conv.chatId,
                                            currentUserId = currentOwnerId,
                                            memberUids = memberUids,
                                        )
                                        if (synced.isNotEmpty()) {
                                            GroupChatViewModel.refreshTimelineCache(
                                                currentUserId = currentOwnerId,
                                                groupId = conv.chatId,
                                            )
                                            val latestMsg = synced.lastOrNull { it.systemEvent.isBlank() } ?: synced.last()
                                            val previewText = formatPreviewText(latestMsg.text, latestMsg.attachment)
                                            if (previewText.isNotBlank() &&
                                                !DisappearingMessagesStore.isPreviewExpired(
                                                    context = InChatApplication.instance,
                                                    ownerUid = currentOwnerId,
                                                    chatId = conv.chatId,
                                                    timestampMs = latestMsg.timestamp,
                                                )
                                            ) {
                                                withContext(Dispatchers.Main) {
                                                    if (listeningUserId == currentOwnerId) {
                                                        syncLocalPreview(
                                                            ownerUserId = currentOwnerId,
                                                            conversationId = conv.chatId,
                                                            preview = LocalConversationPreview(
                                                                text = previewText,
                                                                senderUserId = latestMsg.senderId,
                                                                timestamp = latestMsg.timestamp,
                                                                senderNickname = latestMsg.senderNickname,
                                                            ),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } else if (conv.otherUserId.isNotBlank()) {
                                        val nick = conv.otherUsername.ifBlank { "User" }
                                        val synced = DirectE2eeMessageService.syncDirectMessagesOnce(
                                            chatId = conv.chatId,
                                            currentUserId = currentOwnerId,
                                            peerUserId = conv.otherUserId,
                                            otherUserNickname = nick,
                                        )
                                        if (synced.isNotEmpty()) {
                                            ChatViewModel.refreshTimelineCache(
                                                currentUserId = currentOwnerId,
                                                otherUserId = conv.otherUserId,
                                                otherUserNickname = nick,
                                            )
                                            val latestMsg = synced.lastOrNull { it.systemEvent.isBlank() } ?: synced.last()
                                            val previewText = formatPreviewText(latestMsg.text, latestMsg.attachment)
                                            if (previewText.isNotBlank() &&
                                                !DisappearingMessagesStore.isPreviewExpired(
                                                    context = InChatApplication.instance,
                                                    ownerUid = currentOwnerId,
                                                    chatId = conv.chatId,
                                                    timestampMs = latestMsg.timestamp,
                                                )
                                            ) {
                                                withContext(Dispatchers.Main) {
                                                    if (listeningUserId == currentOwnerId) {
                                                        syncLocalPreview(
                                                            ownerUserId = currentOwnerId,
                                                            conversationId = conv.chatId,
                                                            preview = LocalConversationPreview(
                                                                text = previewText,
                                                                senderUserId = latestMsg.senderId,
                                                                timestamp = latestMsg.timestamp,
                                                                senderNickname = latestMsg.senderNickname,
                                                            ),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    val updatedLocalTs = _localLatestTimestamps.value[conv.chatId] ?: 0L
                                    syncedChatSignatures[key] = "${conv.lastTimestamp}:${conv.unreadCount}:$updatedLocalTs"
                                } finally {
                                    inFlightSyncChats.remove(key)
                                }
                            }
                        }.awaitAll()
                    }
                }
            }
        }

        val firebaseLoaded =
            _directConversationsLoaded.value &&
                _preferencesLoaded.value &&
                    (
                        _groupConversationsLoaded.value ||
                                _directConversations.value.isNotEmpty() ||
                                _groupConversations.value.isNotEmpty()
                        )
        if (firebaseLoaded) {
            _conversationsLoaded.value = true
        }
        val allStreamsLoaded =
            _directConversationsLoaded.value &&
                _groupConversationsLoaded.value &&
                _preferencesLoaded.value
        if (allStreamsLoaded) {
            val ownerId = listeningUserId
            if (ownerId.isNotBlank()) {
                val roomSignature = (ownerId.hashCode() * 31) + merged.hashCode()
                if (roomSignature != lastPersistedRoomSignature) {
                    lastPersistedRoomSignature = roomSignature
                    val now = System.currentTimeMillis()
                    viewModelScope.launch(Dispatchers.IO) {
                        runCatching {
                            cachedConversationDao.replaceForOwner(
                                ownerUserId = ownerId,
                                conversations = merged.map { it.toCachedEntity(ownerId, now) },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun updateDynamicShortcutsIfNeeded(
        uid: String,
        conversations: List<Conversation>,
        lockedChatIds: Set<String>
    ) {
        val topShortcutIds = conversations
            .asSequence()
            .filter { conv ->
                conv.chatType != "group" &&
                    !conv.isHidden &&
                    conv.chatId !in lockedChatIds &&
                    conv.otherUserId.isNotBlank() &&
                    conv.otherUserId != uid
            }
            .sortedWith(
                compareByDescending<Conversation> { it.isFavorite }
                    .thenByDescending { it.isPinned }
                    .thenByDescending { it.lastTimestamp }
            )
            .take(2)
            .joinToString("|") { conv ->
                val cachedName = userRepository.getCachedUser(conv.otherUserId)?.displayName.orEmpty()
                "${conv.chatId}:${conv.otherUserId}:$cachedName"
            }
        val signature = "$uid::$topShortcutIds"
        if (signature == lastShortcutSignature) return
        lastShortcutSignature = signature
        viewModelScope.launch(Dispatchers.IO) {
            LauncherShortcutsManager.updateDynamicShortcuts(
                context = InChatApplication.instance,
                uid = uid,
                conversations = conversations,
            )
        }
    }

    /**
     * Observe the newest locally available E2EE message for one inbox row.
     *
     * Direct and group content is decrypted from the existing account-scoped,
     * AES-GCM-protected Room stores. No plaintext preview is sent to Firebase
     * or copied into the legacy cached_messages table.
     */
    fun observeLocalPreview(
        currentUserId: String,
        conversation: Conversation
    ): Flow<LocalConversationPreview?> {
        if (currentUserId.isBlank() || conversation.chatId.isBlank()) {
            return flowOf(null)
        }

        // Defer repository construction until collection so a short-lived auth
        // transition cannot throw synchronously while a LazyColumn row composes.
        return flow {
            val source = if (conversation.chatType == "group") {
                observeGroupLocalPreview(currentUserId, conversation.chatId)
            } else {
                observeDirectLocalPreview(
                    currentUserId = currentUserId,
                    conversationId = conversation.chatId,
                    peerUserId = conversation.otherUserId,
                    otherUserNickname = conversation.otherUsername,
                )
            }
            emitAll(source)
        }.catch { emit(null) }.distinctUntilChanged()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun observeDirectLocalPreview(
        currentUserId: String,
        conversationId: String,
        peerUserId: String,
        otherUserNickname: String = "",
    ): Flow<LocalConversationPreview?> {
        if (peerUserId.isBlank()) return flowOf(null)

        // Preserve the latest legacy/RTDB-synced message cached in Room, and
        // keep a lightweight limitToLast(2) RTDB listener for the top 25 chats
        // so new encrypted messages show up on Home without scaling unboundedly.
        val legacyMessages = chatRepository.getLocalMessagesFlow(conversationId)
            .catch { emit(emptyList()) }
        val rtdbLatest = _conversations
            .map { list -> list.isEmpty() || list.take(25).any { it.chatId == conversationId } }
            .distinctUntilChanged()
            .flatMapLatest { isTopActive ->
                if (isTopActive) {
                    DirectE2eeMessageService
                        .observeAndSyncDirectMessages(
                            chatId = conversationId,
                            currentUserId = currentUserId,
                            peerUserId = peerUserId,
                            otherUserNickname = otherUserNickname,
                            limit = 2,
                            includeReactions = false,
                        )
                        .catch { emit(emptyList()) }
                        .onStart { emit(emptyList()) }
                } else {
                    flowOf(emptyList())
                }
            }
        val latestCommitted = encryptedOlmMessageRepository
            .observeLatestMessage(currentUserId, conversationId)
            .catch { emit(null) }
        val pendingMessages = encryptedDirectPendingMessageRepository
            .observePendingOutgoingIntents(
                ownerUserId = currentUserId,
                conversationId = conversationId,
                peerUserId = peerUserId
            )
            .catch { emit(emptyList()) }

        return combine(legacyMessages, rtdbLatest, latestCommitted, pendingMessages) { legacy, rtdb, committed, pending ->
            val protectedIds = buildSet {
                committed?.let { add(it.messageId) }
                pending.forEach { add(it.messageId) }
            }
            val appContext = InChatApplication.instance
            val legacyPreview = (legacy + rtdb).asSequence()
                .filterNot { it.id in protectedIds }
                .filterNot {
                    DisappearingMessagesStore.isPreviewExpired(appContext, currentUserId, conversationId, it.timestamp)
                }
                .maxByOrNull { it.timestamp }
                ?.let { msg ->
                    val text = formatPreviewText(msg.text, msg.attachment)
                    LocalConversationPreview(text, msg.senderId, msg.timestamp, msg.senderNickname)
                }
            val committedPreview = committed
                ?.takeUnless {
                    DisappearingMessagesStore.isPreviewExpired(appContext, currentUserId, conversationId, it.sentAtMillis)
                }
                ?.let { msg ->
                    val content = EncryptedMessageContentCodec.decode(msg.text)
                    val text = formatPreviewText(content.text, content.media?.toAttachment())
                    LocalConversationPreview(text, msg.senderUserId, msg.sentAtMillis)
                }
            val pendingPreview = pending
                .filterNot {
                    DisappearingMessagesStore.isPreviewExpired(appContext, currentUserId, conversationId, it.sentAtMillis)
                }
                .maxByOrNull { it.sentAtMillis }
                ?.let { msg ->
                    val content = EncryptedMessageContentCodec.decode(msg.plaintext)
                    val text = formatPreviewText(content.text, content.media?.toAttachment())
                    LocalConversationPreview(text, currentUserId, msg.sentAtMillis, isPending = true)
                }

            newestPreview(legacyPreview, newestPreview(committedPreview, pendingPreview))
        }.distinctUntilChanged()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun observeGroupLocalPreview(
        currentUserId: String,
        groupId: String
    ): Flow<LocalConversationPreview?> {
        // Share the membership listener between the authorized message stream and
        // the pending-send stream. A removed member must never see a stale local preview.
        val membershipSnapshots = groupChatRepository
            .observeGroupCryptoMembership(groupId)
            .catch { emit(null) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = null
            )

        // Legacy/RTDB-synced group messages cached in Room + lightweight limitToLast(2)
        // listener for top active groups so new encrypted group messages show up immediately.
        val legacyMessages = chatRepository.getLocalMessagesFlow(groupId)
            .catch { emit(emptyList()) }
        val rtdbLatest = combine(
            _conversations
                .map { list -> list.isEmpty() || list.take(25).any { it.chatId == groupId } }
                .distinctUntilChanged(),
            membershipSnapshots.map { it?.memberUserIds.orEmpty() }.distinctUntilChanged(),
        ) { isTopActive, memberUids -> isTopActive to memberUids }
            .flatMapLatest { (isTopActive, memberUids) ->
                if (isTopActive) {
                    DirectE2eeMessageService
                        .observeAndSyncGroupMessages(
                            groupId = groupId,
                            currentUserId = currentUserId,
                            memberUids = memberUids.toList(),
                            limit = 2,
                            includeReactions = false,
                        )
                        .catch { emit(emptyList()) }
                        .onStart { emit(emptyList()) }
                } else {
                    flowOf(emptyList())
                }
            }
        val latestCommitted = encryptedGroupMessageRepository
            .observeLatestMessageForMember(
                ownerUserId = currentUserId,
                groupId = groupId,
                membershipSnapshots = membershipSnapshots
            )
            .catch { emit(null) }
        val pendingMessages = encryptedGroupMessageRepository
            .observePendingOutgoingIntents(currentUserId, groupId)
            .catch { emit(emptyList()) }

        return combine(
            membershipSnapshots,
            legacyMessages,
            rtdbLatest,
            latestCommitted,
            pendingMessages
        ) { membership, legacy, rtdb, committed, pending ->
            val canViewEncryptedMessages = membership?.let {
                it.isValid() &&
                    it.groupId == groupId &&
                    currentUserId in it.memberUserIds
            } == true

            val protectedIds = buildSet {
                committed?.let { add(it.messageId) }
                pending.forEach { add(it.messageId) }
            }
            val appContext = InChatApplication.instance
            val legacyPreview = (legacy + rtdb).asSequence()
                .filterNot { it.id in protectedIds }
                .filterNot {
                    DisappearingMessagesStore.isPreviewExpired(appContext, currentUserId, groupId, it.timestamp)
                }
                .maxByOrNull { it.timestamp }
                ?.let { msg ->
                    val text = formatPreviewText(msg.text, msg.attachment)
                    LocalConversationPreview(text, msg.senderId, msg.timestamp, msg.senderNickname)
                }

            val encryptedPreview = if (canViewEncryptedMessages) {
                val committedPreview = committed
                    ?.takeUnless {
                        DisappearingMessagesStore.isPreviewExpired(appContext, currentUserId, groupId, it.sentAtMillis)
                    }
                    ?.let { msg ->
                        val content = EncryptedMessageContentCodec.decode(msg.text)
                        val text = formatPreviewText(content.text, content.media?.toAttachment())
                        LocalConversationPreview(text, msg.senderUserId, msg.sentAtMillis)
                    }
                val pendingPreview = pending
                    .filterNot {
                        DisappearingMessagesStore.isPreviewExpired(appContext, currentUserId, groupId, it.sentAtMillis)
                    }
                    .maxByOrNull { it.sentAtMillis }
                    ?.let { msg ->
                        val content = EncryptedMessageContentCodec.decode(msg.plaintext)
                        val text = formatPreviewText(content.text, content.media?.toAttachment())
                        LocalConversationPreview(text, currentUserId, msg.sentAtMillis, isPending = true)
                    }
                newestPreview(committedPreview, pendingPreview)
            } else {
                null
            }

            newestPreview(legacyPreview, encryptedPreview)
        }.distinctUntilChanged()
    }

    private fun formatPreviewText(
        text: String,
        attachment: Attachment?
    ): String {
        val trimmed = text.trim()
        if (trimmed.isNotBlank()) return formatSharedLocationPreview(formatSharedProfilePreview(trimmed))
        if (attachment == null) return ""
        val isViewOnce = attachment.viewOnce
        return when {
            attachment.type == "voice" || attachment.type == "audio" || attachment.mimeType.startsWith("audio/") ->
                "Voice message"
            attachment.type == "video" || attachment.mimeType.startsWith("video/") ->
                if (isViewOnce) "View once video" else "Video"
            attachment.type == "photo" || attachment.type == "image" || attachment.mimeType.startsWith("image/") ->
                if (isViewOnce) "View once photo" else "Photo"
            else -> "File"
        }
    }

    fun observeConversationReceipts(
        currentUserId: String,
        conversation: Conversation
    ): Flow<ConversationReceiptSnapshots> {
        if (currentUserId.isBlank() || conversation.chatId.isBlank()) {
            return flowOf(ConversationReceiptSnapshots())
        }
        val db = FirebaseDatabase.getInstance()
        val deliveredFlow = callbackFlow {
            val ref = if (conversation.chatType == "group") {
                db.getReference("chats").child(conversation.chatId).child("deliveredBy")
            } else if (conversation.otherUserId.isNotBlank()) {
                db.getReference("chats").child(conversation.chatId).child("deliveredBy")
                    .child(conversation.otherUserId)
            } else {
                trySend(emptyMap())
                awaitClose { }
                return@callbackFlow
            }
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val map = if (conversation.chatType == "group") {
                        buildMap {
                            snapshot.children.forEach { child ->
                                val uid = child.key ?: return@forEach
                                if (uid != currentUserId) {
                                    val ts = child.getValue(Long::class.java) ?: 0L
                                    if (ts > 0L) put(uid, ts)
                                }
                            }
                        }
                    } else {
                        val ts = snapshot.getValue(Long::class.java) ?: 0L
                        if (ts > 0L && conversation.otherUserId.isNotBlank()) {
                            mapOf(conversation.otherUserId to ts)
                        } else {
                            emptyMap()
                        }
                    }
                    trySend(map)
                }

                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyMap())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }.catch { emit(emptyMap()) }

        val readFlow = callbackFlow {
            val ref = if (conversation.chatType == "group") {
                db.getReference("chats").child(conversation.chatId).child("groupReadCursors")
            } else if (conversation.otherUserId.isNotBlank()) {
                db.getReference("chatReadReceipts").child(conversation.chatId)
                    .child(conversation.otherUserId)
            } else {
                trySend(emptyMap())
                awaitClose { }
                return@callbackFlow
            }
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val map = if (conversation.chatType == "group") {
                        buildMap {
                            snapshot.children.forEach { child ->
                                val uid = child.key ?: return@forEach
                                if (uid != currentUserId) {
                                    val ts = child.getValue(Long::class.java) ?: 0L
                                    if (ts > 0L) put(uid, ts)
                                }
                            }
                        }
                    } else {
                        val ts = snapshot.getValue(Long::class.java) ?: 0L
                        if (ts > 0L && conversation.otherUserId.isNotBlank()) {
                            mapOf(conversation.otherUserId to ts)
                        } else {
                            emptyMap()
                        }
                    }
                    trySend(map)
                }

                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyMap())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }.catch { emit(emptyMap()) }

        return combine(deliveredFlow, readFlow) { delivered, read ->
            ConversationReceiptSnapshots(
                deliveredTimestamps = delivered,
                readTimestamps = read
            )
        }
            .onStart {
                val key = localPreviewCacheKey(currentUserId, conversation.chatId)
                _receiptCache.value[key]?.let { emit(it) }
            }
            .distinctUntilChanged()
            .onEach { snapshots ->
                if (currentUserId.isNotBlank() && conversation.chatId.isNotBlank()) {
                    val key = localPreviewCacheKey(currentUserId, conversation.chatId)
                    val updated = _receiptCache.value + (key to snapshots)
                    _receiptCache.value = updated
                    scheduleReceiptCachePersist(updated)
                }
            }
    }

    private fun scheduleReceiptCachePersist(
        cache: Map<String, ConversationReceiptSnapshots>
    ) {
        receiptPersistJob?.cancel()
        receiptPersistJob = viewModelScope.launch(Dispatchers.IO) {
            delay(400L)
            saveReceiptCacheToPrefs(InChatApplication.instance, cache)
        }
    }

    private fun newestPreview(
        first: LocalConversationPreview?,
        second: LocalConversationPreview?
    ): LocalConversationPreview? =
        listOfNotNull(first, second)
            .filter { it.text.isNotBlank() }
            .maxByOrNull { it.timestamp }

    fun markConversationReadLocally(
        currentUserId: String,
        chatId: String
    ) {
        if (currentUserId.isBlank() || chatId.isBlank()) return
        _directConversations.value = _directConversations.value.map { conv ->
            if (conv.chatId == chatId && conv.unreadCount != 0L) conv.copy(unreadCount = 0L) else conv
        }
        _groupConversations.value = _groupConversations.value.map { conv ->
            if (conv.chatId == chatId && conv.unreadCount != 0L) conv.copy(unreadCount = 0L) else conv
        }
        publishConversations()
    }

    /*
     * =========================================================
     * PER-USER INBOX ACTIONS
     * =========================================================
     */
    fun setConversationPinned(
        currentUserId: String,
        chatId: String,
        pinned: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            conversationPreferencesRepository
                .setPinned(currentUserId, chatId, pinned)
                .onSuccess {
                    val updated = _conversationPreferences.value.toMutableMap()
                    val current = updated[chatId] ?: ConversationPreference()
                    updated[chatId] = current.copy(isPinned = pinned)
                    _conversationPreferences.value = updated
                    publishConversations()
                    onResult(true, null)
                }
                .onFailure { error ->
                    onResult(
                        false,
                        error.message ?: "Could not update the pin."
                    )
                }
        }
    }

    fun setConversationFavorite(
        currentUserId: String,
        chatId: String,
        favorite: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            conversationPreferencesRepository
                .setFavorite(currentUserId, chatId, favorite)
                .onSuccess {
                    val updated = _conversationPreferences.value.toMutableMap()
                    val current = updated[chatId] ?: ConversationPreference()
                    updated[chatId] = current.copy(isFavorite = favorite)
                    _conversationPreferences.value = updated
                    publishConversations()
                    onResult(true, null)
                }
                .onFailure { error ->
                    onResult(
                        false,
                        error.message ?: "Could not update favorites."
                    )
                }
        }
    }

    fun setConversationHidden(
        currentUserId: String,
        chatId: String,
        hidden: Boolean,
        onResult: (Boolean, String?) -> Unit
    ) {
        viewModelScope.launch {
            conversationPreferencesRepository
                .setHidden(currentUserId, chatId, hidden)
                .onSuccess {
                    val updated = _conversationPreferences.value.toMutableMap()
                    val current = updated[chatId] ?: ConversationPreference()
                    updated[chatId] = current.copy(isHidden = hidden)
                    _conversationPreferences.value = updated
                    publishConversations()
                    onResult(true, null)
                }
                .onFailure { error ->
                    onResult(
                        false,
                        error.message ?: "Could not update hidden chats."
                    )
                }
        }
    }

    /*
     * =========================================================
     * DELETE CONVERSATION
     * =========================================================
     *
     * Removes the conversation only from the current user's
     * Recent Chats list.
     *
     * Actual messages are not deleted.
     */
    fun deleteConversation(
        currentUserId: String,
        chatId: String,
        chatType: String = "direct",
        onResult:
            (Boolean, String?) -> Unit
    ) {

        if (
            currentUserId.isBlank() ||
            chatId.isBlank()
        ) {

            onResult(
                false,
                "Invalid conversation"
            )

            return
        }

        viewModelScope.launch {

            val deleteResult =
                if (chatType == "group") {
                    groupChatRepository
                        .removeMyGroupMembership(
                            currentUserId = currentUserId,
                            groupId = chatId
                        )
                } else {
                    chatRepository
                        .deleteConversation(
                            currentUserId = currentUserId,
                            chatId = chatId
                        )
                }

            deleteResult
                .onSuccess {

                    /*
                     * Update local state immediately.
                     */
                    _directConversations.value =
                        _directConversations.value
                            .filterNot {
                                it.chatId ==
                                        chatId
                            }

                    _groupConversations.value =
                        _groupConversations.value
                            .filterNot {
                                it.chatId ==
                                        chatId
                            }

                    _localPreviewCache.value = _localPreviewCache.value -
                        localPreviewCacheKey(currentUserId, chatId)
                    _receiptCache.value = _receiptCache.value -
                        localPreviewCacheKey(currentUserId, chatId)

                    publishConversations()

                    onResult(
                        true,
                        null
                    )
                }
                .onFailure { error ->

                    onResult(
                        false,

                        error.message
                            ?: "Could not delete conversation"
                    )
                }
        }
    }

    /*
     * =========================================================
     * CLEANUP
     * =========================================================
     */
    override fun onCleared() {

        conversationsJob?.cancel()
        receiptPersistJob?.cancel()
        requestObserverJobs.values.forEach { it.cancel() }
        requestObserverJobs.clear()

        super.onCleared()
    }

    private fun syncDirectRequestObservers(
        currentUserId: String,
        directConversations: List<Conversation>,
    ) {
        val activeIds = directConversations.mapTo(mutableSetOf()) { it.chatId }
        val staleIds = requestObserverJobs.keys.filter { it !in activeIds }
        staleIds.forEach { chatId ->
            requestObserverJobs.remove(chatId)?.cancel()
        }
        if (staleIds.isNotEmpty()) {
            _chatRequestStates.value = _chatRequestStates.value - staleIds.toSet()
        }

        directConversations.forEach { conv ->
            if (conv.chatId.isBlank() || conv.otherUserId.isBlank()) return@forEach
            if (conv.chatId in requestObserverJobs) return@forEach
            requestObserverJobs[conv.chatId] = viewModelScope.launch {
                chatRequestRepository
                    .observeRequestState(
                        currentUserId = currentUserId,
                        otherUserId = conv.otherUserId,
                    )
                    .catch { emit(ChatRequestState()) }
                    .collect { state ->
                        if (listeningUserId == currentUserId) {
                            _chatRequestStates.value =
                                _chatRequestStates.value + (conv.chatId to state)
                        }
                    }
            }
        }
    }

    private fun loadReceiptCacheFromPrefs(
        context: Context
    ): Map<String, ConversationReceiptSnapshots> {
        val raw = context.applicationContext
            .getSharedPreferences(RECEIPT_CACHE_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RECEIPT_CACHE, null)
            ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            buildMap {
                val keys = root.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val obj = root.optJSONObject(key) ?: continue
                    val deliveredObj = obj.optJSONObject("d")
                    val readObj = obj.optJSONObject("r")
                    val delivered = buildMap {
                        deliveredObj?.keys()?.forEach { uid ->
                            val ts = deliveredObj.optLong(uid, 0L)
                            if (ts > 0L) put(uid, ts)
                        }
                    }
                    val read = buildMap {
                        readObj?.keys()?.forEach { uid ->
                            val ts = readObj.optLong(uid, 0L)
                            if (ts > 0L) put(uid, ts)
                        }
                    }
                    if (delivered.isNotEmpty() || read.isNotEmpty()) {
                        put(key, ConversationReceiptSnapshots(delivered, read))
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun saveReceiptCacheToPrefs(
        context: Context,
        cache: Map<String, ConversationReceiptSnapshots>
    ) {
        runCatching {
            val trimmed = if (cache.size <= 60) cache else cache.entries.take(60).associate { it.key to it.value }
            val root = JSONObject()
            trimmed.forEach { (key, snap) ->
                if (snap.deliveredTimestamps.isNotEmpty() || snap.readTimestamps.isNotEmpty()) {
                    val obj = JSONObject()
                    if (snap.deliveredTimestamps.isNotEmpty()) {
                        val d = JSONObject()
                        snap.deliveredTimestamps.forEach { (uid, ts) -> d.put(uid, ts) }
                        obj.put("d", d)
                    }
                    if (snap.readTimestamps.isNotEmpty()) {
                        val r = JSONObject()
                        snap.readTimestamps.forEach { (uid, ts) -> r.put(uid, ts) }
                        obj.put("r", r)
                    }
                    root.put(key, obj)
                }
            }
            context.applicationContext
                .getSharedPreferences(RECEIPT_CACHE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_RECEIPT_CACHE, root.toString())
                .apply()
        }
    }

    companion object {
        private const val RECEIPT_CACHE_PREFS = "inchat_receipt_cache"
        private const val KEY_RECEIPT_CACHE = "receipts_json"
    }
}
