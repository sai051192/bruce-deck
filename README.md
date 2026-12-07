<p align="center">
  <img src="docs/brand/logo.svg" alt="Bruce Deck" width="520">
</p>

<p align="center">
  <b>The Android companion & control deck for ESP32-S3 Bruce-WiFi.</b><br>
  Drive WiFi recon and offensive features from your phone — over USB-OTG <i>or</i> BLE.
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue.svg" alt="License: GPL-3.0"></a>
  <img src="https://img.shields.io/badge/platform-Android%208%2B-3DDC84?logo=android&logoColor=white" alt="Android 8+">
  <img src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/link-USB--OTG%20%2B%20BLE-E91E63" alt="USB-OTG + BLE">
</p>

---

> [!WARNING]
> **For authorized security testing and education only.** Bruce Deck drives
> real radio attacks (deauth, ARP net-cut, beacon spam, handshake capture,
> evil-portal). Use it **only** on networks and devices you own or have explicit
> written permission to test. Intercepting traffic or disrupting networks you
> don't own is illegal in most jurisdictions. **You are responsible for how you
> use it.** See [SECURITY.md](SECURITY.md).

## What is this?

**Bruce Deck** is the Android front-end for a device running a fork of the
[Bruce](https://github.com/pr3y/Bruce) firmware (ESP32-S3 / LilyGO T-Embed
CC1101). The device does the radio work; Bruce Deck is the brain and the
control surface — it turns a tiny screen-and-scroll-wheel gadget into a full
touch UI you can actually operate in the field.

It speaks the **same `wifi <verb>` ↔ `OK / ERR / EVT` line protocol over two
transports** — wired **USB-OTG serial** and wireless **BLE** (Nordic UART
Service) — so the exact same attack flow works whether the device is cabled to
your phone or sitting across the room.

## Features

| | |
|---|---|
| 🧠 **Persistent network brain** | A network-keyed Vault remembers every SSID you touch — hosts seen, captures taken, cracked credentials, attack history — across sessions. |
| 📡 **Recon** | Scan WiFi networks, join one, enumerate live hosts on the subnet with risk flags (open ports, gateway, your target). |
| ⚔️ **Offensive** | ARP net-cut, deauth, beacon spam, WPA/WPA2 handshake capture, evil-portal credential capture — whatever the attached firmware exposes. |
| 🔌 **Two transports, one flow** | USB-OTG *and* BLE, with per-attack link advice (some attacks prefer the wired link) and automatic reconnect debouncing. |
| 🛰️ **Live telemetry** | Real attack counters, host-outage/restore state and captured artifacts surfaced from firmware `EVT` lines — not faked progress bars. |
| 🎭 **Demo mode** | An in-process simulator speaks the full protocol, so you can explore every screen with **no hardware at all**. |
| 🎨 **Themeable** | Clean Compose UI with switchable themes. |

## Screens

> Shown in **demo mode** — no real device or network is contacted; all data is synthetic.

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/home.png" width="230" alt="Dashboard"><br><sub><b>Dashboard</b><br>link &amp; station status</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/targets.png" width="230" alt="Targets"><br><sub><b>Targets</b><br>networks in range</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/attacks.png" width="230" alt="Attack arsenal"><br><sub><b>Arsenal</b><br>radio-aware attacks</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/r-hosts.png" width="230" alt="Host sweep"><br><sub><b>Recon</b><br>ARP host sweep</sub></td>
    <td align="center"><img src="docs/screenshots/r-creds.png" width="230" alt="Harvested credentials"><br><sub><b>Loot</b><br>harvested credentials</sub></td>
    <td align="center"><img src="docs/screenshots/mac.png" width="230" alt="MAC tools"><br><sub><b>MAC tools</b><br>identity control</sub></td>
  </tr>
</table>

## Demo it without hardware

You don't need a device to try the app. Launch it and tap **Demo** on the
Connect screen — an in-process `FakeTransport` drives every screen (scan, join,
hosts, attacks, handshake crack, credential export, files, AP, MAC) end to end.

The interactive UI reference lives at
[docs/ui-mock.html](docs/ui-mock.html) — open it in any browser.

## Architecture

Business logic is pure Kotlin and unit-tested on a bare JVM; the Android layer
is a thin shell. That's why the app is testable without an emulator **or** a
radio.

- **`:protocol`** — pure-Kotlin/JVM codec + domain + the `Runner` / `canAdd`
  radio-role matrix (which attacks can run concurrently). No Android SDK.
- **`:app`** — the Jetpack Compose client. All logic lives in a pure-Kotlin
  `core/` layer (`Transport`, `TransportManager`, `DeckStore`, `FakeTransport`),
  JVM-unit-tested with no emulator. Compose UI + the real `UsbSerialTransport` /
  `BleNusTransport` are the thin Android layer on top.
- **`simulator/`** — a Python fake-Bruce that speaks the protocol, for
  hardware-free conformance testing.
- **`tools/`** — `bruce_serial.py`, a host client for poking the device over USB.

## Build & test

**Requires JDK 17** (Kotlin 2.0.21 fails on JDK 21+) and the **Android SDK**
(platform-35, build-tools 35.0.0). Point Gradle at the SDK via a
`local.properties` file (`sdk.dir=/path/to/Android/sdk`) — it's gitignored.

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

Install the debug APK on a phone and connect a Bruce over USB-OTG or BLE.

### Testing on real hardware

Automated tests cover everything that doesn't need a device. For the live
USB/BLE + offensive-attack checks on a real Bruce, follow
**[docs/HARDWARE_TESTING.md](docs/HARDWARE_TESTING.md)**.

## Contributing

Issues and pull requests are welcome — see **[CONTRIBUTING.md](CONTRIBUTING.md)**.
TL;DR: keep logic in the pure-Kotlin layers so it stays unit-testable, and run
`./gradlew :protocol:test :app:testDebugUnitTest` before you open a PR.

## Credits

Bruce Deck is a companion to the [**Bruce**](https://github.com/pr3y/Bruce)
firmware by [pr3y](https://github.com/pr3y) and the
[BruceDevices](https://github.com/BruceDevices/firmware) community — an
excellent open offensive-security platform for the ESP32. This app wouldn't
exist without their work. The firmware side used here is a private fork that
adds a companion `wifi` command API.

## License

[GNU General Public License v3.0](LICENSE). You may use, study, modify and
redistribute this software under the terms of the GPL-3.0; derivative works must
remain open under the same license.
