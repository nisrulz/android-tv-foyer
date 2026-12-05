---
name: android-tv-foyer
description: Turns an Android TV into a fast, ad-free photo-frame launcher with a phone-managed slideshow, and debloats the TV on the way. Use when someone wants to replace a slow or ad-filled Android TV home screen (Xiaomi/Mi TV, TCL, Sony, Hisense, Philips, Android TV or Google TV), remove vendor bloat and tracking, show a family photo slideshow as the wallpaper, upload photos from a phone over Wi-Fi, or build a small kiosk-style home app without Gradle.
metadata:
  author: Nishant Srivastava
  last-updated: '2026-12-04'
  keywords:
  - android tv
  - google tv
  - debloat
  - custom launcher
  - photo frame
  - slideshow
  - adb over wifi
  - qr code
  - http file server
---

# Android TV Foyer

Foyer is a ~70 KB home screen replacement, written in Kotlin and built with `aapt2`/`kotlinc`/R8 only. It shows a photo slideshow as the wallpaper, a clock, one row of apps, and serves a phone page on the LAN for uploads. No Gradle, no AndroidX, no network calls off the LAN.

One APK covers every supported TV. It has no native code, so ARM and x86 run the same file. It starts at Android 7 (API 24).

## Use this when

- The TV home screen is slow, shows ads, or pushes recommendations.
- The household wants a photo frame instead of a menu.
- The TV must keep Netflix, Prime, YouTube and the Play Store.
- Photos are managed from a phone or laptop, with no account and no cloud.

## Do not use this when

- The TV has no developer options or cannot run adb (some operator-locked boxes).
- The TV runs Android 6 or older. The APK starts at Android 7 (API 24).
- The TV runs Amazon Fire OS. It is not Android TV, and this skill does not test it.
- The user only wants to hide one app: that is a settings change, not a launcher.
- The device is a phone or a tablet.

## Entry points

All scripts take a serial such as `192.168.0.10:5555`, or `127.0.0.1:6555` when the macOS proxy is in use. `TV=<serial>` works too.

| Task | Command |
| --- | --- |
| Find the TV on the LAN | `scripts/find-tv.sh` |
| Diagnose anything | `scripts/doctor.sh <serial>` |
| Classify installed packages | `scripts/inventory.sh <serial>` |
| Build, install, verify | `scripts/install.sh <serial> --build` |
| Re-check after a change | `scripts/verify.sh <serial>` |
| Remove packages, with rollback | `TV=<serial> scripts/debloat.sh list.txt --rollback rollback.txt` |
| Preview a removal list | `scripts/debloat.sh list.txt --dry-run` |
| Undo a debloat | `TV=<serial> scripts/restore.sh rollback.txt` |
| macOS adb workaround | `scripts/adbproxy.sh <TV_IP>` then `adb connect 127.0.0.1:6555` |

Every script stops at the first hard error and prints the next command. `doctor.sh` exits 0 only when all hard checks pass.

## Ground rules

1. Never remove a package the user did not approve.
2. Never remove the stock HOME before the replacement runs on screen.
3. Every removal goes into a rollback file at the moment it happens.
4. Prove the result with `verify.sh` and a screenshot, not by reasoning.
5. Change one thing, then verify. Two changes at once make the failure ambiguous.
6. Find the TV yourself. Ask for an address only when `find-tv.sh` fails.
7. Never ask about the usual apps. Netflix, Prime Video, YouTube, YouTube Music, the Play Store and Foyer itself always stay.

## Workflow

### 1. Find and connect

The TV side is the only manual step. On the TV: Settings -> About -> tap the build number seven times -> Developer options -> enable USB debugging **and** network debugging.

```bash
scripts/find-tv.sh              # scans the LAN, prints serials and models
adb devices -l                  # expect "device"
scripts/doctor.sh <serial>      # full host and device report
```

`find-tv.sh` also reports a TV that serves the photo page but has adb closed. If the scan finds nothing, check the Wi-Fi (guest networks isolate clients), then ask the user for the address. Android 11+ shows a wireless debugging port; use `adb pair` first.

USB will not work: TV USB-A is a host port and laptops are hosts too. Do not spend time on it.

### 2. Inspect, then ask

```bash
scripts/inventory.sh <serial>
```

It sorts every package into five groups:

- **Keep** - the usual apps and Foyer. Never ask, never remove.
- **Stock home** - the current launcher. Remove only after `verify.sh` passes.
- **Ask the user** - apps with no known name. This is the only list to discuss.
- **Known bloat** - names from `packages-to-remove.txt` or a telemetry pattern.
- **Core** - system and Google plumbing. Never touched.

Ask one question about the unknown list: "Do any of these need to stay?" Everything not named stays. Do not present a menu of four options and do not ask about streaming apps that are already on the keep list.

Raw checks, if a package needs a closer look:

```bash
adb -s <serial> shell pm list packages -f        # system vs data
adb -s <serial> shell pm list packages -3
adb -s <serial> shell ps -A -o RSS,NAME | sort -rn | head -15
adb -s <serial> shell wm size
adb -s <serial> shell wm density
adb -s <serial> shell getprop ro.build.version.sdk
```

Never remove: `android`, `com.android.systemui`, `com.android.tv.settings`, `com.android.providers.*`, `com.android.bluetooth`, the TV input framework, the vendor's core service, `gms`/`gsf`/`vending` if the Play Store is wanted, `com.google.android.apps.mediashell`, the keyboard, TTS, WebView. `debloat.sh` refuses these even if the list names them.

`debloat.sh` also refuses a package that is not installed, and stops before changing anything if the list contains a protected name.

### 3. Debloat

```bash
cp scripts/packages-to-remove.txt /tmp/list.txt   # delete the lines the user keeps
scripts/debloat.sh /tmp/list.txt --dry-run
TV=<serial> scripts/debloat.sh /tmp/list.txt --rollback rollback.txt
adb -s <serial> reboot
```

The list covers the common brands. Packages that are not installed are skipped, so one list serves every TV. Only the lines the user agreed to lose go in the final list. Show the `--dry-run` plan before the real run.

`pm uninstall --user 0` is reversible with `cmd package install-existing`. It frees storage and leaves the system image alone. "not installed for 0" means it was already gone.

### 4. Install

```bash
scripts/install.sh <serial> --build
```

That builds with `app/build.sh`, installs, grants photo read access (`READ_MEDIA_IMAGES` on Android 13+, `READ_EXTERNAL_STORAGE` below), sets HOME, and runs `verify.sh`. If HOME does not change, the script prints the reversible fix: `pm uninstall --user 0 <stock.launcher>`.

Requirements to build: JDK 17+, Kotlin 2.x, Android SDK build-tools 36 (34 crashes `d8` on JDK 21), a platform jar (android-37 and up), `zip`, and `~/.android/debug.keystore`. The SDK path defaults to `~/Library/Android/sdk` on macOS and `~/Android/Sdk` on Linux; set `ANDROID_SDK` for another path. The app targets Android 16 (API 36) and runs on Android 7 (API 24) and up.

### 5. Verify

```bash
scripts/verify.sh <serial>
adb -s <serial> exec-out screencap -p > home.png
```

Look at the screenshot. A passing `verify.sh` with a broken screen means the layout needs a change, not the plumbing.

### 6. Hand over

Open the transfer button on the TV. The left pane shows one large QR code. The right pane shows the LAN address in orange, the four-word passphrase in blue, short steps, and a **New passphrase** button. Scan the code, or open the address on a laptop and type the words.

## Failure routing

Run `scripts/doctor.sh <serial>` first. It names the failing layer. If the cause is not obvious, read the matching entry in `references/troubleshooting.md`.

| Symptom | First action |
| --- | --- |
| `adb devices` empty | `scripts/find-tv.sh`. Network debugging off, or the wrong subnet. |
| `No route to host`, but `nc` connects | macOS Local Network gate. `scripts/adbproxy.sh`, then `adb connect 127.0.0.1:6555`. |
| Device offline after reboot | `adb connect <serial>` again. The proxy must still run. |
| `d8` throws `NullPointerException` | build-tools 34. Use 36. |
| `set-home-activity` prints Success, home unchanged | Remove the stock launcher for user 0. Reverse with `install-existing`. |
| Launcher opens, no wallpaper | Photo read access missing (`READ_MEDIA_IMAGES` on Android 13+, `READ_EXTERNAL_STORAGE` below), or an empty selection. |
| QR will not scan | Format bits were not reserved before data placement. See entry 8. |
| Labels clipped in the app row | Row height below the text budget. Raise it, do not shrink the label. |
| App row cut at the edges on focus | Idle scale 0.86, focus 1.12, plus `clipChildren(false)` on every parent. |
| App card is blank or shows another app's art | The app has no TV banner. Check `ActivityInfo.loadBanner`; the icon card is the fallback. |
| Page shows stale photos | `Cache-Control: no-store` is set; force one refresh. |
| Phone shows "Not secure" | Expected on plain HTTP. Do not add a private CA; see entry 16b. |
| Slideshow opens over the QR screen | `PhotoServer.holdSlideshow` is not set. Entry 19. |
| Portrait photo cropped or rotated | Scale type must be chosen per bitmap. Entry 20. |
| Choppy remote keys in the slideshow | Key press must swap instantly; only the timed advance fades. Entry 27. |
| Page looks wrong on a laptop | Two-column layout starts at 820 px. Entry 24. |
| Server not reachable though the TV is online | Port collision or a dead server. `doctor.sh` probes 8488+ and prints the port. |

## Web contract

Every route needs the passphrase that the QR link carries (`?k=`), the `foyer_token`
cookie, or an `X-Foyer-Token` header. The login page, the page shell, and the
icons are public. `Host` must be one of the TV's own addresses, and a cross-site
`Origin` is refused. This blocks DNS rebinding and CSRF.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/` | Page from `app/assets/index.html` after unlock, with `__TITLE__`, `__CREDIT__`, `__URL__` filled, and the cookie set. Without the passphrase it serves `login.html` with `401` |
| POST | `/unlock` | Form field `pass`; a correct passphrase sets the cookie and redirects to `/?k=<words>` |
| GET | `/unlock?pass=` | Same check for the GET form; a bare `/unlock` redirects to `/` |
| GET | `/style.css` | Page styles (public) |
| GET | `/script.js` | Page code (public) |
| GET | `/photos.json` | `[{"name":"...","selected":true,"del":false,"v":1764...}]` |
| GET | `/thumb?name=&v=` | 400 px JPEG, `ETag`, cached for a day |
| GET | `/count` | Number of photos |
| GET | `/settings.json` | `{"idle_ms":60000,"debug":false,"folders":[{"name":"Pictures","on":true}]}` |
| GET | `/audit` | App-private audit log: uploads, deletes, folder changes, passphrase resets |
| GET | `/manifest.webmanifest` | Name and icons for "Add to Home screen" (public) |
| GET | `/icon-192.png`, `/icon-512.png`, `/apple-touch-icon.png` | Icons (public) |
| POST | `/upload?name=` | Raw body, max 30 MB; decoded and re-encoded as JPEG/PNG |
| POST | `/select?name=&on=0\|1` | Include or exclude |
| POST | `/delete?name=` | Delete an upload; other photos are refused |
| POST | `/idle?ms=` | Auto-slideshow timeout, `0` off |
| POST | `/debug?on=0\|1` | Debug logs, off by default |
| POST | `/folder?name=&on=0\|1` | Include or exclude a MediaStore folder |

Server facts worth keeping:

- Plain `ServerSocket`, four workers, at most 16 open sockets, one request per connection, 8 KB line limit.
- Port starts at 8488, then walks up if taken, and is saved in prefs as `port` so the address never moves.
- A four-word passphrase (about 36 bits) is created once and kept in prefs as `token`. It is shown in the QR link and on the transfer screen.
- New passphrase replaces `token` in prefs. Old links and old cookies fail on the next request.
- A wrong passphrase waits 250 ms before the reply, so a guess loop is slow.
- Debug logs are off by default. The page settings toggle writes `debug` in prefs. When it is on, `adb logcat -s Foyer` shows requests, unlock results and failed connections.
- Four launch counters per app in prefs sort the app row by use.
- Uploads: one at a time, max 500 files and 1 GB in the app-private Pictures folder, at least 256 MB left on the device. Uploads are decoded and re-encoded, so malformed files and metadata are dropped.
- MediaStore folders are scanned. The page settings can turn each folder on or off; the defaults are `Pictures`, `Camera` and `Slideshow`. No all-files permission is used.
- The audit log is capped at 64 KB and kept in app-private storage. It does not contain the passphrase.
- Network ADB is a bigger hole than the photo page. After setup, run `scripts/lockdown.sh <serial>` or turn off Network debugging on the TV.
- The page follows the system theme on a first visit, then remembers the choice in `localStorage`.

## Design rules that must not regress

Each one was a round of feedback. Change them only with a screenshot to prove the result.

1. **The wallpaper is the product.** One bottom row of 16:9 cards, horizontal scroll only, `max(20% of panel, dp(72))` tall, inset `dp(8)` from the screen sides, with `dp(10)` of air under the strip and above and below the resting cards. A trailing spacer of the same `dp(8)` keeps the last card whole when it zooms.
2. **The row learns.** Sort by launch count, then label. Play Store and Settings stay at the far end.
3. **Focus zooms.** Idle 0.86, focus 1.12. Size the resting card as `(rowHeight - edgeGap - 2 * rowGap) / 1.12`; otherwise the zoomed card is clipped at the top and bottom. Cards sit flush: a negative right margin of `width * 0.14` closes the idle gap, and the focused card takes `translationZ = 1` so it draws over its neighbours. No shadow, no corner radius.
4. **Art is the app's banner.** Load `android:banner` from the activity, then from the application. Crop it `CENTER_CROP` full bleed. Use the icon plus label card only when the app ships no banner.
5. **The clock has no card.** A blurred copy of the wallpaper corner, masked by two linear alpha gradients. No rectangle. Greeting by hour in title case, 12-hour time with a small `AM`/`PM` span, then the date.
6. **Top buttons sit on a dark disc.** A translucent circle (40% black) keeps the white vector readable on a bright photo. Focus fills that disc with the accent blue; the glyph stays white.
7. **Settings gets a tile.** After the stock launcher is gone, nothing else exposes the system settings app.
8. **Labels get room.** Fallback cards budget icon plus label plus padding, and set `includeFontPadding(false)`.
9. **Landscape fills, portrait is letterboxed.** `CENTER_CROP` versus `FIT_CENTER`, chosen per bitmap. Never rotate.
10. **The QR screen is two panes.** Code on the left, address and passphrase on the right. A laptop cannot scan, so the passphrase must be readable.
11. **The QR screen holds the idle timer.** `holdSlideshow` in `onResume`, cleared in `onPause`.
12. **Sizes come from the panel, not from a model.** `scale = heightPx / 720`, clamped 0.8-2.0.
13. **No `letterSpacing`, no emoji.** Mi TV firmware drops every word after the first when letter spacing is set, and never paints an emoji in a `TextView`. Use plain title case text.

## Files

| Path | What it is |
| --- | --- |
| `app/src/` | `MainActivity` (lifecycle, timers) plus `ui/` (`LauncherScreen`, `WallpaperView`, `ClockView`, `AppRowView`, `Ui`), `data/` (`AppCatalog`, `AppEntry`), `util/` (`Greeting`), and the existing `SlideshowActivity`, `SendActivity`, `PhotoServer`, `PhotoStore`, `QrCode`, `BootReceiver` |
| `app/res/drawable/` | Vector marks for the two top buttons: `ic_slideshow` (start the slideshow) and `ic_transfer` (the phone upload page) |
| `app/assets/` | Phone page, web manifest, icons |
| `app/build.sh` | `aapt2 compile` + `link` (res) -> `kotlinc` -> R8 -> `zipalign` -> `apksigner` |
| `app/foyer.apk` | Prebuilt, debug-signed, matches `src/` |
| `tools/QrTest.kt`, `QrDump.kt`, `decode.swift` | QR render, matrix dump, macOS Vision decode |
| `tools/clean_screenshots.py` | Crops the desktop chrome from README shots and swaps in the demo LAN address |
| `scripts/doctor.sh` | Environment and device report with exit code |
| `scripts/find-tv.sh` | Scan the LAN for adb (5555) and the Foyer server (8488) |
| `scripts/inventory.sh` | Sort packages into keep, home, bloat, core, unknown |
| `scripts/install.sh` | Build, install, grant, set home, verify |
| `scripts/verify.sh` | Pass/fail checks with the next command per failure |
| `scripts/lockdown.sh` | Turn off network ADB after setup |
| `scripts/debloat.sh`, `restore.sh` | Removal with rollback, and restore |
| `scripts/adbproxy.sh` | macOS Local Network workaround |
| `scripts/lib.sh` | Shared output, error and adb helpers |
| `references/troubleshooting.md` | 30 real failures with the fix |
| `references/worked-example.md` | One TV's inventory and the reason behind each choice |

## Package id

The shipped APK and the source use `app.github.nisrulz.foyer.tv`. For your own build, change `package` in every `.kt` file and in `AndroidManifest.xml`, then rebuild. Keep the id stable: prefs, the uninstall command and the certificate-free LAN URL all derive from it.
