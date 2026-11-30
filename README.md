# Bruce Deck

Android companion app for a device running a fork of the
[Bruce](https://github.com/pr3y/Bruce) firmware (ESP32 / LilyGo T‑Embed CC1101).
It drives the device's **WiFi** recon + offensive features over **USB‑OTG serial**
and **BLE** (Nordic UART Service), using the same `wifi <verb>` ↔ `OK/ERR/EVT` line
protocol on both links.

> **Authorized security testing only.** Use this against networks and devices you own.

## Start here

- **[docs/BUILD_PLAN.md](docs/BUILD_PLAN.md)** — the full implementation spec:
  architecture, protocol, transports, attack/parallel model, screens, states,
  testing, and the phased build plan.
- **[docs/ui-mock.html](docs/ui-mock.html)** — the interactive UI mock (open in a
  browser). Visual + interaction source of truth for every screen.

## Modules

- **`:protocol`** — pure‑Kotlin/JVM codec for the wire protocol. No Android SDK;
  unit‑tested. The `:app` (Compose) module is added in build phase P0.
- **`simulator/`** — Python fake‑Bruce that speaks the protocol, so the app and
  codec are testable without hardware.
- **`tools/`** — `bruce_serial.py`, a host client for poking the device over USB.

## Build / test

**Requires JDK 17** (Kotlin 2.0.21 fails on JDK 21+):

```sh
JAVA_HOME=$(/usr/libexec/java_home -v 17) ./gradlew :protocol:test
python3 simulator/test_bruce_sim.py
```

## Related

- Firmware fork: `../bruce-wifi-firmware` (adds the WiFi command API; Phase 0–2
  hardware‑verified).
