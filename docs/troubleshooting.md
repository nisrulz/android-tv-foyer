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

On Android 11 and newer, direct file access needs All files access:

```bash
adb shell appops set app.github.nisrulz.foyer.tv MANAGE_EXTERNAL_STORAGE allow
```

Then press Home. `scripts/verify.sh <serial>` checks it. On older Android, grant the storage permissions with `pm grant`.

## More fixes

[`references/troubleshooting.md`](../references/troubleshooting.md) lists 30 real failures with the fix for each.
