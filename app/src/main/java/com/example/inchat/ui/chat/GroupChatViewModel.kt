package com.example.inchat.ui.chat

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.inchat.data.media.EncryptedMediaCache
import com.example.inchat.data.media.EncryptedMediaSender
import com.example.inchat.data.media.OptimisticMediaOutbox
import java.io.File
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.inchat.InChatApplication
import com.example.inchat.crypto.DecryptedGroupMessage
import com.example.inchat.crypto.DeviceIdentityRepository
import com.example.inchat.crypto.DeviceKeyDirectoryRepository
import com.example.inchat.crypto.EncryptedMessageContentCodec
import com.example.inchat.crypto.EncryptedGroupMessageRepository
import com.example.inchat.crypto.MegolmGroupMessageSendCoordinatorFactory
import com.example.inchat.crypto.MegolmPendingGroupIntentRetryLock
import com.example.inchat.crypto.MegolmGroupMessageSendOutcome
import com.example.inchat.crypto.PendingGroupMessageIntent
import com.example.inchat.crypto.SimpleE2eeKeyManager
import com.example.inchat.crypto.TrustedDeviceRepository
import com.example.inchat.data.local.CachedConversationEntity
import com.example.inchat.data.local.LocalChatDatabase
import com.example.inchat.data.model.Group
import com.example.inchat.data.model.Message
import com.example.inchat.data.model.ReplyTo
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.data.repository.CloudflareAttachmentRepository
import com.example.inchat.data.repository.CloudflareNotificationRepository
import com.example.inchat.data.repository.DirectE2eeMessageService
import com.example.inchat.data.repository.FirebaseServerClock
import com.example.inchat.data.repository.GroupChatRepository
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.example.inchat.data.worker.EncryptedOlmDeviceWorkScheduler
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

class GroupChatViewModel : ViewModel() {

    companion object {
        private val groupCache = ConcurrentHashMap<String, Group>()
        private val cachedConversationCache = ConcurrentHashMap<String, CachedConversationEntity>()
        private val timelineCache = ConcurrentHashMap<String, List<Message>>()
        private val encryptedTimelineCache = ConcurrentHashMap<String, List<DecryptedGroupMessage>>()
        private val ownReadCursorCache = ConcurrentHashMap<String, Long>()

        fun clearTimelineCacheForUser(uid: String) {
            if (uid.isBlank()) return
            val prefix = "$uid:"
            groupCache.keys.removeIf { it.startsWith(prefix) }
            cachedConversationCache.keys.removeIf { it.startsWith(prefix) }
            timelineCache.keys.removeIf { it.startsWith(prefix) }
            encryptedTimelineCache.keys.removeIf { it.startsWith(prefix) }
            ownReadCursorCache.keys.removeIf { it.startsWith(prefix) }
        }

        fun invalidateTimelineCache(ownerUserId: String, groupId: String) {
            if (ownerUserId.isBlank() || groupId.isBlank()) return
            val key = "$ownerUserId:$groupId"
            timelineCache.remove(key)
            encryptedTimelineCache.remove(key)
        }

        suspend fun refreshTimelineCache(
            currentUserId: String,
            groupId: String,
        ) = withContext(Dispatchers.IO) {
            if (currentUserId.isBlank() || groupId.isBlank()) return@withContext
            val cacheKey = "$currentUserId:$groupId"
            runCatching {
                val chatRepo = ChatRepository()
                val localMessages = chatRepo.getLocalMessagesFlow(groupId).first()
                timelineCache[cacheKey] = localMessages
                val db = LocalChatDatabase.getInstance(InChatApplication.instance)
                val repo = EncryptedGroupMessageRepository(db.encryptedGroupMessageDao())
                val decrypted = runCatching {
                    repo.observeMessages(currentUserId, groupId).first()
                }.getOrDefault(emptyList())
                encryptedTimelineCache[cacheKey] = decrypted
            }
        }

        suspend fun prewarmGroup(
            currentUserId: String,
            groupId: String,
        ) = withContext(Dispatchers.IO) {
            if (currentUserId.isBlank() || groupId.isBlank()) return@withContext
            val cacheKey = "$currentUserId:$groupId"
            val appContext = InChatApplication.instance
            runCatching {
                DisappearingMessagesStore.getTimer(appContext, currentUserId, groupId)
                ChatMuteStore.loadForUser(appContext, currentUserId)
                StarredMessagesStore.loadForChat(appContext, currentUserId, groupId)
            }
            if (
                timelineCache.containsKey(cacheKey) &&
                encryptedTimelineCache.containsKey(cacheKey) &&
                groupCache.containsKey(cacheKey)
            ) {
                return@withContext
            }
            runCatching {
                coroutineScope {
                    val chatRepo = ChatRepository()
                    val groupRepo = GroupChatRepository()
                    val userRepo = UserRepository()

                    val legacyJob = async {
                        if (!timelineCache.containsKey(cacheKey)) {
                            val localMessages = chatRepo.getLocalMessagesFlow(groupId).first()
                            if (localMessages.isNotEmpty()) {
                                timelineCache.putIfAbsent(cacheKey, localMessages)
                            }
                        }
                    }

                    val groupJob = async {
                        val resolvedGroup = groupCache[cacheKey]
                            ?: groupRepo.getCachedGroup(groupId)?.also {
                                groupCache.putIfAbsent(cacheKey, it)
                            }
                            ?: groupRepo.observeGroup(groupId).first()?.also {
                                groupCache.putIfAbsent(cacheKey, it)
                            }
                        if (resolvedGroup != null) {
                            val memberIds = resolvedGroup.members.keys
                                .filter { it.isNotBlank() && it != currentUserId }
                                .take(12)
                            val photoKeys = memberIds + GroupChatRepository.groupPhotoCacheKey(groupId)
                            val photoJob = async { ProfilePhotoCache.prewarmCacheForIds(photoKeys) }
                            val memberJobs = memberIds.map { memberId ->
                                async { runCatching { userRepo.getUserByIdFast(memberId) } }
                            }
                            photoJob.await()
                            memberJobs.awaitAll()
                        }
                        resolvedGroup
                    }

                    val membershipJob = async {
                        runCatching { groupRepo.getGroupCryptoMembershipSnapshot(groupId) }
                    }

                    val encryptedJob = async {
                        if (!encryptedTimelineCache.containsKey(cacheKey)) {
                            val db = LocalChatDatabase.getInstance(InChatApplication.instance)
                            val repo = EncryptedGroupMessageRepository(db.encryptedGroupMessageDao())
                            val decrypted = runCatching {
                                repo.observeMessages(currentUserId, groupId).first()
                            }.getOrDefault(emptyList())
                            if (decrypted.isNotEmpty()) {
                                encryptedTimelineCache.putIfAbsent(cacheKey, decrypted)
                            }
                        }
                    }

                    val cachedConvJob = async {
                        if (!cachedConversationCache.containsKey(cacheKey)) {
                            val db = LocalChatDatabase.getInstance(InChatApplication.instance)
                            runCatching {
                                db.cachedConversationDao().getCachedConversation(currentUserId, groupId)
                            }.getOrNull()?.let {
                                cachedConversationCache.putIfAbsent(cacheKey, it)
                            }
                        }
                    }

                    legacyJob.await()
                    membershipJob.await()
                    encryptedJob.await()
                    cachedConvJob.await()
                    groupJob.await()
                }
            }
        }
    }

    private val groupRepository = GroupChatRepository()
    private val chatRepository = ChatRepository()
    private val localDatabase by lazy {
        LocalChatDatabase.getInstance(InChatApplication.instance)
    }
    private val encryptedGroupMessageRepository by lazy {
        EncryptedGroupMessageRepository(localDatabase.encryptedGroupMessageDao())
    }
    private val encryptedGroupMessageSendCoordinator by lazy {
        MegolmGroupMessageSendCoordinatorFactory(
            context = InChatApplication.instance,
            database = localDatabase,
            groupRepository = groupRepository,
        ).create()
    }

    private val _group = MutableStateFlow<Group?>(null)
    val group: StateFlow<Group?> = _group.asStateFlow()

    private val _cachedConversation = MutableStateFlow<CachedConversationEntity?>(null)
    val cachedConversation: StateFlow<CachedConversationEntity?> = _cachedConversation.asStateFlow()

    private var listeningGroupId = ""

    private val _messages =
        MutableStateFlow<List<Message>>(emptyList())
    private val _pendingDeleteForMeIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingDeleteForMeIds: StateFlow<Set<String>> = _pendingDeleteForMeIds.asStateFlow()
    private val deleteCommitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _mergedMessages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _mergedMessages.asStateFlow()

    private fun computeMergedMessages(
        groupId: String = listeningGroupId,
        timeline: List<Message> = _messages.value,
        hiddenIds: Set<String> = _pendingDeleteForMeIds.value,
    ): List<Message> {
        val merged = OptimisticMediaOutbox.mergeWith(groupId, timeline)
        return if (hiddenIds.isEmpty()) merged else merged.filterNot { it.id in hiddenIds }
    }

    // Kept separate from legacy Message rows so encrypted content can never
    // accidentally enter Firebase edit/delete/reaction or retry operations.
    private val _encryptedMessages = MutableStateFlow<List<DecryptedGroupMessage>>(emptyList())
    internal val encryptedMessages: StateFlow<List<DecryptedGroupMessage>> =
        _encryptedMessages.asStateFlow()

    // Outgoing group intents remain encrypted-at-rest until every trusted
    // member device acknowledges the exact Megolm session key.
    private val _pendingEncryptedMessages =
        MutableStateFlow<List<PendingGroupMessageIntent>>(emptyList())
    internal val pendingEncryptedMessages: StateFlow<List<PendingGroupMessageIntent>> =
        _pendingEncryptedMessages.asStateFlow()

    private val _messagesLoaded = MutableStateFlow(false)
    val messagesLoaded: StateFlow<Boolean> =
        _messagesLoaded.asStateFlow()

    private val _hasOlderMessages = MutableStateFlow(false)
    val hasOlderMessages: StateFlow<Boolean> = _hasOlderMessages.asStateFlow()

    private val _isLoadingOlderMessages = MutableStateFlow(false)
    val isLoadingOlderMessages: StateFlow<Boolean> =
        _isLoadingOlderMessages.asStateFlow()

    private var hasRequestedOlderMessages = false

    private val _replyingTo = MutableStateFlow<Message?>(null)
    val replyingTo: StateFlow<Message?> =
        _replyingTo.asStateFlow()

    private val _editingMessage = MutableStateFlow<Message?>(null)
    val editingMessage: StateFlow<Message?> =
        _editingMessage.asStateFlow()

    private val _pendingMessageIds =
        MutableStateFlow<Set<String>>(emptySet())
    val pendingMessageIds: StateFlow<Set<String>> =
        _pendingMessageIds.asStateFlow()

    private val database = FirebaseDatabase.getInstance()
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private var connectionListenerJob: Job? = null
    private var pendingMessagesJob: Job? = null
    private var pendingIntentRetryJob: Job? = null
    private var trustChangeRetryJob: Job? = null
    private val pendingOutgoingIntentMutex = MegolmPendingGroupIntentRetryLock.mutex
    private val pendingOutgoingIntentPersistenceMutex = Mutex()
    private var groupJob: Job? = null
    private var rtdbGroupSyncJob: Job? = null
    private var groupDeliveredJob: Job? = null
    private var messagesJob: Job? = null
    private var encryptedMessagesJob: Job? = null
    private val groupReadJobs = mutableMapOf<String, Job>()
    private val groupTypingJobs = mutableMapOf<String, Job>()
    private val _groupReadTimestamps =
        MutableStateFlow<Map<String, Long>>(emptyMap())
    val groupReadTimestamps: StateFlow<Map<String, Long>> =
        _groupReadTimestamps.asStateFlow()
    private val _groupDeliveredTimestamps =
        MutableStateFlow<Map<String, Long>>(emptyMap())
    val groupDeliveredTimestamps: StateFlow<Map<String, Long>> =
        _groupDeliveredTimestamps.asStateFlow()
    private val _typingMemberIds = MutableStateFlow<Set<String>>(emptySet())
    val typingMemberIds: StateFlow<Set<String>> = _typingMemberIds.asStateFlow()
    private val _typingIndicatorEnabled = MutableStateFlow(true)
    private var typingPreferenceJob: Job? = null
    private val _readReceiptsEnabled = MutableStateFlow(true)
    val readReceiptsEnabled: StateFlow<Boolean> = _readReceiptsEnabled.asStateFlow()
    private var readReceiptPreferenceJob: Job? = null
    private var typingResetJob: Job? = null
    private var activeTypingUserId = ""
    private val _newMessagesAfterTimestamp = MutableStateFlow<Long?>(null)
    val newMessagesAfterTimestamp: StateFlow<Long?> =
        _newMessagesAfterTimestamp.asStateFlow()
    private val _readCursorInitialized = MutableStateFlow(false)
    val readCursorInitialized: StateFlow<Boolean> =
        _readCursorInitialized.asStateFlow()
    private var readCursorJob: Job? = null
    private var listeningUserId = ""

    init {
        startConnectionListener()
        viewModelScope.launch {
            combine(_messages, OptimisticMediaOutbox.entries, _pendingDeleteForMeIds) { timeline, _, hiddenIds ->
                computeMergedMessages(listeningGroupId, timeline, hiddenIds)
            }.collect { merged ->
                _mergedMessages.value = merged
            }
        }
    }

    private fun startConnectionListener() {
        connectionListenerJob?.cancel()
        connectionListenerJob = viewModelScope.launch {
            val connectedRef = database.getReference(".info/connected")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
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
                                        "GroupChatViewModel",
                                        "Encrypted group outbox could not be woken after reconnect.",
                                        error,
                                    )
                                }
                            }
                        }
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.e(
                        "GroupChatViewModel",
                        "Connection listener cancelled",
                        error.toException()
                    )
                    _isConnected.value = false
                }
            }

            connectedRef.addValueEventListener(listener)
            try {
                awaitCancellation()
            } finally {
                connectedRef.removeEventListener(listener)
            }
        }
    }

    fun startListening(
        groupId: String,
        currentUserId: String
    ) {

        if (groupId.isBlank() || currentUserId.isBlank()) {
            return
        }

        // Group IDs are not account-scoped. Restart listeners when the
        // authenticated owner changes even if the same group remains open.
        if (listeningGroupId == groupId && listeningUserId == currentUserId) {
            // A retained ViewModel can outlive the screen. Refresh the read
            // boundary on every screen entry before the UI marks the group read.
            captureGroupReadCursor(groupId, currentUserId)
            viewModelScope.launch {
                groupRepository.markGroupRead(
                    currentUserId = currentUserId,
                    groupId = groupId,
                    timestamp = 0L,
                    sendReadReceipt = _readReceiptsEnabled.value,
                )
            }
            return
        }

        if (activeTypingUserId.isNotBlank() && listeningGroupId.isNotBlank()) {
            clearTypingState(activeTypingUserId, listeningGroupId)
        }
        listeningGroupId = groupId
        listeningUserId = currentUserId
        _readReceiptsEnabled.value =
            UserRepository().getCachedUser(currentUserId)?.readReceiptsVisible ?: true
        captureGroupReadCursor(groupId, currentUserId)
        viewModelScope.launch {
            groupRepository.markGroupRead(
                currentUserId = currentUserId,
                groupId = groupId,
                timestamp = 0L,
                sendReadReceipt = _readReceiptsEnabled.value,
            )
        }
        hasRequestedOlderMessages = false
        _hasOlderMessages.value = false
        _isLoadingOlderMessages.value = false
        groupJob?.cancel()
        rtdbGroupSyncJob?.cancel()
        rtdbGroupSyncJob = null
        groupDeliveredJob?.cancel()
        groupDeliveredJob = null
        _groupDeliveredTimestamps.value = emptyMap()
        messagesJob?.cancel()
        encryptedMessagesJob?.cancel()
        _encryptedMessages.value = emptyList()
        pendingMessagesJob?.cancel()
        pendingIntentRetryJob?.cancel()
        trustChangeRetryJob?.cancel()
        pendingMessagesJob = null
        pendingIntentRetryJob = null
        _pendingEncryptedMessages.value = emptyList()
        _pendingMessageIds.value = emptySet()
        _pendingDeleteForMeIds.value = emptySet()
        groupReadJobs.values.forEach { it.cancel() }
        groupReadJobs.clear()
        _groupReadTimestamps.value = emptyMap()
        groupTypingJobs.values.forEach { it.cancel() }
        groupTypingJobs.clear()
        _typingMemberIds.value = emptySet()
        typingPreferenceJob?.cancel()
        _typingIndicatorEnabled.value = true
        readReceiptPreferenceJob?.cancel()

        readReceiptPreferenceJob = viewModelScope.launch {
            val prefRef = database.getReference("users")
                .child(currentUserId)
                .child("readReceiptsVisible")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    _readReceiptsEnabled.value = snapshot.getValue(Boolean::class.java) ?: true
                }

                override fun onCancelled(error: DatabaseError) = Unit
            }
            prefRef.addValueEventListener(listener)
            try {
                awaitCancellation()
            } finally {
                prefRef.removeEventListener(listener)
            }
        }

        typingPreferenceJob = viewModelScope.launch {
            val prefRef = database.getReference("users")
                .child(currentUserId)
                .child("typingIndicatorVisible")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val enabled = snapshot.getValue(Boolean::class.java) ?: true
                    _typingIndicatorEnabled.value = enabled
                    if (!enabled && listeningGroupId == groupId) {
                        clearTypingState(currentUserId, groupId)
                    }
                }

                override fun onCancelled(error: DatabaseError) = Unit
            }
            prefRef.addValueEventListener(listener)
            try {
                awaitCancellation()
            } finally {
                prefRef.removeEventListener(listener)
            }
        }

        val cacheKey = "$currentUserId:$groupId"
        val cachedGroup = groupCache[cacheKey] ?: groupRepository.getCachedGroup(groupId)?.also {
            groupCache.putIfAbsent(cacheKey, it)
        }
        _group.value = cachedGroup
        val cachedConvSync = cachedConversationCache[cacheKey]
        _cachedConversation.value = cachedConvSync
        if (cachedConvSync == null) {
            viewModelScope.launch(Dispatchers.IO) {
                val cachedConv = runCatching {
                    localDatabase.cachedConversationDao().getCachedConversation(currentUserId, groupId)
                }.getOrNull()
                if (cachedConv != null) {
                    cachedConversationCache[cacheKey] = cachedConv
                    if (listeningGroupId == groupId && listeningUserId == currentUserId) {
                        _cachedConversation.value = cachedConv
                    }
                }
            }
        }

        // Group sends now use the ciphertext-only Olm outbox. Do not
        // restore or reconcile legacy plaintext pending rows here: that retry
        // path writes to chats/{groupId}/messages and would bypass Megolm.
        _pendingMessageIds.value = emptySet()

        // Reuse the last known group & message snapshot immediately while the
        // realtime group/message listeners reconnect.
        val cachedTimeline = timelineCache[cacheKey]
        val cachedMessages = cachedTimeline ?: chatRepository.getCachedMessages(groupId)
        val cachedEncrypted = encryptedTimelineCache[cacheKey]
        var legacyTimelineReady = cachedTimeline != null
        var encryptedTimelineReady = cachedEncrypted != null
        _messages.value = cachedMessages ?: emptyList()
        _encryptedMessages.value = cachedEncrypted ?: emptyList()
        _mergedMessages.value = computeMergedMessages(groupId = groupId, timeline = _messages.value)
        _messagesLoaded.value = (legacyTimelineReady && encryptedTimelineReady) ||
            !cachedMessages.isNullOrEmpty() ||
            !cachedEncrypted.isNullOrEmpty()
        _hasOlderMessages.value = false

        groupJob = viewModelScope.launch {
            try {
                groupRepository
                    .observeGroup(groupId)
                    .collect { group ->
                        if (listeningGroupId != groupId || listeningUserId != currentUserId) {
                            return@collect
                        }
                        _group.value = group
                        if (group != null) {
                            groupCache[cacheKey] = group
                        }

                        if (group != null) {
                            val prewarmMemberIds = group.members.keys.toList()
                            if (rtdbGroupSyncJob == null) {
                                rtdbGroupSyncJob = viewModelScope.launch {
                                    DirectE2eeMessageService
                                        .observeAndSyncGroupMessages(
                                            groupId = groupId,
                                            currentUserId = currentUserId,
                                            memberUids = prewarmMemberIds,
                                        )
                                        .collect { }
                                }
                            }
                            if (groupDeliveredJob == null) {
                                groupDeliveredJob = viewModelScope.launch {
                                    val deliveredRef = database.getReference("chats")
                                        .child(groupId)
                                        .child("deliveredBy")
                                    val listener = object : ValueEventListener {
                                        override fun onDataChange(snapshot: DataSnapshot) {
                                            if (listeningGroupId != groupId || listeningUserId != currentUserId) return
                                            val map = mutableMapOf<String, Long>()
                                            for (child in snapshot.children) {
                                                val uid = child.key ?: continue
                                                if (uid != currentUserId) {
                                                    val ts = child.getValue(Long::class.java) ?: 0L
                                                    if (ts > 0L) map[uid] = ts
                                                }
                                            }
                                            _groupDeliveredTimestamps.value = map
                                        }

                                        override fun onCancelled(error: DatabaseError) = Unit
                                    }
                                    deliveredRef.addValueEventListener(listener)
                                    try {
                                        awaitCancellation()
                                    } finally {
                                        deliveredRef.removeEventListener(listener)
                                    }
                                }
                            }
                            viewModelScope.launch(Dispatchers.IO) {
                                val directory = DeviceKeyDirectoryRepository()
                                val permits = Semaphore(6)
                                coroutineScope {
                                    prewarmMemberIds.map { memberId ->
                                        async {
                                            permits.withPermit {
                                                runCatching { directory.getUserDevices(memberId) }
                                            }
                                        }
                                    }.awaitAll()
                                }
                            }
                            val memberIds =
                                group.members.keys
                                    .filter { it != currentUserId }

                            groupReadJobs.keys
                                .filter { it !in memberIds }
                                .forEach { memberId ->
                                    groupReadJobs.remove(memberId)?.cancel()
                                    _groupReadTimestamps.value =
                                        _groupReadTimestamps.value -
                                                memberId
                                }

                            memberIds.forEach { memberId ->
                                if (groupReadJobs.containsKey(memberId)) {
                                    return@forEach
                                }

                                groupReadJobs[memberId] =
                                    viewModelScope.launch {
                                        try {
                                            groupRepository
                                                .observeGroupReadTimestampForMember(
                                                    groupId = group.chatId,
                                                    memberId = memberId
                                                )
                                                .collect { timestamp ->
                                                    if (listeningGroupId == groupId && listeningUserId == currentUserId) {
                                                        _groupReadTimestamps.value =
                                                        _groupReadTimestamps.value +
                                                                (memberId to timestamp)
                                                    }
                                                }
                                        } catch (
                                            e: kotlinx.coroutines.CancellationException
                                        ) {
                                            throw e
                                        } catch (e: Exception) {
                                            Log.e(
                                                "GroupChatViewModel",
                                                "Group read listener failed for $memberId",
                                                e
                                            )
                                        }
                                    }
                            }

                            groupTypingJobs.keys
                                .filter { it !in memberIds }
                                .forEach { memberId ->
                                    groupTypingJobs.remove(memberId)?.cancel()
                                    _typingMemberIds.value = _typingMemberIds.value - memberId
                                }

                            memberIds.forEach { memberId ->
                                if (groupTypingJobs.containsKey(memberId)) {
                                    return@forEach
                                }
                                groupTypingJobs[memberId] = viewModelScope.launch {
                                    val typingRef = database.getReference("typing")
                                        .child(group.chatId)
                                        .child(memberId)
                                    val listener = object : ValueEventListener {
                                        override fun onDataChange(snapshot: DataSnapshot) {
                                            if (listeningGroupId != groupId || listeningUserId != currentUserId) return
                                            val typing = snapshot.getValue(Boolean::class.java) == true
                                            _typingMemberIds.value = if (typing) {
                                                _typingMemberIds.value + memberId
                                            } else {
                                                _typingMemberIds.value - memberId
                                            }
                                        }

                                        override fun onCancelled(error: DatabaseError) {
                                            if (listeningGroupId == groupId && listeningUserId == currentUserId) {
                                                _typingMemberIds.value = _typingMemberIds.value - memberId
                                            }
                                        }
                                    }
                                    typingRef.addValueEventListener(listener)
                                    try {
                                        awaitCancellation()
                                    } finally {
                                        typingRef.removeEventListener(listener)
                                    }
                                }
                            }
                        }

                        if (
                            group == null ||
                            currentUserId !in group.members.keys
                        ) {
                            groupTypingJobs.values.forEach { it.cancel() }
                            groupTypingJobs.clear()
                            _typingMemberIds.value = emptySet()
                            clearTypingState(currentUserId, groupId)
                            _replyingTo.value = null
                            _editingMessage.value = null
                        }
                    }
            } catch (
                e: kotlinx.coroutines.CancellationException
            ) {
                throw e
            } catch (e: Exception) {
                Log.e(
                    "GroupChatViewModel",
                    "Group listener failed",
                    e
                )
            }
        }

        // Encrypted Megolm messages live only in account-scoped Room storage.
        // Their visibility is continuously gated by the Worker-authored atomic
        // membership snapshot; legacy /members listeners are never consulted.
        encryptedMessagesJob = viewModelScope.launch {
            try {
                // Recover completed sends asynchronously so they never block the
                // initial Room timeline emission with a network membership read.
                launch {
                    val recoveryMembership = runCatching {
                        groupRepository.getGroupCryptoMembershipSnapshot(groupId)
                    }.getOrNull()
                    if (
                        FirebaseAuth.getInstance().currentUser?.uid == currentUserId &&
                        recoveryMembership != null &&
                        recoveryMembership.isValid() &&
                        recoveryMembership.groupId == groupId &&
                        currentUserId in recoveryMembership.memberUserIds
                    ) {
                        try {
                            withContext(Dispatchers.IO) {
                                encryptedGroupMessageRepository.recoverCommittedOutgoingIntents(
                                    ownerUserId = currentUserId,
                                    groupId = groupId,
                                )
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (recoveryError: Exception) {
                            Log.e(
                                "GroupChatViewModel",
                                "Committed encrypted group messages could not be restored to the local timeline.",
                                recoveryError,
                            )
                        }
                    }
                }
                encryptedGroupMessageRepository
                    .observeMessagesForMember(
                        ownerUserId = currentUserId,
                        groupId = groupId,
                        membershipSnapshots = combine(
                            groupRepository.observeGroupCryptoMembership(groupId),
                            observeAuthenticatedUserId(),
                        ) { membership, authenticatedUserId ->
                            if (authenticatedUserId == currentUserId) membership else null
                        },
                    )
                    .collect { encrypted ->
                        if (listeningGroupId == groupId && listeningUserId == currentUserId) {
                            _encryptedMessages.value = encrypted
                            encryptedTimelineCache[cacheKey] = encrypted
                            encryptedTimelineReady = true
                            if (legacyTimelineReady) {
                                _messagesLoaded.value = true
                            }
                        }
                    }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (listeningGroupId == groupId && listeningUserId == currentUserId) {
                    _encryptedMessages.value = emptyList()
                    encryptedTimelineReady = true
                    if (legacyTimelineReady) {
                        _messagesLoaded.value = true
                    }
                }
                Log.e(
                    "GroupChatViewModel",
                    "Encrypted group message timeline could not be observed",
                    e,
                )
            }
        }

        // Observe Room pending IDs so clock -> single tick updates immediately.
        pendingMessagesJob = viewModelScope.launch {
            try {
                chatRepository.observePendingMessageIds(groupId).collect { pendingIds ->
                    if (listeningGroupId == groupId && listeningUserId == currentUserId) {
                        _pendingMessageIds.value = pendingIds
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("GroupChatViewModel", "Pending group message IDs could not be observed", error)
            }
        }

        // Durable receipt inserts or uploaded group-key deliveries wake pending
        // outgoing messages immediately without waiting for the periodic poll.
        pendingIntentRetryJob = viewModelScope.launch {
            try {
                val localDeviceId = withContext(Dispatchers.IO) {
                    DeviceIdentityRepository(InChatApplication.instance)
                        .existingDeviceIdForDelivery()
                        .orEmpty()
                }
                val uploadedFlow = if (localDeviceId.isNotBlank()) {
                    localDatabase.olmDeliveryQueueDao()
                        .observeGroupUploadedCount(currentUserId, localDeviceId)
                } else {
                    kotlinx.coroutines.flow.flowOf(0)
                }
                combine(
                    encryptedGroupMessageSendCoordinator
                        .observeAcknowledgementChanges(currentUserId),
                    uploadedFlow,
                ) { ackCount, uploadedCount -> ackCount to uploadedCount }
                    .distinctUntilChanged()
                    .collect {
                        if (listeningGroupId != groupId || listeningUserId != currentUserId ||
                            FirebaseAuth.getInstance().currentUser?.uid != currentUserId
                        ) return@collect
                        try {
                            pendingOutgoingIntentMutex.withLock {
                                retryPendingOutgoingIntents(groupId, currentUserId)
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (retryError: Exception) {
                            Log.e(
                                "GroupChatViewModel",
                                "Acknowledgement-driven retry pass failed; a later receipt can retry it.",
                                retryError,
                            )
                        }
                    }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (retryError: Exception) {
                Log.e("GroupChatViewModel", "Automatic encrypted group-message retry observer stopped.", retryError)
            }
        }

        // Device verification changes local SAS trust but does not itself create
        // a delivery receipt. Wake pending group intents when that trust roster changes;
        // the send coordinator independently revalidates membership and trust before use.
        trustChangeRetryJob = viewModelScope.launch {
            try {
                TrustedDeviceRepository(InChatApplication.instance)
                    .observeTrustChanges()
                    .collect {
                        if (listeningGroupId != groupId || listeningUserId != currentUserId ||
                            FirebaseAuth.getInstance().currentUser?.uid != currentUserId
                        ) return@collect
                        try {
                            pendingOutgoingIntentMutex.withLock {
                                retryPendingOutgoingIntents(groupId, currentUserId)
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (retryError: Exception) {
                            Log.e(
                                "GroupChatViewModel",
                                "Trust-change retry pass failed; the encrypted intent remains stored.",
                                retryError,
                            )
                        }
                    }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (observerError: Exception) {
                Log.e(
                    "GroupChatViewModel",
                    "Encrypted group trust-change observer stopped.",
                    observerError,
                )
            }
        }

        messagesJob = viewModelScope.launch {
            try {
                chatRepository
                    .getMessagesFlow(groupId)
                    .distinctUntilChanged()
                    .flowOn(Dispatchers.IO)
                    .collect { messageList ->
                        if (listeningGroupId != groupId || listeningUserId != currentUserId) {
                            return@collect
                        }
                        _messages.value = messageList
                        legacyTimelineReady = true
                        if (encryptedTimelineReady || messageList.isNotEmpty() || _encryptedMessages.value.isNotEmpty()) {
                            _messagesLoaded.value = true
                        }
                        timelineCache["$currentUserId:$groupId"] = messageList
                        if (!hasRequestedOlderMessages) {
                            _hasOlderMessages.value = false
                        }

                        val editingId =
                            _editingMessage.value?.id

                        if (
                            editingId != null &&
                            messageList.none { it.id == editingId }
                        ) {
                            _editingMessage.value = null
                        }
                    }
            } catch (
                e: kotlinx.coroutines.CancellationException
            ) {
                throw e
            } catch (e: Exception) {
                if (listeningGroupId == groupId && listeningUserId == currentUserId) {
                    legacyTimelineReady = true
                    if (encryptedTimelineReady) {
                        _messagesLoaded.value = true
                    }
                }
                Log.e(
                    "GroupChatViewModel",
                    "Group message listener failed",
                    e
                )
            }
        }
    }

    /**
     * Re-attempt durable pending intents after acknowledgement receipts change.
     * Every attempt revalidates the exact Megolm session, membership and device roster.
     */
    private suspend fun retryPendingOutgoingIntents(
        groupId: String,
        ownerUserId: String,
        beforeSentAtMillis: Long? = null,
        beforeMessageId: String? = null,
    ) {
        require((beforeSentAtMillis == null) == (beforeMessageId == null)) {
            "Group retry ordering requires both message timestamp and ID"
        }
        if (listeningGroupId != groupId || listeningUserId != ownerUserId ||
            FirebaseAuth.getInstance().currentUser?.uid != ownerUserId
        ) return
        val membership = groupRepository.getGroupCryptoMembershipSnapshot(groupId) ?: return
        if (!membership.isValid() || membership.groupId != groupId ||
            ownerUserId !in membership.memberUserIds
        ) return

        // Resume any exact native-staged ciphertext before considering plaintext
        // intents. This prevents an interrupted staged message from being encrypted twice.
        withContext(Dispatchers.IO) {
            encryptedGroupMessageSendCoordinator.recoverPendingMessages()
        }
        withContext(Dispatchers.IO) {
            encryptedGroupMessageRepository.recoverCommittedOutgoingIntents(ownerUserId, groupId)
        }
        val pending = withContext(Dispatchers.IO) {
            encryptedGroupMessageRepository.pendingOutgoingIntents(ownerUserId)
                .filter { intent ->
                    intent.groupId == groupId && (
                        beforeSentAtMillis == null ||
                            intent.sentAtMillis < beforeSentAtMillis ||
                            (intent.sentAtMillis == beforeSentAtMillis && intent.messageId < beforeMessageId!!)
                        )
                }
        }
        for (intent in pending) {
            if (listeningGroupId != groupId || listeningUserId != ownerUserId ||
                FirebaseAuth.getInstance().currentUser?.uid != ownerUserId
            ) return
            try {
                when (val outcome = withContext(Dispatchers.IO) {
                    encryptedGroupMessageSendCoordinator.send(
                        groupId = groupId,
                        messageId = intent.messageId,
                        plaintext = intent.plaintext,
                        sentAtMillis = intent.sentAtMillis,
                    )
                }) {
                    is MegolmGroupMessageSendOutcome.AwaitingMailboxAcceptance -> Unit
                    is MegolmGroupMessageSendOutcome.Queued -> {
                        val queued = outcome.result
                        withContext(Dispatchers.IO) {
                            encryptedGroupMessageRepository.saveOutgoingMessageAndClearPendingIntent(
                                DecryptedGroupMessage(
                                    ownerUserId = ownerUserId,
                                    groupId = groupId,
                                    messageId = queued.messageId,
                                    membershipEpoch = queued.membershipEpoch,
                                    senderUserId = queued.senderUserId,
                                    senderDeviceId = queued.senderDeviceId,
                                    megolmSessionId = queued.megolmSessionId,
                                    messageIndex = queued.messageIndex,
                                    sentAtMillis = queued.sentAtMillis,
                                    text = intent.plaintext,
                                )
                            )
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (retryError: Exception) {
                Log.e(
                    "GroupChatViewModel",
                    "Pending encrypted group message ${intent.messageId} remains queued for retry.",
                    retryError,
                )
            }
        }
    }

    private fun isEncryptedGroupMessage(messageId: String): Boolean =
        messageId.isNotBlank() && (
            _encryptedMessages.value.any { it.messageId == messageId } ||
                _pendingEncryptedMessages.value.any { it.messageId == messageId }
            )

    fun setReplyingTo(message: Message) {
        if (
            message.id.isBlank() ||
            message.senderId.isBlank() ||
            message.senderNickname.isBlank() ||
            (message.text.isBlank() && message.attachment == null)
        ) {
            return
        }

        _editingMessage.value = null
        _replyingTo.value = message
    }

    fun clearReplyingTo() {
        _replyingTo.value = null
    }

    fun setEditingMessage(
        message: Message,
        currentUserId: String
    ) {
        if (isEncryptedGroupMessage(message.id)) return
        if (
            message.senderId != currentUserId ||
            message.id.isBlank()
        ) {
            return
        }

        _replyingTo.value = null
        _editingMessage.value = message
    }

    fun clearEditingMessage() {
        _editingMessage.value = null
    }

    fun sendMessage(
        text: String,
        currentUserId: String,
        senderNickname: String,
        replyOverride: Message? = null,
        onQueued: () -> Unit = {},
        onResult: (Boolean, String?) -> Unit
    ) {
        val cleanText = text.trim()
        val groupId = listeningGroupId
        if (cleanText.isBlank() || groupId.isBlank()) {
            onResult(false, "No group chat is open or the message is empty.")
            return
        }
        if (cleanText.length > 5000) {
            onResult(false, "Message is too long.")
            return
        }
        if (FirebaseAuth.getInstance().currentUser?.uid != currentUserId) {
            onResult(false, "The signed-in account changed. Reopen the group and try again.")
            return
        }
        val messageId = chatRepository.generateMessageId(groupId)
        if (messageId == null) {
            onResult(false, "Could not generate message ID.")
            return
        }
        val sentAtMillis = FirebaseServerClock.now()
        val replyTarget = (replyOverride ?: _replyingTo.value)?.let { message ->
            ReplyTo(
                messageId = message.id,
                senderId = message.senderId,
                senderNickname = if (message.senderId == currentUserId || message.senderNickname == "You") {
                    senderNickname
                } else {
                    message.senderNickname
                },
                text = message.replyQuoteText(),
            )
        }
        val memberUids = _group.value?.members?.keys?.toList().orEmpty()

        viewModelScope.launch {
            val result = DirectE2eeMessageService.sendGroupMessage(
                groupId = groupId,
                messageId = messageId,
                text = cleanText,
                senderId = currentUserId,
                senderNickname = senderNickname,
                memberUids = memberUids,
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
                Log.e("GroupChatViewModel", "Group E2EE send failed for $messageId", error)
                onResult(true, error.localizedMessage ?: "Message could not be sent. Tap the message to retry.")
            }
        }
    }

    fun sendDisappearingTimerUpdate(
        timer: DisappearingTimer,
        currentUserId: String,
        senderNickname: String,
    ) {
        val groupId = listeningGroupId
        if (groupId.isBlank() || currentUserId.isBlank()) return
        val messageId = chatRepository.generateMessageId(groupId) ?: return
        val memberUids = _group.value?.members?.keys?.toList().orEmpty()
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
            DirectE2eeMessageService.sendGroupMessage(
                groupId = groupId,
                messageId = messageId,
                text = payload,
                senderId = currentUserId,
                senderNickname = senderNickname,
                memberUids = memberUids,
                sentAtMillis = FirebaseServerClock.now(),
            )
        }
    }

    fun sendPinMessageUpdate(
        targetMessageId: String,
        currentUserId: String,
        senderNickname: String,
    ) {
        val groupId = listeningGroupId
        if (groupId.isBlank() || currentUserId.isBlank()) return
        val messageId = chatRepository.generateMessageId(groupId) ?: return
        val memberUids = _group.value?.members?.keys?.toList().orEmpty()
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
            DirectE2eeMessageService.sendGroupMessage(
                groupId = groupId,
                messageId = messageId,
                text = payload,
                senderId = currentUserId,
                senderNickname = senderNickname,
                memberUids = memberUids,
                sentAtMillis = FirebaseServerClock.now(),
            )
        }
    }

    fun retryPendingMessage(
        message: Message,
        currentUserId: String,
        senderNickname: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val groupId = listeningGroupId
        if (groupId.isBlank() || currentUserId.isBlank() || message.id.isBlank()) {
            onResult(false, "Cannot retry this message right now.")
            return
        }
        val memberUids = _group.value?.members?.keys?.toList().orEmpty()
        viewModelScope.launch {
            val result = DirectE2eeMessageService.sendGroupMessage(
                groupId = groupId,
                messageId = message.id,
                text = message.text,
                senderId = currentUserId,
                senderNickname = senderNickname,
                memberUids = memberUids,
                replyTo = message.replyTo,
                sentAtMillis = message.timestamp,
            )
            result
                .onSuccess { onResult(true, null) }
                .onFailure { error ->
                    onResult(false, error.message ?: "Could not resend group message.")
                }
        }
    }
    fun editMessage(
        messageId: String,
        newText: String,
        currentUserId: String,
        onResult: (Boolean, String?) -> Unit
    ) {

        val editing = _editingMessage.value
        val cleanText = newText.trim()

        if (isEncryptedGroupMessage(messageId)) {
            onResult(false, "Editing encrypted group messages is not supported yet.")
            return
        }

        if (
            editing == null ||
            editing.id != messageId ||
            editing.senderId != currentUserId ||
            cleanText.isBlank() ||
            cleanText.length > 5000
        ) {
            onResult(false, "Invalid edit.")
            return
        }

        val editGroupId = listeningGroupId
        val editingMessageId = messageId

        viewModelScope.launch {
            chatRepository
                .editMessage(
                    chatId = editGroupId,
                    messageId = messageId,
                    userId = currentUserId,
                    newText = cleanText
                )
                .onSuccess {
                    if (
                        listeningGroupId == editGroupId &&
                        listeningUserId == currentUserId &&
                        _editingMessage.value?.id == editingMessageId
                    ) {
                        _editingMessage.value = null
                        onResult(true, null)
                    }
                }
                .onFailure { error ->
                    if (listeningGroupId == editGroupId && listeningUserId == currentUserId) {
                        onResult(
                            false,
                            error.message ?: "Could not edit message."
                        )
                    }
                }
        }
    }

    fun stageDeleteForMe(messageIds: Set<String>): String? {
        if (listeningGroupId.isBlank() || messageIds.isEmpty()) {
            return "No messages selected."
        }
        val pendingIdsForChat = _pendingEncryptedMessages.value.mapTo(mutableSetOf()) { it.messageId }
        if (messageIds.any { it in pendingIdsForChat }) {
            return "This encrypted group message is still waiting for secure delivery and cannot be deleted yet."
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
        val groupId = listeningGroupId
        if (groupId.isBlank() || messageIds.isEmpty()) {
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

        val pendingIdsForChat = _pendingEncryptedMessages.value.mapTo(mutableSetOf()) { it.messageId }
        if (messageIds.any { it in pendingIdsForChat }) {
            _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value - messageIds
            onResult(false, "This encrypted group message is still waiting for secure delivery and cannot be deleted yet.")
            return
        }
        val encryptedIdsForChat = _encryptedMessages.value.mapTo(mutableSetOf()) { it.messageId }
        val targetMessages = _messages.value.filter { it.id in messageIds }
        deleteCommitScope.launch {
            for (messageId in messageIds) {
                if (messageId in encryptedIdsForChat) {
                    try {
                        encryptedGroupMessageRepository.deleteMessageForMe(
                            ownerUserId = ownerUserId,
                            groupId = groupId,
                            messageId = messageId,
                        )
                    } catch (error: Exception) {
                        _pendingDeleteForMeIds.value = _pendingDeleteForMeIds.value - messageIds
                        withContext(Dispatchers.Main) {
                            onResult(false, error.localizedMessage ?: "Could not delete encrypted group message for you.")
                        }
                        return@launch
                    }
                } else {
                    val result = chatRepository.deleteMessageForMe(groupId, messageId)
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
        val groupId = listeningGroupId
        if (groupId.isBlank() || messageIds.isEmpty()) {
            onResult(false, "No messages selected.")
            return
        }
        if (messageIds.any { isEncryptedGroupMessage(it) }) {
            onResult(false, "Encrypted group messages cannot be deleted for everyone yet.")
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
                chatId = groupId,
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
        val groupId = listeningGroupId
        if (groupId.isBlank()) {
            onResult(false, "No group chat is open.")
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
            val result = chatRepository.clearChatForMe(groupId, pendingIds)
            if (result.isFailure) {
                onResult(false, result.exceptionOrNull()?.message)
                return@launch
            }
            try {
                encryptedGroupMessageRepository.deleteConversationForMe(
                    ownerUserId = ownerUserId,
                    groupId = groupId,
                )
                val snapshotMessages = _messages.value
                onResult(true, null)
                delay(350L)
                EncryptedMediaCache.deleteMediaForMessages(InChatApplication.instance, snapshotMessages)
            } catch (error: Exception) {
                onResult(
                    false,
                    error.localizedMessage ?: "Legacy history was cleared, but encrypted group history could not be cleared.",
                )
            }
        }
    }

    fun sendMediaFromUri(
        context: Context,
        uri: Uri,
        caption: String = "",
        viewOnce: Boolean = false,
        currentUserId: String,
        senderNickname: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val groupId = listeningGroupId
        val memberUids = _group.value?.members?.keys?.toList().orEmpty()
        if (
            groupId.isBlank() ||
            currentUserId.isBlank() ||
            (memberUids.isEmpty() && !SimpleE2eeKeyManager.hasLocalGroupKey(currentUserId, groupId))
        ) {
            onResult(false, "Group is not ready yet.")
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
        val messageId = database.getReference("chats").child(groupId).child("messages").push().key
            ?: "gmedia_${System.currentTimeMillis()}"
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
        OptimisticMediaOutbox.add(groupId, optimisticMessage)

        viewModelScope.launch {
            val uploaded = withContext(Dispatchers.IO) {
                EncryptedMediaSender.prepareEncryptAndUploadFromUri(
                    context = context.applicationContext,
                    uri = uri,
                    viewOnce = viewOnce,
                )
            }
            val envelope = uploaded.getOrElse { error ->
                OptimisticMediaOutbox.remove(groupId, messageId)
                onResult(false, error.localizedMessage ?: "Could not upload encrypted media.")
                return@launch
            }
            val sendResult = DirectE2eeMessageService.sendGroupMessage(
                groupId = groupId,
                messageId = messageId,
                text = cleanCaption,
                senderId = currentUserId,
                senderNickname = senderNickname,
                memberUids = memberUids,
                replyTo = reply,
                sentAtMillis = sentAtMillis,
                mediaEnvelope = envelope,
            )
            OptimisticMediaOutbox.remove(groupId, messageId)
            if (sendResult.isSuccess) {
                onResult(true, null)
            } else {
                onResult(false, sendResult.exceptionOrNull()?.localizedMessage ?: "Group media send failed.")
            }
        }
    }

    fun sendVoiceNote(
        context: Context,
        audioFile: File,
        currentUserId: String,
        senderNickname: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val groupId = listeningGroupId
        val memberUids = _group.value?.members?.keys?.toList().orEmpty()
        if (
            groupId.isBlank() ||
            currentUserId.isBlank() ||
            (memberUids.isEmpty() && !SimpleE2eeKeyManager.hasLocalGroupKey(currentUserId, groupId))
        ) {
            onResult(false, "Group is not ready yet.")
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
        val messageId = database.getReference("chats").child(groupId).child("messages").push().key
            ?: "gvoice_${System.currentTimeMillis()}"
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
        OptimisticMediaOutbox.add(groupId, optimisticMessage)

        viewModelScope.launch {
            val uploaded = withContext(Dispatchers.IO) {
                EncryptedMediaSender.prepareEncryptAndUploadAudio(context.applicationContext, audioFile)
            }
            audioFile.delete()
            val envelope = uploaded.getOrElse { error ->
                OptimisticMediaOutbox.remove(groupId, messageId)
                onResult(false, error.localizedMessage ?: "Could not upload voice note.")
                return@launch
            }
            val sendResult = DirectE2eeMessageService.sendGroupMessage(
                groupId = groupId,
                messageId = messageId,
                text = "",
                senderId = currentUserId,
                senderNickname = senderNickname,
                memberUids = memberUids,
                replyTo = reply,
                sentAtMillis = sentAtMillis,
                mediaEnvelope = envelope,
            )
            OptimisticMediaOutbox.remove(groupId, messageId)
            if (sendResult.isSuccess) {
                onResult(true, null)
            } else {
                onResult(false, sendResult.exceptionOrNull()?.localizedMessage ?: "Voice note send failed.")
            }
        }
    }

    fun deleteMessage(
        messageId: String,
        onResult: (Boolean, String?) -> Unit
    ) {

        if (messageId.isBlank()) {
            onResult(false, "Invalid message.")
            return
        }
        if (isEncryptedGroupMessage(messageId)) {
            onResult(false, "Encrypted group messages cannot be deleted for everyone yet.")
            return
        }

        viewModelScope.launch {
            chatRepository
                .deleteMessage(
                    chatId = listeningGroupId,
                    messageId = messageId
                )
                .onSuccess {
                    onResult(true, null)
                }
                .onFailure { error ->
                    onResult(
                        false,
                        error.message
                            ?: "Could not delete message."
                    )
                }
        }
    }

    private fun captureGroupReadCursor(
        groupId: String,
        currentUserId: String
    ) {
        readCursorJob?.cancel()
        val cacheKey = "$currentUserId:$groupId"
        val cachedOwnRead = ownReadCursorCache[cacheKey]?.takeIf { it > 0L }
        _newMessagesAfterTimestamp.value = cachedOwnRead
        _readCursorInitialized.value = false

        readCursorJob = viewModelScope.launch {
            val previousReadTimestamp = try {
                withTimeoutOrNull(2_500L) {
                    groupRepository.getGroupReadTimestamp(
                        currentUserId = currentUserId,
                        groupId = groupId
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(
                    "GroupChatViewModel",
                    "Previous group read cursor unavailable; NEW divider will be omitted.",
                    e
                )
                null
            }

            if (listeningGroupId == groupId && listeningUserId == currentUserId) {
                if (previousReadTimestamp != null) {
                    if (previousReadTimestamp > 0L) {
                        ownReadCursorCache[cacheKey] = previousReadTimestamp
                    }
                    _newMessagesAfterTimestamp.value = previousReadTimestamp.takeIf { it > 0L }
                }
                _readCursorInitialized.value = true
            }
        }
    }

    fun markGroupRead(
        currentUserId: String,
        timestamp: Long
    ) {
        if (
            currentUserId.isBlank() ||
            listeningGroupId.isBlank() ||
            timestamp <= 0L
        ) {
            return
        }

        ownReadCursorCache["$currentUserId:$listeningGroupId"] = timestamp
        val sendReceipt = _readReceiptsEnabled.value
        viewModelScope.launch {
            groupRepository.markGroupRead(
                currentUserId = currentUserId,
                groupId = listeningGroupId,
                timestamp = timestamp,
                sendReadReceipt = sendReceipt,
            )
        }
    }

    /** Legacy Firebase history pages are disabled; the timeline is Room-only. */
    fun loadOlderMessages() {
        _hasOlderMessages.value = false
    }

    fun toggleReaction(
        messageId: String,
        reaction: String,
        currentUserId: String
    ) {
        val groupId = listeningGroupId
        if (
            groupId.isBlank() ||
            messageId.isBlank() ||
            currentUserId.isBlank() ||
            reaction.isBlank()
        ) {
            return
        }
        val currentGroup = _group.value
        if (currentGroup != null && currentUserId !in currentGroup.members.keys) {
            return
        }
        if (messageId in _pendingMessageIds.value) {
            return
        }

        viewModelScope.launch {
            DirectE2eeMessageService.toggleGroupReaction(
                groupId = groupId,
                messageId = messageId,
                reaction = reaction,
                currentUserId = currentUserId,
                memberUids = currentGroup?.members?.keys?.toList().orEmpty(),
            ).onFailure { error ->
                Log.e("GroupChatViewModel", "Encrypted group reaction failed", error)
            }
        }
    }

    private fun observeAuthenticatedUserId(): Flow<String?> = callbackFlow {
        val auth = FirebaseAuth.getInstance()
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser?.uid)
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    fun onTypingChanged(
        currentUserId: String,
        isTyping: Boolean
    ) {
        val groupId = listeningGroupId
        val currentGroup = _group.value
        if (
            groupId.isBlank() ||
            currentUserId.isBlank() ||
            currentGroup == null ||
            currentUserId !in currentGroup.members.keys ||
            _editingMessage.value != null
        ) {
            return
        }

        if (!_typingIndicatorEnabled.value) {
            clearTypingState(currentUserId, groupId)
            return
        }

        activeTypingUserId = currentUserId
        val typingRef = database.getReference("typing")
            .child(groupId)
            .child(currentUserId)

        typingResetJob?.cancel()
        if (!isTyping) {
            typingRef.setValue(false)
            return
        }

        typingRef.setValue(true)
        typingResetJob = viewModelScope.launch {
            delay(3000)
            if (listeningGroupId == groupId && _editingMessage.value == null) {
                typingRef.setValue(false)
            }
        }
    }

    private fun clearTypingState(currentUserId: String, groupId: String) {
        typingResetJob?.cancel()
        typingResetJob = null
        if (currentUserId.isNotBlank() && groupId.isNotBlank()) {
            database.getReference("typing")
                .child(groupId)
                .child(currentUserId)
                .setValue(false)
        }
        if (activeTypingUserId == currentUserId) {
            activeTypingUserId = ""
        }
    }

    override fun onCleared() {
        if (activeTypingUserId.isNotBlank() && listeningGroupId.isNotBlank()) {
            clearTypingState(activeTypingUserId, listeningGroupId)
        }
        groupJob?.cancel()
        rtdbGroupSyncJob?.cancel()
        groupDeliveredJob?.cancel()
        messagesJob?.cancel()
        encryptedMessagesJob?.cancel()
        pendingMessagesJob?.cancel()
        pendingIntentRetryJob?.cancel()
        trustChangeRetryJob?.cancel()
        connectionListenerJob?.cancel()
        readCursorJob?.cancel()
        typingPreferenceJob?.cancel()
        readReceiptPreferenceJob?.cancel()
        typingResetJob?.cancel()
        groupReadJobs.values.forEach { it.cancel() }
        groupReadJobs.clear()
        groupTypingJobs.values.forEach { it.cancel() }
        groupTypingJobs.clear()
        chatRepository.clearOlderMessagePages(listeningGroupId)
        super.onCleared()
    }
}