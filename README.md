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
- **Hosts** — the all-in-one panel for saved hosts and how you interact with them, with Connections / Identities / Port forwards tabs, opening on Connections, groups, filter chips, edit/duplicate/delete, long-press a connection to edit it, and home-screen launcher shortcuts for connections and port forwards (pinned tiles refresh their label and custom icon when the host details change).
- **Connections** — nickname, SSH host, port, identity, groups, run-snippet-on-connect, backspace mode, per-connection custom icons (built-in infrastructure/device set, emoji, uploaded PNG/WebP/JPEG or single-colour SVG, colour tint), per-connection stats/OSC 52 preferences, and optional per-host biometric unlock (fingerprint/face required before connecting to production hosts and before disabling or editing a protected host, while home-lab hosts open and edit normally).
- **Identities** — username, password, private key paste/import/generate (Ed25519, RSA 2048/4096, ECDSA P-256), passphrase, copyable public key, and optional private-key protection shown by identity badges: **Standard** (default when protection is off; encrypted at rest with Android Keystore, no fingerprint prompt on use, copy/share and encrypted backups allowed), **Biometric protected** (wrap an existing or newly generated key with a biometric-bound Keystore key at any time; fingerprint/face required to use, copy/share blocked, full encrypted backup prompts for biometrics, 15-minute or until-closed unlock caching), and **Device bound** (hardware-backed Android Keystore key — StrongBox for ECDSA where available, TEE for RSA; signing happens inside secure hardware via sshlib AuthHandler, permanently non-exportable and excluded from encrypted backups). Protection is opted into with two side-by-side buttons explaining the tradeoff rather than a dropdown.
- **SSH sessions** — `org.connectbot.sshlib:sshlib` 0.6.17 with modern crypto policy defaults, password + public-key + keyboard-interactive auth, known-host pinning with new/changed-host prompts, and interactive prompts.
- **Terminal** — ConnectBot `termlib` 0.5.1 (vendored with local patches; libvterm via JNI), 9 original-style color schemes, 8 bundled Nerd Fonts, volume-key font size, configurable scrollback/right-Alt/bell mode, copy/paste/transcripts/snippets with `{{host}}`/`{{port}}`/`{{username}}`/`{{nickname}}`/`{{connection}}` variables, two-phase selection with live preview/reversal, and the stock two-row extra-key strip (8-column grid with `/ | -`, sticky Ctrl/Alt, Fn page, larger glyphs). Alternate-screen mouse-aware TUIs (OpenCode, `vim`, etc.) receive SGR mouse clicks, horizontal drags, and velocity-sensitive wheel fling; other alternate-screen pagers receive PageUp/PageDown, while primary-screen swipes keep local scrollback. Optional **Stats for nerds** applets live in the hostname ribbon: CPU/RAM/load/uptime/network sparklines and SSH latency collected over a separate SSH exec channel, expandable history, pressure colours, per-connection toggles, and background polling suspension.
- **Snippets** — create/edit/delete and run from the terminal menu or automatically on connect.
- **Port forwards** — local, remote and dynamic SOCKS definitions stored per connection and started when an enabled forward's connection opens; start/failure notices, open-in-browser for local forwards, and pinned port-forward shortcuts that enable the forward and open its bound connection.
- **Security** — credentials encrypted at rest with AES-256-GCM using an Android Keystore key; unreadable secrets preserve their original ciphertext and state writes are atomic with ordered snapshots; biometric-protected private keys wrap existing keys at any time, while device-bound keys generate non-exportable hardware keys for SSH signing and are excluded from backups; passphrase-encrypted full backup export/import (PBKDF2-HMAC-SHA256 + AES-256-GCM) prompts for biometrics when exporting protected keys and re-locks them on import; device-bound key material is never exported, but same-device alias pointers restore when the Keystore key still exists; known hosts verified per host/port with algorithm-change mismatch detection; optional biometric-only app lock and per-connection biometric gating (auto-lock timeout, strong-biometrics prompt, FLAG_SECURE); OSC 52 remote clipboard writes opt-in per host with a one-shot Allow notice.
- **Settings** — app theme, terminal scheme/font/font-size/scrollback/right-Alt/bell mode, extra-key placement/visibility, app lock and recents privacy, encrypted backup export/import, known-hosts management, and searchable multi-select known-host removal.
- **Home-screen widget** — resizable Glance widget for frequently used connections.
- **Plugins & command history** — compile-time capability-based plugin framework (`com.goosessh.app.plugins`) with persisted enable/disable, deterministic exception-isolated hooks, private OSC claims, terminal input observation, lifecycle events, terminal action buttons, settings sections and full-screen routes. Built-in **Command History** plugin (disabled by default) stores redacted, encrypted, app-private SQLite command history, supports fuzzy search/filter, tap-to-insert and long-press run, per-host opt-out, echo-verified capture (blanked secret input is discarded regardless of prompt text) plus `stty -echo`/`read -s` suppression, pause indicator, versioned JSON export/import with review, and reserves a signed agent-event verifier. See [`docs/plugins.md`](docs/plugins.md).

Everything is local/offline in the MVP; the dead CloudSync/TeamShare/EC2/Pro/plugin backends and legacy JuiceSSH database import are intentionally not recreated.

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
  ui/screens/      Home, AddressBook (Hosts panel), Connection/Identity/Snippet/PortForward/KnownHosts editors, Terminal, Settings
  plugins/         compile-time plugin API, host, Android environment, built-in history plugin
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
