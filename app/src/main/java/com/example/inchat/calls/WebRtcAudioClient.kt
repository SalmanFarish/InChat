package com.example.inchat.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * Encapsulates a 1-to-1 audio-only WebRTC PeerConnection with Opus FEC/DTX
 * low-bandwidth tuning, adaptive bitrate control, ICE restart support,
 * queued ICE candidate application, and safe AudioManager state restoration.
 */
class WebRtcAudioClient(
    private val context: Context,
    private val onLocalIceCandidate: (IceCandidatePayload) -> Unit,
    private val onConnected: () -> Unit,
    private val onIceDisconnected: () -> Unit = {},
    private val onIceReconnected: () -> Unit = {},
    private val onIceFailed: () -> Unit = {},
    private val onConnectionQualityChanged: (CallConnectionQuality, Int?) -> Unit = { _, _ -> },
    private val onDisconnected: (String) -> Unit,
) {
    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var localAudioSender: RtpSender? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null

    private val candidateLock = Any()
    private var remoteDescriptionSet = false
    private val pendingRemoteCandidates = mutableListOf<IceCandidate>()
    private var localCandidateCount = 0
    private var remoteCandidateCount = 0
    private var hasRelayCandidate = false
    private var lastConfiguredBitrateBps: Int = -1
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var audioFocusRequest: AudioFocusRequest? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    @Volatile
    private var speakerphoneRequested = false
    private var audioConfigured = false
    @Volatile
    private var disposed = false
    private val connectedOnce = AtomicBoolean(false)
    private var statsPollingJob: Job? = null

    companion object {
        private const val OPUS_INITIAL_MAX_BITRATE = 24_000
        private const val BITRATE_GOOD_BPS = 32_000
        private const val BITRATE_FAIR_BPS = 20_000
        private const val BITRATE_POOR_BPS = 12_000

        @Volatile
        private var factoryInitialized = false
        private val disposeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * Enables Opus in-band FEC (recovers lost packets on weak networks),
         * DTX (saves bandwidth/battery during silence), mono, and caps average
         * bitrate so audio stays clear even on low-range 3G/4G connections.
         */
        internal fun tuneOpusForVoice(sdp: String): String {
            val lineEnding = if (sdp.contains("\r\n")) "\r\n" else "\n"
            val lines = sdp.split(Regex("\r?\n")).toMutableList()
            val opusPayloadTypes = mutableSetOf<String>()
            val rtpMapRegex = Regex("^a=rtpmap:(\\d+) opus/48000", RegexOption.IGNORE_CASE)

            for (line in lines) {
                val match = rtpMapRegex.find(line)
                if (match != null) {
                    opusPayloadTypes.add(match.groupValues[1])
                }
            }
            if (opusPayloadTypes.isEmpty()) return sdp

            val desiredParams = linkedMapOf(
                "minptime" to "20",
                "useinbandfec" to "1",
                "usedtx" to "1",
                "stereo" to "0",
                "maxaveragebitrate" to OPUS_INITIAL_MAX_BITRATE.toString(),
            )

            for (pt in opusPayloadTypes) {
                val fmtpPrefix = "a=fmtp:$pt "
                val fmtpIndex = lines.indexOfFirst { it.startsWith(fmtpPrefix) }
                if (fmtpIndex >= 0) {
                    val existing = lines[fmtpIndex].removePrefix(fmtpPrefix).trim()
                    val params = linkedMapOf<String, String>()
                    if (existing.isNotEmpty()) {
                        for (part in existing.split(';')) {
                            val kv = part.trim().split('=', limit = 2)
                            if (kv.size == 2 && kv[0].isNotBlank()) {
                                params[kv[0].trim()] = kv[1].trim()
                            }
                        }
                    }
                    params.putAll(desiredParams)
                    val merged = params.entries.joinToString(";") { "${it.key}=${it.value}" }
                    lines[fmtpIndex] = "$fmtpPrefix$merged"
                } else {
                    val rtpIndex = lines.indexOfFirst { it.startsWith("a=rtpmap:$pt ") }
                    if (rtpIndex >= 0) {
                        val merged = desiredParams.entries.joinToString(";") { "${it.key}=${it.value}" }
                        lines.add(rtpIndex + 1, "$fmtpPrefix$merged")
                    }
                }
            }

            return lines.joinToString(lineEnding)
        }
    }

    fun initialize(
        iceServers: List<PeerConnection.IceServer> = TurnIceServerProvider.fallbackStunServers,
        configureAudioNow: Boolean = true,
    ) {
        if (disposed) return
        if (configureAudioNow) {
            configureAudioForCall()
        }

        if (!factoryInitialized) {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .createInitializationOptions()
            )
            factoryInitialized = true
        }

        val adm = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        audioDeviceModule = adm

        val pcFactory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .createPeerConnectionFactory()
        factory = pcFactory

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            keyType = PeerConnection.KeyType.ECDSA
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = pcFactory.createPeerConnection(
            rtcConfig,
            object : PeerConnection.Observer {
                override fun onIceCandidate(candidate: IceCandidate) {
                    if (disposed) return
                    localCandidateCount += 1
                    if (candidate.sdp.contains(" typ relay ")) {
                        hasRelayCandidate = true
                    }
                    Log.d("InChatCall", "Local ICE candidate #$localCandidateCount: ${candidate.sdp}")
                    onLocalIceCandidate(
                        IceCandidatePayload(
                            sdpMid = candidate.sdpMid ?: "0",
                            sdpMLineIndex = candidate.sdpMLineIndex,
                            sdp = candidate.sdp,
                        )
                    )
                }

                override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                    if (disposed) return
                    Log.d("InChatCall", "ICE state -> $newState (L=$localCandidateCount R=$remoteCandidateCount relay=$hasRelayCandidate)")
                    when (newState) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            startStatsPolling()
                            if (connectedOnce.compareAndSet(false, true)) {
                                onConnected()
                            } else {
                                onIceReconnected()
                            }
                        }
                        PeerConnection.IceConnectionState.FAILED -> {
                            if (connectedOnce.get()) {
                                onIceFailed()
                            } else {
                                onDisconnected("Connection failed")
                            }
                        }
                        PeerConnection.IceConnectionState.DISCONNECTED -> {
                            if (connectedOnce.get()) {
                                onIceDisconnected()
                            }
                        }
                        else -> Unit
                    }
                }

                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                    if (disposed) return
                    Log.d("InChatCall", "PeerConnection state -> $newState (L=$localCandidateCount R=$remoteCandidateCount relay=$hasRelayCandidate)")
                    when (newState) {
                        PeerConnection.PeerConnectionState.CONNECTED -> {
                            startStatsPolling()
                            if (connectedOnce.compareAndSet(false, true)) {
                                onConnected()
                            } else {
                                onIceReconnected()
                            }
                        }
                        PeerConnection.PeerConnectionState.FAILED -> {
                            if (connectedOnce.get()) {
                                onIceFailed()
                            } else {
                                onDisconnected("Connection failed")
                            }
                        }
                        PeerConnection.PeerConnectionState.DISCONNECTED -> {
                            if (connectedOnce.get()) {
                                onIceDisconnected()
                            }
                        }
                        PeerConnection.PeerConnectionState.CLOSED -> Unit
                        else -> Unit
                    }
                }

                override fun onSignalingChange(newState: PeerConnection.SignalingState) = Unit
                override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
                override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState) = Unit
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
                override fun onAddStream(stream: MediaStream) = Unit
                override fun onRemoveStream(stream: MediaStream) = Unit
                override fun onDataChannel(dataChannel: DataChannel) = Unit
                override fun onRenegotiationNeeded() = Unit
                override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<out MediaStream>) = Unit
            },
        ) ?: error("Failed to create WebRTC PeerConnection")

        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
        }
        val source = pcFactory.createAudioSource(constraints)
        val track = pcFactory.createAudioTrack("inchat_audio_track", source).apply {
            setEnabled(configureAudioNow)
        }
        val sender = pc.addTrack(track, listOf("inchat_audio_stream"))

        audioSource = source
        localAudioTrack = track
        localAudioSender = sender
        peerConnection = pc
        adaptBitrateForQuality(CallConnectionQuality.GOOD)
    }

    /**
     * Activates voice-communication audio mode, focus, and mic track after a
     * pre-warmed incoming call is accepted.
     */
    fun activateAudioForCall(muted: Boolean = false) {
        if (disposed) return
        configureAudioForCall()
        runCatching { localAudioTrack?.setEnabled(!muted) }
    }

    fun createOffer(onOfferCreated: (String) -> Unit, onError: (String) -> Unit) {
        createOfferInternal(iceRestart = false, onOfferCreated = onOfferCreated, onError = onError)
    }

    fun restartIce(onOfferCreated: (String) -> Unit, onError: (String) -> Unit) {
        if (disposed) return
        val pc = peerConnection ?: return onError("Call not initialized")
        runCatching { pc.restartIce() }
        createOfferInternal(iceRestart = true, onOfferCreated = onOfferCreated, onError = onError)
    }

    private fun createOfferInternal(
        iceRestart: Boolean,
        onOfferCreated: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val pc = peerConnection ?: return onError("Call not initialized")
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
            if (iceRestart) {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
        }
        pc.createOffer(
            object : SimpleSdpObserver() {
                override fun onCreateSuccess(sdp: SessionDescription) {
                    val tunedSdp = SessionDescription(sdp.type, tuneOpusForVoice(sdp.description))
                    pc.setLocalDescription(
                        object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                onOfferCreated(tunedSdp.description)
                            }
                            override fun onSetFailure(error: String) {
                                onError(error)
                            }
                        },
                        tunedSdp,
                    )
                }

                override fun onCreateFailure(error: String) {
                    onError(error)
                }
            },
            constraints,
        )
    }

    /**
     * Sets the remote offer while ringing so ICE candidates start gathering
     * before the user taps Accept, cutting post-answer "Connecting…" latency.
     */
    fun applyRemoteOffer(
        offerSdp: String,
        onApplied: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val pc = peerConnection ?: return onError("Call not initialized")
        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, tuneOpusForVoice(offerSdp))
        pc.setRemoteDescription(
            object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    flushPendingCandidates()
                    onApplied()
                }

                override fun onSetFailure(error: String) {
                    onError(error)
                }
            },
            remoteDesc,
        )
    }

    fun createAnswerFromAppliedOffer(
        onAnswerCreated: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val pc = peerConnection ?: return onError("Call not initialized")
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
        pc.createAnswer(
            object : SimpleSdpObserver() {
                override fun onCreateSuccess(sdp: SessionDescription) {
                    val tunedSdp = SessionDescription(sdp.type, tuneOpusForVoice(sdp.description))
                    pc.setLocalDescription(
                        object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                onAnswerCreated(tunedSdp.description)
                            }

                            override fun onSetFailure(error: String) {
                                onError(error)
                            }
                        },
                        tunedSdp,
                    )
                }

                override fun onCreateFailure(error: String) {
                    onError(error)
                }
            },
            constraints,
        )
    }

    fun handleRemoteOfferAndCreateAnswer(
        offerSdp: String,
        onAnswerCreated: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val pc = peerConnection ?: return onError("Call not initialized")
        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, tuneOpusForVoice(offerSdp))
        pc.setRemoteDescription(
            object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    flushPendingCandidates()
                    val constraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
                    }
                    pc.createAnswer(
                        object : SimpleSdpObserver() {
                            override fun onCreateSuccess(sdp: SessionDescription) {
                                val tunedSdp = SessionDescription(sdp.type, tuneOpusForVoice(sdp.description))
                                pc.setLocalDescription(
                                    object : SimpleSdpObserver() {
                                        override fun onSetSuccess() {
                                            onAnswerCreated(tunedSdp.description)
                                        }
                                        override fun onSetFailure(error: String) {
                                            onError(error)
                                        }
                                    },
                                    tunedSdp,
                                )
                            }

                            override fun onCreateFailure(error: String) {
                                onError(error)
                            }
                        },
                        constraints,
                    )
                }

                override fun onSetFailure(error: String) {
                    onError(error)
                }
            },
            remoteDesc,
        )
    }

    fun handleRemoteAnswer(answerSdp: String, onError: (String) -> Unit) {
        val pc = peerConnection ?: return
        val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, tuneOpusForVoice(answerSdp))
        pc.setRemoteDescription(
            object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    flushPendingCandidates()
                }

                override fun onSetFailure(error: String) {
                    onError(error)
                }
            },
            remoteDesc,
        )
    }

    /**
     * Dynamically lowers or restores the Opus encoder max bitrate so audio
     * stays clear instead of stalling on weak or congested networks.
     */
    fun adaptBitrateForQuality(quality: CallConnectionQuality) {
        if (disposed) return
        val targetBps = when (quality) {
            CallConnectionQuality.EXCELLENT,
            CallConnectionQuality.GOOD,
            CallConnectionQuality.UNKNOWN -> BITRATE_GOOD_BPS
            CallConnectionQuality.FAIR -> BITRATE_FAIR_BPS
            CallConnectionQuality.POOR,
            CallConnectionQuality.RECONNECTING -> BITRATE_POOR_BPS
        }
        if (targetBps == lastConfiguredBitrateBps) return
        val sender = localAudioSender ?: return
        runCatching {
            val params = sender.parameters ?: return@runCatching
            val encodings = params.encodings ?: return@runCatching
            if (encodings.isEmpty()) return@runCatching
            for (encoding in encodings) {
                encoding.maxBitrateBps = targetBps
            }
            if (sender.setParameters(params)) {
                lastConfiguredBitrateBps = targetBps
            }
        }
    }

    fun addRemoteIceCandidate(payload: IceCandidatePayload) {
        if (disposed) return
        val candidate = IceCandidate(payload.sdpMid, payload.sdpMLineIndex, payload.sdp)
        remoteCandidateCount += 1
        val shouldAddNow = synchronized(candidateLock) {
            if (remoteDescriptionSet) {
                true
            } else {
                pendingRemoteCandidates.add(candidate)
                false
            }
        }
        if (shouldAddNow) {
            peerConnection?.addIceCandidate(candidate)
        }
    }

    private fun flushPendingCandidates() {
        val pc = peerConnection ?: return
        val toAdd = synchronized(candidateLock) {
            remoteDescriptionSet = true
            val copy = pendingRemoteCandidates.toList()
            pendingRemoteCandidates.clear()
            copy
        }
        toAdd.forEach { pc.addIceCandidate(it) }
    }

    fun setMuted(muted: Boolean) {
        runCatching { localAudioTrack?.setEnabled(!muted) }
    }

    @Suppress("DEPRECATION")
    fun setSpeakerphoneOn(enabled: Boolean) {
        speakerphoneRequested = enabled
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audioManager.availableCommunicationDevices
                val targetDevice = if (enabled) {
                    devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                } else {
                    devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    } ?: devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                            it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                    } ?: devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                    }
                }
                if (targetDevice != null) {
                    audioManager.setCommunicationDevice(targetDevice)
                } else if (!enabled) {
                    audioManager.clearCommunicationDevice()
                }
            } else {
                if (enabled) {
                    if (audioManager.isBluetoothScoOn) {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                    }
                    audioManager.isSpeakerphoneOn = true
                } else {
                    audioManager.isSpeakerphoneOn = false
                    val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    val hasWired = outputs.any {
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                            it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                    }
                    val hasSco = outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                    if (!hasWired && hasSco && audioManager.isBluetoothScoAvailableOffCall) {
                        audioManager.startBluetoothSco()
                        audioManager.isBluetoothScoOn = true
                    } else if (audioManager.isBluetoothScoOn) {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun configureAudioForCall() {
        if (audioConfigured) return
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            audioManager.requestAudioFocus(focusReq)
            audioFocusRequest = focusReq

            previousAudioMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            setSpeakerphoneOn(false)

            val callback = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                    if (!disposed && !speakerphoneRequested) {
                        setSpeakerphoneOn(false)
                    }
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                    if (!disposed && !speakerphoneRequested) {
                        setSpeakerphoneOn(false)
                    }
                }
            }
            audioDeviceCallback = callback
            audioManager.registerAudioDeviceCallback(callback, null)
            audioConfigured = true
        }
    }

    @Suppress("DEPRECATION")
    private fun restoreAudioState() {
        if (!audioConfigured) return
        runCatching {
            audioDeviceCallback?.let { audioManager.unregisterAudioDeviceCallback(it) }
            audioDeviceCallback = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                if (audioManager.isBluetoothScoOn) {
                    audioManager.stopBluetoothSco()
                    audioManager.isBluetoothScoOn = false
                }
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = previousAudioMode
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        }
        audioConfigured = false
    }

    private fun startStatsPolling() {
        if (disposed || statsPollingJob?.isActive == true) return
        statsPollingJob = disposeScope.launch {
            while (isActive && !disposed) {
                val pc = peerConnection ?: break
                runCatching {
                    pc.getStats { report ->
                        if (disposed) return@getStats
                        var selectedPairRttMs: Int? = null
                        var fallbackPairRttMs: Int? = null
                        var packetsLost = 0L
                        var packetsReceived = 0L

                        for (stats in report.statsMap.values) {
                            when (stats.type) {
                                "candidate-pair" -> {
                                    val members = stats.members
                                    val state = members["state"] as? String
                                    if (state == "succeeded") {
                                        val rttSec = (members["currentRoundTripTime"] as? Number)?.toDouble()
                                        if (rttSec != null && rttSec >= 0.0) {
                                            val rttMs = (rttSec * 1000.0).toInt().coerceAtLeast(1)
                                            val nominated = members["nominated"] as? Boolean ?: false
                                            if (nominated) {
                                                selectedPairRttMs = rttMs
                                            } else if (fallbackPairRttMs == null) {
                                                fallbackPairRttMs = rttMs
                                            }
                                        }
                                    }
                                }
                                "inbound-rtp" -> {
                                    val members = stats.members
                                    val kind = (members["kind"] as? String) ?: (members["mediaType"] as? String)
                                    if (kind == "audio") {
                                        packetsLost += (members["packetsLost"] as? Number)?.toLong() ?: 0L
                                        packetsReceived += (members["packetsReceived"] as? Number)?.toLong() ?: 0L
                                    }
                                }
                            }
                        }

                        val rttMs = selectedPairRttMs ?: fallbackPairRttMs
                        val totalPackets = packetsLost + packetsReceived
                        val lossRatio = if (totalPackets > 20L) {
                            packetsLost.toDouble() / totalPackets.toDouble()
                        } else {
                            0.0
                        }
                        val quality = when {
                            rttMs == null -> CallConnectionQuality.GOOD
                            rttMs < 90 && lossRatio < 0.02 -> CallConnectionQuality.EXCELLENT
                            rttMs < 180 && lossRatio < 0.05 -> CallConnectionQuality.GOOD
                            rttMs < 320 && lossRatio < 0.10 -> CallConnectionQuality.FAIR
                            else -> CallConnectionQuality.POOR
                        }
                        onConnectionQualityChanged(quality, rttMs)
                    }
                }
                delay(2_000L)
            }
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        statsPollingJob?.cancel()
        statsPollingJob = null
        synchronized(candidateLock) {
            pendingRemoteCandidates.clear()
        }
        runCatching { localAudioTrack?.setEnabled(false) }
        val pcToDispose = peerConnection
        val sourceToDispose = audioSource
        val admToRelease = audioDeviceModule
        val factoryToDispose = factory
        localAudioTrack = null
        localAudioSender = null
        audioSource = null
        peerConnection = null
        audioDeviceModule = null
        factory = null
        restoreAudioState()

        disposeScope.launch {
            runCatching { pcToDispose?.close() }
            runCatching { pcToDispose?.dispose() }
            runCatching { sourceToDispose?.dispose() }
            runCatching { admToRelease?.release() }
            runCatching { factoryToDispose?.dispose() }
        }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String) = Unit
        override fun onSetFailure(error: String) = Unit
    }
}
