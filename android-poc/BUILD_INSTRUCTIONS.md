# AFTERNET POC - Build Instructions

## Prerequisites

- Android Studio (2023.1.0 or later)
- Android SDK Platform 36 (Android 16)
- Android SDK Platform 26 (Android 8.0) - for minSdk
- Gradle 8.0 or later
- Java 17 JDK

## Build Steps

### 1. Clone or Prepare the Repository

```bash
cd d:\offline-emergency-relay\android-poc
```

### 2. Build the APK

#### Debug APK (for testing):
```bash
./gradlew clean build
# Or on Windows:
gradlew.bat clean build
```

This will generate:
- `app/build/outputs/apk/debug/app-debug.apk`

#### Release APK (if signing configured):
```bash
./gradlew clean assembleRelease
```

### 3. Install on Physical Device

**Using ADB (Android Debug Bridge)**:

```bash
# Connect phone via USB and enable USB debugging
adb devices  # Verify phone is listed

# Install debug APK
adb install app/build/outputs/apk/debug/app-debug.apk

# Or install multiple devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**Using Android Studio**:
1. Open the project in Android Studio
2. Click "Run" (Shift + F10)
3. Select the target device
4. APK will build and install automatically

### 4. Verify Installation

```bash
# Check if app is installed
adb shell pm list packages | grep afternet

# Clear app data if needed (before reinstalling)
adb shell pm clear com.afternet.poc
```

## Build Output

**Location**: `android-poc/app/build/outputs/apk/debug/app-debug.apk`

**File Size**: ~5-8 MB (debug build with symbols)

**SHA256**: Run `certutil -hashfile app-debug.apk SHA256` on Windows

## Troubleshooting Build Issues

### Issue: "Could not find com.google.android.gms:play-services-nearby:18.9.0"

**Solution**: 
```bash
# Ensure you have Google Play Services in SDK Manager
# Tools > SDK Manager > SDK Tools > Google Play Services
# Or update build.gradle.kts dependency version
```

### Issue: "Gradle sync failed"

**Solution**:
```bash
# Clean gradle cache
./gradlew clean
# Rebuild
./gradlew build
```

### Issue: "Compilation error: cannot find symbol"

**Solution**:
- Ensure Kotlin plugin is installed (should be included with Android Studio)
- File > Invalidate Caches > Invalidate and Restart

## APK Signing (Optional, for Release)

### Generate Signing Key

```bash
keytool -genkey -v -keystore afternet-release.keystore -keyalg RSA -keysize 2048 -validity 365
```

### Configure Build with Signing

Edit `build.gradle.kts`:

```kotlin
signingConfigs {
    release {
        storeFile = file("path/to/afternet-release.keystore")
        storePassword = "your_store_password"
        keyAlias = "your_key_alias"
        keyPassword = "your_key_password"
    }
}

buildTypes {
    release {
        signingConfig = signingConfigs.getByName("release")
    }
}
```

### Build Signed Release

```bash
./gradlew assembleRelease
```

Output: `app/build/outputs/apk/release/app-release.apk`

## Gradle Properties

Optional: Create `gradle.properties` to speed up builds:

```properties
org.gradle.parallel=true
org.gradle.caching=true
org.gradle.jvmargs=-Xmx4096m
```

## Next Steps

After successful build and installation, proceed to **TESTING_GUIDE.md** for instructions on running the two-phone experiment.
