package com.example.inchat.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CloudflareNotificationRetryPolicyTest {

    @Test
    fun activeEncryptedPushLeaseUsesShortLeaseAwareRetry() {
        val error = CloudflareNotificationHttpException(
            statusCode = 503,
            responseBody = """{"success":false,"retryable":true,"error":"This encrypted push is already being processed."}""",
        )

        assertEquals(
            DEFAULT_ACTIVE_PUSH_LEASE_RETRY_DELAY_MILLIS,
            requireNotNull(activeEncryptedPushLeaseRetryDelayMillis(error)),
        )
    }

    @Test
    fun unrelatedHttp503DoesNotUseTheLeaseRetryPath() {
        val error = CloudflareNotificationHttpException(
            statusCode = 503,
            responseBody = """{"error":"Firebase Admin credentials are unavailable."}""",
        )

        assertNull(activeEncryptedPushLeaseRetryDelayMillis(error))
    }

    @Test
    fun activeLeaseMessageWithDifferentStatusDoesNotUseTheLeaseRetryPath() {
        val error = CloudflareNotificationHttpException(
            statusCode = 500,
            responseBody = """{"error":"This encrypted push is already being processed."}""",
        )

        assertNull(activeEncryptedPushLeaseRetryDelayMillis(error))
    }

    @Test
    fun untypedFailureCannotBeMistakenForAnActiveLeaseConflict() {
        val error = IllegalStateException(
            """Cloudflare notification request failed (503): {"error":"This encrypted push is already being processed."}""",
        )

        assertNull(activeEncryptedPushLeaseRetryDelayMillis(error))
    }
}
