# ADR 0001: Duplicate suppression and advertisement tokens

Status: Proposed. Not implemented. The advertisement format does not change until this decision is accepted and the trade-offs are reviewed.

Date: 2026-11-16

## Context

Bluetooth LE addresses rotate. The same AFTERNET device appears under several addresses over time. Before a HELLO exchange, a device cannot tell that two addresses belong to the same peer. On 2026-11-16 this caused repeated connections to one device: about eight links in fifteen minutes between two phones (see `docs/validation/2026-11-16-realme-note50-samsung-a21s-interop/README.md`, observation 1).

Current mitigation, implemented and tested on the JVM: `OutgoingConnectionPolicy` (per-address cooldown, exponential backoff after duplicates and failed handshakes, reset on ESTABLISHED). See `docs/ADDRESS_ROTATION_AND_IDENTITY.md`. Physical validation of the mitigation is pending.

The question is whether a value carried in the advertisement could let a scanner skip a known peer before connecting.

## Constraints

- Legacy advertisements carry 31 bytes. The Android stack adds a 3-byte flags field. The 128-bit AFTERNET service UUID uses 18 bytes. Service data with a 32-bit UUID costs 6 bytes of overhead, so a token can carry at most 4 bytes.
- Older devices and older AFTERNET builds must keep working. Unknown advertisement fields are ignored by standard BLE stacks, so an added field does not break them.
- A permanent AFTERNET device ID must never appear in a public advertisement.

## Options

### Option A: no advertisement token (current)

Duplicate suppression uses only the backoff policy and HELLO-based identity resolution.

- Collision probability: not applicable.
- Device linkability: none added by the advertisement. Bluetooth addresses still rotate as before.
- Replay and spoofing: none added.
- Payload budget: no change.
- Energy: no change.
- Address rotation: the policy bounds attempts, but cannot skip a known peer before its HELLO. Simulation: 7 attempts in 30 minutes versus about 90 with cooldown alone (JVM test, not a device measurement).
- Backward compatibility: complete.
- Weakness: a peer that rotates often still causes a few extra connection attempts per backoff window.

### Option B: short-lived random encounter token

Each advertising epoch (for example 15 minutes), a device chooses a fresh random 4-byte value and advertises it. Scanners compare it with recently seen tokens from peers they already hold a link with, and skip a duplicate connection when one matches.

The token is random and carries no information about the device ID.

- Collision probability: with 2^32 values, two devices in range pick the same value in one epoch with probability about 1/4.3 billion. With ten devices in range, the birthday bound is roughly 10 x 9 / (2 x 2^32), about 1 in 100 million per epoch. A collision means one attempt is skipped; the next epoch or the next advertisement resolves it.
- Device linkability: an observer who records the tokens of one device for an epoch can link that device across the epoch, but not across epochs, since each epoch's value is fresh random data. Linkability is limited to the epoch length.
- Replay and spoofing: a passive observer can replay a recorded token to make a scanner skip a real peer. The effect is only one skipped attempt, and the peer is still reachable through its next advertisement or after the backoff expires. The token is never trusted for identity. HELLO remains authoritative.
- Payload budget: fits exactly in 31 bytes with a 32-bit service-data UUID (3 + 18 + 10 = 31). No room is left for anything else in the same advertisement.
- Energy: 4 extra bytes in an advertisement the device already sends. No extra packets. Negligible change in radio cost.
- Address rotation: the token is independent of the Bluetooth address, so it works across address changes within an epoch.
- Backward compatibility: old AFTERNET builds do not read the token and behave as Option A. Legacy scanners ignore the field.
- Weakness: a scanner only recognises a peer it has already linked with in the same epoch. It cannot skip peers it has never met. It does not help first contact.

### Option C: derived token from device identity (rejected)

Token = first 4 bytes of HMAC(device ID, epoch). Scanners who know a device ID can recognise its token in any epoch.

- Linkability: anyone who has completed HELLO with a device can link all its advertisements across epochs. The token becomes a stable identifier for those parties.
- Spoofing: no authentication. Any party can compute the token for a device ID it has seen.
- Rejected because it creates a stable trackable identifier, which the project rules forbid in advertisements.

### Option D: authenticated pairing key (deferred)

A key agreed in an authenticated handshake would let a token prove membership of a group without exposing the device ID.

- Requires a key-agreement protocol that does not yet exist, and a trust model for emergency use.
- Deferred to a later milestone. Not needed for the current release.

### Option E: connection-side collision handling only (current, plus refinement)

Keep HELLO-based identity resolution. Keep one link per device ID, chosen by the lower device ID on both ends. Close the loser without calling `cancelConnection` on a link that is kept.

- No advertisement change. No privacy change.
- This is already implemented. It resolves duplicates after they happen, but does not prevent the attempt.

## Comparison

| Criterion | A: none | B: random encounter token | C: derived token | D: pairing key | E: connection-side only |
|---|---|---|---|---|---|
| Stable tracking identifier | No | No | Yes (rejected) | No | No |
| Payload budget | Unchanged | Exactly 31 bytes | Exactly 31 bytes | Larger than 31 bytes; needs scan response or extended advertising | Unchanged |
| Collision effect | None | One skipped attempt | One skipped attempt | Not applicable | Not applicable |
| Replay or spoofing risk | None added | Skips one attempt | Forgeable by anyone who knows the ID | Authenticated, if implemented correctly | None added |
| Energy | Unchanged | Negligible | Negligible | Higher if extended advertising | Unchanged |
| Address rotation | Handled by policy | Handled | Handled | Handled | Handled after HELLO |
| Backward compatibility | Full | Full (unknown field ignored) | Full | Breaks legacy scanners unless scan response is used | Full |
| Implementation cost | Done | Medium | Low (not recommended) | High | Done |

## Decision

Keep Option A and Option E (already implemented). Defer Option B until the following have been reviewed:

1. Privacy review: confirm that linkability within one epoch is acceptable for an emergency network where peers that have connected can already observe each other.
2. Device measurement: count how many extra connection attempts Option A produces on real hardware over one hour with three or more devices. If the count is low, Option B is not needed.
3. Hardware test plan: a token change must be tested on every device that has passed interoperability validation (Realme Note 50, itel A50C, SEGO Note 70, Samsung Galaxy A21s).

Do not implement Option C. Do not add a permanent AFTERNET device ID to any advertisement.

## Consequences

- The backoff policy is the active mitigation. Its physical validation is pending.
- Rotating-address churn is not declared solved. It is bounded in the JVM simulation only.
- Any future advertisement change requires a new ADR or an update to this one, and a protocol document update in `docs/AFTERNET_PROTOCOL.md`.
