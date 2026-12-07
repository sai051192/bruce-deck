# Contributing to Bruce Deck

Thanks for your interest! Issues and pull requests are welcome.

## Ground rules

- **Authorized use only.** Contributions must not add features whose only
  purpose is to make unauthorized attacks easier to hide (e.g. evasion aimed at
  evading detection by network owners). See [SECURITY.md](SECURITY.md).
- By contributing, you agree your contributions are licensed under the project's
  [GPL-3.0](LICENSE).

## Development setup

See the [Build & test](README.md#build--test) section. In short:

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 17)   # JDK 17 — Kotlin 2.0.21 fails on 21+
export ANDROID_HOME=$HOME/Library/Android/sdk       # platform-35, build-tools 35.0.0
./gradlew :protocol:test :app:testDebugUnitTest     # must pass before you open a PR
```

## Conventions

- **Keep logic in the pure-Kotlin layers** (`:protocol` and `:app` `core/`) so it
  stays JVM-unit-testable with no emulator. The Compose UI and the real
  `UsbSerialTransport` / `BleNusTransport` are a thin Android shell — keep them thin.
- Add or update unit tests for any behavior change. Use the Python
  `simulator/` for protocol-level conformance.
- Match the existing code style (idiomatic Kotlin, small focused commits).

## Pull requests

1. Fork and branch (`feat/<slug>` or `fix/<slug>`).
2. Make the smallest change that fully solves the problem, with tests.
3. Ensure the JVM unit tests pass.
4. Open the PR with a clear description of what changed and why.

Thanks for helping make Bruce Deck better!
