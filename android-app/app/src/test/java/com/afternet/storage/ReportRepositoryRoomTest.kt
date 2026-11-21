package com.afternet.storage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.afternet.protocol.AfternetProtocol
import com.afternet.protocol.DeliveryState
import com.afternet.protocol.EmergencyBody
import com.afternet.protocol.Location
import com.afternet.protocol.MessageCrypto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReportRepositoryRoomTest {

    private lateinit var context: Context
    private lateinit var db: AfternettDatabase
    private lateinit var repository: ReportRepository

    private var nowMs: Long = 1_800_000_000_000L
    private val localDeviceId = "11111111-1111-4111-8111-111111111111"
    private val peerDeviceId = "22222222-2222-4222-8222-222222222222"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AfternettDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ReportRepository(db, localDeviceId, clock = { nowMs })
        StorageFaults.failAfterMessageInsertOnce = false
    }

    @After
    fun tearDown() {
        StorageFaults.failAfterMessageInsertOnce = false
        db.close()
    }

    @Test
    fun createReportCommitsTransactionallyWithOptionalFieldsAndWithoutLocation() = runTest {
        val withAll = repository.createReport(
            SosDraft(
                category = SosCategory.FLOOD,
                priority = 1,
                description = "Water rising rapidly near school gate",
                location = Location(31.5204, 74.3587, 14.0, capturedAtMs = nowMs - 2_000L),
                affectedPeople = 12,
            ),
        )
        assertTrue(withAll is ReportRepository.CreateResult.Saved)
        val savedId = (withAll as ReportRepository.CreateResult.Saved).messageId

        val row = repository.getReport(savedId)
        assertNotNull(row)
        assertEquals("FLOOD", row!!.category)
        assertEquals(1, row.priority)
        assertEquals(12, row.affectedPeople)
        assertEquals(31.5204, row.latitude!!, 0.0001)
        assertEquals(nowMs - 2_000L, row.locationCapturedAtMs)
        assertTrue(row.isLocalOrigin)

        // Location is never required to save an SOS.
        val withoutLocation = repository.createReport(
            SosDraft(
                category = SosCategory.FIRE,
                priority = 2,
                description = "Transformer fire on main street",
                location = null,
                affectedPeople = null,
            ),
        )
        assertTrue(withoutLocation is ReportRepository.CreateResult.Saved)
        val noLocRow = repository.getReport((withoutLocation as ReportRepository.CreateResult.Saved).messageId)
        assertNotNull(noLocRow)
        assertNull(noLocRow!!.latitude)
        assertNull(noLocRow.affectedPeople)
    }

    @Test
    fun createReportRejectsInvalidInputWithoutWriting() = runTest {
        val blank = repository.createReport(
            SosDraft(SosCategory.MEDICAL, 1, "   ", null),
        )
        assertTrue(blank is ReportRepository.CreateResult.Rejected)

        val oversized = repository.createReport(
            SosDraft(SosCategory.MEDICAL, 1, "X".repeat(AfternetProtocol.MAX_CONTENT_BYTES + 1), null),
        )
        assertTrue(oversized is ReportRepository.CreateResult.Rejected)

        assertTrue(repository.reports.first().isEmpty())
    }

    @Test
    fun persistIncomingHandlesDuplicatesAndRejectsConflictingPayload() = runTest {
        val incoming = EmergencyBody(
            protocolVersion = AfternetProtocol.VERSION,
            messageId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            originDeviceId = peerDeviceId,
            createdAtMs = nowMs - 1_000L,
            expiresAtMs = nowMs + AfternetProtocol.DEFAULT_TTL_MS,
            category = "RESCUE",
            priority = 1,
            content = "Family trapped on rooftop",
            affectedPeople = 4,
            hopsRemaining = 7,
            replicationRemaining = 8,
        )

        val first = repository.persistIncoming(incoming, fromPeerId = peerDeviceId, sessionId = "sess01")
        assertTrue(first is ReportRepository.PersistOutcome.Stored)

        // Exact same immutable payload with different relay budgets -> Duplicate, single row kept.
        val dup = repository.persistIncoming(
            incoming.copy(hopsRemaining = 3, replicationRemaining = 2),
            fromPeerId = peerDeviceId,
            sessionId = "sess02",
        )
        assertTrue(dup is ReportRepository.PersistOutcome.Duplicate)
        assertEquals(1, repository.reports.first().size)

        // Same messageId with altered content -> Conflict, original content preserved untouched.
        val conflict = repository.persistIncoming(
            incoming.copy(content = "Tampered message content"),
            fromPeerId = peerDeviceId,
            sessionId = "sess03",
        )
        assertTrue(conflict is ReportRepository.PersistOutcome.Conflict)
        val stored = repository.getReport(incoming.messageId)
        assertEquals("Family trapped on rooftop", stored!!.content)
    }

    @Test
    fun persistIncomingRollsBackAtomicallyOnInjectedFailure() = runTest {
        StorageFaults.failAfterMessageInsertOnce = true
        val incoming = EmergencyBody(
            protocolVersion = AfternetProtocol.VERSION,
            messageId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            originDeviceId = peerDeviceId,
            createdAtMs = nowMs,
            expiresAtMs = nowMs + AfternetProtocol.DEFAULT_TTL_MS,
            category = "MEDICAL",
            priority = 1,
            content = "Rollback test payload",
            hopsRemaining = 8,
            replicationRemaining = 16,
        )

        var threw = false
        try {
            repository.persistIncoming(incoming, fromPeerId = peerDeviceId, sessionId = "sess99")
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue("expected injected failure to throw", threw)
        assertFalse("rollback must leave zero rows in emergency_messages", repository.isStored(incoming.messageId))
        assertTrue(repository.reports.first().isEmpty())
    }

    @Test
    fun cancelReportStopsOutgoingAndPurgeRemovesOnlyExpired() = runTest {
        val activeRes = repository.createReport(SosDraft(SosCategory.MEDICAL, 1, "Active report", null))
        val activeId = (activeRes as ReportRepository.CreateResult.Saved).messageId

        val cancelRes = repository.createReport(SosDraft(SosCategory.OTHER, 3, "To be cancelled", null))
        val cancelId = (cancelRes as ReportRepository.CreateResult.Saved).messageId

        assertTrue(repository.cancelReport(cancelId))
        val candidates = repository.outgoingCandidates(nowMs)
        assertEquals(listOf(activeId), candidates.map { it.messageId })

        // Advance past expiry for both, create a fresh third report, purge expired -> only the fresh one survives.
        nowMs += AfternetProtocol.DEFAULT_TTL_MS + 5_000L
        val freshRes = repository.createReport(SosDraft(SosCategory.INFRASTRUCTURE, 2, "Bridge out", null))
        val freshId = (freshRes as ReportRepository.CreateResult.Saved).messageId

        val purged = repository.purgeExpiredReports(nowMs)
        assertEquals(2, purged)
        val remaining = repository.reports.first()
        assertEquals(listOf(freshId), remaining.map { it.messageId })
    }

    @Test
    fun additiveMigrationsPreserveVersion2RowsIntoVersion3() = runTest {
        val dbFile = File(context.cacheDir, "afternet-migration-test.db")
        if (dbFile.exists()) dbFile.delete()

        // Create a real v2 SQLite schema with one existing row (simulating upgrade from previous APK).
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { raw ->
            raw.version = 2
            raw.execSQL(
                "CREATE TABLE `emergency_messages` (" +
                    "`messageId` TEXT NOT NULL, `originDeviceId` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
                    "`expiresAtMs` INTEGER NOT NULL, `category` TEXT NOT NULL, `priority` INTEGER NOT NULL, " +
                    "`content` TEXT NOT NULL, `latitude` REAL, `longitude` REAL, `locationAccuracyM` REAL, " +
                    "`protocolVersion` INTEGER NOT NULL, `isLocalOrigin` INTEGER NOT NULL, `immutableDigest` TEXT, " +
                    "`receivedFromPeerId` TEXT, `receivedSessionId` TEXT, `receivedAtMs` INTEGER, PRIMARY KEY(`messageId`))",
            )
            raw.execSQL(
                "CREATE TABLE `copy_state` (" +
                    "`messageId` TEXT NOT NULL, `hopsRemaining` INTEGER NOT NULL, `replicationRemaining` INTEGER NOT NULL, " +
                    "`deliveryState` TEXT NOT NULL, `cancelled` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`messageId`), FOREIGN KEY(`messageId`) REFERENCES `emergency_messages`(`messageId`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            raw.execSQL(
                "CREATE TABLE `peer_delivery` (" +
                    "`messageId` TEXT NOT NULL, `peerId` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                    "`attempts` INTEGER NOT NULL, `lastSessionId` TEXT, `lastError` TEXT, `updatedAtMs` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`messageId`, `peerId`), FOREIGN KEY(`messageId`) REFERENCES `emergency_messages`(`messageId`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            raw.execSQL(
                "INSERT INTO emergency_messages VALUES " +
                    "('cccccccc-cccc-4ccc-8ccc-cccccccccccc', '$localDeviceId', $nowMs, ${nowMs + 86400000L}, " +
                    "'STRUCTURAL', 1, 'Legacy v2 report survives upgrade', NULL, NULL, NULL, 1, 1, 'deadbeef', NULL, NULL, NULL)",
            )
            raw.execSQL(
                "INSERT INTO copy_state VALUES ('cccccccc-cccc-4ccc-8ccc-cccccccccccc', 8, 16, 'SAVED_LOCALLY', 0, $nowMs)",
            )
        }

        val migrated = Room.databaseBuilder(context, AfternettDatabase::class.java, dbFile.absolutePath)
            .openHelperFactory(FrameworkSQLiteOpenHelperFactory())
            .addMigrations(
                AfternettDatabase.MIGRATION_1_2,
                AfternettDatabase.MIGRATION_2_3,
                AfternettDatabase.MIGRATION_3_4,
                AfternettDatabase.MIGRATION_4_5,
            )
            .allowMainThreadQueries()
            .build()
        try {
            val row = migrated.reportDao().getReport("cccccccc-cccc-4ccc-8ccc-cccccccccccc")
            assertNotNull("v2 row must survive MIGRATION_2_3, MIGRATION_3_4, and MIGRATION_4_5", row)
            assertEquals("Legacy v2 report survives upgrade", row!!.content)
            assertEquals("STRUCTURAL", row.category)
            assertNull(row.affectedPeople)
            assertNull(row.locationCapturedAtMs)

            // Verify newly added v4 relay_events table is writable and linked to preserved parent row.
            migrated.reportDao().insertRelayEvent(
                RelayEventEntity(
                    messageId = row.messageId,
                    eventType = RelayEventType.QUEUED_FOR_FORWARDING.name,
                    detail = "Post-migration relay event",
                    createdAtMs = nowMs,
                ),
            )
            assertEquals(1, migrated.reportDao().getRelayEvents(row.messageId).size)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }

    @Test
    fun additiveMigration3To4PreservesVersion3RowsAndEnablesRelayEvents() = runTest {
        val dbFile = File(context.cacheDir, "afternet-migration-v3-v4-test.db")
        if (dbFile.exists()) dbFile.delete()

        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { raw ->
            raw.version = 3
            raw.execSQL(
                "CREATE TABLE `emergency_messages` (" +
                    "`messageId` TEXT NOT NULL, `originDeviceId` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
                    "`expiresAtMs` INTEGER NOT NULL, `category` TEXT NOT NULL, `priority` INTEGER NOT NULL, " +
                    "`content` TEXT NOT NULL, `latitude` REAL, `longitude` REAL, `locationAccuracyM` REAL, " +
                    "`locationCapturedAtMs` INTEGER, `affectedPeople` INTEGER, `protocolVersion` INTEGER NOT NULL, " +
                    "`isLocalOrigin` INTEGER NOT NULL, `immutableDigest` TEXT, `receivedFromPeerId` TEXT, " +
                    "`receivedSessionId` TEXT, `receivedAtMs` INTEGER, PRIMARY KEY(`messageId`))",
            )
            raw.execSQL(
                "CREATE TABLE `copy_state` (" +
                    "`messageId` TEXT NOT NULL, `hopsRemaining` INTEGER NOT NULL, `replicationRemaining` INTEGER NOT NULL, " +
                    "`deliveryState` TEXT NOT NULL, `cancelled` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`messageId`), FOREIGN KEY(`messageId`) REFERENCES `emergency_messages`(`messageId`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            raw.execSQL(
                "CREATE TABLE `peer_delivery` (" +
                    "`messageId` TEXT NOT NULL, `peerId` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                    "`attempts` INTEGER NOT NULL, `lastSessionId` TEXT, `lastError` TEXT, `updatedAtMs` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`messageId`, `peerId`), FOREIGN KEY(`messageId`) REFERENCES `emergency_messages`(`messageId`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            raw.execSQL(
                "INSERT INTO emergency_messages VALUES " +
                    "('dddddddd-dddd-4ddd-8ddd-dddddddddddd', '$localDeviceId', $nowMs, ${nowMs + 86400000L}, " +
                    "'FLOOD', 1, 'v3 report with optional fields', 31.5, 74.3, 10.0, ${nowMs - 5000L}, 6, 1, 1, 'beef1234', NULL, NULL, NULL)",
            )
            raw.execSQL(
                "INSERT INTO copy_state VALUES ('dddddddd-dddd-4ddd-8ddd-dddddddddddd', 8, 16, 'SAVED_LOCALLY', 0, $nowMs)",
            )
        }

        val migrated = Room.databaseBuilder(context, AfternettDatabase::class.java, dbFile.absolutePath)
            .openHelperFactory(FrameworkSQLiteOpenHelperFactory())
            .addMigrations(
                AfternettDatabase.MIGRATION_1_2,
                AfternettDatabase.MIGRATION_2_3,
                AfternettDatabase.MIGRATION_3_4,
                AfternettDatabase.MIGRATION_4_5,
            )
            .allowMainThreadQueries()
            .build()
        try {
            val row = migrated.reportDao().getReport("dddddddd-dddd-4ddd-8ddd-dddddddddddd")
            assertNotNull("v3 row must survive MIGRATION_3_4", row)
            assertEquals(6, row!!.affectedPeople)
            assertEquals(nowMs - 5000L, row.locationCapturedAtMs)
            assertTrue(migrated.reportDao().getRelayEvents(row.messageId).isEmpty())
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }

    @Test
    fun additiveMigration4To5PreservesVersion4RowsAndRelayEvents() = runTest {
        val dbFile = File(context.cacheDir, "afternet-migration-v4-v5-test.db")
        if (dbFile.exists()) dbFile.delete()

        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { raw ->
            raw.version = 4
            raw.execSQL(
                "CREATE TABLE `emergency_messages` (" +
                    "`messageId` TEXT NOT NULL, `originDeviceId` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, " +
                    "`expiresAtMs` INTEGER NOT NULL, `category` TEXT NOT NULL, `priority` INTEGER NOT NULL, " +
                    "`content` TEXT NOT NULL, `latitude` REAL, `longitude` REAL, `locationAccuracyM` REAL, " +
                    "`locationCapturedAtMs` INTEGER, `affectedPeople` INTEGER, `protocolVersion` INTEGER NOT NULL, " +
                    "`isLocalOrigin` INTEGER NOT NULL, `immutableDigest` TEXT, `receivedFromPeerId` TEXT, " +
                    "`receivedSessionId` TEXT, `receivedAtMs` INTEGER, PRIMARY KEY(`messageId`))",
            )
            raw.execSQL(
                "CREATE TABLE `copy_state` (" +
                    "`messageId` TEXT NOT NULL, `hopsRemaining` INTEGER NOT NULL, `replicationRemaining` INTEGER NOT NULL, " +
                    "`deliveryState` TEXT NOT NULL, `cancelled` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`messageId`), FOREIGN KEY(`messageId`) REFERENCES `emergency_messages`(`messageId`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            raw.execSQL(
                "CREATE TABLE `peer_delivery` (" +
                    "`messageId` TEXT NOT NULL, `peerId` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                    "`attempts` INTEGER NOT NULL, `lastSessionId` TEXT, `lastError` TEXT, `updatedAtMs` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`messageId`, `peerId`), FOREIGN KEY(`messageId`) REFERENCES `emergency_messages`(`messageId`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            raw.execSQL(
                "CREATE TABLE `relay_events` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `messageId` TEXT NOT NULL, " +
                    "`eventType` TEXT NOT NULL, `peerId` TEXT, `sessionId` TEXT, `detail` TEXT, " +
                    "`createdAtMs` INTEGER NOT NULL, FOREIGN KEY(`messageId`) REFERENCES `emergency_messages`(`messageId`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            raw.execSQL("CREATE INDEX IF NOT EXISTS `index_relay_events_messageId` ON `relay_events` (`messageId`)")
            raw.execSQL(
                "INSERT INTO emergency_messages VALUES " +
                    "('eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee', '$localDeviceId', $nowMs, ${nowMs + 86400000L}, " +
                    "'MEDICAL', 1, 'v4 unsigned report preserved', NULL, NULL, NULL, NULL, 3, 1, 1, 'cafe1234', NULL, NULL, NULL)",
            )
            raw.execSQL(
                "INSERT INTO copy_state VALUES ('eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee', 7, 8, 'RECEIVED_BY_GATEWAY', 0, $nowMs)",
            )
            raw.execSQL(
                "INSERT INTO relay_events(messageId, eventType, peerId, sessionId, detail, createdAtMs) " +
                    "VALUES ('eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee', 'GATEWAY_RECEIVED', '99999999-0000-4000-8000-000000000099', NULL, 'Existing event', $nowMs)",
            )
        }

        val migrated = Room.databaseBuilder(context, AfternettDatabase::class.java, dbFile.absolutePath)
            .openHelperFactory(FrameworkSQLiteOpenHelperFactory())
            .addMigrations(
                AfternettDatabase.MIGRATION_1_2,
                AfternettDatabase.MIGRATION_2_3,
                AfternettDatabase.MIGRATION_3_4,
                AfternettDatabase.MIGRATION_4_5,
            )
            .allowMainThreadQueries()
            .build()
        try {
            val row = migrated.reportDao().getReport("eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee")
            assertNotNull("v4 row must survive MIGRATION_4_5", row)
            assertEquals("v4 unsigned report preserved", row!!.content)
            assertFalse(row.signatureVerified)
            assertNull(row.responderAckBy)
            assertEquals(1, migrated.reportDao().getRelayEvents(row.messageId).size)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }

    @Test
    fun ttlHoursSignedCreationAndResponderAckIdempotencyWork() = runTest {
        val kp = MessageCrypto.generateKeyPair()
        val pub = MessageCrypto.encodePublicKey(kp.public)
        val signedRepo = ReportRepository(
            database = db,
            localDeviceId = localDeviceId,
            clock = { nowMs },
            signer = { digest -> pub to MessageCrypto.signDigest(kp.private, digest) },
        )
        val saved = signedRepo.createReport(
            SosDraft(
                category = SosCategory.RESCUE,
                priority = 1,
                description = "Signed 72-hour report test",
                location = null,
                affectedPeople = 5,
                ttlHours = 72,
            ),
        ) as ReportRepository.CreateResult.Saved

        val createdRow = signedRepo.getReport(saved.messageId)!!
        assertEquals(72L * 3_600_000L, createdRow.expiresAtMs - createdRow.createdAtMs)
        assertTrue(createdRow.signatureVerified)
        assertEquals(pub, createdRow.senderPublicKey)

        val gwId = "99999999-0000-4000-8000-000000000099"
        assertTrue(
            signedRepo.recordResponderAcknowledgement(
                messageId = saved.messageId,
                gatewayId = gwId,
                responderName = "Rescue Unit 4",
                note = "Team dispatched",
                acknowledgedAtMs = nowMs + 10_000L,
            ),
        )
        // Repeat identical confirmation -> idempotent false, no duplicate relay event.
        assertFalse(
            signedRepo.recordResponderAcknowledgement(
                messageId = saved.messageId,
                gatewayId = gwId,
                responderName = "Rescue Unit 4",
                note = "Team dispatched",
                acknowledgedAtMs = nowMs + 10_000L,
            ),
        )
        val updated = signedRepo.getReport(saved.messageId)!!
        assertEquals(DeliveryState.ACKNOWLEDGED_BY_RESPONDER.name, updated.deliveryState)
        assertEquals("Rescue Unit 4", updated.responderAckBy)
        assertEquals("Team dispatched", updated.responderAckNote)
        assertEquals(gwId, updated.gatewayId)
        assertEquals(1, signedRepo.getRelayEvents(saved.messageId).count { it.eventType == RelayEventType.RESPONDER_ACKNOWLEDGED.name })
    }

    @Test
    fun tofuKeyPinningRejectsMismatchedOrStrippedKeyWhilePreservingLegacyUnsignedOrigins() = runTest {
        val kp1 = MessageCrypto.generateKeyPair()
        val kp2 = MessageCrypto.generateKeyPair()
        val pub1 = MessageCrypto.encodePublicKey(kp1.public)
        val pub2 = MessageCrypto.encodePublicKey(kp2.public)

        val originSigned = "77777777-7777-4777-8777-777777777777"
        val originLegacy = "88888888-8888-4888-8888-888888888888"

        val baseFirst = EmergencyBody(
            protocolVersion = AfternetProtocol.VERSION,
            messageId = "10000000-0000-4000-8000-000000000001",
            originDeviceId = originSigned,
            createdAtMs = nowMs - 2_000L,
            expiresAtMs = nowMs + AfternetProtocol.DEFAULT_TTL_MS,
            category = "MEDICAL",
            priority = 1,
            content = "First authentic signed report pins origin key",
            hopsRemaining = 8,
            replicationRemaining = 16,
        )
        val firstSigned = baseFirst.copy(
            senderPublicKey = pub1,
            signature = MessageCrypto.signDigest(kp1.private, com.afternet.protocol.MessagePolicy.immutableDigest(baseFirst)),
        )
        assertTrue(repository.persistIncoming(firstSigned, peerDeviceId, "s1") is ReportRepository.PersistOutcome.Stored)

        // Same origin claiming a different valid key -> TOFU KeyMismatch.
        val impostorBase = baseFirst.copy(
            messageId = "10000000-0000-4000-8000-000000000002",
            content = "Impostor signed with different key",
        )
        val impostorSigned = impostorBase.copy(
            senderPublicKey = pub2,
            signature = MessageCrypto.signDigest(kp2.private, com.afternet.protocol.MessagePolicy.immutableDigest(impostorBase)),
        )
        assertTrue(repository.persistIncoming(impostorSigned, peerDeviceId, "s2") is ReportRepository.PersistOutcome.KeyMismatch)
        assertNull(repository.getReport(impostorSigned.messageId))

        // Signature-stripping downgrade for known signing origin -> TOFU KeyMismatch.
        val stripped = baseFirst.copy(
            messageId = "10000000-0000-4000-8000-000000000003",
            content = "Stripped signature attempt",
        )
        assertTrue(repository.persistIncoming(stripped, peerDeviceId, "s3") is ReportRepository.PersistOutcome.KeyMismatch)
        assertNull(repository.getReport(stripped.messageId))

        // Separate unsigned v1 legacy origin (with no prior verified key) continues to work cleanly.
        val legacyMsg = baseFirst.copy(
            messageId = "10000000-0000-4000-8000-000000000004",
            originDeviceId = originLegacy,
            content = "Legacy v1 unsigned report accepted",
        )
        assertTrue(repository.persistIncoming(legacyMsg, peerDeviceId, "s4") is ReportRepository.PersistOutcome.Stored)
    }
}
