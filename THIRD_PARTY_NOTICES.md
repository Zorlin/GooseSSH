# GooseSSH — third-party notices

GooseSSH itself is licensed under the Apache License, Version 2.0 (see [`LICENSE`](LICENSE)).
The project builds on the following open-source components:

- **ConnectBot sshlib** (`org.connectbot.sshlib:sshlib` 0.6.17, Apache License 2.0) —
  SSH transport, key exchange, authentication and port forwarding. Transitive: Apache-2.0
  Tink, Apache-2.0 Ktor, Apache-2.0 kotlinx-coroutines, MIT SLF4J, plus Kyber/Keccak/Bcrypt
  libraries under their respective open-source licences.
- **ConnectBot termlib** (`org.connectbot:termlib` 0.5.1, Apache License 2.0) — Jetpack
  Compose terminal component backed by **libvterm** (MIT, Paul Evans). Vendored locally
  under `termlib/` with small selection/gesture/IME patches; upstream artifact and JNI
  library hashes are documented in [`termlib/VENDORED.md`](termlib/VENDORED.md).
- **AndroidX / Jetpack Compose / Material 3** (Apache License 2.0).
- **Kotlin** and **kotlinx.coroutines** (Apache License 2.0).
- **Terminal fonts** copied from the original JuiceSSH 3.2.2 APK assets: Cascadia Code,
  Sauce Code Pro, Roboto Mono, JetBrains Mono, Fira Code, Open Dyslexic, Inconsolata and
  Droid Sans Mono (Nerd Font patched variants). Their original licence texts are preserved
  in [`app/src/main/assets/licenses/fonts.txt`](app/src/main/assets/licenses/fonts.txt).
