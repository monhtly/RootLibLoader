# RootLibLoader

A tiny one-screen Android app for a rooted Quest. Pick a game and a mod `.so`,
tap LOAD, and it injects the `.so` into the already-running game with root
(frida-inject) — the game APK is never touched, so its original signature and
multiplayer attestation stay intact.

## How it works

1. Launch the game yourself on the Quest.
2. Open RootLibLoader, pick the `.so` (file picker or a path).
3. Tap LOAD. The app copies the `.so`, `load-lib.js`, and `frida-inject` to
   `/data/local/tmp` as root, finds the game PID, and runs
   `frida-inject -p <PID> -s load-lib.js` as root.

## Build

Debug APK via GitHub Actions (`.github/workflows/android.yml`). The workflow
fetches frida-inject 17.28.0 android-arm64 from Frida's GitHub releases
(md5-checked) into `app/src/main/assets/` at build time — the app itself
never downloads anything, it works fully offline.

- Package: `com.sans.rootlibloader`
- minSdk 29, targetSdk 34, Kotlin, no libraries, no Compose.
