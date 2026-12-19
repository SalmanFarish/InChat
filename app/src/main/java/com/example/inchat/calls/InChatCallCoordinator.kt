package com.example.inchat.calls

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.example.inchat.data.repository.ChatRepository
import com.example.inchat.data.repository.ChatRequestRepository
import com.example.inchat.data.repository.ModerationRepository
import com.example.inchat.notification.ActiveConversationTracker
import com.example.inchat.ui.chat.ActiveVoicePlaybackController
import com.example.inchat.ui.chat.ChatMuteStore
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates 1-to-1 WebRTC audio call state, RTDB signaling, ring timeouts,
 * and foreground service lifecycle, completely isolated from messaging repositories.
 */
object InChatCallCoordinator {

    private const val RING_TIMEOUT_MS = 40_000L
    private const val CONNECTING_TIMEOUT_MS = 30_000L
    private const val ICE_DISCONNECT_GRACE_MS = 25_000L
    private const val ICE_RESTART_DEBOUNCE_MS = 600L
    private const val ICE_RESTART_COOLDOWN_MS = 2_500L
    private const val MAX_ICE_RESTARTS = 4

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val signaling = CallSignalingRepository()
    private val chatRequestRepository = ChatRequestRepository()
    private val moderationRepository = ModerationRepository()

    private val _callState = MutableStateFlow(CallUiState())
    val callState: StateFlow<CallUiState> = _callState.asStateFlow()

    private var listeningUid: String? = null
    private var lastOwnerUid: String = ""
    private var inviteJob: Job? = null
    private var callObserverJob: Job? = null
    private var ringTimeoutJob: Job? = null
    private var connectingTimeoutJob: Job? = null
    private var iceDisconnectGraceJob: Job? = null
    private var iceRestartJob: Job? = null
    private var autoDismissJob: Job? = null

    private var webRtcClient: WebRtcAudioClient? = null
    private var appContext: Context? = null
    private var activeCalleeUidForCleanup: String? = null
    private var pendingOfferSdp: String? = null
    private val pendingRemoteCandidates = mutableListOf<IceCandidatePayload>()
    private var pendingNotificationCallId: String? = null
    private var pendingNotificationAction: String? = null // "accept" or "decline"

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastActiveNetworkHandle: Long? = null
    private var iceRestartCount = 0
    private var lastIceRestartAtMs = 0L
    private var activeCallIsCaller = false
    private var incomingOfferApplied = false
    private var preWarmStartedForCallId: String? = null

    fun startListening(context: Context, currentUid: String) {
        appContext = context.applicationContext
        if (currentUid.isBlank()) {
            stopListening()
            return
        }
        if (listeningUid == currentUid && inviteJob?.isActive == true) return
        listeningUid = currentUid
        lastOwnerUid = currentUid
        inviteJob?.cancel()
        inviteJob = scope.launch {
            signaling.observeIncomingInvites(currentUid).collect { invite ->
                val current = _callState.value
                if (invite != null && current.status == CallStatus.IDLE) {
                    val canReceiveCallResult = runCatching {
                        coroutineScope {
                            val reqDeferred = async {
                                chatRequestRepository.getRequestState(currentUid, invite.callerUid)
                            }
                            val blockedByMeDeferred = async {
                                moderationRepository.isUserBlocked(currentUid, invite.callerUid)
                            }
                            val blockedByCallerDeferred = async {
                                moderationRepository.isUserBlocked(invite.callerUid, currentUid)
                            }
                            val requestState = reqDeferred.await()
                            val blocked = blockedByMeDeferred.await() || blockedByCallerDeferred.await()
                            requestState.canCall && !blocked
                        }
                    }
                    // On transient background/network failure, do NOT decline & delete the invite.
                    // Database rules already block blockedUsers on call creation.
                    val explicitlyDenied = canReceiveCallResult.isSuccess &&
                        canReceiveCallResult.getOrNull() == false
                    if (!explicitlyDenied) {
                        presentIncomingInvite(invite)
                    } else {
                        scope.launch {
                            signaling.updateCallStatus(invite.callId, "declined")
                            signaling.removeInvite(currentUid, invite.callId)
                        }
                    }
                } else if (
                    invite != null &&
                    current.status != CallStatus.IDLE &&
                    current.status != CallStatus.ENDED &&
                    current.callId != invite.callId
                ) {
                    scope.launch {
                        signaling.updateCallStatus(invite.callId, "busy")
                        signaling.removeInvite(currentUid, invite.callId)
                    }
                } else if (invite == null && current.status == CallStatus.INCOMING_RINGING) {
                    // Caller cancelled before we picked up.
                    finishCallInternal(note = "Missed call", cleanupRemote = false)
                }
            }
        }
    }

    fun stopListening(endActiveCall: Boolean = true) {
        listeningUid = null
        inviteJob?.cancel()
        inviteJob = null
        if (endActiveCall && _callState.value.status != CallStatus.IDLE) {
            endCall()
        }
    }

    fun startOutgoingCall(
        context: Context,
        callerUid: String,
        callerName: String,
        callerPhotoUrl: String,
        calleeUid: String,
        calleeName: String,
        calleePhotoUrl: String,
    ) {
        if (_callState.value.status != CallStatus.IDLE) return
        if (callerUid.isBlank() || calleeUid.isBlank() || callerUid == calleeUid) return

        val appCtx = context.applicationContext
        appContext = appCtx
        autoDismissJob?.cancel()
        pendingOfferSdp = null
        pendingRemoteCandidates.clear()
        ActiveVoicePlaybackController.stopAny()

        _callState.value = CallUiState(
            status = CallStatus.OUTGOING_RINGING,
            peerUid = calleeUid,
            peerName = calleeName.ifBlank { "InChat user" },
            peerPhotoUrl = calleePhotoUrl,
            isOutgoing = true,
        )

        scope.launch {
            try {
                val (requestState, isBlocked) = coroutineScope {
                    val reqDeferred = async {
                        chatRequestRepository.getRequestState(callerUid, calleeUid)
                    }
                    val blockedByMeDeferred = async {
                        moderationRepository.isUserBlocked(callerUid, calleeUid)
                    }
                    val blockedByPeerDeferred = async {
                        moderationRepository.isUserBlocked(calleeUid, callerUid)
                    }
                    reqDeferred.await() to (blockedByMeDeferred.await() || blockedByPeerDeferred.await())
                }
                val currentAfterCheck = _callState.value
                if (currentAfterCheck.status != CallStatus.OUTGOING_RINGING || currentAfterCheck.peerUid != calleeUid) {
                    return@launch
                }
                if (!requestState.canCall || isBlocked) {
                    finishCallInternal(
                        note = if (isBlocked) {
                            "Calls are unavailable for this user."
                        } else {
                            "Accept message request before calling."
                        },
                        cleanupRemote = false,
                    )
                    return@launch
                }

                val callId = signaling.createOutgoingCall(
                    callerUid = callerUid,
                    callerName = callerName,
                    callerPhotoUrl = callerPhotoUrl,
                    calleeUid = calleeUid,
                )
                val currentAfterCreate = _callState.value
                if (currentAfterCreate.status != CallStatus.OUTGOING_RINGING || currentAfterCreate.peerUid != calleeUid) {
                    signaling.cleanupCall(callId, calleeUid)
                    return@launch
                }
                activeCalleeUidForCleanup = calleeUid
                activeCallIsCaller = true
                iceRestartCount = 0
                lastIceRestartAtMs = 0L
                _callState.value = currentAfterCreate.copy(callId = callId)
                updateProximityState(_callState.value)

                CallForegroundService.start(
                    context = appCtx,
                    peerName = calleeName,
                    statusText = "Calling…",
                    isConnected = false,
                    peerUid = calleeUid,
                    peerPhotoUrl = calleePhotoUrl,
                )
                registerNetworkCallback(appCtx, callId)
                startRingTimeout(callId, calleeUid)
                observeActiveCall(callId = callId, isCaller = true)
                scope.launch {
                    signaling.sendIncomingCallWakePush(callId, calleeUid, callerName)
                }

                val iceServers = TurnIceServerProvider.fetchIceServers()
                val currentAfterIce = _callState.value
                if (currentAfterIce.callId != callId || currentAfterIce.status != CallStatus.OUTGOING_RINGING) {
                    return@launch
                }
                val client = createWebRtcClient(appCtx, callId, isCaller = true)
                client.initialize(iceServers)
                CallAlertController.startOutgoingRingback()
                client.createOffer(
                    onOfferCreated = { sdp ->
                        scope.launch {
                            val cur = _callState.value
                            if (cur.callId != callId || cur.status == CallStatus.IDLE || cur.status == CallStatus.ENDED) {
                                return@launch
                            }
                            runCatching { signaling.sendOffer(callId, sdp) }
                                .onFailure { finishCallInternal("Could not start call", cleanupRemote = true) }
                        }
                    },
                    onError = { err ->
                        scope.launch { finishCallInternal(err, cleanupRemote = true) }
                    },
                )
            } catch (t: Throwable) {
                finishCallInternal(t.message ?: "Could not start call", cleanupRemote = true)
            }
        }
    }

    private fun isPeerChatMuted(context: Context, ownerUid: String, peerUid: String): Boolean {
        if (ownerUid.isBlank() || peerUid.isBlank()) return false
        val chatId = ChatRepository().getChatRoomId(ownerUid, peerUid)
        return ChatMuteStore.isMuted(context, ownerUid, chatId)
    }

    private fun presentIncomingInvite(invite: IncomingCallInvite) {
        autoDismissJob?.cancel()
        pendingOfferSdp = null
        pendingRemoteCandidates.clear()
        incomingOfferApplied = false
        preWarmStartedForCallId = null
        activeCalleeUidForCleanup = listeningUid
        _callState.value = CallUiState(
            callId = invite.callId,
            status = CallStatus.INCOMING_RINGING,
            peerUid = invite.callerUid,
            peerName = invite.callerName,
            peerPhotoUrl = invite.callerPhotoUrl,
            isOutgoing = false,
        )
        appContext?.let { ctx ->
            val ownerUid = (listeningUid ?: lastOwnerUid).trim()
            val isMuted = isPeerChatMuted(ctx, ownerUid, invite.callerUid)
            if (ActiveConversationTracker.isAppInForeground()) {
                CallNotificationHelper.cancelIncomingCallNotification(ctx)
                if (!isMuted) {
                    CallAlertController.startIncomingRing(ctx)
                }
            } else if (!isMuted && !CallNotificationHelper.hasPostedIncomingCall(invite.callId)) {
                CallNotificationHelper.showIncomingCallNotification(
                    context = ctx,
                    callId = invite.callId,
                    callerName = invite.callerName,
                    callerUid = invite.callerUid,
                    callerPhotoUrl = invite.callerPhotoUrl,
                )
            }
            preWarmIncomingPeerConnection(ctx, invite.callId)
        }
        observeActiveCall(callId = invite.callId, isCaller = false)
        startRingTimeout(invite.callId, listeningUid)
        scope.launch {
            signaling.markCalleeRinging(invite.callId)
        }

        if (pendingNotificationCallId == invite.callId) {
            val action = pendingNotificationAction
            pendingNotificationCallId = null
            pendingNotificationAction = null
            when (action) {
                "accept" -> appContext?.let { acceptIncomingCall(it) }
                "decline" -> rejectIncomingCall()
            }
        }
    }

    /**
     * Initializes WebRTC and applies the remote offer while ringing (with mic
     * disabled and without changing AudioManager mode) so ICE candidates gather
     * ahead of time and answering feels nearly instant.
     */
    private fun preWarmIncomingPeerConnection(context: Context, callId: String) {
        if (preWarmStartedForCallId == callId) return
        preWarmStartedForCallId = callId
        scope.launch {
            val iceServers = TurnIceServerProvider.fetchIceServers()
            val cur = _callState.value
            if (cur.callId != callId || cur.status != CallStatus.INCOMING_RINGING) return@launch
            if (webRtcClient != null) return@launch

            val client = createWebRtcClient(context, callId, isCaller = false)
            val initOk = runCatching {
                client.initialize(iceServers = iceServers, configureAudioNow = false)
            }.isSuccess
            if (!initOk) {
                client.dispose()
                if (webRtcClient === client) webRtcClient = null
                return@launch
            }

            if (pendingRemoteCandidates.isNotEmpty()) {
                pendingRemoteCandidates.forEach { client.addRemoteIceCandidate(it) }
                pendingRemoteCandidates.clear()
            }

            val offer = pendingOfferSdp
            if (!offer.isNullOrBlank() && !incomingOfferApplied) {
                client.applyRemoteOffer(
                    offerSdp = offer,
                    onApplied = {
                        scope.launch {
                            if (_callState.value.callId == callId) {
                                incomingOfferApplied = true
                            }
                        }
                    },
                    onError = { /* Will retry on accept if needed. */ },
                )
            }
        }
    }

    fun onAppForegroundChanged(context: Context, inForeground: Boolean) {
        val appCtx = context.applicationContext
        appContext = appCtx
        val current = _callState.value
        if (current.status == CallStatus.INCOMING_RINGING && current.callId.isNotBlank()) {
            val ownerUid = (listeningUid ?: lastOwnerUid).trim()
            val isMuted = isPeerChatMuted(appCtx, ownerUid, current.peerUid)
            if (inForeground) {
                CallNotificationHelper.cancelIncomingCallNotification(appCtx)
                if (!isMuted) {
                    CallAlertController.startIncomingRing(appCtx)
                }
            } else {
                CallAlertController.stopIncomingRing()
                if (!isMuted && !CallNotificationHelper.hasPostedIncomingCall(current.callId)) {
                    CallNotificationHelper.showIncomingCallNotification(
                        context = appCtx,
                        callId = current.callId,
                        callerName = current.peerName,
                        callerUid = current.peerUid,
                        callerPhotoUrl = current.peerPhotoUrl,
                    )
                }
            }
        }
    }

    fun rejectIncomingCallFromNotification(
        context: Context,
        callId: String,
        onComplete: () -> Unit = {},
    ) {
        val appCtx = context.applicationContext
        appContext = appCtx
        CallAlertController.stopAllTones()
        CallNotificationHelper.cancelIncomingCallNotification(appCtx)

        val current = _callState.value
        if (current.status == CallStatus.INCOMING_RINGING && (callId.isBlank() || current.callId == callId)) {
            scope.launch {
                try {
                    if (current.callId.isNotBlank()) {
                        signaling.updateCallStatus(current.callId, "rejected")
                    }
                    finishCallInternal(note = "Declined", cleanupRemote = true)
                } finally {
                    onComplete()
                }
            }
            return
        }

        if (callId.isBlank()) {
            onComplete()
            return
        }

        scope.launch {
            try {
                val uid = listeningUid ?: FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                signaling.updateCallStatus(callId, "rejected")
                if (uid.isNotBlank()) {
                    signaling.removeInvite(uid, callId)
                }
            } finally {
                onComplete()
            }
        }
    }

    fun handleNotificationAction(context: Context, callId: String, accept: Boolean) {
        val current = _callState.value
        if (current.status == CallStatus.INCOMING_RINGING && (callId.isBlank() || current.callId == callId)) {
            if (accept) acceptIncomingCall(context) else rejectIncomingCall()
        } else if (callId.isNotBlank()) {
            pendingNotificationCallId = callId
            pendingNotificationAction = if (accept) "accept" else "decline"
            appContext = context.applicationContext
        }
    }

    fun acceptIncomingCall(context: Context) {
        val current = _callState.value
        if (current.status != CallStatus.INCOMING_RINGING || current.callId.isBlank()) return

        val appCtx = context.applicationContext
        appContext = appCtx
        CallAlertController.stopAllTones()
        CallNotificationHelper.cancelIncomingCallNotification(appCtx)
        ringTimeoutJob?.cancel()
        ActiveVoicePlaybackController.stopAny()

        _callState.value = current.copy(status = CallStatus.CONNECTING)
        activeCallIsCaller = false
        iceRestartCount = 0
        lastIceRestartAtMs = 0L
        updateProximityState(_callState.value)
        registerNetworkCallback(appCtx, current.callId)
        startConnectingTimeout(current.callId)
        CallForegroundService.start(
            context = appCtx,
            peerName = current.peerName,
            statusText = "Connecting…",
            isConnected = false,
            peerUid = current.peerUid,
            peerPhotoUrl = current.peerPhotoUrl,
        )

        scope.launch {
            val myUid = listeningUid
            if (!myUid.isNullOrBlank()) {
                scope.launch { signaling.removeInvite(myUid, current.callId) }
            }
            val existingClient = webRtcClient
            if (existingClient != null) {
                existingClient.activateAudioForCall(muted = current.isMuted)
                if (pendingRemoteCandidates.isNotEmpty()) {
                    pendingRemoteCandidates.forEach { existingClient.addRemoteIceCandidate(it) }
                    pendingRemoteCandidates.clear()
                }
                when {
                    incomingOfferApplied -> {
                        answerFromAppliedOffer(existingClient, current.callId)
                    }
                    !pendingOfferSdp.isNullOrBlank() -> {
                        answerWithOffer(existingClient, current.callId, pendingOfferSdp!!)
                    }
                }
                return@launch
            }

            val iceServers = TurnIceServerProvider.fetchIceServers()
            val curAfterIce = _callState.value
            if (curAfterIce.callId != current.callId || curAfterIce.status != CallStatus.CONNECTING) {
                return@launch
            }
            val client = createWebRtcClient(appCtx, current.callId, isCaller = false)
            runCatching { client.initialize(iceServers) }.onFailure {
                finishCallInternal("Microphone unavailable", cleanupRemote = true)
                return@launch
            }

            if (pendingRemoteCandidates.isNotEmpty()) {
                pendingRemoteCandidates.forEach { client.addRemoteIceCandidate(it) }
                pendingRemoteCandidates.clear()
            }

            val offer = pendingOfferSdp
            if (!offer.isNullOrBlank()) {
                answerWithOffer(client, current.callId, offer)
            }
        }
    }

    fun rejectIncomingCall() {
        val current = _callState.value
        if (current.status != CallStatus.INCOMING_RINGING) return
        CallAlertController.stopAllTones()
        appContext?.let { CallNotificationHelper.cancelIncomingCallNotification(it) }
        scope.launch {
            signaling.updateCallStatus(current.callId, "rejected")
            finishCallInternal(note = "Declined", cleanupRemote = true)
        }
    }

    fun endCall() {
        val current = _callState.value
        if (current.status == CallStatus.IDLE) return
        CallAlertController.stopAllTones()
        appContext?.let { CallNotificationHelper.cancelIncomingCallNotification(it) }
        scope.launch {
            if (current.callId.isNotBlank()) {
                signaling.updateCallStatus(current.callId, "ended")
            }
            finishCallInternal(note = "Call ended", cleanupRemote = true)
        }
    }

    fun setMinimized(minimized: Boolean) {
        val current = _callState.value
        if (current.status == CallStatus.IDLE || current.status == CallStatus.INCOMING_RINGING || current.status == CallStatus.ENDED) {
            return
        }
        _callState.value = current.copy(isMinimized = minimized)
        updateProximityState(_callState.value)
    }

    fun toggleMute() {
        val current = _callState.value
        if (current.status == CallStatus.IDLE) return
        val nextMuted = !current.isMuted
        webRtcClient?.setMuted(nextMuted)
        _callState.value = current.copy(isMuted = nextMuted)
    }

    fun toggleSpeaker() {
        val current = _callState.value
        if (current.status == CallStatus.IDLE) return
        val nextSpeaker = !current.isSpeakerOn
        webRtcClient?.setSpeakerphoneOn(nextSpeaker)
        val updated = current.copy(isSpeakerOn = nextSpeaker)
        _callState.value = updated
        updateProximityState(updated)
    }

    private fun updateProximityState(state: CallUiState) {
        val ctx = appContext ?: return
        val earPhase = state.status == CallStatus.OUTGOING_RINGING ||
            state.status == CallStatus.CONNECTING ||
            state.status == CallStatus.ACTIVE
        val shouldLock = earPhase && !state.isSpeakerOn && !state.isMinimized
        CallAlertController.updateProximityLock(ctx, shouldLock)
    }

    private fun createWebRtcClient(
        context: Context,
        callId: String,
        isCaller: Boolean,
    ): WebRtcAudioClient {
        webRtcClient?.dispose()
        val client = WebRtcAudioClient(
            context = context,
            onLocalIceCandidate = { payload ->
                scope.launch {
                    val cur = _callState.value
                    if (cur.callId == callId && cur.status != CallStatus.IDLE && cur.status != CallStatus.ENDED) {
                        signaling.sendIceCandidate(callId, isCaller, payload)
                    }
                }
            },
            onConnected = {
                scope.launch {
                    val cur = _callState.value
                    if (cur.callId == callId && cur.status != CallStatus.ACTIVE && cur.status != CallStatus.ENDED) {
                        CallAlertController.stopAllTones()
                        ringTimeoutJob?.cancel()
                        connectingTimeoutJob?.cancel()
                        iceDisconnectGraceJob?.cancel()
                        val connectedAt = System.currentTimeMillis()
                        val updated = cur.copy(
                            status = CallStatus.ACTIVE,
                            connectedAtMs = connectedAt,
                            connectionQuality = if (cur.connectionQuality == CallConnectionQuality.UNKNOWN) {
                                CallConnectionQuality.GOOD
                            } else {
                                cur.connectionQuality
                            },
                        )
                        _callState.value = updated
                        updateProximityState(updated)
                        appContext?.let { ctx ->
                            CallForegroundService.start(
                                context = ctx,
                                peerName = cur.peerName,
                                statusText = "Audio call in progress",
                                isConnected = true,
                                connectedAtMs = connectedAt,
                                peerUid = cur.peerUid,
                                peerPhotoUrl = cur.peerPhotoUrl,
                            )
                        }
                    }
                }
            },
            onIceDisconnected = {
                scope.launch {
                    val cur = _callState.value
                    if (cur.callId == callId && cur.status == CallStatus.ACTIVE) {
                        webRtcClient?.adaptBitrateForQuality(CallConnectionQuality.RECONNECTING)
                        _callState.value = cur.copy(connectionQuality = CallConnectionQuality.RECONNECTING)
                        startIceDisconnectGraceTimer(callId)
                        if (isCaller) {
                            scheduleIceRestart(callId)
                        }
                    }
                }
            },
            onIceReconnected = {
                scope.launch {
                    val cur = _callState.value
                    if (cur.callId == callId) {
                        iceDisconnectGraceJob?.cancel()
                        iceRestartJob?.cancel()
                        iceRestartCount = 0
                        if (cur.connectionQuality == CallConnectionQuality.RECONNECTING) {
                            _callState.value = cur.copy(connectionQuality = CallConnectionQuality.GOOD)
                        }
                        webRtcClient?.adaptBitrateForQuality(CallConnectionQuality.GOOD)
                    }
                }
            },
            onIceFailed = {
                scope.launch {
                    val cur = _callState.value
                    if (cur.callId == callId && cur.status == CallStatus.ACTIVE) {
                        webRtcClient?.adaptBitrateForQuality(CallConnectionQuality.RECONNECTING)
                        _callState.value = cur.copy(connectionQuality = CallConnectionQuality.RECONNECTING)
                        startIceDisconnectGraceTimer(callId)
                        if (isCaller) {
                            scheduleIceRestart(callId, immediate = true)
                        }
                    }
                }
            },
            onConnectionQualityChanged = { quality, rttMs ->
                scope.launch {
                    val cur = _callState.value
                    if (cur.callId == callId && cur.status == CallStatus.ACTIVE) {
                        webRtcClient?.adaptBitrateForQuality(quality)
                        _callState.value = cur.copy(
                            connectionQuality = quality,
                            connectionRttMs = rttMs,
                        )
                    }
                }
            },
            onDisconnected = { reason ->
                scope.launch {
                    if (_callState.value.callId == callId) {
                        finishCallInternal(note = reason, cleanupRemote = true)
                    }
                }
            },
        )
        webRtcClient = client
        return client
    }

    private fun observeActiveCall(callId: String, isCaller: Boolean) {
        callObserverJob?.cancel()
        callObserverJob = scope.launch {
            signaling.observeCall(callId = callId, isCaller = isCaller).collect { event ->
                val cur = _callState.value
                if (cur.callId != callId) return@collect

                when (event) {
                    is CallSignalEvent.StatusChanged -> {
                        when (event.status) {
                            "accepted" -> {
                                CallAlertController.stopAllTones()
                                ringTimeoutJob?.cancel()
                                if (isCaller && cur.status == CallStatus.OUTGOING_RINGING) {
                                    _callState.value = cur.copy(status = CallStatus.CONNECTING)
                                    updateProximityState(_callState.value)
                                    startConnectingTimeout(callId)
                                }
                            }
                            "rejected" -> {
                                finishCallInternal(note = "Call declined", cleanupRemote = true)
                            }
                            "busy" -> {
                                finishCallInternal(note = "On another call", cleanupRemote = true)
                            }
                            "ended" -> {
                                finishCallInternal(note = "Call ended", cleanupRemote = true)
                            }
                        }
                    }

                    is CallSignalEvent.CalleeRinging -> {
                        if (isCaller && cur.status == CallStatus.OUTGOING_RINGING && !cur.isPeerRinging) {
                            _callState.value = cur.copy(isPeerRinging = true)
                        }
                    }

                    is CallSignalEvent.OfferReceived -> {
                        pendingOfferSdp = event.sdp
                        val client = webRtcClient
                        if (!isCaller && client != null) {
                            when {
                                cur.status == CallStatus.INCOMING_RINGING && !incomingOfferApplied -> {
                                    client.applyRemoteOffer(
                                        offerSdp = event.sdp,
                                        onApplied = {
                                            scope.launch {
                                                if (_callState.value.callId == callId) {
                                                    incomingOfferApplied = true
                                                }
                                            }
                                        },
                                        onError = { /* Will retry on accept if needed. */ },
                                    )
                                }
                                cur.status == CallStatus.CONNECTING || cur.status == CallStatus.ACTIVE -> {
                                    incomingOfferApplied = false
                                    answerWithOffer(client, callId, event.sdp)
                                }
                            }
                        }
                    }

                    is CallSignalEvent.AnswerReceived -> {
                        if (isCaller) {
                            ringTimeoutJob?.cancel()
                            webRtcClient?.handleRemoteAnswer(event.sdp) { err ->
                                scope.launch { finishCallInternal(err, cleanupRemote = true) }
                            }
                        }
                    }

                    is CallSignalEvent.RemoteCandidateReceived -> {
                        val client = webRtcClient
                        if (client != null) {
                            client.addRemoteIceCandidate(event.candidate)
                        } else {
                            pendingRemoteCandidates.add(event.candidate)
                        }
                    }

                    CallSignalEvent.CallRemoved -> {
                        finishCallInternal(note = "Call ended", cleanupRemote = false)
                    }
                }
            }
        }
    }

    private fun answerFromAppliedOffer(
        client: WebRtcAudioClient,
        callId: String,
    ) {
        pendingOfferSdp = null
        incomingOfferApplied = false
        client.createAnswerFromAppliedOffer(
            onAnswerCreated = { answerSdp ->
                scope.launch {
                    val cur = _callState.value
                    if (cur.callId != callId || cur.status == CallStatus.ENDED || cur.status == CallStatus.IDLE) {
                        return@launch
                    }
                    val committed = runCatching { signaling.sendAnswer(callId, answerSdp) }
                        .getOrElse {
                            finishCallInternal("Failed to answer", cleanupRemote = true)
                            return@launch
                        }
                    if (!committed) {
                        finishCallInternal("Call ended", cleanupRemote = false)
                    }
                }
            },
            onError = { err ->
                scope.launch { finishCallInternal(err, cleanupRemote = true) }
            },
        )
    }

    private fun answerWithOffer(
        client: WebRtcAudioClient,
        callId: String,
        offerSdp: String,
    ) {
        pendingOfferSdp = null
        client.handleRemoteOfferAndCreateAnswer(
            offerSdp = offerSdp,
            onAnswerCreated = { answerSdp ->
                scope.launch {
                    val cur = _callState.value
                    if (cur.callId != callId || cur.status == CallStatus.ENDED || cur.status == CallStatus.IDLE) {
                        return@launch
                    }
                    val committed = runCatching { signaling.sendAnswer(callId, answerSdp) }
                        .getOrElse {
                            finishCallInternal("Failed to answer", cleanupRemote = true)
                            return@launch
                        }
                    if (!committed) {
                        finishCallInternal("Call ended", cleanupRemote = false)
                    }
                }
            },
            onError = { err ->
                scope.launch { finishCallInternal(err, cleanupRemote = true) }
            },
        )
    }

    private fun startIceDisconnectGraceTimer(callId: String) {
        if (iceDisconnectGraceJob?.isActive == true) return
        iceDisconnectGraceJob = scope.launch {
            delay(ICE_DISCONNECT_GRACE_MS)
            val latest = _callState.value
            if (latest.callId == callId && latest.status == CallStatus.ACTIVE) {
                finishCallInternal(note = "Connection lost", cleanupRemote = true)
            }
        }
    }

    private fun scheduleIceRestart(callId: String, immediate: Boolean = false) {
        if (!activeCallIsCaller) return
        if (iceRestartCount >= MAX_ICE_RESTARTS) return
        if (iceRestartJob?.isActive == true) return

        val now = System.currentTimeMillis()
        val elapsedSinceLast = now - lastIceRestartAtMs
        val cooldownWait = if (lastIceRestartAtMs > 0L && elapsedSinceLast < ICE_RESTART_COOLDOWN_MS) {
            ICE_RESTART_COOLDOWN_MS - elapsedSinceLast
        } else {
            0L
        }
        val waitMs = maxOf(cooldownWait, if (immediate) 0L else ICE_RESTART_DEBOUNCE_MS)

        iceRestartJob = scope.launch {
            if (waitMs > 0L) delay(waitMs)
            val cur = _callState.value
            val client = webRtcClient ?: return@launch
            if (cur.callId != callId || cur.status != CallStatus.ACTIVE) return@launch
            if (iceRestartCount >= MAX_ICE_RESTARTS) return@launch

            iceRestartCount += 1
            lastIceRestartAtMs = System.currentTimeMillis()
            client.restartIce(
                onOfferCreated = { sdp ->
                    scope.launch {
                        val latest = _callState.value
                        if (latest.callId == callId && latest.status == CallStatus.ACTIVE) {
                            runCatching { signaling.sendOffer(callId, sdp) }
                        }
                    }
                },
                onError = { /* Keep waiting within grace period; next network change or timeout handles it. */ },
            )
        }
    }

    private fun registerNetworkCallback(context: Context, callId: String) {
        unregisterNetworkCallback()
        runCatching {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching
            connectivityManager = cm
            lastActiveNetworkHandle = cm.activeNetwork?.networkHandle
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val newHandle = network.networkHandle
                    val previousHandle = lastActiveNetworkHandle
                    lastActiveNetworkHandle = newHandle
                    if (previousHandle != null && previousHandle != newHandle) {
                        scope.launch {
                            val cur = _callState.value
                            if (cur.callId == callId && cur.status == CallStatus.ACTIVE) {
                                _callState.value = cur.copy(connectionQuality = CallConnectionQuality.RECONNECTING)
                                startIceDisconnectGraceTimer(callId)
                                if (activeCallIsCaller) {
                                    scheduleIceRestart(callId)
                                }
                            }
                        }
                    }
                }

                override fun onLost(network: Network) {
                    if (lastActiveNetworkHandle == network.networkHandle) {
                        lastActiveNetworkHandle = connectivityManager?.activeNetwork?.networkHandle
                    }
                    scope.launch {
                        val cur = _callState.value
                        if (cur.callId == callId && cur.status == CallStatus.ACTIVE) {
                            webRtcClient?.adaptBitrateForQuality(CallConnectionQuality.RECONNECTING)
                            _callState.value = cur.copy(connectionQuality = CallConnectionQuality.RECONNECTING)
                            startIceDisconnectGraceTimer(callId)
                        }
                    }
                }
            }
            networkCallback = callback
            cm.registerDefaultNetworkCallback(callback)
        }
    }

    private fun unregisterNetworkCallback() {
        val cm = connectivityManager
        val cb = networkCallback
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        connectivityManager = null
        networkCallback = null
        lastActiveNetworkHandle = null
    }

    private fun startConnectingTimeout(callId: String) {
        connectingTimeoutJob?.cancel()
        connectingTimeoutJob = scope.launch {
            delay(CONNECTING_TIMEOUT_MS)
            val cur = _callState.value
            if (cur.callId == callId && cur.status == CallStatus.CONNECTING) {
                signaling.updateCallStatus(callId, "ended")
                finishCallInternal(note = "Connection failed", cleanupRemote = true)
            }
        }
    }

    private fun startRingTimeout(callId: String, calleeUid: String?) {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = scope.launch {
            delay(RING_TIMEOUT_MS)
            val cur = _callState.value
            if (cur.callId == callId &&
                (cur.status == CallStatus.OUTGOING_RINGING || cur.status == CallStatus.INCOMING_RINGING)
            ) {
                signaling.updateCallStatus(callId, "ended")
                finishCallInternal(note = "No answer", cleanupRemote = true, explicitCalleeUid = calleeUid)
            }
        }
    }

    private fun finishCallInternal(
        note: String,
        cleanupRemote: Boolean,
        explicitCalleeUid: String? = activeCalleeUidForCleanup,
    ) {
        val cur = _callState.value
        if (cur.status == CallStatus.IDLE || cur.status == CallStatus.ENDED) return

        CallAlertController.stopAllTones()
        CallAlertController.releaseProximityLock()
        ringTimeoutJob?.cancel()
        connectingTimeoutJob?.cancel()
        iceDisconnectGraceJob?.cancel()
        iceRestartJob?.cancel()
        unregisterNetworkCallback()
        callObserverJob?.cancel()
        pendingOfferSdp = null
        pendingRemoteCandidates.clear()
        iceRestartCount = 0
        lastIceRestartAtMs = 0L
        activeCallIsCaller = false
        incomingOfferApplied = false
        preWarmStartedForCallId = null

        webRtcClient?.dispose()
        webRtcClient = null

        appContext?.let { ctx ->
            CallForegroundService.stop(ctx)
            CallNotificationHelper.cancelIncomingCallNotification(ctx)
        }

        if (pendingNotificationCallId == cur.callId) {
            pendingNotificationCallId = null
            pendingNotificationAction = null
        }

        val durationSec = if (cur.connectedAtMs > 0L) {
            ((System.currentTimeMillis() - cur.connectedAtMs) / 1000L).coerceAtLeast(1L)
        } else {
            0L
        }
        val outcome = when {
            cur.connectedAtMs > 0L -> CallOutcome.COMPLETED
            note.contains("Missed", ignoreCase = true) -> CallOutcome.MISSED
            note.contains("Declined", ignoreCase = true) || note.contains("declined", ignoreCase = true) -> CallOutcome.DECLINED
            note.contains("No answer", ignoreCase = true) -> CallOutcome.NO_ANSWER
            else -> if (cur.isOutgoing) CallOutcome.CANCELLED else CallOutcome.MISSED
        }
        val ownerUid = (listeningUid ?: lastOwnerUid).trim()
        val ctx = appContext
        if (ctx != null && ownerUid.isNotBlank() && cur.peerUid.isNotBlank() && cur.callId.isNotBlank()) {
            CallHistoryStore.recordCall(
                context = ctx,
                ownerUid = ownerUid,
                peerUid = cur.peerUid,
                peerName = cur.peerName,
                peerPhotoUrl = cur.peerPhotoUrl,
                callId = cur.callId,
                isOutgoing = cur.isOutgoing,
                outcome = outcome,
                durationSeconds = durationSec,
            )

            val isMissedForCallee = !cur.isOutgoing &&
                (outcome == CallOutcome.MISSED || outcome == CallOutcome.NO_ANSWER)
            val isMuted = isPeerChatMuted(ctx, ownerUid, cur.peerUid)
            if (isMissedForCallee && !isMuted && !ActiveConversationTracker.isAppInForeground()) {
                CallNotificationHelper.showMissedCallNotification(
                    context = ctx,
                    callId = cur.callId,
                    recipientUserId = ownerUid,
                    callerUid = cur.peerUid,
                    callerName = cur.peerName,
                )
            }
        }

        val callIdToClean = cur.callId
        activeCalleeUidForCleanup = null

        if (cleanupRemote && callIdToClean.isNotBlank()) {
            scope.launch {
                signaling.cleanupCall(callIdToClean, explicitCalleeUid)
            }
        }

        _callState.value = cur.copy(
            status = CallStatus.ENDED,
            isMinimized = false,
            statusNote = note,
        )

        autoDismissJob?.cancel()
        autoDismissJob = scope.launch {
            delay(if (note.startsWith("Connection failed")) 3_500L else 1_100L)
            if (_callState.value.status == CallStatus.ENDED) {
                _callState.value = CallUiState()
            }
        }
    }
}
