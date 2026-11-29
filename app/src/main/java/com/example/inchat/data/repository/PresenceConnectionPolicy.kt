package com.example.inchat.data.repository

/**
 * A connection is online only while its device keeps refreshing its
 * server-timestamped presence record. This prevents abandoned records
 * from keeping an account online after disconnect cleanup is missed.
 */
internal object PresenceConnectionPolicy {
    const val HEARTBEAT_INTERVAL_MILLIS = 30_000L
    const val CONNECTION_STALE_AFTER_MILLIS = 90_000L
    const val FUTURE_TIMESTAMP_TOLERANCE_MILLIS = 10_000L
    const val RECHECK_INTERVAL_MILLIS = 15_000L

    fun hasActiveConnection(
        heartbeatTimestamps: Iterable<Long>,
        nowMillis: Long
    ): Boolean = heartbeatTimestamps.any { timestamp ->
        timestamp > 0L &&
            timestamp <= nowMillis + FUTURE_TIMESTAMP_TOLERANCE_MILLIS &&
            nowMillis - timestamp <= CONNECTION_STALE_AFTER_MILLIS
    }
}
