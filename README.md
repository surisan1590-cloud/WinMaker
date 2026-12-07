# WinMaker

WinMaker adds an **Auto Games** screen to Winlator: add a PC game zip, and the app
extracts it, builds a container that fits your phone, installs the game
and lets you play it with one tap. If a game does not work after install,
**Container Search** looks up a better container setup for that game
online and applies it.

Based on [Winlator](https://github.com/brunodev85/winlator) v11.1.0 by
brunodev85, licensed under the **GNU Lesser General Public License v2.1**
(see `LICENSE` — copied from the Winlator project). This project only
adds new files under `overlay/` and seven small patches under `patches/`;
all original Winlator code stays as it is, with its copyright notices
intact. Our additions are also under LGPL-2.1.

## What Auto Games does

- **Add Game (ZIP file)**: pick a PC game exe zip you own (or a free game).
  The app copies it, extracts it, and shows the setup file.
- **Auto container**: the app reads your phone (model, CPU cores, RAM,
  screen) and picks a container setup that fits it. If the game is in the
  online preset list (`game_presets.json` in this repo), that preset is
  used instead.
- **Auto install**: tap the setup exe and it runs inside the new container.
  Finish the installer, come back to Auto Games, and the app finds the
  installed game exe for you.
- **Play**: one tap launches the game.
- **Container Search**: if a game does not work, this looks the game up
  online and updates the container (graphics wrapper, driver, screen
  size, Box64 preset). If no preset exists, pick the closest of four
  generic profiles.
- **In-app update**: when a new version is on the repo, the app shows
  "புது update வந்துள்ளது" — tap Update and it downloads the new APK
  into the Downloads folder and opens the install screen. Nothing
  installs by itself. An "Auto update check" switch (ON by default)
  and a "Check for update" button sit at the bottom of the Auto Games
  screen. No APK file has to be downloaded by hand.
- Works for **any** PC exe game you give it — it is not built for one
  named game.

## Honest limits

- Only games you legally own, or free games. This app never downloads
  paid games.
- Heavy new PC games will not run well on a phone. Older and lighter
  games run best.
- The installer itself is interactive (you tap Next inside it) — that
  part cannot be automated.
- Not yet tested on a real phone.

## How it is built

GitHub Actions (`.github/workflows/build.yml`): the runner clones
Winlator v11.1.0 recursively, applies the patches, copies the overlay
in, and builds the debug APK with JDK 17, Android SDK 34, NDK r24 and
CMake 3.22.1. The APK is uploaded as the `WinMaker-APK` artifact.

## Files

- `overlay/` — the new Auto Games code (Java, our own code).
- `patches/` — seven small patches to upstream files (drawer menu,
  MainActivity entry, version bump to 11.2-auto2, app name WinMaker,
  packaging pickFirst for the duplicate native libs, install permission
  + Downloads path for in-app update).
- `version.json` — the version the app's in-app update checks
  (`versionCode`, `versionName`, APK download link). Bump it when a
  new APK is published.
- `game_presets.json` — the online preset list the app's Container
  Search reads. Add entries to teach the app new games.
