# AFTERNET POC - Known Limitations

## Scope & Implementation

### What This POC Does NOT Include

1. **Message Persistence** (Room Database)
   - Messages exist only in memory while app is running
   - Messages are lost if app is closed
   - No offline message queueing across app restarts

2. **Multi-Hop Relay Logic**
   - No automatic message forwarding between multiple peers
   - Each connection is independent point-to-point only
   - Cannot relay messages through intermediate devices (Phone A → B → C)

3. **Protobuf Serialization**
   - Uses simple ASCII text protocol (HELLO:nonce, ACK:nonce)
   - No binary serialization or schema evolution

4. **Cryptographic Signatures**
   - No message signing or verification
   - No origin proof or integrity guarantees at protocol level
   - Authentication only between devices during connection setup

5. **Emergency Reporting UI**
   - No SOS creation or incident categorization
   - No priority levels or location capture
   - No message history display

6. **Gateway Integration**
   - No connection to laptop backend
   - No FastAPI or HTTP transmission
   - No dashboard display of incidents

7. **Cloud Synchronization**
   - Completely offline application
   - No cloud backup or internet-based message forwarding

---

## Hardware & OS Compatibility

### Minimum Requirements

- **Android SDK**: 26 (Android 8.0)
- **Target SDK**: 36 (Android 16)
- **Google Play Services**: 18.9.0 or later
- **RAM**: 2GB minimum
- **Storage**: 50MB free space for APK + data

### Devices NOT Tested

**This POC has NOT been tested on**:
- iOS devices
- Android TV or wearables
- Tablets (likely works, but untested)
- Custom ROMs or modified Android builds
- Devices without Google Play Services

### Known Device Compatibility Issues

**Potential problems** (not exhaustive):
- Devices without Bluetooth hardware: Discovery may fail
- Devices without Wi-Fi hardware: Nearby Connections may fall back to Bluetooth only
- Budget phones: May have limited Bluetooth/Wi-Fi capabilities
- Older phones (API <26): Not supported
- Devices without Google Play Services: Nearby Connections unavailable
- Devices in certain regions: Google Play Services may be unavailable

---

## Networking & Performance

### Latency Targets (Unverified)

The following latency targets are provisional and not yet validated on real devices:

- Discovery: Target <30 seconds
- Connection: Target <15 seconds
- Message transfer (HELLO): Target <10 seconds
- ACK transfer: Target <10 seconds

**Important**: These are aspirational targets based on Nearby Connections documentation. Actual performance depends on:
- Device hardware capabilities
- Bluetooth/Wi-Fi signal strength
- Radio interference from other devices
- Distance between phones
- Number of active Bluetooth connections nearby

### Range Limitations

- **Documented theoretical range**: ~100 meters (indoor/outdoor varies)
- **Realistic indoor range**: 10-50 meters (depending on obstacles)
- **Realistic outdoor range**: 50-200 meters (line of sight)
- **Walls, metal, and water**: Significantly reduce range

### Connection Limitations

- **Simultaneous connections**: Cluster strategy supports M-to-N, but actual limit depends on device firmware (typically 3-7 simultaneous connections)
- **Concurrent discoverers**: Multiple phones discovering same advertiser works, but connection order is sequential
- **Switching transports**: If device tries to use both Bluetooth and Wi-Fi simultaneously, system may not work as expected

---

## Authentication & Security

### Authentication Limitations

- **Visual code matching is user-dependent**: If users compare incorrectly or ignore codes, fake connections could be accepted
- **No device identity verification**: Any device can advertise as "AFTERNET"
- **No replay protection**: If attacker captures authentication flow, they could potentially replay it
- **Authentication codes are temporary**: Codes are generated per connection request; previous sessions cannot be replayed

### Security NOT Provided

- ❌ End-to-end encryption (messages sent in plain text)
- ❌ Message signing/verification (no proof of origin)
- ❌ Replay protection (no nonce or timestamp validation at transport level)
- ❌ Perfect forward secrecy (no key rotation)
- ❌ Mutual authentication (one-way trust based on visual codes)

---

## User Interface & UX

### UI Limitations

- **No dark mode toggle**: Theme selection happens at app compile time
- **Limited error messages**: Many errors just display generic error text
- **No real-time status updates**: UI may lag slightly behind actual state
- **No message history retention**: Previous HELLO/ACK exchanges not displayed in persistent history
- **No connection reconnection**: If connection drops, must manually retry discovery and connection

### Accessibility

**Not implemented**:
- Voiceover support
- High-contrast mode
- Text-to-speech for error messages
- Screen reader optimization

---

## Background Execution & Battery

### Background Execution

**Background behavior**:
- If app is swiped away or backgrounded, Nearby Connections advertising/discovery **will stop**
- No ForegroundService to maintain connectivity in background
- App must be in foreground and active to relay messages

### Battery Impact

- Bluetooth scanning: ~5-10% per hour (significant battery drain)
- Advertising: ~3-5% per hour (moderate battery drain)
- Message transfer: <1% per transfer (minimal)
- Long tests (>1 hour) may drain battery noticeably

**Recommendation**: Run tests with phones plugged in or near full charge.

---

## Testing & Validation Gaps

### What Has NOT Been Tested

- ❌ Three or more phones simultaneously
- ❌ Extended connection durations (>1 hour)
- ❌ Rapid connection/disconnection cycles
- ❌ Extreme distances or through multiple walls
- ❌ Devices with weak Bluetooth/Wi-Fi hardware
- ❌ Interference from other Bluetooth devices (headphones, speakers, smartwatches, etc.)
- ❌ Behavior during OS-level network state changes (WiFi off, Airplane mode, etc.)
- ❌ Application-level message validation or tampering scenarios
- ❌ Behavior on Android emulator (only real devices tested)

### What This POC Cannot Prove

- This POC cannot prove multi-hop relay will work (only two-device direct transfer)
- This POC cannot prove store-and-forward relay across app restarts
- This POC cannot prove reliability metrics or scalability to 5+ devices
- This POC cannot prove 100% message delivery rates
- This POC cannot prove performance under real-world disaster conditions (power outages, signal interference, etc.)

---

## Known Bugs & Issues

### Reported Issues

**None yet** (this is a fresh POC implementation).

If you discover issues, please report:
- Device model and Android version
- Exact steps to reproduce
- Error message or unexpected behavior
- Logcat output (adb logcat -d > logcat.txt)

---

## Future Work (Post-Hackathon)

### High Priority

- [ ] Room database integration for message persistence
- [ ] Multi-hop relay logic and store-and-forward
- [ ] Message replay protection and idempotent receipt
- [ ] Local Wi-Fi gateway integration (phone → laptop)

### Medium Priority

- [ ] React dashboard for incident display
- [ ] Protobuf serialization for proper message schema
- [ ] ECDSA signature-based message verification
- [ ] Advanced authentication (asymmetric key exchange)

### Low Priority

- [ ] LoRa or long-range radio support
- [ ] Cloud synchronization
- [ ] AI-powered incident clustering
- [ ] End-to-end encryption
- [ ] Dark mode and accessibility improvements

---

## Disclaimer

**This POC is for technical validation only and is NOT suitable for production use.**

- Do not rely on this application for actual emergency communication
- Do not deploy this in a real disaster scenario without extensive testing
- Do not claim this provides any guarantees of delivery, security, or reliability
- This is a research proof-of-concept, not a finished product

---

## Support & Questions

For questions or issues with this POC:
- Check TESTING_GUIDE.md for troubleshooting steps
- Review Logcat output for detailed error information
- Verify device meets minimum requirements
- Ensure all permissions are granted at runtime

---

**Version**: 0.1.0-poc
**Last Updated**: October 31, 2026
**Status**: Development / Proof-of-Concept
