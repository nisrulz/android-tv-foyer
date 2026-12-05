# Install by hand

The agent path in the README does all of this. Use these commands when you want to see each step.

## Host systems

Foyer runs from macOS or Linux. Both need `adb` and `nc`:

```bash
# Ubuntu, Debian
sudo apt install adb netcat-openbsd

# Fedora
sudo dnf install android-tools nc

# Arch
sudo pacman -S android-tools openbsd-netcat

# macOS
brew install --cask android-platform-tools
```

On Linux, `adb connect <ip>:5555` works directly. The macOS proxy below is only for the macOS local-network gate.

## Compatibility

One APK covers every supported TV. It has no native code, so ARM, ARM64, x86 and x86_64 run the same file.

- Android 7 (API 24) and newer.
- Android TV and Google TV. Not Amazon Fire OS.
- A TV that allows adb over the network. Operator-locked boxes that block adb cannot be changed.

Need a different package id? Change `package` in every `.kt` file and in `AndroidManifest.xml`, then rebuild with `app/build.sh`.

## 1. Find the TV

```bash
scripts/find-tv.sh
```

It scans your Wi-Fi for adb and prints a serial such as `192.168.0.10:5555`.

If nothing shows up: network debugging is off, the Wi-Fi is a guest network, or adb listens on another subnet. See [troubleshooting](troubleshooting.md).

## 2. Install

```bash
scripts/install.sh <serial> --build
```

This builds the APK, installs it, grants photo read access, sets Foyer as the home screen and runs the checks.

After setup, turn Network debugging off. ADB over TCP is full device control:

```bash
scripts/lockdown.sh <serial>
```

## 3. Send photos

Open the transfer button on the TV. Scan the QR code. Or open `http://<tv-ip>:<port>` in a browser and type the four words shown on the TV. The QR link is `http://<tv-ip>:<port>/?k=<words>` on plain HTTP. The passphrase is the door key; a bare address shows only the unlock page.

In **Settings**, choose which TV photo folders the slideshow may read. Uploads stay in Foyer's private storage.

To replace the passphrase, select **New passphrase** on the TV and confirm. The old link and every open page stop working at once.
