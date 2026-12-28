# Original code notes (JADX/REA)

Static evidence from the shipped `juicessh_3.2.2.apk` (SHA-256
`167d3afb1c832698ca512d9bf418c341a6f6e441bc64f57aaa1b264d47a8d64b`). These notes supplement
[`original-ux-audit.md`](original-ux-audit.md) and inform parity decisions; no original
application source was copied into this replacement.

- REA archive inventory evidence: `ev_962eaa963ba7bfb98e8a5a660468e7c69a03ce9102ed91d0199400090f60c0b9`
  (view `ev_ee134004c81499313a35863d121babaafa166191cb202bb93724b3b71758ca66`).
- Code/resource inspection additionally used the installed `jadx-headless` MCP (v0.9.0,
  caller-supplied JAR), not REA's JADX provider.

## Home hub — `com.sonelli.juicessh.activities.MainActivity`

Decompiled `q()` / `g(int)` show the original home is a card list (`card_list` layout) with:

0. Quick Connect card -> shows quick-connect dialog; launches `TerminalEmulatorActivity`
   with a URI (`ssh://...` etc.) and `save` extra.
1. Frequently used card -> `ListView` adapter backed by `ConnectionCounter` / usage history.
2. Manage Connections card -> `AddressBookActivity`.
3. Plugins card (gated by `kj0.a().s()`).
4. Unlock Pro card (if not pro).
5. CloudSync card (if feature available; shows enabled/disabled subtitle).
6. TeamShare card (if feature available).
7. Settings card -> `SettingsActivity`.
8. Help card -> opens `https://sonelli.com/faq` in browser.
9. Bookclub card (Pro feature; fetches `https://api.sonelli.com/bookclub` and shows "new" state).

Billing (`BillingService`), PushNotification, CloudSync and Bookclub network calls run on
startup; all are dead/undesirable for our offline replacement.

## Address book — `AddressBookActivity` + `eh0`

- `address_book.xml` hosts a `ViewPager`/`PagerTabStrip`. Page indices in
  `onPageSelected`/menus:
  - page 0: Port Forwards (pro-gated; menu `menu_addressbook_portforwards`, FAB new port forward)
  - page 1: Connections (`menu_addressbook_connections`)
  - page 2: Identities (`menu_addressbook_identities`)
  Default page is set from adapter `h(1)` (Connections).
- Connections tab is an `ExpandableListView` of groups; empty state; FAB new connection.
- Long-press menus:
  - Connection: Edit, Duplicate, Share, Clear history (deletes `ConnectionCounter` + `Host`
    key record for the address), Home-screen shortcut, Delete.
  - Duplicate: new UUID, nickname `"Copy of %s"`, opens connection editor.
  - Group: Edit / Share / Delete.
  - Identity: Edit, Export private key, Export public key, Delete.
- Identity export uses `Intent.ACTION_SEND` with `juicessh_public_key` subject and share chooser.
- Session result handling (`onActivityResult`, request code 45839) resumes pending connection
  after creating an identity/password/key, including resuming a port-forward endpoint.

## Data model (from `com.sonelli.juicessh.models` + `res/raw/ormlite_config.txt`)

OrmLite entities observed in DEX/resources: `Connection`, `Identity`, `ConnectionIdentity`,
`ConnectionGroup`, `ConnectionGroupMembership`, `ConnectionCounter`, `Host`, `Snippet`,
`PortForward`, `ConfigField`, `ConfigValue`, `Share`, `Team`, `TeamEncryption`,
`TeamMembership`, `User`, `Purchase`, `PluginLog`, `DeletedItem`, plus EC2Link classes
(`Ec2Connection`, `Ec2Profile`, `Ec2GroupMapping`, `Ec2Mapping`, `Ec2Filter`).

- `Host` stores known host key/fingerprint; "Clear history" deletes both usage counter and
  host key, forcing re-approval next time. Our replacement keeps known hosts separately and
  offers an explicit Settings action to clear them.
- `Config` is a key/value config store (e.g. `terminal:theme`, `terminal:font`,
  `terminal:font_size`, `terminal:margin`, `cloudsync:*`, `widget:*`). Our replacement uses
  typed settings in the persisted state model instead.
- Original connection types (from `ManageConnectionActivity` spinner ids): 0 SSH, 1 Mosh,
  2 Local, 3 Telnet; only SSH/host/port/identity/via/snippet/backspace/Mosh command are
  editable in the shipped form. Our enum keeps the same four protocols; only SSH is wired.

## Terminal — `TerminalEmulatorActivity` + `TerminalView`

- Builds a `TerminalView extends EmulatorView` (Jack Palevich's emulatorview) backed by
  `TermSession`, with a two-page `ViewPager`/adapter (`lh0`) that contains the terminal and
  an input/autocomplete page; keyboard handling uses `TerminalGestureListener` and
  `TerminalAutoCompleteBox`.
- Session actions/menus include: disconnect/background prompt, snippets (Pro), copy
  selection dialog (`Copy (from screen)`, `Copy (whole session)`, save as snippet),
  share/save transcript, and extra-key strip toggling.
- `TerminalView.OnKeyPressListener` clears sticky special-key state after input; extra-key
  buttons send keycodes or bytes via `TerminalThemedButton` / `AutoRepeatButton`.
- Selection uses `EmulatorView.SelectingTextListener`; on selection start it optionally
  applies a terminal margin and shows copy instructions; on selection finish it registers
  context menu and writes selection to clipboard.
- `ConnectionIntentParser` handles incoming URI schemes `ssh`, `ssh-forward`, `telnet`,
  `local`, `mosh` (manifest intent-filter).
- Bundled native libs confirm implementation lineage: `libssh`, OpenSSL, `emulatorview`,
  Mosh client, bash/coreutils/telnet binaries, jnidispatch, plus Nerd Fonts in `assets/fonts`.

## Library licence clues from original APK

`res/raw/licenses.json` lists: libssh (LGPL), OpenSSL (mixed), emulatorview (Apache 2.0),
Mosh (GPLv3+), Bash/Coreutils (GPLv3+), OrmLite (ISC), Solarized palette (BSD), Terminal
Fonts from Nerd Fonts (various, text in `res/raw/license_fonts.txt`). Our replacement uses
Apache-2.0 ConnectBot sshlib/termlib instead of the old libssh/emulatorview stack and keeps
the original Nerd Font files with their licence text under `app/src/main/assets/licenses/`.
