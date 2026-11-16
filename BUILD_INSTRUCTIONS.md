# AFTERNET Build Instructions

These steps were run on this Windows machine. Commands show the verified results.

## 1. Requirements

| Tool | Version used | Notes |
|---|---|---|
| JDK | Temurin 17 (17.0.21) | Install from https://adoptium.net. Set `JAVA_HOME`. |
| Android SDK | platform `android-36`, build-tools `36.0.0`, platform-tools | Install with `sdkmanager` or Android Studio. Set `ANDROID_HOME`. |
| Gradle | 8.11.1 | Not needed globally. The wrapper downloads it. |

Machine-specific paths (`sdk.dir`) belong in `local.properties`, which is git-ignored. `ANDROID_HOME` works without that file.

### PowerShell setup (example)

```powershell
$env:JAVA_HOME    = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot'
$env:ANDROID_HOME = "$env:USERPROFILE\Android\Sdk"
```

## 2. Debug APK (local)

```powershell
cd d:\offline-emergency-relay\android-app
.\gradlew.bat :app:assembleDebug --no-daemon
```

Result on this machine: `BUILD SUCCESSFUL`. Output:

```
android-app\app\build\outputs\apk\debug\app-debug.apk
```

The first build downloads Gradle and dependencies and takes several minutes. Later builds are faster.

## 3. Protocol module checks

`protocol/` compiles as part of the app build. The repository has no committed unit tests. The protocol checks used during development ran in a scratch Gradle project outside the repository.

## 4. Install on a phone

1. Enable Developer options and USB debugging on the phone.
2. Connect the phone by USB and accept the debugging prompt.
3. Run:

```powershell
adb devices
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

`adb` is in `%ANDROID_HOME%\platform-tools`. No phone was connected when this document was written, so installation has not been tested.

## 5. Cloud build (GitHub Actions)

The workflow `.github/workflows/build-apk.yml` runs on push to `main`, on pull requests and on manual dispatch. It sets up JDK 17 and the Android SDK, runs `./gradlew :app:assembleDebug`, and uploads `app-debug.apk` as the artifact `afternet-debug-apk`. The workflow has not been run on GitHub yet.

## 6. Troubleshooting

| Symptom | Fix |
|---|---|
| `JAVA_HOME is not set` | Set `JAVA_HOME` to a JDK 17 folder. |
| `SDK location not found` | Set `ANDROID_HOME`, or create `local.properties` with `sdk.dir=...`. |
| `Failed to find target with hash string 'android-36'` | Run `sdkmanager "platforms;android-36" "build-tools;36.0.0"`. |
| Licence not accepted | Run `sdkmanager --licenses` and accept each licence. |
| Daemon or memory errors | Lower `org.gradle.jvmargs` in `android-app/gradle.properties`. |

## 7. Build layout

```
android-app/                 Gradle root (settings, version catalog, wrapper)
  app/                       Android application module (namespace com.afternet)
  gradle/libs.versions.toml  Dependency versions
protocol/                    Pure Kotlin protocol module, included by android-app/settings.gradle.kts
android-poc/                 Old two-phone Nearby PoC. Separate project. Not built by this root.
```
