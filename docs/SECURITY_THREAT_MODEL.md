# AFTERNET Lightweight Threat Model & Trust Boundaries

**Version:** 1.0  
**Date:** 2026-11-19  
**Scope:** Protocol v1, Android application (offline SOS + native BLE GATT), planned multi-hop routing, and planned local emergency gateway.

This document states honest, verifiable security properties. AFTERNET must never claim cryptographic guarantees (end-to-end encryption, digital signatures, or encrypted storage) that are not implemented and validated in code.

---

## 1. Trust Boundaries

```text
[Origin Device]  ---(BLE GATT / plaintext v1)--->  [Relay Peer(s)]  ---(BLE or Local LAN)--->  [Local Gateway]  --->  [Authorized Responder]
  (Room SQLite)                                      (Room SQLite)                              (FastAPI/SQLite)         (Human Verification)
```

| Boundary | What is trusted | What is NOT trusted |
|---|---|---|
| **Origin Device** | Local user input, local Room transaction atomicity, random per-install UUID (`deviceId`). | OS cloud backup (excluded via `backup_rules.xml` & `data_extraction_rules.xml`), external networks. |
| **BLE Air Interface / Relay Peer** | SHA-256 envelope digest detects accidental bit corruption. `MessagePolicy` enforces schema, bounds, TTL, clock skew, and immutable-digest conflict checks. | Peer honesty, sender identity authenticity, confidentiality against passive BLE eavesdroppers, peer inventory accuracy. |
| **Local Emergency Gateway (planned)** | Local LAN ingestion persistence and explicit `RECEIVED_BY_GATEWAY` state separation. | Internet connectivity (not assumed), automatic proof that incoming reports are genuine without responder review. |
| **Authorized Responder (planned)** | Human/authorized confirmation setting `ACKNOWLEDGED_BY_RESPONDER`. | Peer `ACK STORED` or gateway receipt (never equated with rescue dispatch). |

---

## 2. Threat Analysis & Current Mitigations

| Threat | Risk | Current v1 Mitigation (Verified in Code) | Residual Risk / Future Decision |
|---|---|---|---|
| **False emergency submissions** | Malicious or accidental fake SOS wastes responder effort. | Confirmation step on SOS creation, debounce against double-taps, local cancel option. Responders treat v1 reports as unverified. | No sender identity verification in v1. Future: optional Ed25519 device signing + responder triage workflow. |
| **Spoofed messages / impersonation** | Attacker crafts valid JSON with another `originDeviceId`. | None cryptographically. `SHA-256` checks **integrity only**, NOT authenticity. | Separate ADR needed for key generation, Android Keystore signing, and trust-on-first-use or responder CA. |
| **Duplicate reports** | Re-sent reports fill storage or distort incident counts. | Primary key on `messageId` in Room; `immutableDigest` comparison returns `DUPLICATE_STORED` without duplicating rows or resetting budgets. | Validated on physical pairs (realme-SEGO, realme-Samsung, realme-itel). |
| **Modified payloads (ID collision / tampering)** | Peer alters text/location while reusing an existing `messageId`. | `MessagePolicy.immutableDigest()` detects altered immutable fields and rejects with `NACK CONFLICTING_DUPLICATE`; original row is never overwritten. | Protected once original is held; first-arriving tampered copy before original arrives requires future signatures. |
| **Unauthorized peers** | Arbitrary nearby BLE device connects to AFTERNET GATT server. | Frame-kind-per-characteristic filtering, strict UTF-8 JSON decoding, `MessagePolicy.validate()` before Room write. | Open peer participation is intentional for opportunistic disaster relay; future link bonding/group keys evaluated in ADR 0001 Option D. |
| **Replay attempts** | Old SOS replayed days later. | `expiresAtMs <= nowMs` rejected with `NACK EXPIRED`; TTL capped at 72 h; `createdAtMs` clock skew capped at +10 min. | Within active TTL window, duplicates are deduplicated by `messageId`. |
| **Location privacy** | Coordinates leaked passively or without consent. | Location is OFF by default per report, never required to save SOS, never placed in BLE advertisements (service UUID only). | Coordinates inside a consented SOS travel in plaintext JSON over BLE GATT in v1; future link encryption (bonding) or gateway-bound encryption is separate work. |
| **Passive BLE tracking** | Observer tracks a phone by advertising identity. | Advertisements contain only the fixed AFTERNET 128-bit service UUID; random OS BLE address rotation preserved (ADR 0001). | Permanent `deviceId` is only disclosed inside GATT HELLO after connection. |
| **Device loss / physical access** | Someone with physical access reads local SQLite reports. | Reports and `deviceId` excluded from OS cloud backup and device transfer (`backup_rules.xml`, `data_extraction_rules.xml`). | **Local SQLite is NOT encrypted at rest in v1.** Explicitly disclosed in Settings & Privacy UI. Future: SQLCipher / Android Keystore evaluation. |
| **Database corruption / partial commit** | Crash mid-write causes orphaned state or false ACK. | Atomic `database.withTransaction` inserting `emergency_messages` + `copy_state` together; `ACK STORED` sent strictly after commit returns. Additive migrations only. | Injected post-insert rollback failure verified on realme-itel and automated Room tests. |
| **Malicious forwarding / flooding / DoS** | Flood of large or rapid messages exhausts storage or radio. | Max body 16 KB, max content 1000 UTF-8 bytes, max hops 16 (default 8), max replication 32 (default 16), binary-spray bounded budgets, `OutgoingConnectionPolicy` backoff, 10 s reassembly timeout, max 3 outgoing links. | Per-peer ingestion rate limiting and total local storage quota cap are planned for Milestone 4 (routing engine). |
| **Sensitive data in logs** | Emergency descriptions or coordinates leaked to logcat. | Production handlers log `messageId` and truncated `peerId` only; release builds disable developer fault/test panels (`BuildConfig.DEBUG`). | Ongoing lint/review check to keep emergency `content` and coordinates out of `Log.*` statements. |

---

## 3. Mandatory Honest Disclosures (UI & Documentation)

1. SHA-256 verifies message integrity against transfer corruption; it does **not** prove sender identity.
2. Local emergency records are stored in standard SQLite (unencrypted at rest in v1) and excluded from OS cloud backups.
3. BLE peer transfers carry plaintext JSON in v1; only share location when you choose to attach it to a specific report.
4. Peer storage (`Stored by nearby peer`) and gateway receipt (`Received by gateway`) do **not** confirm emergency dispatch or rescue.
