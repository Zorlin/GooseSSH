# GooseSSH — replacement roadmap (JuiceSSH parity)

Goal: keep the useful JuiceSSH workflows, replace the dead 2019-era shell and dead cloud
services, and stay secure by default. The repository currently boots a working SSH MVP;
this document tracks what remains for full parity.

## Milestone 0 — Bootable modern MVP (done)

- [x] Kotlin 2.5 + Jetpack Compose + Material 3 app shell (edge-to-edge, dark/light/system).
- [x] Home dashboard: Quick Connect, frequently used, library entries.
- [x] Hosts panel (formerly Address book): Connections / Identities / Port forwards tabs, groups/filter chips,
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
- [x] **Export/import**: passphrase-encrypted full backup of connections, identities, snippets,
      port forwards, known hosts, settings and icons (PBKDF2-HMAC-SHA256 + AES-256-GCM);
      biometric-locked keys require unlock to export.
- Legacy JuiceSSH database/CloudSync import intentionally dropped — the old cloud is dead.
- [x] **App security lock**: biometric-only unlock via strong biometrics, auto-lock timeout,
      hide terminal content in recents (`FLAG_SECURE` option); no in-app PIN.
- [x] **Per-connection biometric unlock**: require a fresh fingerprint/face check when opening
      selected hosts (for example production) while other connections open normally; disabling
      or editing a protected host also requires biometric confirmation; persisted in local state
      and encrypted backups, with a lock indicator on connection cards.
- [ ] **Port-forward UX**: bind/start failure notices and open-in-browser done; per-session
      live status, start/stop while connected, device proxy helper still open.
- [x] **Terminal mouse input**: alternate-screen clicks, horizontal drags, velocity-sensitive
      wheel fling; PageUp/PageDown fallback; primary-screen local scrollback preserved.
- [x] **Custom connection icons**: built-in infra/network/device icon set, emoji, uploaded
      image or single-colour SVG, and colour tinting, persisted locally and in backups.
- [ ] **Protocols**: Telnet (legitimate modern lib), local shell where allowed, Mosh
      (revisit Sonelli `mosh`/`android-bash` build scripts or compatible modern client).
- [x] **Identity/key management**: RSA/ECDSA/Ed25519 key type choice, import from OpenSSH
      private key files, encrypted-key passphrase prompt, private-key copy/share with
      confirmation (blocked for protected keys), per-host known-host management, and per-key
      protection levels with identity-card badges: **Biometric protected** (lock an existing,
      imported, or generated key at any time with a hardware/biometric-bound Keystore wrapper,
      biometric prompt on use, backup export prompts biometrics and import re-locks with biometrics) and **Device bound**
      (non-exportable Android Keystore hardware key using StrongBox for ECDSA where available
      and TEE for RSA; SSH signing happens inside secure hardware via sshlib `AuthHandler`;
      key material excluded from backups, with same-device alias pointer restore after import).
- [ ] **Terminal polish**: URL click/hyperlink handling, scrollback settings, right-Alt
      behaviour, mouse input/clicks/drags/wheel/alternate-scroll, larger ribbon glyphs, bell
      modes done; terminal search, custom extra-key layout editor, dynamic terminal font
      switch during session, emulator-type selection still open.
- [x] **Launcher shortcuts**: pinned home-screen shortcuts for connections and port forwards,
      keeping pinned tile labels/custom icons in sync after connection edits.
- [x] **Glance widget** (resizable frequently-used list).
- [x] **Bell/notifications**: terminal bell modes (vibrate/notification/off) per original.

## Milestone 2 — Ecosystem equivalents

- [ ] **SFTP file browser** using `shlib.openSftp()` (browse, download, upload, rename,
      permissions, pause/cancel like original plugin service).
- [ ] **Sync/backup replacement**: optional user-directed encrypted file sync; evaluate
      WebDAV/S3 or local export rather than recreating the dead Sonelli cloud.
- [ ] **Share/team workflow replacement**: export/import encrypted connection-group bundles.
- [x] **Plugin/extension story**: compile-time capability-based Kotlin plugin framework
      (`com.goosessh.app.plugins`) with persisted enable/disable, exception isolation,
      terminal input/OSC/lifecycle/UI seams and private plugin storage; no dynamic loading
      or dead plugin store. Built-in command-history plugin (SQLite, redaction, search,
      per-host opt-out, versioned JSON export/import) lives on top of it; see `docs/plugins.md`.
- [ ] **EC2/cloud inventory import**: optional AWS read-only import if still wanted.
- [x] **Terminal transcript save/share** to Storage Access Framework.
- [x] **Command snippets**: snippet variables/templating, quick-run from a dedicated terminal
      action, history-backed "save selected text as snippet".

## Milestone 3 — Quality, accessibility, release

- [x] Unit tests for secret preservation, atomic/ordered persistence, host-key policy,
      transcript trimming and handshake timeout pausing.
- [x] Unit tests for port-forward model, snippet template rendering, icon metadata, backup crypto,
      biometric unlock cache, app lock policy, snippet rendering, mouse/scroll helpers,
      device-bound SSH public-key/signature encoding, and device-bound backup exclusion.
- [ ] Compose UI tests for key flows.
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
- Original security lock used a numeric PIN with lockout; intentionally replaced with biometric-only
  app lock (no in-app PIN).
- Original Mosh/Telnet/Local connection types remain enum placeholders in the model.
- Legacy JuiceSSH database/CloudSync import is intentionally dropped; old cloud services are dead.
