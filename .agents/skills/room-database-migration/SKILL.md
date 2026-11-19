---
name: room-database-migration
description: >-
  Executes safe, additive Room database schema changes, migrations, and
  persistence verification for AFTERNET's local SQLite store. Use whenever
  modifying entities, DAOs, or AfternettDatabase in android-app/.../storage/.
---

# Room Database Migration Procedure

Emergency reports must never be wiped by a schema change. Destructive fallback migrations are forbidden.

## Rules

- Keep `EmergencyMessageEntity` immutable after insert; mutable relay/delivery metadata lives in `CopyStateEntity` and `PeerDeliveryEntity`.
- Every schema change MUST be additive (`ALTER TABLE ... ADD COLUMN ...` or `CREATE TABLE IF NOT EXISTS ...`) with an explicit `Migration(old, new)` registered in `AfternettDatabase.create(...)`.
- Preserve `ReportRepository` as the sole transactional writer using `database.withTransaction`.
- Never send `ACK STORED` before `withTransaction` completes.

## Steps

1. Update entities in `android-app/app/src/main/java/com/afternet/storage/models.kt` and projections/queries in `Daos.kt`.
2. Increment `@Database(version = ...)` in `AfternettDatabase.kt`, document the version history comment, and implement `MIGRATION_X_Y`.
3. Register `MIGRATION_X_Y` in `AfternettDatabase.create(...)`.
4. Add/update automated Room tests in `android-app/app/src/test/` verifying:
   - Upgrading an existing `version X` SQLite database to `version Y` preserves all existing emergency reports and delivery rows.
   - Duplicate `messageId` with identical immutable digest returns `PersistOutcome.Duplicate` without altering stored rows.
   - Duplicate `messageId` with different immutable digest returns `PersistOutcome.Conflict` without overwriting.
   - Injected mid-transaction failure rolls back completely (`emergency_messages` and `copy_state` remain untouched).
5. Run `cd android-app; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon`.
6. Update `.kiro/specs/emergency-messaging/` and `.kiro/specs/afternet/design.md`.
