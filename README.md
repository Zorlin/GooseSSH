# GooseSSH — modern replacement for JuiceSSH (MVP)

**Repository:** [github.com/Zorlin/GooseSSH](https://github.com/Zorlin/GooseSSH)

A modern Android replacement for the discontinued **JuiceSSH 3.2.2** SSH client.
It keeps the original address-book / identity / snippet / terminal mental model and rough
JuiceSSH layout/sizing (including the stock eight-column hacker keyboard grid), rebuilds
the visual surface with Kotlin + Jetpack Compose + Material 3, and uses actively maintained
ConnectBot libraries for SSH and terminal emulation.

See [`docs/original-ux-audit.md`](docs/original-ux-audit.md) for the reverse-engineered UX/UI audit
(REA inventory + decoded resources) and [`docs/replacement-roadmap.md`](docs/replacement-roadmap.md)
for the parity plan.

## What works now (MVP)

- **Home dashboard** — Quick Connect, frequently used connections, library shortcuts.
- **Address book** — stock JuiceSSH tab order and default (Port forwards / Connections / Identities, opening on Connections), groups, filter chips, edit/duplicate/delete, long-press a connection to edit it, and home-screen launcher shortcuts for connections and port forwards.
- **Connections** — nickname, SSH host, port, identity, groups, run-snippet-on-connect, backspace mode.
- **Identities** — username, password, private key paste/import/generate (Ed25519 with RSA fallback), passphrase, copyable public key.
- **SSH sessions** — `org.connectbot.sshlib:sshlib` 0.6.17 with modern crypto policy defaults, password + public-key + keyboard-interactive auth, known-host pinning with new/changed-host prompts, and interactive prompts.
- **Terminal** — ConnectBot `termlib` 0.5.1 (vendored with a two-anchor selection patch; libvterm via JNI), 9 original-style color schemes, 8 bundled Nerd Fonts, volume-key font size, copy/paste/transcripts/snippets, two-phase selection (drag to place the start anchor, then drag to place the end anchor with live preview and automatic range reversal), and the stock two-row extra-key strip (8-column grid with `/ | -` grouped in a 2-column span, sticky Ctrl/Alt, Fn page with F1–F12, arrows and keyboard toggle). Alternate-screen TUIs that enable mouse reporting (such as OpenCode, `vim`, and other mouse-aware TUIs) receive granular SGR mouse-wheel events with swipe-speed-sensitive fling; other alternate-screen pagers/TUIs receive PageUp/PageDown while primary-screen swipes keep local scrollback. Optional **Stats for nerds** applets live in the hostname ribbon: CPU/RAM/load/uptime/network sparklines and SSH latency are collected over a separate exec channel from Linux `/proc` with no remote install, expand on tap, colour by pressure, can be toggled per connection or from the session menu, and pause polling when backgrounded.
- **Snippets** — create/edit/delete and run from the terminal menu or automatically on connect.
- **Port forwards** — local, remote and dynamic SOCKS definitions stored per connection and started automatically when an enabled forward's connection opens; tapping a pinned port-forward shortcut enables it and opens its connection. (Toggle/status UI is basic; see roadmap.)
- **Security** — credentials encrypted at rest with AES-256-GCM using an Android Keystore key; unreadable secrets preserve their original ciphertext and state writes are atomic with ordered snapshots; known hosts are verified per host/port with algorithm-change mismatch detection; OSC 52 remote clipboard writes are opt-in per host and off by default, with a one-shot in-terminal “tried to set your clipboard” notice and Allow action on the first blocked attempt.
- **Settings** — app theme, terminal scheme/font/font-size, extra-key placement/visibility, bell vibration, Clear all known hosts, and a searchable Manage known hosts screen with long-press multi-select removal.

Everything is local/offline in the MVP; the dead CloudSync/TeamShare/EC2/Pro/plugin backends are intentionally not recreated.

## Build

Requirements: JDK 17+ (tested with OpenJDK 25), Android SDK platform **37.1** and build-tools **37.0.0**.

```bash
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Run on an emulator

The prepared AVD is `juicessh_test` (Android 37.0 default image, revision 6, x86_64).

```bash
export ANDROID_HOME=/home/wings/Android/Sdk
$ANDROID_HOME/emulator/emulator -avd juicessh_test -gpu swiftshader -memory 2048 -cores 2 &
$ANDROID_HOME/platform-tools/adb wait-for-device
$ANDROID_HOME/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
$ANDROID_HOME/platform-tools/adb shell am start -n com.goosessh.app/.MainActivity
```

If the emulator window is started on a headless server, add `-no-window`. The "suggested minimum
system RAM" warning compares *host* RAM against the emulator's 16 GiB recommendation; lowering the
AVD guest RAM does not change that number and the warning is harmless.

The prepared AVD has `hw.keyboard=yes`, so host keyboard typing works inside the emulator window.
The soft keyboard is also left enabled (`show_ime_with_hard_keyboard=1`) so fields can be typed
with either the host keyboard or by clicking the on-screen keys. To prefer host keyboard only:

```bash
adb shell settings put secure show_ime_with_hard_keyboard 0
```

> **Do not use `system-images;android-37.0;aosp_atd;x86_64` revision 1** for visual/interactive
> testing. That image has a SurfaceFlinger/graphics bug on API 37 that renders every app black.
> The `juicessh_test` AVD was recreated with the fixed `system-images;android-37.0;default;x86_64`
> revision 6 image (and SDK command-line tools 22) after verifying the fix.

For a local SSH test host from the Android emulator, run any SSH server on the host and connect to
`10.0.2.2:<port>` (the emulator's alias for the host loopback). The MVP was verified on the fixed
Android 37.0 emulator against a local Paramiko SSH server: host-key approval, password auth, shell
I/O, snippets, and an enabled local port forward listening on device `127.0.0.1:8080` were all
exercised through the UI. A rendered home-screen capture is in
[`docs/screenshots/emulator-home.png`](docs/screenshots/emulator-home.png).

## Project layout

```
app/src/main/java/com/goosessh/app/
  data/            models, encrypted JSON repository, Android Keystore cipher
  sessions/        background session manager + foreground-service notifications
  ssh/             TerminalSession: sshlib connection/auth/host-keys/port-forwards + termlib bridge
  ui/              AppRoot navigation, theme, shared components
  ui/screens/      Home, AddressBook, Connection/Identity/Snippet/PortForward/KnownHosts editors, Terminal, Settings
  ui/terminal/     terminal palettes and bundled font catalogue
termlib/                     vendored ConnectBot termlib with two-anchor selection patch
app/src/main/assets/fonts/   original JuiceSSH Nerd Font assets (see licenses in assets/licenses)
docs/              original UX audit, code notes, replacement roadmap
```

## Clone

```bash
git clone https://github.com/Zorlin/GooseSSH.git
cd GooseSSH
```

## AI usage

This project was developed with the assistance of an AI coding agent running in the
**OpenCode** harness, using **DeepSeek V4.1 Flash 1214** (`opencode-go` /
`deepseek-v4.1-flash`). The agent assisted with reverse-engineering/UX audits,
implementation, emulator and device verification, and documentation; the human
maintainer set the requirements and reviewed and approved the work.

## Licences

GooseSSH is licensed under the Apache License, Version 2.0. See [`LICENSE`](LICENSE).
Third-party components and bundled font licences are summarised in
[`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
