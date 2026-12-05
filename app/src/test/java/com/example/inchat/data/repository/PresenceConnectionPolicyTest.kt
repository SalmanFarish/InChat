package com.example.inchat.data.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceConnectionPolicyTest {
    private val now = 1_800_000_000_000L

    @Test
    fun aRecentHeartbeatMeansTheDeviceIsOnline() {
        assertTrue(
            PresenceConnectionPolicy.hasActiveConnection(
                heartbeatTimestamps = listOf(now - 30_000L),
                nowMillis = now
            )
        )
    }

    @Test
    fun aHeartbeatExpiresAfterNinetySeconds() {
        assertFalse(
            PresenceConnectionPolicy.hasActiveConnection(
                heartbeatTimestamps = listOf(
                    now - PresenceConnectionPolicy.CONNECTION_STALE_AFTER_MILLIS - 1L
                ),
                nowMillis = now
            )
        )
    }

    @Test
    fun anyOneFreshDeviceKeepsTheAccountOnline() {
        assertTrue(
            PresenceConnectionPolicy.hasActiveConnection(
                heartbeatTimestamps = listOf(now - 180_000L, now - 5_000L),
                nowMillis = now
            )
        )
    }

    @Test
    fun emptyZeroAndUnreasonablyFutureTimestampsAreOffline() {
        assertFalse(PresenceConnectionPolicy.hasActiveConnection(emptyList(), now))
        assertFalse(PresenceConnectionPolicy.hasActiveConnection(listOf(0L), now))
        assertFalse(
            PresenceConnectionPolicy.hasActiveConnection(
                listOf(now + PresenceConnectionPolicy.FUTURE_TIMESTAMP_TOLERANCE_MILLIS + 1L),
                now
            )
        )
    }

    @Test
    fun aSmallServerClockDifferenceIsAllowed() {
        assertTrue(
            PresenceConnectionPolicy.hasActiveConnection(
                heartbeatTimestamps = listOf(
                    now + PresenceConnectionPolicy.FUTURE_TIMESTAMP_TOLERANCE_MILLIS
                ),
                nowMillis = now
            )
        )
    }
}
