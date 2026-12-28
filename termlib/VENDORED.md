# Vendored ConnectBot termlib

The `termlib/` module is a local copy of **ConnectBot termlib 0.5.1**
(`org.connectbot:termlib:0.5.1`, Apache License 2.0), vendored so GooseSSH can carry a few
small terminal interaction patches.

## Upstream artifacts

| Artifact | SHA-256 |
|---|---|
| `termlib-0.5.1.aar` (Maven Central) | `abd45bc2b9a50cf5ed37c9c0139782225643ad86797218dd37b4ca16cf3c8786` |
| `termlib-0.5.1-sources.jar` (Maven Central) | `941337db7ad04453c07cdcb03f2aee4d534b504329630b82a47b733ae5c80657` |

The native libvterm JNI libraries under `termlib/src/main/jniLibs/` were extracted
unmodified from the 0.5.1 AAR. Their SHA-256 hashes are:

| ABI | File | SHA-256 |
|---|---|---|
| arm64-v8a | `libjni_cb_term.so` | `c1a451e28ac7d369b2aae6d49724ff4ec75d34f28a8b1ec287e15c215f2158cc` |
| armeabi-v7a | `libjni_cb_term.so` | `fe0220504d96a40039cfd62c4a6b73aa271c4efce340c62388ab227744194941` |
| x86 | `libjni_cb_term.so` | `683ee3590cdc570e13f8992d2878cddcb814ad0653ccdf850962c8f8dec599c7` |
| x86_64 | `libjni_cb_term.so` | `31d630bac373da5afe99093978e0a9f8c4e68671fcc892ebaffc6a05adafa64a` |

The translation resource XML files under `termlib/src/main/res/` and the Kotlin sources
are likewise from the 0.5.1 AAR/sources archive, with the local patches below.

## Local patches

- `SelectionManager.kt` / `Terminal.kt`: two-phase selection (place start anchor, then
  drag end anchor with live preview and automatic reversal across the start), plus a
  double-tap callback hook.
- `Terminal.kt`: `imeShowToken` to explicitly request the soft keyboard again after an
  auto-connect/resume race.
- `Terminal.kt` / `AlternateScrollAccumulator.kt`: vertical drags while the alternate screen
  is active are emitted as PageUp/PageDown (via `onAlternateScreenScroll`) for apps without
  mouse reporting, so TUIs with their own scrollback scroll without disturbing primary-screen
  scrollback.
- `MouseReportingTracker.kt` / `WheelScrollAccumulator.kt` / `TerminalEmulator.kt`: track
  DECSET mouse modes and SGR encoding, and forward alternate-screen touch taps/drags as
  mouse clicks/drags and vertical swipes as mouse wheel events (with drag-distance
  accumulation and velocity-based fling) to mouse-aware TUIs such as OpenCode.
- `Terminal.kt`: extracted accessibility/selection/IME overlay layers to keep the
  `TerminalWithAccessibility` method under ART's instruction warning threshold.

See [`../THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md) for licence details.
