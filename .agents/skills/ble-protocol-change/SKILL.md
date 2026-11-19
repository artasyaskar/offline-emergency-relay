---
name: ble-protocol-change
description: >-
  Guides safe, backward-compatible changes to the AFTERNET wire protocol, GATT
  transport, validation rules, or BLE advertisement policy. Use whenever editing
  protocol/ or android-app/.../transport/ or messaging/.
---

# BLE & Protocol Change Procedure

Follow this checklist whenever modifying wire formats, GATT handling, validation, or connection policy.

## Pre-Change Checks

1. Read `docs/AFTERNET_PROTOCOL.md`, `docs/NETWORKING_ARCHITECTURE.md`, `docs/ADDRESS_ROTATION_AND_IDENTITY.md`, and `docs/adr/0001-advertisement-token.md`.
2. Confirm the change does **not**:
   - Add Android imports to `protocol/`.
   - Add manufacturer or device-model conditionals.
   - Expose emergency content, location, user data, or permanent device IDs in BLE advertisements.
   - Break `ACK STORED` strictly-after-Room-commit semantics or `CONFLICTING_DUPLICATE` protection.
   - Break backward compatibility with existing v1 frames/envelopes without a documented protocol version review.

## Implementation Steps

1. Update pure Kotlin types/rules in `protocol/src/main/kotlin/com/afternet/protocol/`.
2. Update `docs/AFTERNET_PROTOCOL.md` (and `docs/IOS_INTEROPERABILITY.md` if CoreBluetooth behavior is affected).
3. Add or extend JVM unit tests in `protocol/src/test/kotlin/com/afternet/protocol/` covering both valid cases and malformed/conflicting edge cases.
4. Update Android callers in `android-app/app/src/main/java/com/afternet/transport/` or `messaging/`.
5. Update `.kiro/specs/ble-reliability/` and `.kiro/specs/afternet/tasks.md` marking physical validation as `PENDING` / `AUTOMATED_TESTED` until real hardware tests run.

## Verification

1. Run `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-protocol-tests.ps1`.
2. Run `cd android-app; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon`.
3. Clearly state in the milestone summary that physical two-phone validation is still required for modified BLE paths.
