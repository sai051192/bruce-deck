<p align="center">
  <img src="docs/brand/logo.svg" alt="Bruce Deck" width="520">
</p>

<p align="center"><b>v1.0.0</b> · ESP32-S3 WiFi-attack companion · USB-OTG + BLE</p>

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

- **`:protocol`** — pure‑Kotlin/JVM codec + domain + the `Runner`/`canAdd` radio‑role
  matrix. No Android SDK; unit‑tested on a bare JDK.
- **`:app`** — the Android (Jetpack Compose) client. All business logic lives in a
  pure‑Kotlin `core/` layer (`Transport`, `TransportManager`, `DeckStore`,
  `FakeTransport`) that is JVM‑unit‑tested with no emulator; Compose UI + the real
  `UsbSerialTransport`/`BleNusTransport` are the thin Android layer.
- **`simulator/`** — Python fake‑Bruce that speaks the protocol, so the app and
  codec are testable without hardware.
- **`tools/`** — `bruce_serial.py`, a host client for poking the device over USB.

## Build / test

**Requires JDK 17** (Kotlin 2.0.21 fails on JDK 21+) and the **Android SDK**
(platform‑35, build‑tools 35.0.0); point Gradle at it via `local.properties`
(`sdk.dir=…`). Then:

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
export ANDROID_HOME=$HOME/Library/Android/sdk

# all JVM unit tests (codec, runner matrix, store↔transport pipeline) — no emulator
./gradlew :protocol:test :app:testDebugUnitTest

# Python simulator conformance
python3 simulator/test_bruce_sim.py

# build the app
./gradlew :app:assembleDebug        # → app/build/outputs/apk/debug/app-debug.apk

# instrumented Compose UI tests (need a device/emulator)
./gradlew :app:connectedDebugAndroidTest
```

No emulator is bundled; the app itself runs on a phone with a Bruce over USB‑OTG or
BLE. Use the **Demo** link on the Connect screen to explore every screen with the
in‑process simulator and no hardware.

## Testing on real hardware

Automated tests cover everything that doesn't need a device. For the live
USB/BLE + offensive‑attack checks on a real Bruce, follow
**[docs/HARDWARE_TESTING.md](docs/HARDWARE_TESTING.md)**.

## Related

- Firmware fork: `../bruce-wifi-firmware` (adds the WiFi command API; Phase 0–2
  hardware‑verified).
