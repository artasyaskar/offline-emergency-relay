package com.afternet.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Local report store. Data is plain SQLite and is not encrypted in this version.
 * Reports are excluded from OS backup by the rules in res/xml.
 *
 * Version history:
 *  1: reports and copy state (development builds).
 *  2: receive metadata on reports, immutable digest, and per-peer delivery state.
 *  3: optional affectedPeople count and locationCapturedAtMs timestamp on reports.
 *  4: persistent relay_events audit table for multi-hop store-carry-forward routing.
 *  5: optional ECDSA P-256 sender authentication fields + responder acknowledgement receipt fields.
 */
@Database(
    entities = [
        EmergencyMessageEntity::class,
        CopyStateEntity::class,
        PeerDeliveryEntity::class,
        RelayEventEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class AfternettDatabase : RoomDatabase() {
    abstract fun reportDao(): ReportDao

    companion object {
        private const val FILE_NAME = "afternet.db"

        /** Additive only. Existing development reports keep their rows; new columns are NULL for them. */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `emergency_messages` ADD COLUMN `immutableDigest` TEXT")
                db.execSQL("ALTER TABLE `emergency_messages` ADD COLUMN `receivedFromPeerId` TEXT")
                db.execSQL("ALTER TABLE `emergency_messages` ADD COLUMN `receivedSessionId` TEXT")
                db.execSQL("ALTER TABLE `emergency_messages` ADD COLUMN `receivedAtMs` INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `peer_delivery` (" +
                        "`messageId` TEXT NOT NULL, " +
                        "`peerId` TEXT NOT NULL, " +
                        "`state` TEXT NOT NULL, " +
                        "`attempts` INTEGER NOT NULL, " +
                        "`lastSessionId` TEXT, " +
                        "`lastError` TEXT, " +
                        "`updatedAtMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`messageId`, `peerId`), " +
                        "FOREIGN KEY(`messageId`) REFERENCES `emergency_messages`(`messageId`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
            }
        }

        /** Additive only. Preserves all v2 emergency reports, copy state, and peer delivery rows. */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `emergency_messages` ADD COLUMN `locationCapturedAtMs` INTEGER")
                db.execSQL("ALTER TABLE `emergency_messages` ADD COLUMN `affectedPeople` INTEGER")
            }
        }

        /** Additive only. Adds persistent relay_events history while preserving all v3 rows untouched. */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `relay_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`messageId` TEXT NOT NULL, " +
                        "`eventType` TEXT NOT NULL, " +
                        "`peerId` TEXT, " +
                        "`sessionId` TEXT, " +
                        "`detail` TEXT, " +
                        "`createdAtMs` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`messageId`) REFERENCES `emergency_messages`(`messageId`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_relay_events_messageId` ON `relay_events` (`messageId`)",
                )
            }
        }

        /** Additive only. Adds optional ECDSA sender authentication + responder receipt columns while preserving v4 rows. */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `emergency_messages` ADD COLUMN `senderPublicKey` TEXT")
                db.execSQL("ALTER TABLE `emergency_messages` ADD COLUMN `signature` TEXT")
                db.execSQL("ALTER TABLE `emergency_messages` ADD COLUMN `signatureVerified` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `copy_state` ADD COLUMN `responderAckBy` TEXT")
                db.execSQL("ALTER TABLE `copy_state` ADD COLUMN `responderAckNote` TEXT")
                db.execSQL("ALTER TABLE `copy_state` ADD COLUMN `responderAckAtMs` INTEGER")
                db.execSQL("ALTER TABLE `copy_state` ADD COLUMN `gatewayId` TEXT")
            }
        }

        fun create(context: Context): AfternettDatabase =
            Room.databaseBuilder(context.applicationContext, AfternettDatabase::class.java, FILE_NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
    }
}
