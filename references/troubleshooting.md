# Troubleshooting log

30 failures that really happened while building this on an Android TV. Each fix is proven.

## Index

| Look up | Entry |
| --- | --- |
| USB cable does not show the TV | 1 |
| `No route to host` on macOS | 2 |
| Device offline after reboot | 3 |
| `d8` crash on JDK 21 | 4 |
| HOME does not change | 5 |
| No file picker on the TV | 6 |
| Debloat loop stops after one package | 7 |
| QR does not decode | 8 |
| Wallpaper gone, hint visible | 9 (selection or photo read permission) |
| App labels clipped | 10 |
| Focused tile clipped by the row | 11 |
| Clock looks like a box | 12 |
| Top buttons look cut off | 13 |
| Slideshow closes by itself | 14 |
| Page shows old photos | 15 |
| "Not secure" on the phone | 16, 16b |
| Upload progress missing | 17 |
| Harness refuses `rm` | 18 |
| Slideshow over the QR screen | 19 |
| Landscape bars, portrait cropped | 20 |
| Uneven QR code sizes | 21 |
| Port not unique | 22 |
| Title identical on every TV | 23 |
| Previews small and soft | 24 |
| Laptop cannot scan the QR | 25 |
| Preview tiles had bars | 26 |
| Remote keys felt slow | 27 |
| App row does not learn | 28 |
| Page ignored light mode | 29 |
| Layout assumed one screen size | 30 |


## 1. `adb devices` stays empty with a USB cable

`ioreg -p IOUSB` showed the USB controllers but zero devices. A USB-A to USB-C cable was used.

Cause: the TV's USB-A socket is a host port and the laptop's USB-C port is a host too. Two hosts do not talk. TVs do not expose USB device mode.

Fix: enable network debugging and use `adb connect <ip>:5555`.

## 2. macOS: `failed to connect ... No route to host`, but `nc -z <ip> 5555` succeeds

Evidence from the same shell:

| Tool | Result |
| --- | --- |
| `nc -z <ip> 5555` (Apple binary) | success |
| `curl telnet://<ip>:5555` (Apple) | connects |
| `adb connect <ip>:5555` | `No route to host` |
| `python3 socket.connect` | `[Errno 65] No route to host` |

Cause: macOS Local Network privacy. The adb server inherits no Local Network permission when the agent's shell is not a child of a granted GUI app.

Fix A: System Settings -> Privacy & Security -> Local Network -> enable the terminal/IDE that hosts the agent, then restart it.
Fix B: `scripts/adbproxy.sh <ip> 6555`, then `adb connect 127.0.0.1:6555`. All commands need `-s 127.0.0.1:6555`. The proxy is one connection at a time; adb holds it for the transport lifetime.

## 3. Device disappears after reboot

The proxy-backed transport dies with the TV. Run `adb connect 127.0.0.1:6555` again. Keep the proxy process alive.

## 4. `d8` crashes with `NullPointerException: Cannot invoke "String.length()"`

Build-tools 34 with JDK 21. Switch to build-tools 36 (`d8` 8.10.x). No code change needed.

The Kotlin build uses R8 from the same `d8.jar`. R8 prints `malformed kotlin.Metadata` warnings when Kotlin is newer than R8. They are harmless: the app does not use reflection. A real failure stops the build.

## 5. `cmd package set-home-activity` prints Success but the home does not change

Android 9 vendor ROM ignores it (the resolver still returns `com.google.android.tvlauncher/.MainActivity`). Verify with:

```bash
cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

Fix: install and open the replacement first, then `pm uninstall --user 0 com.google.android.tvlauncher`, then `input keyevent 3`. Reversible with `cmd package install-existing`.

## 6. No system file picker on the TV

`ACTION_OPEN_DOCUMENT` resolves to `com.google.android.tv.frameworkpackagestubs/.Stubs$DocumentsStub`, which throws. The TV has no DocumentsUI.

Fix: the app ships its own HTTP upload page, reached by the QR code on the transfer screen.

## 7. Loop debloat stops after the first package

`while read ...; adb shell ...; done < list` - adb consumes stdin. Fix: every adb call inside the loop gets `< /dev/null`.

## 8. QR did not decode (Vision said "NO QR FOUND")

Root cause: data modules were placed before the format-information area was reserved. The stream shifted and the code was invalid.

Fix in `QrCode.encode`:

```kotlin
code.drawFunctionPatterns()
code.drawFormatBits()   // reserves the format area (dummy values)
code.drawData(codewords)
code.applyMask()
code.drawFormatBits()   // real values
```

Verification that caught it: render to PNG with `QrTest`, decode with `decode.swift` (Vision). A reference QR made with Python `qrcode` proved the decoder itself worked. A correct module matrix decodes; a visually plausible one may not.

Mask choice: a fixed mask 0 is legal and scans fine; penalty scoring is optional.

## 9. Wallpaper vanished, "add photos" hint visible

`PhotoPickerActivity` saved the selection on `onBackPressed`. Backing out without selecting stored an empty set, which meant "show nothing".

Fix: persist on every toggle instead of on Back, and drop the "Clear" button from the picker. "Select all" remains.

The picker was removed later. All photo management now happens on the phone page, so the class no longer exists.

On Android 13 and newer the hint means **READ_MEDIA_IMAGES** is missing. On older releases it means **READ_EXTERNAL_STORAGE** is missing. Grant it with:

```bash
adb shell pm grant app.github.nisrulz.foyer.tv android.permission.READ_MEDIA_IMAGES
# or, on Android 12 and older:
adb shell pm grant app.github.nisrulz.foyer.tv android.permission.READ_EXTERNAL_STORAGE
```

Or on the TV: Settings -> Apps -> Foyer -> Photos and media.

## 10. App labels clipped at the bottom

Cause: tile height smaller than `padding + icon + label margin + label`. The row also had bottom padding.

Fix: budget the heights (`rowHeight - dp(24)` for the card, `includeFontPadding(false)`) and re-check with a screenshot.

## 11. Highlighted tile clipped by the row edges

Cause: the focus animation scaled above the resting size inside a clipping parent.

Fix: `setClipChildren(false)` on the root, the `HorizontalScrollView`, the row and the bar. The card itself zooms by design: idle 0.86, focus 1.12, with `translationZ` on the focused card.

## 12. Clock card looked like a floating box

First attempt used a semi-transparent rounded rectangle. Second attempt used a radial blur mask, which left a hard rectangle at the right and bottom edges because the gradient radius exceeded the rect.

Fix: keep the blurred wallpaper patch but mask it with two linear alpha gradients (horizontal and vertical, both ending at alpha 0 at the edges). No card, no seam.

## 13. Top buttons looked cut off

Two causes seen: a dark circular backdrop that disappeared into dark photos, and 24 sp glyphs inside a 56 dp box with default padding.

Fix: no backdrop at all, zero padding, `includeFontPadding(false)`, 26 sp glyph in a 56 dp hit area, and a rounded-square accent highlight only on focus.

## 14. The auto slideshow "closed by itself"

Logcat showed `KEYCODE_BACK` from `deviceId=5`. `dumpsys input` identified device 5 as the vendor remote - the physical remote. Somebody pressed Back. Not a bug.

Before debugging, run:

```bash
adb shell 'dumpsys input | grep -n "Device" -A 3 | head -40'
adb shell 'logcat -d | grep interceptKeyTi | tail'
```

## 15. The phone page showed old photos

Serve with `Cache-Control: no-store` on HTML and JSON. A thumbnail URL carries the photo name and its last-modified time, so `/thumb` may keep an `ETag` and `max-age=86400`: a changed photo gets a new URL, and a preview survives a page reload. A hard refresh clears the rest.

## 16. "Not secure" warning on the phone

Unavoidable for a plain `http://` LAN address. Keep HTTP and explain it in the page copy: local address, photos never leave the home network.

### 16b. Self-made certificate was tried and reverted

A local CA was generated, served as `/ca.crt`, and a `PKCS#12` was loaded into an `SSLServerSocket` on 9443. The server side was correct: TLS 1.2, ECDHE-RSA-AES128-GCM-SHA256, chain valid against the CA, leaf SAN with the TV IP, `serverAuth` EKU, 10-year validity. `curl --cacert` returned 200 with no `-k`.

It still failed on a Pixel 7. After the CA was installed as a user certificate, Chrome loaded the page but kept `https` struck through in the address bar - the certificate error bypass state. Installing a CA by hand does not make Chrome for Android trust a page.

What did not help: re-issuing the leaf, adding SANs, `-legacy` PKCS#12, moving off port 8443 (`cast_shell` owns it).

What to do instead: serve HTTP and accept the grey "Not secure" badge. A real lock needs a public DNS name and a public CA.

Also note: `openssl s_client` from the agent shell fails with `No route to host` on this Mac while `curl` succeeds. That is the same Local Network privacy gate as adb. Use `curl -v --cacert` to inspect TLS instead.

## 17. Upload progress was missing

`fetch()` cannot report upload progress. Use `XMLHttpRequest` and listen to `xhr.upload.onprogress`; update a progress bar and a "photo 3 of 10 · 62%" line.

## 18. Harness shell refused `rm`

If the agent harness blocks `rm`, move artifacts instead (`mv file .trash/`). This affected cleanup scripts, not the TV.

## 19. The slideshow opened on top of the QR screen

`MainActivity` stays alive under `SendActivity`, and its idle runnable was still queued. When it fired it started `SlideshowActivity` over the code the user was reading.

Fix: `PhotoServer.holdSlideshow`, set in `SendActivity.onResume` and cleared in `onPause`. `scheduleIdle()` returns early, and the runnable re-checks the flag before it starts anything, because a timer armed before the flag was set still fires once.

## 20. Landscape photos left black bars, portrait photos were cropped

One `ScaleType` for every photo cannot work. `CENTER_CROP` cropped portraits, `FIT_CENTER` letterboxed landscapes.

Fix: choose per bitmap. Width >= height gets `CENTER_CROP`; anything else gets `FIT_CENTER`. Apply it to the wallpaper layers and to the slideshow layers. Black root background so the bars are truly black.

The corner blur needed the same rule. It maps the wallpaper corner through the fit transform, using the `max` scale for landscape and the `min` scale for portrait. A blur built from raw source pixels no longer lines up after that change.

## 21. Two panes on the QR screen had different code sizes

The codes were given 260 dp and 220 dp, with 10 dp and 8 dp padding, so they looked uneven.

Fix: one constant for both, one padding constant, and a fixed-height instruction block so the two panes line up. When the certificate flow was dropped, the second pane lost its purpose and the screen became one large code. The passphrase brought a second pane back; it holds text, not a second code, so there is still one code constant.

## 22. Port 8080 is not unique enough

8080 is the first port every router, NAS and dev server takes. Several TVs in one home would fight over it, and a bookmark would collide.

Fix: default to 8488. On first start the app binds 8488, saves it as `port` in `foyer.xml`, and reuses that value on every later boot. If 8488 is taken, it walks up to the next free port and saves that instead, so the address is stable from then on. Nothing in the UI hardcodes the port: the QR code reads `PhotoServer.localUrl(context)` and the address text drops its `?k=` part.

## 23. The page title was the same on every TV

`<title>TV Photos</title>` gives no clue which room the page belongs to.

Fix: build the title at runtime as `My <name> TV Photos`. The name is `Settings.Global.DEVICE_NAME` (for example "Living Room TV"), with `Build.MODEL` as the fallback. Strip a trailing " TV" so the result reads "My Living Room TV Photos", not "My Living Room TV TV Photos". Replace `__TITLE__` in the page and in `manifest.webmanifest`, and `__TV__` for the short home-screen name ("Living Room Photos").

## 24. Previews looked small and soft

The grid used 100 px columns and 320 px thumbnails, so tiles looked like icons.

Fix: column floor 136 px on a phone, 158 px at 820 px, 174 px at 1120 px. `/thumb` decodes at 400 px, JPEG 72, with an `ETag` and `max-age=86400`.

## 25. A laptop cannot scan the QR code

The QR screen only had the code, so a laptop user had nothing to type.

Fix: show the address in monospace orange (`#FFA24C`) on a soft orange pill, and the four-word passphrase in blue on the same pane. The address comes from `localUrl(context)` with the `?k=` part removed, so the two never disagree.

## 26. Preview tiles had black bars

`.ph img` used `object-fit: contain` inside a 1:1 box, so every landscape photo left bars above and below and the grid looked uneven.

Fix: `object-fit: cover`. The tile is always full, the crop is centered, and the accent ring plus check badge carry the selected state.

## 27. Remote key presses felt slow in the slideshow

Every photo change went through the 1.4 s crossfade, so a press of left or right looked like a stall.

Fix: split the two paths. `showPhoto(path, true)` swaps the layer instantly for a key press; `showPhoto(path, false)` keeps the fade for the timed advance and for the first photo. A `request` counter drops a decode that finishes after a newer one was asked for, and both layers cancel pending animations before the swap.

## 28. The app row should learn what the household uses

A fixed alphabetical row means the two or three apps people open every day sit behind a scroll.

Fix: count launches in `foyer.xml` as `u:<package/activity>`, increment on every tile click, and sort the row by count desc, then label. `tailRank()` pins the Play Store and then Settings to the end whatever their count. The list is rebuilt in `onResume`, so the order updates the moment the user comes back from an app.

To start the order from scratch, `pm clear app.github.nisrulz.foyer.tv` and re-grant the storage permissions.

## 29. The page ignored the phone's light mode

The page was dark only, which looks wrong next to a light-mode phone.

Fix: move every literal colour into a CSS variable, then add an `html[data-theme="light"]` block that overrides the variables plus `color-scheme`. A sun or moon button in the settings popup flips `data-theme`, saves the choice in `localStorage`, and updates the `theme-color` meta tag. With no saved choice, follow `prefers-color-scheme`.

## 30. The layout assumed one screen size

Fixed pixel values worked on the 720p test unit and broke elsewhere: the row ate a fifth of the screen, the clock was tiny on a 1080p panel, and the QR code could overflow a short panel.

Fix: derive sizes from `getResources().getDisplayMetrics()`. `scale = heightPx / 720`, clamped 0.8-2.0, multiplies the clock, date, hint, top buttons and their margins. `rowHeight` is 20% of the panel height with a `dp(72)` floor. The card is `(rowHeight - 8dp screen gap - 2 * 10dp row gap) / 1.12` tall, so the focused zoom always has room. The QR code is `min(300 dp, 55% of height, 38% of width)` inside the left pane. Nothing depends on the model or the brand.
