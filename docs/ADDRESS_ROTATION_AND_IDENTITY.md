# Rotating Bluetooth addresses and peer identity

Status: investigation and implemented mitigation. The advertisement-token option is documented, not implemented. Physical validation of the mitigation is pending.

## What was observed

On the 2026-11-16 Realme and Samsung runs, the Realme advertised under a new Bluetooth address every few minutes. The Samsung (outgoing ON) treated each new address as a new peer. Each new address led to a GATT connection, a HELLO exchange, identification of the same device ID, and then a duplicate close. Over about 15 minutes this produced roughly eight ESTABLISHED links to one device ID, with reconnects every one to two minutes (`docs/validation/2026-11-16-realme-note50-samsung-a21s-interop/README.md`, observation 1).

The cause: the outgoing guard compared Bluetooth addresses. A Bluetooth address cannot identify a peer before HELLO. The guard therefore allowed a fresh attempt for every new address, even though the peer was already connected.

## What is implemented now

1. `OutgoingConnectionPolicy` (`protocol/`, pure Kotlin, no Android types):
   - per-address cooldown of 20 s;
   - exponential backoff after each duplicate or failed outgoing handshake: 30 s, 60 s, 120 s, ... up to 10 min;
   - reset to zero when an outgoing link reaches ESTABLISHED.
2. `NativeBleTransport` uses this policy. An attempt is counted as a failure when an outgoing link closes before ESTABLISHED. Closures caused by this device stopping (`transport stopped`, `Bluetooth turned off`) are not penalised.
3. Scanner watchdog: if no scan result arrives for 5 minutes, the BLE scan is stopped and started again. This is a mitigation for the Realme scanner stall. The root cause is not known.

Automated result (`protocol` JVM tests, 9 passing): in a 30-minute simulation where the peer rotates its address every 15 seconds and every attempt is a duplicate, the policy makes 7 attempts (at 0, 30, 90, 210, 450, 930 and 1530 seconds). Cooldown alone would make about 90 attempts.

Limitations: the policy bounds the rate, but it does not know which address belongs to which peer. Until HELLO, a second physical connection to a rotated address can still be opened, and the existing HELLO-based duplicate resolution closes it.

## Why HELLO identity is the source of truth

The device ID in HELLO is the AFTERNET identity. Bluetooth addresses are not identities:

- Bluetooth LE random addresses (resolvable and non-resolvable private addresses) rotate by design.
- The same physical device has a different address on each advertising start, and the connection address can differ from the advertising address.
- The Android stack reported a server-side `connected` event for the same device at the same instant as its own client connection (seen on Realme, Samsung and SEGO). The guard ignores that second event and does not cancel the connection.

The rule in `NativeBleTransport` is: after HELLO, keep one link per device ID, chosen by the lower device ID on both ends. The other link is closed with reason `duplicate link to the same device`. No `cancelConnection` is called on a link that is kept.

## Option: rotating advertisement token (not implemented)

A device could put a short token in its advertisement. A scanner that already knows a peer's device ID could recognise that peer under a new address and skip the connection.

Legacy advertisement budget (31 bytes):

| Item | Bytes |
|---|---|
| Flags (added by the Android stack) | 3 |
| 128-bit AFTERNET service UUID | 18 |
| Remaining | 10 |

Service data with a 32-bit UUID costs 6 bytes of overhead, so 4 bytes of token fit. A 16-bit UUID would give 6 bytes, but no 16-bit identifier has been assigned to AFTERNET. Manufacturer data needs a Bluetooth SIG company identifier, which AFTERNET does not have.

Proposed token: first 4 bytes of HMAC-SHA256(key = peer device ID, message = 15-minute epoch). Recognition needs the peer's device ID, which is learned only through HELLO.

Privacy analysis:

- A passive observer who does not know a device ID cannot link its tokens across epochs. The tokens look random.
- Anyone who has completed HELLO with a device knows its device ID, and can link that device's tokens. The token adds no protection against a party that has already connected.
- The device ID itself never appears in advertisements.
- A 4-byte token gives 2^32 values. With many devices nearby, two devices can share a token by chance; a collision would only cause an extra connection attempt, which HELLO then resolves.

Decision needed before implementation: whether this trade-off (linkable by peers who have connected, unlinkable to passive observers) is acceptable for an emergency network. It also needs physical testing with the legacy devices already validated (Realme, itel, SEGO, Samsung). Until that decision is made, advertisements stay unchanged.

## Option: pairing key (not implemented)

A stronger design would derive the token from a key exchanged in an authenticated handshake. This needs a key-agreement protocol that does not yet exist. It is listed for later and is not part of the current release.

## Other investigations in this round

- Itel Bluetooth shutdowns: the cause is not known. The application handles an adapter-off event (links closed, GATT server closed, transport restarted when Bluetooth returns, if it was running). The logs examined in this round showed no AFTERNET crash. Bluetooth-stack logs were not analysed in depth.
- Realme scanner stall: the cause is not known. The watchdog above is a mitigation. Scanning on that device resumed only after a Bluetooth power-cycle.
