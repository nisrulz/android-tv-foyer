![Banner](img/banner.webp)

# Foyer

**A calm, fast home screen for Android TV. Your photos, not their ads.**

Foyer replaces the stock Android TV launcher with a photo frame. Your family's slideshow is the wallpaper, the clock is quiet, and one short row holds the apps you really use. A page on your home Wi-Fi lets any phone add and pick photos.

No account. No cloud. No analytics. Nothing leaves your network. The photo page is locked to a four-word passphrase that only the TV shows.

## What you get

- **Photo wallpaper.** Landscape fills the screen, portraits sit in black bars. Never cropped, never rotated.
- **One short app row.** Sorted by what you open. Play Store and Settings stay at the end.
- **Slideshow.** The remote switches photos at once. It starts alone after the TV sits idle.
- **Photos from a phone.** Scan the QR on the TV, pick photos, watch the progress.
- **Your folders only.** Choose which TV photo folders the slideshow may read. Uploads stay in Foyer's private storage.
- **A fresh passphrase.** Choose New passphrase on the TV. The old link and any open page stop at once.
- **Debloat.** Removes vendor tracking and ads. Every removal has a rollback.
- **Tiny.** About 70 KB. Kotlin. No Gradle, no AndroidX, no background services.
- **One APK for every supported TV.** No native code, so ARM and x86 both run the same file.

## Screenshots

| Home screen | Transfer screen |
| --- | --- |
| ![The TV home screen with the clock and app strip](img/home.webp) | ![The QR screen that opens the phone page](img/transfer.webp) |

| Desktop Page | Slideshow timer |
| --- | --- |
| ![The web page for choosing photos](img/phone.webp) | ![The idle timer settings](img/settings.webp) |

| Phone: choose photos | Phone: slideshow timer |
| --- | --- |
| <img src="img/phone-home.webp" width="300" alt="The photo page on a phone"> | <img src="img/phone-timer.webp" width="300" alt="The slideshow timer on a phone"> |

The screenshots use a demo address (`192.168.1.50`). Your TV shows its own.

## What you need

- An Android TV with developer options: Android 7 or newer. Tested on Android 9.
- A computer with macOS or Linux and `adb`, on the same Wi-Fi as the TV.
- A phone, to send photos.

**One step needs your hands.** On the TV, turn on network debugging:

`Settings → About → tap Build number 7 times → Developer options → enable USB debugging and Network debugging`.

After setup, turn **Network debugging** off again. ADB over TCP is full device control. `scripts/lockdown.sh <serial>` does it for you.

Then leave the TV on and connected to the same Wi-Fi as your computer.

## Install with the agent

This repo is an agent skill. The agent does the work. It finds the TV on your Wi-Fi, so you do not need the address.

Netflix, Prime Video, YouTube, YouTube Music and the Play Store always stay. The agent lists your other apps and asks once which of them to keep. It shows the removal plan before it changes anything, then removes only what you agreed to. Next it installs Foyer, makes it the home screen, and proves it with a screenshot. Every removal goes into a rollback file, so you can undo it.

```bash
npx skills add nisrulz/android-tv-foyer
```

Then ask:

> Install Foyer on my Android TV. Ask me what to keep.

## Docs

- [Install by hand](docs/manual-install.md) — the shell path, one step at a time
- [Remove the bloat](docs/debloat.md) — the list, the rollback, the undo
- [Troubleshooting](docs/troubleshooting.md) — `doctor.sh`, the macOS proxy, the "Not secure" warning
- [Build from source](docs/build.md) — `app/build.sh` and the tools it needs

## License

Copyright 2026 Nishant Srivastava

Licensed under the Apache License, Version 2.0. See [LICENSE](LICENSE).
