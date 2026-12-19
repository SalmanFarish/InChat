package com.example.inchat.calls

import com.example.inchat.data.repository.CloudflareWorkerConfig
import com.example.inchat.data.repository.FirebaseServerClock
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

sealed class CallSignalEvent {
    data class StatusChanged(val status: String) : CallSignalEvent()
    data object CalleeRinging : CallSignalEvent()
    data class OfferReceived(val sdp: String) : CallSignalEvent()
    data class AnswerReceived(val sdp: String) : CallSignalEvent()
    data class RemoteCandidateReceived(val candidate: IceCandidatePayload) : CallSignalEvent()
    data object CallRemoved : CallSignalEvent()
}

/**
 * Isolated Firebase RTDB signaling repository for 1-to-1 WebRTC audio calls.
 * Uses dedicated `calls/` and `call_invites/` paths and attaches onDisconnect
 * cleanup so crashed or dropped calls never leave stale data.
 */
class CallSignalingRepository(
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance(),
) {
    companion object {
        private const val NODE_CALLS = "calls"
        private const val NODE_CALL_INVITES = "call_invites"
        private const val MAX_INVITE_AGE_MS = 65_000L
    }

    private fun callRef(callId: String): DatabaseReference =
        database.reference.child(NODE_CALLS).child(callId)

    private fun inviteRef(calleeUid: String, callId: String): DatabaseReference =
        database.reference.child(NODE_CALL_INVITES).child(calleeUid).child(callId)

    suspend fun createOutgoingCall(
        callerUid: String,
        callerName: String,
        callerPhotoUrl: String,
        calleeUid: String,
    ): String {
        val callId = "call_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"

        val callPayload = mapOf(
            "callerUid" to callerUid,
            "calleeUid" to calleeUid,
            "callerName" to callerName,
            "status" to "ringing",
            "createdAt" to ServerValue.TIMESTAMP,
        )
        val invitePayload = mapOf(
            "callerUid" to callerUid,
            "callerName" to callerName,
            "callerPhotoUrl" to callerPhotoUrl,
            "createdAt" to ServerValue.TIMESTAMP,
        )

        val cRef = callRef(callId)
        val iRef = inviteRef(calleeUid, callId)

        // Do NOT attach onDisconnect().removeValue(): brief cellular/Wi-Fi drops
        // on low range would wipe the live call node and kill calls that WebRTC
        // could otherwise recover via ICE restart. Explicit timeouts and stale
        // invite expiry (MAX_INVITE_AGE_MS) clean up abandoned calls safely.
        cRef.setValue(callPayload).await()
        try {
            iRef.setValue(invitePayload).await()
        } catch (t: Throwable) {
            runCatching { cRef.removeValue() }
            throw t
        }

        return callId
    }

    suspend fun sendOffer(callId: String, sdp: String) {
        callRef(callId).child("offer").setValue(sdp).await()
    }

    suspend fun sendAnswer(callId: String, sdp: String): Boolean {
        val ref = callRef(callId)
        val committed = kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { cont ->
            ref.runTransaction(object : Transaction.Handler {
                override fun doTransaction(currentData: MutableData): Transaction.Result {
                    if (currentData.value == null) {
                        return Transaction.abort()
                    }
                    val currentStatus = currentData.child("status").getValue(String::class.java)
                    if (currentStatus == "ended" || currentStatus == "rejected" || currentStatus == "busy") {
                        return Transaction.abort()
                    }
                    currentData.child("answer").value = sdp
                    currentData.child("status").value = "accepted"
                    return Transaction.success(currentData)
                }

                override fun onComplete(
                    error: DatabaseError?,
                    committed: Boolean,
                    currentData: DataSnapshot?,
                ) {
                    if (cont.isActive) {
                        cont.resumeWith(Result.success(error == null && committed))
                    }
                }
            })
        }
        return committed
    }

    suspend fun updateCallStatus(callId: String, status: String) {
        runCatching {
            callRef(callId).child("status").setValue(status).await()
        }
    }

    suspend fun markCalleeRinging(callId: String) {
        runCatching {
            callRef(callId).child("calleeRinging").setValue(true).await()
        }
    }

    suspend fun sendIncomingCallWakePush(
        callId: String,
        calleeUid: String,
        callerName: String,
    ) = withContext(Dispatchers.IO) {
        if (!CloudflareWorkerConfig.isConfigured || callId.isBlank() || calleeUid.isBlank()) return@withContext
        val token = runCatching {
            FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
        }.getOrNull() ?: return@withContext

        runCatching {
            val conn = (URL("${CloudflareWorkerConfig.API_BASE_URL}/calls/notify").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4_000
                readTimeout = 4_000
                doOutput = true
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                val payload = JSONObject()
                    .put("callId", callId)
                    .put("calleeUid", calleeUid)
                    .put("callerName", callerName)
                    .toString()
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun sendIceCandidate(
        callId: String,
        isCaller: Boolean,
        candidate: IceCandidatePayload,
    ) {
        val branch = if (isCaller) "callerCandidates" else "calleeCandidates"
        val payload = mapOf(
            "sdpMid" to candidate.sdpMid,
            "sdpMLineIndex" to candidate.sdpMLineIndex,
            "sdp" to candidate.sdp,
        )
        runCatching {
            callRef(callId).child(branch).push().setValue(payload).await()
        }
    }

    suspend fun removeInvite(calleeUid: String, callId: String) {
        runCatching {
            val iRef = inviteRef(calleeUid, callId)
            iRef.onDisconnect().cancel()
            iRef.removeValue().await()
        }
    }

    suspend fun cleanupCall(callId: String, calleeUid: String?) {
        if (callId.isBlank()) return
        runCatching {
            val cRef = callRef(callId)
            cRef.onDisconnect().cancel()
            cRef.removeValue().await()
        }
        if (!calleeUid.isNullOrBlank()) {
            removeInvite(calleeUid, callId)
        }
    }

    fun observeIncomingInvites(myUid: String): Flow<IncomingCallInvite?> = callbackFlow {
        if (myUid.isBlank()) {
            trySend(null)
            close()
            return@callbackFlow
        }

        val ref = database.reference.child(NODE_CALL_INVITES).child(myUid)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val now = FirebaseServerClock.now()
                var newestInvite: IncomingCallInvite? = null
                for (child in snapshot.children) {
                    val callId = child.key.orEmpty()
                    val callerUid = child.child("callerUid").getValue(String::class.java).orEmpty()
                    val callerName = child.child("callerName").getValue(String::class.java).orEmpty()
                    val callerPhoto = child.child("callerPhotoUrl").getValue(String::class.java).orEmpty()
                    val createdAt = (child.child("createdAt").value as? Number)?.toLong() ?: 0L

                    if (callId.isBlank() || callerUid.isBlank() || callerUid == myUid) continue
                    // Only expire invites by age once FirebaseServerClock has synced with the server.
                    // Otherwise a skewed device clock (e.g. emulator vs phone) would delete live calls.
                    if (createdAt > 0L && FirebaseServerClock.isSynced()) {
                        val age = FirebaseServerClock.now() - createdAt
                        if (age > MAX_INVITE_AGE_MS) {
                            runCatching { child.ref.removeValue() }
                            continue
                        }
                    }

                    if (newestInvite == null || createdAt > newestInvite.createdAtMs) {
                        newestInvite = IncomingCallInvite(
                            callId = callId,
                            callerUid = callerUid,
                            callerName = callerName.ifBlank { "InChat user" },
                            callerPhotoUrl = callerPhoto,
                            createdAtMs = createdAt,
                        )
                    }
                }
                trySend(newestInvite)
            }

            override fun onCancelled(error: DatabaseError) {
                // Do not emit null on transient listener cancellation; wait for recovery.
            }
        }

        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    fun observeCall(callId: String, isCaller: Boolean): Flow<CallSignalEvent> = callbackFlow {
        val ref = callRef(callId)
        var lastOffer: String? = null
        var lastAnswer: String? = null
        var lastStatus: String? = null
        var emittedCalleeRinging = false

        val valueListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    trySend(CallSignalEvent.CallRemoved)
                    return
                }
                val status = snapshot.child("status").getValue(String::class.java)
                if (status != null && status != lastStatus) {
                    lastStatus = status
                    trySend(CallSignalEvent.StatusChanged(status))
                }
                if (isCaller && !emittedCalleeRinging) {
                    val calleeRinging = snapshot.child("calleeRinging").getValue(Boolean::class.java) == true
                    if (calleeRinging) {
                        emittedCalleeRinging = true
                        trySend(CallSignalEvent.CalleeRinging)
                    }
                }

                if (!isCaller) {
                    val offer = snapshot.child("offer").getValue(String::class.java)
                    if (!offer.isNullOrBlank() && offer != lastOffer) {
                        lastOffer = offer
                        trySend(CallSignalEvent.OfferReceived(offer))
                    }
                } else {
                    val answer = snapshot.child("answer").getValue(String::class.java)
                    if (!answer.isNullOrBlank() && answer != lastAnswer) {
                        lastAnswer = answer
                        trySend(CallSignalEvent.AnswerReceived(answer))
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(CallSignalEvent.CallRemoved)
            }
        }

        val remoteBranch = if (isCaller) "calleeCandidates" else "callerCandidates"
        val candidatesRef = ref.child(remoteBranch)
        val childListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val sdpMid = snapshot.child("sdpMid").getValue(String::class.java) ?: return
                val sdpMLineIndex = snapshot.child("sdpMLineIndex").getValue(Int::class.java)
                    ?: snapshot.child("sdpMLineIndex").getValue(Long::class.java)?.toInt()
                    ?: 0
                val sdp = snapshot.child("sdp").getValue(String::class.java) ?: return
                trySend(
                    CallSignalEvent.RemoteCandidateReceived(
                        IceCandidatePayload(
                            sdpMid = sdpMid,
                            sdpMLineIndex = sdpMLineIndex,
                            sdp = sdp,
                        )
                    )
                )
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = Unit
            override fun onChildRemoved(snapshot: DataSnapshot) = Unit
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit
            override fun onCancelled(error: DatabaseError) = Unit
        }

        ref.addValueEventListener(valueListener)
        candidatesRef.addChildEventListener(childListener)

        awaitClose {
            ref.removeEventListener(valueListener)
            candidatesRef.removeEventListener(childListener)
        }
    }
}
