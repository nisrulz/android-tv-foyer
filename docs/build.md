# Build from source

```bash
cd app
./build.sh
```

That writes `app/foyer.apk`. There is no Gradle project.

## What you need

- JDK 17 or newer.
- Kotlin 2.x (`kotlinc`).
- Android SDK build-tools 36 or newer. `build.sh` picks the newest installed.
- A platform jar, `platforms/android-36/android.jar` or newer. `build.sh` picks the newest installed.
- `zip`, and a debug keystore at `~/.android/debug.keystore`.

The script finds the SDK at `~/Library/Android/sdk` on macOS and `~/Android/Sdk` on Linux. Set `ANDROID_SDK` for another path.

The build prints the `kotlinc`, `aapt2` and `android.jar` versions it used. For a reproducible build, pin them:

```bash
KOTLINC=/path/to/kotlinc \
BUILD_TOOLS="$HOME/Library/Android/sdk/build-tools/36.0.0" \
ANDROID_JAR="$HOME/Library/Android/sdk/platforms/android-36/android.jar" \
./build.sh
```

Signing uses `~/.android/debug.keystore` with password `android` by default. For a release key:

```bash
KEYSTORE=/path/to/release.jks KS_PASS=... KEY_PASS=... ./build.sh
```

The app targets Android 16 (API 36) and runs on Android 7 (API 24) and up.

## Ubuntu

```bash
sudo apt install -y openjdk-17-jdk unzip zip adb
sudo snap install kotlin --classic
```

Install the SDK packages:

```bash
sdkmanager "build-tools;36.0.0" "platforms;android-36"
```

No keystore yet? Create one:

```bash
keytool -genkey -v -keystore ~/.android/debug.keystore \
  -storepass android -keypass android -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Android Debug,O=Android,C=US"
```

`build.sh` runs `aapt2 compile` for `res/drawable`, then `aapt2 link`, `kotlinc`, R8, `zipalign` and `apksigner`. R8 shrinks the Kotlin standard library, so the APK stays near 70 KB.

## Install the build

```bash
adb install -r foyer.apk
```

Or let the script build and install in one step:

```bash
scripts/install.sh <serial> --build
```
