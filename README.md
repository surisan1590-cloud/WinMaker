# WinMaker

WinMaker adds an **Auto Games** screen to Winlator: add a PC game zip, and the app
extracts it, builds a container that fits your phone, installs the game
and lets you play it with one tap. If a game does not work after install,
**Container Search** looks up a better container setup for that game
online and applies it.

Based on [Winlator](https://github.com/brunodev85/winlator) v11.1.0 by
brunodev85, licensed under the **GNU Lesser General Public License v2.1**
(see `LICENSE` — copied from the Winlator project). This project only
adds new files under `overlay/` and twelve small patches under `patches/`;
all original Winlator code stays as it is, with its copyright notices
intact. Our additions are also under LGPL-2.1.

## What Auto Games does

- **Add Game (ZIP, RAR, 7z or folder)**: pick a PC game you own (or a
  free game). The app copies it, extracts it, and shows the setup file.
- **Auto container**: the app reads your phone (model, CPU cores, RAM,
  screen) and the game's own files (which graphics API it uses) and
  builds a container that fits both — wrapper, driver, resolution and
  Box64 preset are chosen by the app, and lowered automatically on
  weaker phones. If the game is in the online preset list
  (`game_presets.json` in this repo), that preset is used instead.
  DirectX 8 games (e.g. GTA Vice City) get WineD3D, because DXVK
  does not support DX8. Nothing is picked by hand.
- **Auto install**: tap the setup exe and it runs inside the new container.
  Finish the installer, come back to Auto Games, and the app finds the
  installed game exe for you.
- **Play**: every installed game is a shortcut on the Auto Games screen
  — tap it (or "▶ Start Game") and it launches straight into its
  container. Long-press a game to uninstall it (game files deleted,
  entry removed).
- **Container Search**: if a game does not work, this tries the next
  best profile by itself (preset first, then auto-detected, then the
  other profiles one by one) and updates the container. Tap it again
  for the next profile. Nobody picks settings by hand.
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
- Tested on a real Pixel 7 Pro (Auto Games first screen, zip add and
  install flow). In-app update over a 150 MB Drive link is unproven —
  Google serves a virus-scan warning page that the in-app downloader
  cannot tap through.

## How it is built

GitHub Actions (`.github/workflows/build.yml`): the runner clones
Winlator v11.1.0 recursively, applies the patches, copies the overlay
in, and builds the debug APK with JDK 17, Android SDK 34, NDK r24 and
CMake 3.22.1. The APK is uploaded as the `WinMaker-APK` artifact.

## Files

- `overlay/` — the new Auto Games code (Java, our own code).
- `patches/` — twelve small patches to upstream files (drawer menu,
  MainActivity entry, version bumps to 11.4-auto4, app name WinMaker,
  packaging pickFirst for the duplicate native libs, install permission
  + Downloads path for in-app update, Auto Games as first screen,
  folder picker, junrar dependency).
- `version.json` — the version the app's in-app update checks
  (`versionCode`, `versionName`, APK download link). Bump it when a
  new APK is published.
- `game_presets.json` — the online preset list the app's Container
  Search reads. Add entries to teach the app new games.
