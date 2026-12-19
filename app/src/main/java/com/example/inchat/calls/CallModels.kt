package com.example.inchat.calls

enum class CallStatus {
    IDLE,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTING,
    ACTIVE,
    ENDED,
}

enum class CallConnectionQuality {
    UNKNOWN,
    EXCELLENT,
    GOOD,
    FAIR,
    POOR,
    RECONNECTING,
}

data class CallUiState(
    val callId: String = "",
    val status: CallStatus = CallStatus.IDLE,
    val peerUid: String = "",
    val peerName: String = "",
    val peerPhotoUrl: String = "",
    val isOutgoing: Boolean = false,
    val isPeerRinging: Boolean = false,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isMinimized: Boolean = false,
    val connectedAtMs: Long = 0L,
    val connectionQuality: CallConnectionQuality = CallConnectionQuality.UNKNOWN,
    val connectionRttMs: Int? = null,
    val statusNote: String? = null,
)

data class IncomingCallInvite(
    val callId: String,
    val callerUid: String,
    val callerName: String,
    val callerPhotoUrl: String,
    val createdAtMs: Long,
)

data class IceCandidatePayload(
    val sdpMid: String,
    val sdpMLineIndex: Int,
    val sdp: String,
)
