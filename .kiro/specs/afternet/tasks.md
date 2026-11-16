# AFTERNET Implementation Tasks

**Version:** 2.0

Status markers:
- `[x]` implemented, and the code compiles (`:app:assembleDebug` or `:protocol` checks). Not the same as validated.
- `[ ]` not started or not complete.
- *Validated* is recorded only with physical-device evidence under `docs/validation/`. No task is marked validated yet.

Priority order (from the project decision): 1 Android app foundation, 2 protocol and native BLE, 3 offline SOS persistence, 4 multi-hop routing, 5 local dashboard, 6 iOS design (done), 7 iOS build (blocked on Mac and iPhone).

---

## Phase 1: Android foundation

- [x] **1.1** Canonical Gradle project in `android-app/` with `:app` and `:protocol` modules. Gradle wrapper generated (Gradle 8.11.1).
- [x] **1.2** Version catalog, plugin setup (AGP 8.9.1, Kotlin 2.0.21, Compose plugin, KSP). Verified by `:app:assembleDebug`.
- [x] **1.3** Manifest: Bluetooth LE permissions by Android version, optional BLE feature, no internet or Wi-Fi permissions, backup rules that exclude reports and the device ID.
- [x] **1.4** Debug APK builds locally (`app-debug.apk`, about 9.5 MB).
- [ ] **1.5** GitHub Actions builds the same APK from a clean checkout. Workflow updated; not yet run on GitHub.
- [x] **1.6** Install and launch on a physical phone. *Validated on realme Note 50 (RMX3834, Android 15), single device.* Evidence: `docs/validation/2026-11-14-realme-note50-single-device/`.

## Phase 2: Protocol core (Kotlin)

- [x] **2.1** Protocol constants and the GATT UUIDs (`AfternetProtocol.kt`).
- [x] **2.2** Frame header, fragmentation and reassembly (`Frames.kt`).
- [x] **2.3** SHA-256 envelope (`Envelope.kt`).
- [x] **2.4** HELLO, MESSAGE, INVENTORY, ACK and NACK bodies with a strict UTF-8 JSON codec (`Messages.kt`).
- [x] **2.5** Validation rules, version negotiation (`Policy.kt`).
- [x] **2.6** Spray budgets, gateway rule and transfer order (`Routing.kt`).
- [x] **2.7** Delivery state enum (`DeliveryState.kt`).
- [x] **2.8** Scratch JVM checks: 17 pass. Checks are not committed to the repository.

## Phase 3: Native BLE transport (Android)

- [x] **3.1** Transport interface, link state, availability types (`PeerTransport.kt`).
- [x] **3.2** Runtime capability detection, permissions by SDK version (`BleCapabilities.kt`).
- [x] **3.3** One-at-a-time GATT operation queue (`GattOperationQueue.kt`).
- [x] **3.4** GATT server with four characteristics, advertising with service UUID only, filtered scanning (`NativeBleTransport.kt`).
- [x] **3.5** GATT client connection, MTU request, service discovery, CCC enable, HELLO handshake.
- [x] **3.6** Duplicate-link resolution, handshake timeout, link limit, reconnect cooldown.
- [x] **3.7** Inbound verification and kind-per-characteristic filter.
- [x] **3.8** Transport manager (`TransportManager.kt`) and status screen (`DiagnosticsScreen.kt`) that show real state only.
- [x] **3.8a** Single-device BLE initialization on a physical phone: capability snapshot, GATT server, scanner and advertiser all initialized (logged). GATT client not exercised (no peer). *Validated for initialization only.*
- [x] **3.9** Two-phone BLE connection and HELLO (realme Note 50 and itel A669L). *Validated, both directions.* Evidence: `docs/validation/2026-11-14-realme-note50-itel-a669l-pair/` and `…-message-transfer/`. Session IDs match on both ends.
- [x] **3.9a** MTU fallback. Missing MTU callback no longer stalls the link. Continues at ATT MTU 23. *Validated by simulation* (realme as client, `requestMtu` skipped). The natural missing-callback case happened once before the fix and did not recur.
- [x] **3.10** MESSAGE transfer over the established link, both directions, with validation, reverse-direction notification and developer receipt. *Validated, transport level.* Small (21 bytes) and large (900 bytes, fragmented) messages in both roles. Persistence not included. Evidence: `docs/validation/2026-11-14-realme-note50-itel-a669l-message-transfer/`.
- [ ] **3.11** Fix the open ghost server-side `in:` link timeouts seen on both phones. Investigate whether closing them tears down the shared connection.
- [ ] **3.12** Frame size: the 247-byte cap is verified only for this pair. Test more sizes and devices before making a claim about maximum payload.
- [ ] **3.11** Nearby Connections as optional transport. Deferred. The PoC in `android-poc/` is reference only.
- [ ] **3.12** Local Wi-Fi/LAN transport. Deferred.

## Phase 4: Offline SOS persistence (next)

- [x] **4.1** Room entities aligned with the protocol: immutable `EmergencyMessageEntity`, per-copy `CopyStateEntity`. `PeerReceipt` is deferred to the ACK phase, when peers exist. Compiles.
- [x] **4.2** `ReportRepository.createReport` validates with `MessagePolicy.validate` and writes both tables in one Room transaction.
- [x] **4.3** SOS creation screen: category, priority, description (1 to 1000 bytes), optional location behind an explicit switch and a runtime permission. *Validated on device:* SOS save, location permission prompt. A location fix attached to a report is not yet validated (no fix was available).
- [x] **4.4** Incident history and detail screens reading from Room. *Validated on device.*
- [x] **4.5** Cancel action on the phone. Cancelled reports are marked and not forwarded (forwarding does not exist yet). *Validated on device.*
- [x] **4.6** Persistence across `am force-stop` and relaunch. *Validated on device* (pid changed, report still listed). Reboot persistence not tested.
- [ ] **4.7** Expiry cleanup of a forwarding queue.
- [ ] **4.9** Diagnostics screen now re-measures capabilities on resume (fixes a stale `Bluetooth turned on: no` after Bluetooth was enabled). Compiles. Forwarding queue does not exist yet. Expired reports show as `Expired` in the UI only.
- [ ] **4.8** Known UI bug: tapping the "Include my location" text does not toggle the switch. Only the switch control does.
- [ ] **4.10** Incoming MESSAGE persistence: write validated bodies to Room in one transaction, then send `ACK STORED` (protocol `ACK`, not the developer receipt). Not started. The developer test does not touch Room.

## Phase 5: Multi-hop routing (after Phase 4)

- [ ] **5.1** ACK and NACK handling; ACK sent only after commit.
- [ ] **5.2** INVENTORY exchange on ESTABLISHED links.
- [ ] **5.3** Offer loop using `Routing.transferOrder`, with budgets applied only after ACK.
- [ ] **5.4** Retry policy: 3 attempts, 10 s timeout, 2 s and 4 s backoff.
- [ ] **5.5** Duplicate handling with `DUPLICATE_STORED`.
- [ ] **5.6** Delivery state updates (`RECEIVED_BY_PEER`, `FORWARDED`, `RECEIVED_BY_GATEWAY`).
- [ ] **5.7** Three-phone test A to B to C. *Not validated.*

## Phase 6: Local emergency dashboard

- [ ] **6.1** Responder-facing view of stored reports (local gateway role).
- [ ] **6.2** Only `ACKNOWLEDGED_BY_RESPONDER` is shown as responder action. No other status implies rescue.

## Phase 7: Background relay (after Phase 5)

- [ ] **7.1** User-controlled relay mode with a foreground service and visible notification.
- [ ] **7.2** Evaluate PendingIntent scanning and CompanionDeviceManager on hardware.
- [ ] **7.3** Restart after process death, without claiming an unbroken link.
- [ ] **7.4** OS restriction and permission-denial states shown in the UI.

## Phase 8: iOS (design done; build blocked)

- [x] **8.1** iOS interoperability design (`docs/IOS_INTEROPERABILITY.md`).
- [ ] **8.2** Swift protocol core, byte-identical with the Kotlin one for test vectors.
- [ ] **8.3** CoreBluetooth transport.
- [ ] **8.4** Build in Xcode. *Blocked: needs macOS and Xcode.*
- [ ] **8.5** iPhone to iPhone and Android to iPhone tests. *Blocked: needs a physical iPhone.*

## Phase 9: Validation

- [ ] **9.1** Physical matrix: realme Note 50, SEGO Note 70, Samsung Galaxy A21s. Record capabilities, HELLO results and link states.
- [ ] **9.2** Record evidence under `docs/validation/` with date, device model, OS version and step results.
- [ ] **9.3** Update the status tables in `docs/AFTERNET_PROTOCOL.md` section 14 and `docs/NETWORKING_ARCHITECTURE.md` section 6 only after the evidence exists.
