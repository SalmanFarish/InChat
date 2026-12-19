package com.example.inchat.calls

import com.example.inchat.BuildConfig
import org.webrtc.PeerConnection

/**
 * Provides ICE servers (STUN + Metered TURN relay) for 1-to-1 WebRTC audio calls.
 * Credentials are read from gitignored `local.properties` via `BuildConfig`.
 */
object TurnIceServerProvider {

    val fallbackStunServers: List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.relay.metered.ca:80").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer(),
    )

    private val configuredIceServers: List<PeerConnection.IceServer> by lazy {
        val username = BuildConfig.TURN_USERNAME.trim()
        val credential = BuildConfig.TURN_CREDENTIAL.trim()
        if (username.isEmpty() || credential.isEmpty()) {
            fallbackStunServers
        } else {
            listOf(
                PeerConnection.IceServer.builder("stun:stun.relay.metered.ca:80").createIceServer(),
                PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80")
                    .setUsername(username)
                    .setPassword(credential)
                    .createIceServer(),
                PeerConnection.IceServer.builder("turn:global.relay.metered.ca:80?transport=tcp")
                    .setUsername(username)
                    .setPassword(credential)
                    .createIceServer(),
                PeerConnection.IceServer.builder("turn:global.relay.metered.ca:443")
                    .setUsername(username)
                    .setPassword(credential)
                    .createIceServer(),
                PeerConnection.IceServer.builder("turns:global.relay.metered.ca:443?transport=tcp")
                    .setUsername(username)
                    .setPassword(credential)
                    .createIceServer(),
                PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
                PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer(),
            )
        }
    }

    suspend fun fetchIceServers(): List<PeerConnection.IceServer> = configuredIceServers
}
