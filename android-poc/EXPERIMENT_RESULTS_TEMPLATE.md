# AFTERNET POC Experiment Results

**Date**: ________________
**Location**: ________________
**Environment**: Indoor / Outdoor / Mixed
**Network Type**: WiFi (no internet) / Bluetooth only

---

## Device Information

### Phone A (Advertiser)

| Field | Value |
|-------|-------|
| Manufacturer | |
| Model | |
| Android Version | |
| API Level | |
| Google Play Services Version | |
| Nearby Connections Available | Yes / No |
| Bluetooth Hardware | Yes / No |
| Wi-Fi Hardware | Yes / No |

### Phone B (Discoverer)

| Field | Value |
|-------|-------|
| Manufacturer | |
| Model | |
| Android Version | |
| API Level | |
| Google Play Services Version | |
| Nearby Connections Available | Yes / No |
| Bluetooth Hardware | Yes / No |
| Wi-Fi Hardware | Yes / No |

---

## Pre-Test Verification

| Item | Status |
|------|--------|
| Both phones >80% battery | ✓ / ✗ |
| Bluetooth enabled on both | ✓ / ✗ |
| Wi-Fi enabled on both | ✓ / ✗ |
| Mobile data disabled | ✓ / ✗ |
| No internet connectivity verified | ✓ / ✗ |
| Permissions granted on both phones | ✓ / ✗ |
| APK installed on both phones | ✓ / ✗ |
| App launches without crash | ✓ / ✗ |

---

## Test Execution: Trial 1

### Phase: Advertising & Discovery

| Metric | Value | Unit | Pass/Fail |
|--------|-------|------|-----------|
| Advertising started on Phone A | Yes / No | - | ✓ / ✗ |
| Discovery started on Phone B | Yes / No | - | ✓ / ✗ |
| Discovery latency | _____ | seconds | ✓ / ✗ |
| Device discovered? | Yes / No | - | ✓ / ✗ |

### Phase: Connection & Authentication

| Metric | Value | Unit | Pass/Fail |
|--------|-------|------|-----------|
| Connection initiated | Yes / No | - | ✓ / ✗ |
| Auth codes displayed | Yes / No | - | ✓ / ✗ |
| Auth codes matched | Yes / No | - | ✓ / ✗ |
| Both users accepted | Yes / No | - | ✓ / ✗ |
| Connection established | Yes / No | - | ✓ / ✗ |
| Connection latency | _____ | seconds | ✓ / ✗ |

### Phase: HELLO/ACK Exchange

| Metric | Value | Unit | Pass/Fail |
|--------|-------|------|-----------|
| HELLO sent nonce | ____________ | string | - |
| HELLO received intact | Yes / No | - | ✓ / ✗ |
| HELLO nonce verified | Yes / No | - | ✓ / ✗ |
| HELLO transfer latency | _____ | milliseconds | - |
| ACK sent nonce | ____________ | string | - |
| ACK received intact | Yes / No | - | ✓ / ✗ |
| ACK nonce verified | Yes / No | - | ✓ / ✗ |
| ACK transfer latency | _____ | milliseconds | - |

### Phase: Summary

| Metric | Value |
|--------|-------|
| Total round-trip time | _____ ms |
| Errors encountered | None / [list] |
| Trial result | PASS / FAIL |
| Nonce mismatch | Yes / No |
| Connection dropped | Yes / No |

---

## Test Execution: Trial 2

[Repeat same table as Trial 1, or use summary if same format]

| Metric | Value |
|--------|-------|
| Discovery latency | _____ sec |
| Connection latency | _____ sec |
| HELLO received nonce | ____________ |
| HELLO transfer latency | _____ ms |
| ACK received nonce | ____________ |
| ACK transfer latency | _____ ms |
| Total round-trip | _____ ms |
| Trial result | PASS / FAIL |

---

## Test Execution: Trial 3

| Metric | Value |
|--------|-------|
| Discovery latency | _____ sec |
| Connection latency | _____ sec |
| HELLO transfer latency | _____ ms |
| ACK transfer latency | _____ ms |
| Total round-trip | _____ ms |
| Trial result | PASS / FAIL |

---

## Test Execution: Trial 4

| Metric | Value |
|--------|-------|
| Discovery latency | _____ sec |
| Connection latency | _____ sec |
| HELLO transfer latency | _____ ms |
| ACK transfer latency | _____ ms |
| Total round-trip | _____ ms |
| Trial result | PASS / FAIL |

---

## Test Execution: Trial 5

| Metric | Value |
|--------|-------|
| Discovery latency | _____ sec |
| Connection latency | _____ sec |
| HELLO transfer latency | _____ ms |
| ACK transfer latency | _____ ms |
| Total round-trip | _____ ms |
| Trial result | PASS / FAIL |

---

## Summary Statistics

| Statistic | Discovery (sec) | Connection (sec) | HELLO (ms) | ACK (ms) | Total (ms) |
|-----------|-----------------|------------------|------------|----------|-----------|
| Trial 1 | | | | | |
| Trial 2 | | | | | |
| Trial 3 | | | | | |
| Trial 4 | | | | | |
| Trial 5 | | | | | |
| **Average** | | | | | |
| **Min** | | | | | |
| **Max** | | | | | |

---

## Success Criteria Checklist

**Connection & Authentication**:
- [ ] Phone B discovered Phone A
- [ ] Authentication codes matched on both devices
- [ ] Both devices explicitly accepted connection
- [ ] Connection established successfully

**Message Exchange**:
- [ ] Phone A sent HELLO with random nonce
- [ ] Phone B received message without corruption
- [ ] Phone B verified nonce is non-empty
- [ ] Phone B sent ACK with matching nonce
- [ ] Phone A received ACK
- [ ] Phone A verified ACK nonce matches HELLO nonce

**Offline Verification**:
- [ ] No internet connectivity used (verified throughout test)
- [ ] Bluetooth/Wi-Fi radios remained enabled
- [ ] Both phones functioning without external network

**Overall Result**:
- [ ] At least 1 trial PASSED (all criteria met)
- [ ] No fabricated or estimated measurements
- [ ] Test repeatable without external dependencies
- [ ] All actual measurements recorded

---

## Observations & Issues

### Observations
- Notable behaviors, unexpected results, or interesting findings:

[Your observations here]

### Issues Encountered

| Issue | Cause | Resolution | Resolved? |
|-------|-------|-----------|-----------|
| | | | Yes / No |
| | | | Yes / No |
| | | | Yes / No |

---

## Error Logs

If any errors occurred, paste relevant Logcat output here:

```
[Logcat output]
```

---

## Conclusion

### Overall Assessment

**Test Result**: PASS / FAIL

**Confidence Level**: High / Medium / Low

**Ready for Next Milestone?**: Yes / No

### Next Steps

[Describe what should happen next based on results]

---

## Sign-Off

Experimenter Name: ________________________

Date: ________________________

Witnesses (optional): ________________________

---

## Attachments

- Screenshots: [attached/not attached]
- Full logcat dump: [file name: ________________]
- Video recording: [yes/no, file: ________________]
