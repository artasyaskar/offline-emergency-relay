# AFTERNET — Agent & Engineering Guide

## 1. Purpose

AFTERNET is an offline-first, peer-to-peer emergency communication and store-carry-forward networking system. Its primary goal is to help people create, persist, and opportunistically relay emergency SOS reports across participating devices over native Bluetooth Low Energy (BLE GATT) when mobile data and internet infrastructure are unavailable, and eventually deliver stored reports to an authorized local emergency gateway.

**Core principle:** *The emergency report must survive even when the network fails.* Creating and saving an SOS must never depend on internet access, a server, or a nearby peer.

## 2. Repository Structure

| Path | Responsibility |
|---|---|
| `protocol/` | Platform-independent pure Kotlin/JVM wire protocol (`:protocol`): constants, GATT UUIDs, framing/fragmentation/reassembly, SHA-256 envelopes, JSON codecs, validation, binary-spray routing policy, `OutgoingConnectionPolicy`, and JVM unit tests. No Android dependencies. |
| `android-app/` | Canonical Android Gradle root (`:app`, includes `:protocol`). Kotlin, Jetpack Compose, Material 3, Room (KSP), native Android BLE GATT client/server. |
| `docs/` | Normative specifications (`AFTERNET_PROTOCOL.md`, `NETWORKING_ARCHITECTURE.md`, `IOS_INTEROPERABILITY.md`, `ADDRESS_ROTATION_AND_IDENTITY.md`, `SECURITY_THREAT_MODEL.md`), ADRs (`docs/adr/`), and sanitized physical-device validation records (`docs/validation/`). |
| `.kiro/` | Authoritative Kiro project knowledge: steering (`steering/`), feature specifications (`specs/`), and Kiro hook (`hooks/protocol-tests-on-save.json`). Must stay synchronized with code and evidence. |
| `.agents/` | Antigravity-native project rules (`rules/`), reusable operational skills (`skills/`), and verified lifecycle hooks (`hooks.json`). |
| `scripts/` | Verified developer automation scripts (including `run-protocol-tests.ps1` and hook helpers). |
| `android-poc/` | Legacy two-phone Google Nearby Connections proof of concept. Reference only; not part of the canonical product build. |

## 3. Current Architecture

```text
Layer 3  Product UI & App State   Jetpack Compose (Material 3 + AFTERNET Design System), Room persistence,
                                  local SOS lifecycle, per-peer delivery tracking, relay controls
Layer 2  Protocol Core            protocol/ (pure Kotlin/JVM): Envelope, Frames, Messages, Policy, Routing
Layer 1  Transport Abstraction    PeerTransport, TransportManager, NativeBleTransport (GATT server + client,
                                  advertiser, scanner, HELLO handshake, OutgoingConnectionPolicy, heartbeat)
Layer 0  OS / Radio Platform      Android BLE APIs (minSdk 26, targetSdk 36), Room SQLite, LocationManager
```

- **Database:** Room (`AfternettDatabase`), single writer `ReportRepository`, atomic `withTransaction` commits, strictly additive migrations (`MIGRATION_1_2`, `MIGRATION_2_3`). Never use destructive migrations.
- **Transport:** Native Android BLE GATT only in the cross-platform path. Identity comes from `deviceId` in HELLO, never Bluetooth MAC addresses.
- **Messaging:** `IncomingMessageHandler` validates and commits to Room before sending `ACK STORED` / `DUPLICATE_STORED`. `OutgoingDelivery` tracks per-peer delivery state and session-scoped ACKs.

## 4. Authoritative Project Documents

Always inspect these before making architectural, protocol, or status claims:

1. `.kiro/specs/afternet/requirements.md`, `design.md`, and `tasks.md` (master specification and truthful status ledger).
2. `.kiro/specs/<feature>/` (focused domain specs: `android-application`, `ble-reliability`, `emergency-messaging`, `offline-routing`, `local-gateway`, `android-release`, `ios-interoperability`).
3. `.kiro/steering/product.md`, `tech.md`, `structure.md` (shared Kiro steering).
4. `docs/AFTERNET_PROTOCOL.md` (normative wire format and delivery state semantics).
5. `docs/NETWORKING_ARCHITECTURE.md` and `docs/adr/0001-advertisement-token.md` (transport layers, validation matrix, BLE advertisement privacy).
6. `docs/SECURITY_THREAT_MODEL.md` (trust boundaries and honest security disclosures).
7. `docs/validation/` (only valid basis for marking anything `PHYSICALLY_VALIDATED`).

## 5. Non-Negotiable Engineering Rules

- **Preserve working code:** Never rewrite the working native BLE transport, Room schema history, or protocol core from scratch.
- **No fabricated state:** Never invent nearby peers, fake incidents, fake coverage metrics, simulated maps with fabricated emergencies, or unverified test/build outputs.
- **Honest status semantics:** Peer storage (`STORED_BY_PEER` / `RECEIVED_BY_PEER`) and gateway receipt (`RECEIVED_BY_GATEWAY`) must never be presented as rescue confirmation. Only `ACKNOWLEDGED_BY_RESPONDER` represents authorized responder confirmation.
- **No manufacturer/model branches:** Device behavior must come strictly from runtime capability detection (`BleCapabilityDetector`) and protocol negotiation.
- **Debug vs. Release isolation:** Fault injection, test-report generators, and raw GATT developer diagnostics must only be exposed in debug builds (`BuildConfig.DEBUG`).
- **Source-control & secret hygiene:** Never commit keystores, passwords, `.env`, `local.properties`, `*.db`, `*.apk`, raw unredacted logs, device serials, or `updated_chatgpt_recommendations.txt`. Never rewrite history or push to remotes without explicit user approval.

## 6. Testing & Verification Standards

Keep verification tiers strictly separate in code, docs, and `.kiro/specs/`:

- `NOT_STARTED` / `IN_PROGRESS` / `BLOCKED` / `DEFERRED`
- `IMPLEMENTED` — code written and compiles (`:app:assembleDebug`).
- `AUTOMATED_TESTED` — verified by passing automated JVM, Room, or Compose UI tests (`:protocol:test`, `:app:testDebugUnitTest`).
- `PHYSICALLY_VALIDATED` — verified on real Android hardware with sanitized evidence recorded under `docs/validation/`.

Never label a software simulation or unit test as physical-device validation.

## 7. Synchronization Discipline

When requirements, protocol rules, schema, or milestone progress change:
1. Update the relevant `.kiro/specs/` requirement/design/task files with truthful status labels.
2. Update `docs/AFTERNET_PROTOCOL.md`, `docs/NETWORKING_ARCHITECTURE.md`, or an ADR if architecture or wire behavior changed.
3. Update `IMPLEMENTATION_STATUS.md` and `README.md` only with verified facts.
4. Keep `.agents/rules/` concise and update `.agents/skills/` only when repeatable procedures change.
