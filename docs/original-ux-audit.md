# JuiceSSH 3.2.2 — original UX/UI audit

This audit captures the shipped UX of `juicessh_3.2.2.apk` before we design a modern
replacement. It combines REA archive evidence with decoded Android resources.

## Provenance and coverage

- **Artifact:** `~/juicessh_3.2.2.apk` (local reference copy, not checked into this repository)
- **SHA-256:** `167d3afb1c832698ca512d9bf418c341a6f6e441bc64f57aaa1b264d47a8d64b`
- **Package:** `com.sonelli.juicessh` — version `3.2.2` (versionCode `200`)
- **SDK:** minSdk 26, targetSdk 29, compileSdk 29
- **REA evidence:**
  - `inspect_artifact` summary/view: `ev_ee134004c81499313a35863d121babaafa166191cb202bb93724b3b71758ca66`
  - Retained inventory parent: `ev_962eaa963ba7bfb98e8a5a660468e7c69a03ce9102ed91d0199400090f60c0b9`
  - Container inventory: 1,192 nodes / 1,257 file occurrences (1,256 ZIP entries + APK context)
- **Resource decoding:** APK manifest, binary XML layouts/menus, `resources.arsc`
  values, DEX class inventory, and assets were decoded locally for this audit.
- **Code inspection:** Resource/manifest evidence was gathered first; subsequent code-level
  inspection used the caller-installed `jadx-headless` MCP (v0.9.0) and is recorded in
  [`original-code-notes.md`](original-code-notes.md). These are static observations from the
  shipped APK; no original-app runtime run was performed.

## Product shape in 3.2.2

JuiceSSH is an Android SSH/terminal client organized around a connection "address
book", with an ecosystem of Pro features and plugins.

### Navigation and major screens (from `AndroidManifest.xml` + layouts)

| Area | Activity / component | UX role |
|---|---|---|
| Home hub | `MainActivity` (launcher) | Entry screen/menu into the app sections |
| Address book | `AddressBookActivity` | 3-tab pager: **Connections**, **Identities**, **Port Forwards** (`address_book.xml` + `PagerTabStrip`) |
| Connections | `ManageConnectionActivity` | Form for nickname, type (SSH/Telnet/Mosh/Local), address, identity, port, "connect via" jump host, run snippet on connect, backspace mode, Mosh command, group membership |
| Identities | `ManageIdentityActivity` / `ManageIdentityFragment` | Nickname, username, password, private key import/paste/generate, public-key snippet generation |
| Groups | `ManageGroupActivity` | Named connection group; share groups with teams |
| Snippets | `ManageSnippetsActivity` | Saved command snippets, optionally auto-run on connect |
| Port forwards | `ManagePortForwardActivity`, `PortForward` | Local/remote/dynamic SOCKS forwards, launch browser, set as device proxy |
| Terminal | `TerminalEmulatorActivity` | Session terminal; handles `ssh://`, `ssh-forward://`, `telnet://`, `local://`, `mosh://` |
| TeamShare | `TeamShareActivity`, `ManageTeamActivity`, `ManageShareActivity` | Encrypted team sharing of connection groups |
| CloudSync | `ManageCloudSyncActivity` | AES-256 encrypted backup/sync using a passphrase |
| EC2Link | `Ec2ProfilesActivity`, `ManageEc2ProfileActivity` | Import/map Amazon EC2 instances into the address book |
| Plugins | `PluginsActivity` | Third-party extensions via AIDL-style plugin services; performance monitor, audit log, port knocker |
| Settings | `SettingsActivity` | Theme, snippets, EC2, security lock, known hosts, SSH agent forwarding, terminal appearance/behavior, Mosh, about |
| Security | `LockoutActivity`, PIN prompts | App lock after 5 minutes inactivity; numeric PIN pad; lockout after repeated failures |
| Widget | `ConnectionWidgetProvider` | Resizable "frequently used" home-screen widget (Pro) |
| Other | `ChangelogActivity`, `PurchaseActivity`, `SoftwareLicensesActivity`, `LogViewerActivity`, `BookclubActivity` | Release notes, Pro upsell, licenses, diagnostics log, book recommendations |

### Address-book screen anatomy

- Full-screen `ExpandableListView` with groups as parents and connections as children.
- Empty state is intentionally friendly: large heading (`no_connections`) plus a
  muted explanation (`you_do_not_have_any_connections`) centered in the content area.
- Primary action is a **Material FAB** (bottom-right, 16dp margin) with the
  `ic_new` plus glyph; the same pattern is reused on identities and port forwards.
- Add actions are also present in the action-bar overflow for discoverability.
- Lists use 72dp rows with 40dp leading icons, 16sp title, 12sp subtitle, and a
  thin 0.5dp divider. Connection icons are FontAwesome glyphs stored in string
  resources (`icon_globe`, etc.).
- Long-press context menus:
  - Connection: Edit, Duplicate, Share, Clear history, Home-screen shortcut, Delete
  - Group: Edit, Share, Delete
  - Identity: Edit, Export private key, Export public key, Delete
  - Port forward: Edit, Duplicate, Home-screen shortcut, Delete
  - Snippet: Edit, Delete
- Identities and port forwards use the same FAB + list + empty-state grammar.
- Port forwards list rows add a trailing `SwitchCompat` for enable/disable and show a
  Pro gate screen when the feature is locked.

### Add/edit forms

Forms are vertically scrolling `TableLayout` forms with bold section headings,
right-aligned labels, inline `EditText`s, and `Spinner`s for selectable relations.

**Connection form sections:**
- *Basic Settings*: Nickname (optional), Type, Address, Identity
- *Advanced Settings*: Port (hint `22`), Connect via (jump host), Run snippet,
  Backspace mode, Mosh command (conditional on Mosh type)
- *Groups*: dynamic multi-select chips/rows for group membership
- Action bar has a single primary **Save** check icon.

**Identity form:** nickname, username, password row with Set/status button, private
key row with Set/status button, optional public-key helper snippet (Pro).

**Port-forward form:** name, connection spinner, mode spinner, local port,
remote host/port (mode-dependent), "Open in browser", SOCKS explanation, "Set as
browser proxy".

**Quick Connect dialog:** connection type spinner, host field, and a checked
"Save connection for future use" checkbox.

### Terminal screen

The terminal screen is the heart of the app and carries the most distinctive UX:

- Xterm-style terminal view backed by the bundled `emulatorview` lineage
  (`TerminalView extends EmulatorView`) plus bundled Nerd Fonts:
  Cascadia Code Mono, Sauce Code Pro, Roboto Mono, JetBrains Mono, Fira Code,
  Open Dyslexic, Inconsolata, Droid Sans Mono.
- Terminal themes: Dark, Light, Solarized Dark, Solarized Light, 80's Hacker,
  Monokai, Tiger Orange, Tiger Black, Bifrost.
- A two-row **"hacker keyboard"** strip (70dp tall, auto-repeating buttons):
  - Row 1: Esc, `/`, `|`, `-`, Home, Up, End, PgUp, Fn
  - Row 2: Tab, Ctrl, Alt, Left, Down, Right, PgDn, hide-keyboard icon
  - Fn page swaps in F1–F12 with back/next page controls.
  - Modifiers Ctrl/Alt/Fn are sticky/toggle-style; Alt can be configured to send Esc.
  - Strip can be placed above/below the terminal or disabled.
- Alternate layouts include a compact QNX-style keyboard and the full Fn page.
- Horizontal swipes can be mapped to Irssi / WeeChat / tmux / screen
  next/previous-window sequences, or disabled.
- Text selection has a dedicated mode: dim the screen, show red/green selection
  instructions ("drag to start", "drag to end"), then actions for Copy (from screen),
  Copy (whole session), Paste, Save transcript, Share transcript.
- Session lifecycle: connect screen with logo + progress + status log; background
  session prompt with battery warning; notification/foreground service.
- Security: host-key verification and changed-key warning dialogs; 2FA support;
  keyboard-interactive prompts; password prompts.
- Terminal behavior settings: emulator type (linux, xterm, xterm-color,
  xterm-256color, vt100), font, font size, margin, UTF-8, bell mode (off,
  vibrate, notification), keyboard position, Mosh server command, SSH agent
  forwarding.

### Settings screen

Grouped preference list (each row with highlight/ripple):

1. **General** — dark theme (Automatic/Light/Dark), Manage Snippets, Amazon EC2 Link
2. **App Security** — security lock PIN (auto-lock after 5 min), clear known hosts,
   SSH agent forwarding
3. **Terminal** — theme/colors, font, font size, terminal margin, horizontal swipe
   mode, UTF-8, emulator type, terminal bell, popup keyboard position
4. **Mosh** — server command
5. **About Us** — rate, website, licenses, version

### Widget

A resizable home-screen widget ("frequently used") with a branded header, refresh,
settings, add buttons, and a list of up to several frequently used connections.
Pro-gated with a clear in-widget upsell.

### Dialogs and prompts

- Custom-styled dialogs share `dialog_title.xml`, `dialog_body.xml`, `dialog_footer.xml`.
- Dedicated prompt layouts: text prompt, new group, identity picker, new identity,
  password, PIN, numeric PIN (phone + tablet variants), email invite, team member,
  snippet editor, quick connect, confirm dialog, error, loading.
- Standard 16dp dialog padding; 2dp corner radii on cards/buttons.

## Visual design tokens recovered from resources

### Color language

The app is built on a Solarized-derived dual palette (day + night `values-night`).

| Token | Day | Night |
|---|---|---|
| Brand yellow `primary_bold` | `#FFE24C` | `#D8C041` |
| Brand yellow deep `primary_darker` | `#F0D235` | `#D5BA31` |
| Brand yellow soft `primary_lighter` | `#FFEE96` | `#FFE24C` |
| Ink/heading text `text_item_title` | `#073642` | `#D5BA31` |
| Muted text/icons `icon_item`, subheads | `#586E75` | `#D5BA31` |
| Accent lighter | `#BCCACF` | — |
| Surface light | `#FAFAFA` / card `#FFFFFF` | — |
| Material dark surfaces | — | `#212121` / `#303030` / `#424242` |
| Copy-selection overlay | red `#F44336`, green `#4CAF50`, text `#FFFFFF` | — |
| Log viewer | bg `#000000`, fg `#00FF00` | — |

The yellow is the single unmistakable brand cue. The terminal themes and
"Tiger" names reinforce the tiger/yellow identity.

### Type and spacing

- Base typography: AppCompat/Material light; section headings use bold
  upper-case-like hierarchy.
- Key sizes: heading 36sp (empty-state wrappers use 56sp title), item title 16sp,
  item subtitle 12sp, button 16sp, list row 72dp, icon 40dp, FAB margin 16dp,
  card/list padding 16dp, divider 0.5dp.
- Cards: 2dp corner radius, very low elevation/shadow; buttons white with yellow
  accent text and 2dp radius.
- Shape language is square-ish and utilitarian (2dp), not rounded-pill.

### Iconography

- FontAwesome font glyphs rendered as text for connection/identity icons
  (`FontAwesomeTextView`), which made icons cheap and themeable.
- Action-bar/PNG icons for add, edit, save, refresh, share, overflow, etc.
- Launcher icon and a splash/connect screen use the brand logo on a dark star-field
  loading background (`loading_screen.xml` drawable).

## Feature inventory for replacement planning

### Core (must-have to be a credible SSH client)

- Connection profiles: nickname, host, port, protocol (SSH at minimum), identity,
  jump host ("connect via"), group membership, optional run-on-connect snippet.
- Identity/vault: username, password, SSH private key (import/paste/generate),
  optional passphrase, key export, host-key verification/known-hosts management.
- Terminal: VT100/xterm-compatible emulation, 256 colors, UTF-8, selectable/copyable
  output, adjustable font/size/theme, extra-key row with sticky Ctrl/Alt/Esc/Tab/
  arrows/Fn keys, soft keyboard handling.
- Quick Connect without saving a profile; "save for future use" option.
- Session management: connecting state, disconnect/background session, notifications.
- Snippets: named command snippets + run-on-connect.
- Local device terminal (optional/local shell) and Telnet/Mosh were also present.

### Advanced / ecosystem (parity candidates)

- Groups + group sharing (TeamShare), encrypted team sync (CloudSync), EC2 import.
- Port forwards: local, remote, dynamic SOCKS, browser-open/proxy toggle (Pro).
- Home-screen widget for frequently used connections (Pro).
- Security lock (PIN, auto-lock timeout, lockout), screenshot/background behavior.
- Plugin system (Performance Monitor, Audit Log, Port Knocker), SFTP plugin service.
- Pro purchase flow (can be replaced by open-source/self-hosted features).
- Diagnostics log viewer, changelog, licenses/book recommendations (drop or replace).

## What to keep vs. modernize

**Keep the mental model:** address book of connections/identities/groups, snippets,
port forwards, and a terminal with a purpose-built extra-key strip. The one-tap
"connect" list and the quick-connect entry point are the core value.

**Modernize the shell:** replace AppCompat/Material 1-era forms and list screens
with a Compose Material 3 design: top app bar + navigation rail/drawer on large
screens, bottom navigation or searchable connection list on phones, edge-to-edge,
dynamic color with a preserved JuiceSSH yellow accent, chips for groups, and
proper form validation/state restoration.

**Modernize the terminal:** keep the xterm emulation + Nerd-font support and the
sticky-modifier keyboard, but render it with modern gesture handling, crisp
selection handles, integrated clipboard actions, and a cleaner toolbar/sheet
instead of the old modal copy instructions. Keep the yellow-on-dark identity and
the named color schemes.

**Simplify or defer:** CloudSync/TeamShare/EC2/Pro billing/plugins are ecosystem
features tied to a dead backend and should be separate milestones. A local,
import/export-friendly vault and optional user-provided sync are safer defaults.

## Suggested first milestone (proposal)

1. **Design system + app shell** (Compose): connection list, empty state, FAB
   quick-connect, address-book tabs or navigation drawer, settings.
2. **Connection & identity editors** with groups and validation.
3. **SSH engine** (modern maintained library) with password/key auth, known-hosts
   verification, and secure credential storage (Android Keystore + encrypted DB).
4. **Compose terminal screen** with xterm/ANSI core, extra-key row, themes/fonts,
   selection/copy/paste.
5. **Snippets + run-on-connect**, quick-connect save flow.
6. **Import path** from old JuiceSSH backups/database if feasible (the old app used
   an SQLCipher/AES-encrypted OrmLite database; export/import compatibility needs
   a separate investigation).

## Open decisions

- Target stack and distribution (native Android Kotlin/Compose vs cross-platform).
- Whether to reuse Apache/MIT terminal/SSH libraries or implement clean-room.
- Which advanced features belong in the first release vs later milestones.
- ~~Whether to enable REA's JADX provider for deeper decompilation of the old code.~~
  Resolved: `jadx-headless` v0.9.0 is installed and used; see `original-code-notes.md`.
