package com.example.inchat.data.worker

import org.junit.Assert.assertEquals
import org.junit.Test

class EncryptedOlmInboxRetryScheduleTest {

    @Test
    fun retryDelayStartsAtTenSecondsAndDoubles() {
        assertEquals(10_000L, encryptedOlmInboxRetryDelayMillis(1))
        assertEquals(20_000L, encryptedOlmInboxRetryDelayMillis(2))
        assertEquals(40_000L, encryptedOlmInboxRetryDelayMillis(3))
        assertEquals(80_000L, encryptedOlmInboxRetryDelayMillis(4))
        assertEquals(160_000L, encryptedOlmInboxRetryDelayMillis(5))
    }

    @Test
    fun retryDelayIsCappedAtFiveMinutes() {
        assertEquals(MAX_INBOX_RETRY_DELAY_MILLIS, encryptedOlmInboxRetryDelayMillis(6))
        assertEquals(MAX_INBOX_RETRY_DELAY_MILLIS, encryptedOlmInboxRetryDelayMillis(100))
    }

    @Test
    fun nonPositiveAttemptUsesTheFirstRetryDelay() {
        assertEquals(10_000L, encryptedOlmInboxRetryDelayMillis(0))
        assertEquals(10_000L, encryptedOlmInboxRetryDelayMillis(-10))
    }
}
