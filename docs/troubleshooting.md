# Troubleshooting

One command names the failing layer:

```bash
scripts/doctor.sh <serial>
```

It checks host, transport, device, launcher and photo server. It prints the next command for each failure.

## macOS says "No route to host"

macOS blocks some tools from the local network. Use the bundled proxy:

```bash
scripts/adbproxy.sh <TV_IP>
adb connect 127.0.0.1:6555
```

On Linux this does not happen. If a connection fails, check that `ufw` or `firewalld` allows the subnet, then restart the server:

```bash
adb kill-server
adb start-server
adb connect <TV_IP>:5555
```

## The phone shows "Not secure"

Expected. The page is plain HTTP on your own LAN. A self-made certificate does not remove that warning in Chrome for Android.

## The launcher opens but has no wallpaper

Foyer needs read access to your photos. On Android 13 and newer:

```bash
adb shell pm grant app.github.nisrulz.foyer.tv android.permission.READ_MEDIA_IMAGES
```

On Android 12 and older:

```bash
adb shell pm grant app.github.nisrulz.foyer.tv android.permission.READ_EXTERNAL_STORAGE
```

Then press Home. `scripts/verify.sh <serial>` checks it. Or on the TV: Settings -> Apps -> Foyer -> Photos and media.

## Network debugging stays on

ADB over TCP is full device control, much more than the photo page. After setup, run:

```bash
scripts/lockdown.sh <serial>
```

Or turn off **Network debugging** on the TV. Use USB when you need to manage it again.

## More fixes

[`references/troubleshooting.md`](../references/troubleshooting.md) lists 30 real failures with the fix for each.
