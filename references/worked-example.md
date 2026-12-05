# Worked example - one Android TV

## Target used

| Field | Value |
| --- | --- |
| Model | one 2019 Xiaomi Mi TV, `MiTV-AXSO0` |
| Product / device | `dangal` (vendor codename) |
| Android | 9 (API 28) |
| RAM | 1 GB (`MemTotal` 1014724 kB) |
| UI | 1280x720, density 1.0 |
| Platform | Amlogic/DroidLogic (`com.droidlogic.*`) |
| Wi-Fi MAC vendor | FN-LINK (common in TVs) |
| ADB | TCP 5555, enabled under Developer options |

## Package inventory after cleanup

116 packages before, 68 after. Remaining app-level packages:

```
com.aajtak.tv
com.amazon.amazonvideo.livingroom
com.amazon.music.tv
com.google.android.gms
com.google.android.gsf
com.google.android.katniss          # Google Assistant (kept)
com.google.android.speech.pumpkin
com.google.android.tvlauncher       # only if kept as fallback
com.google.android.youtube.tv
com.google.android.youtube.tvmusic
com.jio.media.stb.ondemand
com.netflix.ninja
com.sonyliv
com.xiaomitv.sonyliv
com.zeenews.tv
in.startv.hotstar
tv.airtel.xstream.tvapp
com.android.tv / .tv.settings / com.android.vending
com.droidlogic.* / mitv.service / com.xiaomi.mitv.res
app.github.nisrulz.foyer.tv                  # the launcher
```

Removed on this TV: all Xiaomi telemetry, PatchWall, Play Movies/Games, recommendations, setup wrappers, camera/gallery, print spooler, CTS shims, accessibility, wallpapers, one-time initializers.

## Interesting findings

- `com.graymatrix.did` is a device-ID / audience-measurement SDK installed under `/data/app`. It is a strong candidate in any Chinese TV.
- Mi TV ships both PatchWall (`com.mitv.tvhome.atv`, `/data/app`) and Google TV launcher. The Google one was the default HOME, yet PatchWall still ran in the background (~89 MB RSS). Removing PatchWall is safe once the replacement home exists.
- `com.xiaomi.android.TV.audio` is `/system/priv-app/AudioDebugTool/AudioDebugTool.apk` - a debug tool, safe to remove.
- `com.xiaomi.mitv.smartshare` and `com.xiaomi.wfdsinkhelperservice` are Miracast. Removing them keeps Google Cast (via `com.google.android.apps.mediashell`).
- Settings (`com.android.tv.settings/.MainSettings`) has no LEANBACK launcher activity. After removing the stock launcher, the user cannot open settings unless the new launcher adds a tile.
- There is **no DocumentsUI**. `ACTION_OPEN_DOCUMENT` and `ACTION_GET_CONTENT` both resolve to the framework stubs package, which throws at runtime.

## Launcher architecture

| Class | Role |
| --- | --- |
| `MainActivity` | HOME activity. Wallpaper slideshow, clock, usage-sorted app row, transfer menu, idle timer, HTTP server bootstrap |
| `SlideshowActivity` | Full-screen photo mode, D-pad left/right, Back exits |
| `SendActivity` | Two panes: a large QR code, plus short steps, the address, the passphrase, and a New passphrase button. Holds the idle timer while it is open |
| `PhotoServer` | Plain HTTP server on the saved port (default 8488): page, upload, select, delete, thumbnails, settings, folders, audit, page title |
| `PhotoStore` | MediaStore scan, folder and selection prefs, bitmap decode, audit log, idle prefs |
| `QrCode` | Self-contained QR encoder (byte mode, level L, versions 1-4) |
| `BootReceiver` | Starts the server and the home activity after boot |

Layout constants worth keeping:

- Sizes follow the panel: `scale = heightPx / 720` (clamped 0.8-2.0) for text and buttons, `rowHeight = max(20% of height, dp(72))`, card height `(rowHeight - 10dp - 2 * 10dp) / 1.12`, ratio 16:9, so the zoom never clips.
- Cards: full-bleed `android:banner` (`ActivityInfo.loadBanner`, then the application banner, `CENTER_CROP`), square corners, no shadow, idle scale 0.86, focus 1.12, negative right margin `width * 0.14` so idle cards sit flush.
- Fallback card: 8 dp padding, icon 50% of card height, label 12 sp, `includeFontPadding=false`.
- Clock: greeting 15 sp, time 62 sp light with the `AM`/`PM` span at 32%, date 16 sp, all with `setShadowLayer`. Never set `letterSpacing` on this firmware.
- Corner blur: 72% x 62% of the screen, built from a 1/18 downscale, then masked with two linear alpha gradients and tinted with two more.
- Top buttons: 56 dp vector glyph on a 40% black circle; focus fills the circle with accent blue, glyph stays white.
- Photo scale: `CENTER_CROP` when width >= height, `FIT_CENTER` otherwise. Same rule on the wallpaper and in the slideshow.
- Corner blur scale: the `max` scale for landscape photos, the `min` scale for portrait photos, mapped into the fit rectangle.
- QR screen: left pane with a 300 dp max code and a 10 dp white border; right pane with three instruction lines, the URL in orange, the four-word passphrase in blue, photo count, Back hint.

## Storage and prefs

```
app-private external Pictures/       uploads land here
MediaStore images in selected buckets  scanned for images

shared_prefs/foyer.xml
  photos      StringSet of content URIs or upload paths (absent = all photos)
  folders     StringSet of MediaStore bucket names (absent = Pictures, Camera, Slideshow)
  debug       boolean, off by default
  token       four-word passphrase
  configured  boolean
  idle_ms     long, default 60000, 0 = off
  port        int, HTTP port this TV serves on, written once (default 8488)
  u:<pkg/act> int, launches from the launcher; sorts the app row by use

files/audit.log  last 64 KB of uploads, deletes, folder changes and passphrase resets
```

The app is not debuggable, so `run-as` cannot read prefs. To reset behaviour without adb on the TV: `pm clear app.github.nisrulz.foyer.tv` then re-grant the photo permission.
