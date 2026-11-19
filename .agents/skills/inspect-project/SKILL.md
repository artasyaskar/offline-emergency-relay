---
name: inspect-project
description: >-
  Audits the AFTERNET repository state, Git working tree, Kiro specifications,
  protocol and Android modules, and physical validation records before planning
  or modifying code. Use at the start of a milestone or when verifying current
  implementation truth against documentation.
---

# Inspect AFTERNET Project

Use this runbook to establish verified ground truth before editing code or making claims about AFTERNET's status.

## Steps

1. **Check Git status and history** (never rewrite history or push):
   ```powershell
   git status -sb
   git log -n 10 --oneline
   ```
   Verify that no secrets, keystores, `*.db`, `*.apk`, or `updated_chatgpt_recommendations.txt` are staged or tracked.

2. **Read authoritative Kiro and project docs**:
   - `.kiro/specs/afternet/requirements.md`, `design.md`, and `tasks.md`
   - Relevant feature spec under `.kiro/specs/<feature>/`
   - `IMPLEMENTATION_STATUS.md` and `README.md`
   - `docs/AFTERNET_PROTOCOL.md`, `docs/NETWORKING_ARCHITECTURE.md`, and `docs/SECURITY_THREAT_MODEL.md`

3. **Verify code reality vs. docs**:
   - Protocol core: `protocol/src/main/kotlin/com/afternet/protocol/` and `protocol/src/test/kotlin/`
   - Android persistence: `android-app/app/src/main/java/com/afternet/storage/`
   - Android transport & messaging: `android-app/app/src/main/java/com/afternet/transport/` and `messaging/`
   - Android UI: `android-app/app/src/main/java/com/afternet/ui/`

4. **Check physical validation records** under `docs/validation/`:
   - Only treat a capability as `PHYSICALLY_VALIDATED` when a dated, sanitized validation folder exists for that exact behavior and device pair.

5. **Confirm toolchain readiness**:
   - JDK 17 (`JAVA_HOME`)
   - Android SDK (`ANDROID_HOME`, platform `android-36`, build-tools `36.0.0`)
   - Baseline protocol test run:
     ```powershell
     powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-protocol-tests.ps1
     ```
