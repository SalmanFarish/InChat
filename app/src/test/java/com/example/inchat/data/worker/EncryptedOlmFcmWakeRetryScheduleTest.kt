package com.example.inchat.data.worker

import org.junit.Assert.assertEquals
import org.junit.Test

class EncryptedOlmFcmWakeRetryScheduleTest {

    @Test
    fun retryDelayStartsAtTenSecondsAndDoubles() {
        assertEquals(10_000L, encryptedOlmFcmWakeRetryDelayMillis(1))
        assertEquals(20_000L, encryptedOlmFcmWakeRetryDelayMillis(2))
        assertEquals(40_000L, encryptedOlmFcmWakeRetryDelayMillis(3))
        assertEquals(80_000L, encryptedOlmFcmWakeRetryDelayMillis(4))
        assertEquals(160_000L, encryptedOlmFcmWakeRetryDelayMillis(5))
    }

    @Test
    fun retryDelayIsCappedAtFiveMinutes() {
        assertEquals(
            MAX_ENCRYPTED_OLM_FCM_WAKE_RETRY_DELAY_MILLIS,
            encryptedOlmFcmWakeRetryDelayMillis(6),
        )
        assertEquals(
            MAX_ENCRYPTED_OLM_FCM_WAKE_RETRY_DELAY_MILLIS,
            encryptedOlmFcmWakeRetryDelayMillis(100),
        )
    }

    @Test
    fun nonPositiveAttemptUsesTheFirstRetryDelay() {
        assertEquals(10_000L, encryptedOlmFcmWakeRetryDelayMillis(0))
        assertEquals(10_000L, encryptedOlmFcmWakeRetryDelayMillis(-10))
    }
}
