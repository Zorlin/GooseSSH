# GooseSSH plugin framework + history plugin — implementation plan

## Phase 1 — in-repo plugin framework (`feat/plugin-framework`)

Goal: compile-time Kotlin plugin API (no dynamic JAR/DEX loading) with
manifest/capability validation, persisted enable/disable state, exception-isolated
hooks, deterministic ordering and clean unregister on disable.

### Types / files
- `app/src/main/java/com/goosessh/app/plugins/PluginApi.kt`
  - `PluginCapability` enum: `TERMINAL_INPUT_OBSERVE`, `TERMINAL_OSC`,
    `SESSION_LIFECYCLE`, `UI_TERMINAL_ACTION`, `UI_SETTINGS_SECTION`, `UI_SCREEN`,
    `PLUGIN_STORAGE`.
  - `PluginManifest`, `GoosePlugin`, `PluginContext`, `PluginStorage`,
    `PluginSessionInfo`, `PluginHostInfo`.
  - Hook interfaces: `TerminalInputObserver`, `OscEventInterceptor`,
    `SessionLifecycleListener`, `PluginTerminalAction`, `PluginSettingsSection`,
    `PluginScreen`, `PluginNavigator`.
  - `PluginCapabilityException`, `OscEvent`, `OscPayloadPolicy`.
- `app/src/main/java/com/goosessh/app/plugins/PluginHost.kt`
  - `PluginStateStore` (read/write per-plugin enabled flag).
  - `PluginHost`: registration/validation, uniqueness, enable/disable persisted,
    capability-scoped contexts, deterministic id-sorted dispatch, exception
    isolation, exclusive private OSC claims in private range with 64 KiB cap and
    malformed-payload rejection, UI contribution snapshots (`StateFlow`) and
    navigation requests.
- `app/src/main/java/com/goosessh/app/plugins/AndroidPluginEnvironment.kt`
  - Android storage dirs under `filesDir/plugins/<id>/` and repository-backed
    `AppSettings.pluginStates` state adapter.
- Wiring:
  - `AppSettings.pluginStates` serialization in `AppRepository`.
  - `GooseApp`: owns `PluginHost`, registers built-in plugins.
  - `TerminalSession`: input seam before `SshSession.write`, OSC seam via
    `TerminalEmulatorFactory`, lifecycle events only after auth completes.
  - `termlib` `TerminalEmulatorFactory.create` / `TerminalEmulatorImpl`: optional
    `onOscIntercept` callback that suppresses claimed OSC before built-in parser.
  - `TerminalScreen` / `ExtraKeys`: plugin terminal action buttons.
  - `AppRoot`: `Screen.PluginScreen` route + navigation request handling.
  - `SettingsScreen`: plugin enable/disable card + plugin settings sections.
- Tests (`app/src/test/java/com/goosessh/app/plugins/`):
  - manifest validation (reverse-DNS id, capabilities, duplicate ids)
  - enable/disable persistence + re-enable calls onEnable/onDisable
  - deterministic hook ordering by plugin id
  - exception isolation in input, OSC, lifecycle, terminal action, screen/settings
  - capability denial (storage, OSC, hooks, UI)
  - OSC routing: claimed vs unclaimed, malformed UTF-8/NUL, oversized, stripped
  - input observer gets exact bytes/chunks
  - UI registration/unregistration snapshot updates
  - repository persistence round-trip of pluginStates

## Phase 2 — command-history plugin (`feat/history-plugin`, stacked)

- `plugins/history/HistoryModels.kt`: record, source, export envelope, cutovers.
- `plugins/history/HistoryLineEditor.kt`: local line model (backspace, Ctrl-U,
  Ctrl-C, arrows/recall, bracketed paste) producing executed command lines.
- `plugins/history/CapturePolicy.kt`: fail-closed suppression state machine
  (pre-auth, echo-disabled signal, interactive secret prompt, paused, per-host
  opt-out) + paused indicator.
- `plugins/history/SecretRedactor.kt`: best-effort secret-shape redaction.
- `plugins/history/HistoryRepository.kt` + `HistoryStore`:
  - SQLite `history.db` schema v2 (v1 migration fixture tested via pure
    migrator), encrypted command column via `SecretCodec`, idempotent add/import
    by stable id = SHA-256(sessionId + sequence + startedAt? no, session+seq),
    versioned JSON export/import.
- `plugins/history/AgentEvent.kt`: reserved future signed agent event DTO +
  HMAC verifier interface (no network/agent script).
- `plugins/history/HistoryPlugin.kt`: GoosePlugin implementation, terminal input
  observer + session lifecycle, opt-out/IPC settings in plugin storage, settings
  section and full-screen history screen.
- `plugins/history/HistoryScreen.kt`: Compose history search/filter screen with
  tap-to-insert into terminal input, long-press run confirmation, pause
  indicator, export/import review dialogs.
- Tests:
  - line editor reconstruction
  - suppression state machine
  - redaction positive/negative
  - idempotent export/import round-trip
  - search/filter logic
  - per-host opt-out
  - schema migration from v1 fixture
  - agent event verifier (reserved path)

## Verification commands
- `ANDROID_HOME=/home/wings/Android/Sdk ./gradlew :app:testDebugUnitTest :termlib:testDebugUnitTest`
- `ANDROID_HOME=/home/wings/Android/Sdk ./gradlew :app:assembleDebug`
