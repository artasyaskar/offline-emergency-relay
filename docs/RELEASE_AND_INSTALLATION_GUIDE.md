# AFTERNET Release, Local Gateway & Sanitized Publication Guide

This guide covers:
1. Installing AFTERNET on an ordinary Android phone (no laptop, ADB, or USB debugging required).
2. Generating a signed, reproducible Android release APK with credentials kept strictly outside Git.
3. Running the internet-independent Local Emergency Gateway & Responder Dashboard on a laptop.
4. Safely preparing a sanitized public Git publication branch free of historical personal notes.

---

## 1. Installing AFTERNET on an Android Phone (Ordinary Users)

Ordinary users do **not** need Android Studio, ADB, USB debugging, or a development laptop.

1. Obtain the signed release APK file (`afternet-v0.3.0-beta-release.apk`) and verify its SHA-256 checksum if desired.
2. Transfer the APK to the Android phone (direct download, Bluetooth file share, USB storage, or offline local LAN share).
3. Tap the APK file in the phone's Files app.
4. If prompted by Android, enable **Install unknown apps** for your Files app, then tap **Install**.
5. Launch **AFTERNET**:
   - Creating and saving an SOS works immediately without internet, mobile data, or an account.
   - Bluetooth permissions are requested only when you open **Nearby & Relay** and start nearby discovery.
   - Location permission is strictly optional and requested only if you turn on **Include my location** on a specific SOS report.

> **Debug vs. Release APK Signing Certificate Note:** If a phone previously installed a `debug` APK (`app-debug.apk`), Android will reject an in-place upgrade to the signed release APK (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) because debug builds use the SDK debug certificate while release builds use your external keystore (`afternet-release.jks`). Preserve any needed test data or capture validation logs first before uninstalling a debug build, or install the signed release APK on a clean device. Once installed, all future releases signed with the same `afternet-release.jks` keystore update in-place cleanly without data loss.

> **Security disclosure (v1):** Local SQLite storage is currently unencrypted at rest (excluded from cloud backup), BLE transfers carry plaintext JSON, and SHA-256 verifies payload integrity rather than cryptographic sender signatures. Use synthetic test reports for demonstrations until encryption and signing are implemented.

---

## 2. Building a Signed Release APK (Maintainers)

Never place keystores or passwords inside this repository, and never paste passwords into chat or logs.

### Recommended 1-Command Workflow (`scripts/build-signed-release.ps1`)

This verified script keeps your keystore strictly outside Git (default `%USERPROFILE%\afternet-release-keys\afternet-release.jks`), launches `keytool` interactively if no keystore exists yet, reads passwords hidden via `Read-Host -AsSecureString`, clears credentials immediately after Gradle exits, builds the R8-minified signed release APK, runs `apksigner verify --verbose`, inspects `aapt2 dump badging`, and prints the final SHA-256 checksum:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File d:\offline-emergency-relay\scripts\build-signed-release.ps1
```

### Manual Steps (Reference)

#### Step A — Create a persistent release keystore outside the repository (once)

Keep this keystore backed up in two secure locations outside Git — all future AFTERNET APK updates must use the same signing identity and application ID (`com.afternet`).

```powershell
$keystoreDir = "$env:USERPROFILE\afternet-release-keys"
New-Item -ItemType Directory -Force -Path $keystoreDir | Out-Null

& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair `
  -v -keystore "$keystoreDir\afternet-release.jks" `
  -alias afternet-release `
  -keyalg RSA -keysize 2048 -validity 10000
```

### Step B — Build signed release APK using environment variables (Windows PowerShell)

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot'
$env:ANDROID_HOME = "$env:USERPROFILE\Android\Sdk"

$env:AFTERNET_KEYSTORE_PATH     = "$env:USERPROFILE\afternet-release-keys\afternet-release.jks"
$env:AFTERNET_KEY_ALIAS         = "afternet-release"
$env:AFTERNET_KEYSTORE_PASSWORD = (Read-Host "Keystore password" -AsSecureString | ConvertFrom-SecureString -AsPlainText)
$env:AFTERNET_KEY_PASSWORD      = (Read-Host "Key password" -AsSecureString | ConvertFrom-SecureString -AsPlainText)

Set-Location d:\offline-emergency-relay\android-app
.\gradlew.bat :protocol:test :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --no-daemon
```

Alternatively, place the 4 keys (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) in `android-app/keystore.properties` (already listed in `.gitignore`).

### Step C — Verify signature & compute SHA-256 checksum

```powershell
$apk = "d:\offline-emergency-relay\android-app\app\build\outputs\apk\release\app-release.apk"
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose $apk
Get-FileHash $apk -Algorithm SHA256
```

---

## 3. Running the Offline Local Emergency Gateway & Dashboard

The laptop gateway operates over an internet-independent local Wi-Fi router or mobile hotspot (no internet required).

### Build the offline React dashboard bundle (once, or after dashboard edits)

```powershell
Set-Location d:\offline-emergency-relay\gateway\dashboard
npm install
npm run build
```

### Start the FastAPI gateway server

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File d:\offline-emergency-relay\gateway\backend\run_gateway.ps1
```

Optional responder operator token (prompts securely with hidden input and keeps the token in process memory only — never stored in Git or command history):

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File d:\offline-emergency-relay\gateway\backend\run_gateway.ps1 -PromptResponderToken
```

1. **Offline LAN & Windows Firewall prerequisite:** Connect both the laptop and the Android phone to the same trusted isolated local Wi-Fi/hotspot (WAN/mobile data may remain OFF).
   - **NEVER change a shared university, hostel, or public Wi-Fi network to `Private`, and NEVER disable Windows Firewall.**
   - Only switch your **own dedicated trusted hotspot or offline router** to `Private` and allow inbound TCP `8765` on `Profile Private`:
   ```powershell
   # Run in Administrator PowerShell only for your own trusted isolated hotspot/router SSID:
   Set-NetConnectionProfile -Name "<Your-Trusted-Hotspot-SSID>" -NetworkCategory Private
   New-NetFirewallRule -DisplayName "AFTERNET Local Gateway (TCP 8765)" `
     -Direction Inbound `
     -Program "D:\offline-emergency-relay\gateway\backend\.venv\Scripts\python.exe" `
     -Protocol TCP -LocalPort 8765 -Profile Private -Action Allow
   ```
2. Open the printed dashboard URL on the laptop (`http://127.0.0.1:8765`). Remember `127.0.0.1` is loopback-only; Android phones must use the laptop's current printed private LAN IPv4 URL (`http://<current-laptop-private-ip>:8765`).
3. In AFTERNET on Android, open **Nearby & Relay** → **Local Emergency Gateway (Wi-Fi / LAN)**, enter `http://<current-laptop-private-ip>:8765`, tap **Test**, then tap **Sync Reports**.
4. Stored reports transfer to SQLite, appear immediately on the dashboard as `RECEIVED_BY_GATEWAY`, and update on the phone to **At local gateway**.
5. Only an explicit responder action on the dashboard transitions an incident to `ACKNOWLEDGED_BY_RESPONDER`.

---

## 4. Sanitized Public Git Publication Strategy

An early local commit (`84de8be` / before `501f426`) briefly tracked a personal working-notes file (`updated_chatgpt_recommendations.txt`), which was subsequently removed from tracking and added to `.gitignore`. To publish cleanly to a public GitHub repository **without** losing or rewriting the private local `main` history:

### Step 1 — Create an offline backup bundle outside the repo

```powershell
$backupDir = "$env:USERPROFILE\afternet-git-backups"
New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
git -C d:\offline-emergency-relay bundle create "$backupDir\afternet-private-main-backup.bundle" --all
```

### Step 2 — Audit the working tree before exporting

```powershell
git status --ignored -s
git ls-files | Select-String -Pattern 'keystore|\.jks|\.p12|\.env|\.db$|\.apk$|updated_chatgpt|continuous-'
```

Verify the second command produces **zero matches**.

### Step 3 — Create a clean orphan publication branch (preserves local `main` intact)

When ready and explicitly approved by the repository owner:

```powershell
git checkout --orphan public-release
git add -A
# Verify updated_chatgpt_recommendations.txt and all secrets/builds are absent:
git status --short
git commit -m "AFTERNET v0.3.0-beta: offline emergency SOS, native BLE GATT, multi-hop routing, and local gateway"
# Verify zero occurrences of personal notes anywhere in public-release history:
git log public-release --stat -- updated_chatgpt_recommendations.txt
```

Only after explicit user approval, push `public-release` to the public remote (e.g. `git push <public-remote> public-release:main`), leaving the private local `main` branch completely intact.
