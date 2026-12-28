# GooseSSH — replacement roadmap (JuiceSSH parity)

Goal: keep the useful JuiceSSH workflows, replace the dead 2019-era shell and dead cloud
services, and stay secure by default. The repository currently boots a working SSH MVP;
this document tracks what remains for full parity.

## Milestone 0 — Bootable modern MVP (done)

- [x] Kotlin 2.5 + Jetpack Compose + Material 3 app shell (edge-to-edge, dark/light/system).
- [x] Home dashboard: Quick Connect, frequently used, library entries.
- [x] Address book: Connections / Identities / Port forwards tabs, groups/filter chips,
      empty states, FABs, context menus.
- [x] Connection editor: nickname, host, port, identity, groups, run-on-connect snippet,
      backspace mode.
- [x] Identity editor: username, password, private key paste/file import/generate,
      passphrase, public-key copy; secrets AES-256-GCM encrypted with Android Keystore.
- [x] Quick Connect with optional save; saved quick connections create identity + connection.
- [x] Snippets CRUD + run-on-connect + terminal menu runner.
- [x] SSH via `sshlib` 0.6.17: password, public key, keyboard-interactive, modern crypto
      policy defaults, known-host pinning, host-key prompt (new/changed), disconnect watcher.
- [x] Terminal via `termlib` 0.5.1/libvterm: 9 color schemes, 8 bundled Nerd fonts, font size,
      sticky Ctrl/Alt + Fn page extra-key strip, copy/select-all/paste, bell vibration option.
- [x] Port forwards: CRUD; enabled forwards start when their connection session opens
      (local/dynamic/remote via sshlib); cleanup on disconnect.
- [x] Settings: theme, terminal scheme/font/size, extra-key layout, bell, clear known hosts.
- [x] Verified in API 37.0 x86_64 emulator (AOSP ATD) against a local SSH server.

## Milestone 1 — Robustness & daily-driver parity

- [x] **Foreground/background sessions**: keep SSH sessions alive when leaving the terminal
      (foreground service + notification actions + wake lock), multiple sessions/tabs.
- [ ] **Import/export**: app backup/export of connections/identities (passphrase-protected),
      legacy JuiceSSH database/CloudSync backup import. Research the Sonelli `gojuice` repo
      and old SQLCipher/OrmLite schema (`res/raw/ormlite_config.txt` in the original APK)
      before implementing.
- [ ] **App security lock**: PIN + biometric unlock, auto-lock timeout, lockout counter,
      hide terminal content in recents (`FLAG_SECURE` option).
- [ ] **Port-forward live UI**: per-session status, bind failures surfaced in terminal,
      start/stop while connected, open-in-browser action, device proxy helper.
- [ ] **Protocols**: Telnet (legitimate modern lib), local shell where allowed, Mosh
      (revisit Sonelli `mosh`/`android-bash` build scripts or compatible modern client).
- [ ] **Identity/key management**: RSA/ECDSA/Ed25519 key type choice, import from OpenSSH
      public/private pairs, encrypted-key passphrase prompt + remember-for-session,
      export public/private key with confirmation, known-hosts list with per-host delete.
- [ ] **Terminal polish**: URL click / hyperlink handling, terminal search, scrollback
      settings, custom extra-key layout editor, right-Alt behaviour (Meta vs Esc),
      dynamic terminal font switch during session, emulator-type selection
      (xterm-256color / xterm / linux / vt100).
- [x] **Launcher shortcuts**: pinned home-screen shortcuts for connections and port forwards.
- [ ] **Glance widget** (resizable frequently-used list).
- [ ] **Bell/notifications**: terminal bell modes (vibrate/notification/off) per original.

## Milestone 2 — Ecosystem equivalents

- [ ] **SFTP file browser** using `shlib.openSftp()` (browse, download, upload, rename,
      permissions, pause/cancel like original plugin service).
- [ ] **Sync/backup replacement**: optional user-directed encrypted file sync; evaluate
      WebDAV/S3 or local export rather than recreating the dead Sonelli cloud.
- [ ] **Share/team workflow replacement**: export/import encrypted connection-group bundles.
- [ ] **Plugin/extension story**: document intent API or JS/AIDL extension contract only if
      there is demand; do not recreate dead plugin store.
- [ ] **EC2/cloud inventory import**: optional AWS read-only import if still wanted.
- [ ] **Terminal transcript save/share** to Storage Access Framework.
- [ ] **Command snippets**: snippet variables/templating, quick-run from a dedicated terminal
      action, history-backed "save selected text as snippet".

## Milestone 3 — Quality, accessibility, release

- [x] Unit tests for secret preservation, atomic/ordered persistence, host-key policy,
      transcript trimming and handshake timeout pausing.
- [ ] Unit tests for port-forward mapping and snippet rendering; Compose UI tests for key flows.
- [ ] Instrumented tests on API 26/30/36/37 (phone + tablet).
- [ ] Accessibility: TalkBack labels, keyboard navigation, font scaling, contrast audit.
- [ ] Performance: terminal-heavy output benchmark, database/file persistence batching.
- [ ] Release hardening: R8 rules, signing config, dependency licence report, reproducible
      build notes.
- [ ] CI (GitHub Actions) for assemble + lint + tests.
- [ ] Replace encrypted JSON store with SQLCipher/Room if data volume or query needs grow;
      keep Android Keystore envelope encryption and migration-safe import.

## Known gaps / notes from the original audit

- Original app shipped minSdk 26/targetSdk 29; we target current SDKs.
- Original used libssh + OpenSSL, emulatorview (Jack Palevich), mosh-client, bash,
  telnet, FontAwesome glyph icons, Solarized palette, Nerd Fonts, and dead cloud endpoints.
- Original home hub had cards for Quick Connect, Frequently Used, Manage Connections &
  Identities, Settings, Help (FAQ URL), Plugins (Pro), CloudSync (Pro), TeamShare (Pro),
  Unlock Pro, and Bookclub (remote Sonelli API). Pro/CloudSync/TeamShare/Bookclub/Help URL
  are intentionally dropped from the MVP pending replacement decisions.
- Original address-book tabs included Port Forwards; our Port Forwards tab matches that.
- Original security lock used a numeric PIN with lockout; not yet rebuilt.
- Original Mosh/Telnet/Local connection types remain enum placeholders in the model.
