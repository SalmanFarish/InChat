package com.example.inchat.crypto

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.inchat.data.local.CachedMessageEntity
import com.example.inchat.data.local.LocalChatDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.UUID

/** Exact v23 outbox table shape, before durable sender-sequence metadata was added. */
@Entity(
    tableName = "olm_device_deliveries",
    indices = [
        Index(value = ["status", "nextAttemptAtMillis", "leaseUntilMillis"]),
        Index(value = ["messageId"]),
        Index(value = ["ownerUserId", "senderDeviceId", "status", "nextAttemptAtMillis", "leaseUntilMillis"]),
        Index(value = ["ownerUserId", "senderDeviceId", "messageId", "recipientUserId", "recipientDeviceId"], unique = true),
    ],
)
data class Version23OlmDeviceDeliveryEntity(
    @PrimaryKey val deliveryId: String,
    val messageId: String,
    val recipientUserId: String,
    val recipientDeviceId: String,
    val ownerUserId: String?,
    val senderDeviceId: String?,
    val groupId: String?,
    val membershipEpoch: Long?,
    val conversationId: String?,
    val conversationPeerUserId: String?,
    val envelope: String,
    val status: String,
    val attemptCount: Int,
    val nextAttemptAtMillis: Long,
    val leaseUntilMillis: Long,
    val lastError: String?,
)

/** Exact v23 inbound receipt table shape, before senderSequence was introduced. */
@Entity(
    tableName = "olm_inbound_receipts",
    indices = [
        Index(value = ["recipientUserId", "senderUserId", "senderDeviceId", "messageId", "recipientDeviceId"], unique = true),
        Index(value = ["status", "receivedAtMillis"]),
        Index(value = ["status", "lastAttemptAtMillis", "receivedAtMillis"]),
    ],
)
data class Version23OlmInboundReceiptEntity(
    @PrimaryKey val receiptId: String,
    val recipientUserId: String?,
    val senderUserId: String,
    val senderDeviceId: String,
    val messageId: String,
    val recipientDeviceId: String,
    val envelope: String,
    val envelopeSha256: String,
    val status: String,
    val receivedAtMillis: Long,
    val processedAtMillis: Long?,
    val lastAttemptAtMillis: Long? = null,
)

@Dao
interface Version23OlmSequenceMigrationDao {
    @Insert
    fun insertDeliveries(deliveries: List<Version23OlmDeviceDeliveryEntity>)

    @Insert
    fun insertInboundReceipt(receipt: Version23OlmInboundReceiptEntity)
}

@Database(
    entities = [
        CachedMessageEntity::class,
        Version23OlmDeviceDeliveryEntity::class,
        OlmDeliveryReceiptEntity::class,
        Version23OlmInboundReceiptEntity::class,
        SasVerificationMessageEntity::class,
        EncryptedOlmMessageEntity::class,
        EncryptedGroupMessageEntity::class,
        EncryptedGroupMessageReceiptEntity::class,
        EncryptedGroupPendingMessageEntity::class,
        OlmGroupKeyDistributionEntity::class,
        EncryptedGroupOutgoingCommitEntity::class,
        EncryptedDirectOutgoingCommitEntity::class,
        EncryptedDirectPendingMessageEntity::class,
    ],
    version = 23,
    exportSchema = false,
)
abstract class Version23OlmSequenceMigrationDatabase : RoomDatabase() {
    abstract fun migrationDao(): Version23OlmSequenceMigrationDao
}

class OlmDeliverySequenceMigrationTest {
    @Test
    fun version23OutboxRowsAreOrderedAndSequenceCounterResumesAfterMigration() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "olm-sequence-migration-${UUID.randomUUID()}.db"
        context.deleteDatabase(databaseName)

        val legacy = Room.databaseBuilder(
            context,
            Version23OlmSequenceMigrationDatabase::class.java,
            databaseName,
        ).allowMainThreadQueries().build()

        val firstDeliveryId = "1".repeat(64)
        val secondDeliveryId = "2".repeat(64)
        val scope = mapOf(
            "ownerUserId" to "alice",
            "senderDeviceId" to "alice-phone",
            "recipientUserId" to "bob",
            "recipientDeviceId" to "bob-phone",
        )
        try {
            legacy.migrationDao().insertDeliveries(
                listOf(
                    Version23OlmDeviceDeliveryEntity(
                        deliveryId = firstDeliveryId,
                        messageId = "first-message",
                        recipientUserId = "bob",
                        recipientDeviceId = "bob-phone",
                        ownerUserId = "alice",
                        senderDeviceId = "alice-phone",
                        groupId = null,
                        membershipEpoch = null,
                        conversationId = "alice_bob",
                        conversationPeerUserId = "bob",
                        envelope = "first-ciphertext",
                        status = OlmDeliveryStatus.UPLOADED.name,
                        attemptCount = 1,
                        nextAttemptAtMillis = 0L,
                        leaseUntilMillis = 0L,
                        lastError = null,
                    ),
                    Version23OlmDeviceDeliveryEntity(
                        deliveryId = secondDeliveryId,
                        messageId = "second-message",
                        recipientUserId = "bob",
                        recipientDeviceId = "bob-phone",
                        ownerUserId = "alice",
                        senderDeviceId = "alice-phone",
                        groupId = null,
                        membershipEpoch = null,
                        conversationId = "alice_bob",
                        conversationPeerUserId = "bob",
                        envelope = "second-ciphertext",
                        status = OlmDeliveryStatus.QUEUED.name,
                        attemptCount = 0,
                        nextAttemptAtMillis = 0L,
                        leaseUntilMillis = 0L,
                        lastError = null,
                    ),
                ),
            )
            legacy.migrationDao().insertInboundReceipt(
                Version23OlmInboundReceiptEntity(
                    receiptId = "legacy-inbound",
                    recipientUserId = "bob",
                    senderUserId = "alice",
                    senderDeviceId = "alice-phone",
                    messageId = "legacy-message",
                    recipientDeviceId = "bob-phone",
                    envelope = "legacy-ciphertext",
                    envelopeSha256 = "0".repeat(64),
                    status = OlmInboundReceiptStatus.PENDING.name,
                    receivedAtMillis = 100L,
                    processedAtMillis = null,
                ),
            )
        } finally {
            legacy.close()
        }

        val upgraded = Room.databaseBuilder(
            context,
            LocalChatDatabase::class.java,
            databaseName,
        ).addMigrations(LocalChatDatabase.MIGRATION_23_24)
            .allowMainThreadQueries()
            .build()
        try {
            val outbox = upgraded.olmDeliveryQueueDao()
            assertEquals(1L, outbox.getByDeliveryId(firstDeliveryId)?.senderSequence)
            assertEquals(2L, outbox.getByDeliveryId(secondDeliveryId)?.senderSequence)
            assertEquals(
                3L,
                outbox.getDeliverySequence(
                    scope.getValue("ownerUserId"),
                    scope.getValue("senderDeviceId"),
                    scope.getValue("recipientUserId"),
                    scope.getValue("recipientDeviceId"),
                )?.nextSequence,
            )
            assertEquals(
                0L,
                upgraded.olmInboundReceiptDao().getByReceiptId("legacy-inbound")?.senderSequence,
            )
            assertNotNull(outbox.getByDeliveryId(firstDeliveryId))
        } finally {
            upgraded.close()
            context.deleteDatabase(databaseName)
        }
    }
}
