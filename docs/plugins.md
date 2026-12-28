# GooseSSH plugins

GooseSSH plugins are **compile-time Kotlin modules** registered at app startup. There is
no dynamic DEX/JAR loading, no plugin store, and no remote plugin code execution.

## API overview (`com.goosessh.app.plugins`)

- **`GoosePlugin`** — `id`, immutable `PluginManifest`, `onEnable(PluginContext)`,
  `onDisable()`.
- **`PluginManifest`** — reverse-DNS `id`, `displayName`, `version`, `description`,
  and `capabilities: Set<PluginCapability>`.
- **`PluginCapability`** — `TERMINAL_INPUT_OBSERVE`, `TERMINAL_OSC`,
  `SESSION_LIFECYCLE`, `UI_TERMINAL_ACTION`, `UI_SETTINGS_SECTION`, `UI_SCREEN`,
  `PLUGIN_STORAGE`.
- **`PluginContext`** — host-owned, id-scoped services. Every accessor checks the
  declared capability and the plugin's active state; undeclared capabilities throw
  `PluginCapabilityException`. Helpers cover private plugin storage/database files,
  terminal-input observers, exclusive private OSC claims, session lifecycle listeners,
  terminal action buttons, Compose settings sections, full-screen Compose destinations,
  and session/host metadata.
- **`PluginHost`** — validates manifests and unique ids, persists per-plugin enabled
  state through `AppSettings.pluginStates`, enables/disables plugins in registration
  order sorted by plugin id for deterministic hook dispatch, catches/logs exceptions
  in every hook so a broken plugin cannot break a session or the app, and removes all
  registered hooks/UI when disabled. Disabled plugins are inert and their
  `PluginContext` is rejected.
- **Extension seams**
  - Terminal input: `TerminalSession` dispatches each exact PTY-bound byte chunk
    (typing, extra keys, paste, snippets) before `SshSession.write`.
  - OSC: `TerminalEmulatorFactory.create(onOscIntercept = ...)` checks claimed private
    OSC numbers (1000–9999, excluding built-ins) before the normal parser. Claimed
    payloads are delivered raw only if valid UTF-8, NUL-free and ≤ 64 KiB; malformed or
    oversized claimed payloads are rejected and stripped without built-in action
    interpretation. Unclaimed OSC is unchanged.
  - Session lifecycle: listeners receive `AUTHENTICATED`/`CONNECTED` only after SSH
    authentication completes, and `DISCONNECTED` once. No user-facing hook fires
    before authentication.
  - UI: `PluginHost.uiState` drives terminal action buttons (shown in the extra-key
    strip), Settings plugin switches and plugin settings sections, and full-screen
    routes (`PluginScreenRequest` → `AppRoot` route). Disabling removes them.
  - `PluginEnvironment.sendTerminalInput` is the host-owned injection path used by
    plugin screens (e.g. history tap-to-insert).

## Command history plugin (`com.goosessh.history`)

Disabled by default; enable it in **Settings → Plugins → Command History**. It is an
Atuin-style local, cross-host command history stored in app-private SQLite
(`files/plugins/com.goosessh.history/history.db`, schema v2 with a v1 migration path).
Commands are encrypted at rest through the existing `SecretCodec`/Android Keystore
wrapper. Records include a stable SHA-256 idempotency id derived from session id +
monotonic sequence, host/connection metadata, command, nullable cwd/exit code,
timestamps, source (`terminal`/`agent`) and redacted flag.

- Capture observes the PTY input seam and reconstructs local line editing (backspace,
  Ctrl-U/Ctrl-C/Ctrl-W, arrows, delete, paste/bracketed paste, local Up/Down recall).
- Capture is fail-closed before authentication and only persists a submitted line when
  the remote terminal echoes that line back (ANSI stripped). Input typed while the remote
  has disabled echo — including password/passphrase prompts such as `sudo`, remote `ssh`,
  `New password:`, or arbitrary/custom prompts — is blanked on screen and therefore
  discarded, regardless of prompt text. Capture also tracks `stty -echo`/`stty echo` and
  `read -s` commands, supports explicit echo-disabled / interactive-secret-prompt safety
  signals, manual pause, capture disable, and a per-host opt-out list. The history screen
  and settings show a **capture paused** indicator and reasons.
- Best-effort secret redaction runs before saving for PEM blocks, Bearer headers,
  GitHub/Slack/OpenAI-style tokens, AWS/Google keys, credential URLs, `KEY_SECRET/TOKEN/
  PASSWORD/API_KEY=...`, `--password`, database-client `-p` password arguments
  (`mysql`/`mariadb` and friends) and `curl -u`/`--user` credentials while leaving
  ordinary flags such as `mkdir -p /srv/goose` untouched. Redaction runs before saving
  and also as a post-hoc sweep of already stored rows when the plugin starts and after
  history import; export still offers a review-before-export sanitise pass. It is not a
  guarantee.
- Export is versioned JSON (`format=goosessh-history`, `version=1`), import merges
  idempotently by record id and never duplicates records. Settings provides export
  review, import, clear history, capture toggles, pause, and per-host opt-out.
- The full-screen History route (also reachable from the terminal **History** extra-key
  button) supports substring/fuzzy search, host filter chips, timestamp/redacted/failed
  markers, tap-to-insert into the active terminal without execution, and long-press
  explicit Run confirmation.
- **Honest limits:** output prompt detection is pattern-based and cannot recognise
  arbitrary/custom secret prompts; echo-disabled state is tracked from `stty` and
  `read -s` commands and explicit safety signals, not from a remote termios channel.
  Editable remote prompts and nested remote shells are not modelled; only commands
  submitted with Enter in the local line model are recorded. Redaction is best-effort,
  and tab completion/remote readline behavior is not modelled.
- **Reserved future agent path:** `AgentEvent.kt` defines `SignedAgentEvent`,
  `AgentEventVerifier` and `HmacAgentEventVerifier` (out-of-band session nonce,
  strictly monotonic sequence, HMAC-SHA256 over session id + sequence + payload) for a
  future ephemeral remote agent. No agent script, remote injection, HTTP listener or
  ingestion path is implemented.
