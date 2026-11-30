# Bruce Deck — Android Build Plan

> **Audience:** engineers (and future agent sessions) building the Android app.
> This is the implementation spec. The visual/interaction source of truth is
> [`docs/ui-mock.html`](ui-mock.html) — open it; every screen below maps to it.

## 1. What this is

**Bruce Deck** is an Android companion app for a device running a **fork of the
[Bruce](https://github.com/pr3y/Bruce) firmware** (ESP32 / LilyGo T‑Embed CC1101).
It drives the device's **WiFi offensive + recon features** over a cable or wireless
link. **V1 scope = everything under `wiki.bruce.computer/features/wifi/`.** Bluetooth
features are explicitly out of scope for V1 (deferred; see §13).

Bruce exposes **no attack API** out of the box, so this project is two repos:

1. **Firmware fork** (`../bruce-wifi-firmware`) — adds a serial/BLE command API that
   reuses Bruce's existing WiFi functions. Phase 0–2 are hardware‑verified.
2. **This app** (`bruce-deck`) — the Android client.

The firmware and app talk a small line protocol (§4) that runs **identically over
USB‑OTG serial and the BLE Nordic UART Service**, so BLE support is almost free.

## 2. Non‑goals / constraints

- **No WiFi/HTTP transport.** The one ESP32 radio is needed for attacks; we don't
  also run the device's web UI as a control channel. USB + BLE only.
- **Capture over BLE is lossy.** WiFi + BLE share the radio; sniffer/handshake
  capture degrades badly over BLE. The app must prefer USB for those and say so.
- **Offensive use is gated on authorization.** Every attack screen carries an
  "authorized networks only" notice; this is a tool for testing gear you own.
- **The user runs live attacks on their own hardware.** Our workflow is
  *build + flash + automated‑test*; the human runs the live offensive tests.
  Never erase the device SD card.

## 3. Architecture

```
┌──────────────────────── :app (Android, Jetpack Compose) ────────────────────────┐
│  UI (Compose screens)  →  ViewModels (StateFlow)  →  Repositories                │
│                                                         │                        │
│                                      ┌──────────────────┴─────────────────┐      │
│                                      │  TransportManager (link lifecycle) │      │
│                                      └──────────────────┬─────────────────┘      │
│                                   UsbSerialTransport   BleNusTransport           │
└──────────────────────────────────────┬──────────────────────┬──────────────────┘
                                        │  :protocol (pure Kotlin codec)           │
                                        │  wifi <verb> <args>  ↔  OK/ERR/EVT <json> │
                                        ▼                      ▼
                                   USB‑OTG cable          BLE NUS (6E400001‑…)
                                        └──────── Bruce firmware fork ─────────┘
```

**Modules**

| Module | Type | Notes |
|---|---|---|
| `:protocol` | pure Kotlin/JVM | Wire codec + model. **Already exists, unit‑tested.** No Android deps so it tests on a bare JDK. |
| `:app` | Android (Compose) | The UI, transports, repositories, ViewModels. **To build.** |
| `simulator/` | Python | Fake‑Bruce that speaks the protocol; lets the app + codec be exercised with no hardware. **Exists.** |
| `tools/` | Python | `bruce_serial.py` host client for manual poking over USB. **Exists.** |

Keep `:protocol` Android‑free: the simulator conformance tests and the codec tests
are the cheap safety net that runs anywhere.

## 4. The wire protocol

One line in, one line out. SimpleCLI on the device parses quoted args + backslash
escapes. Responses are prefixed with a leading newline (`apiReply()`) so the
`OK/ERR/EVT` token always starts a fresh line even when firmware debug output
shares the stream.

```
APP → DEV :  wifi <verb> [quoted args…]
DEV → APP :  OK  <json>        success + payload
             ERR <msg>         failure
             EVT <json>        unsolicited event (counters, captures, alerts)
```

**Verbs that already exist in the firmware fork (Phase 0–2, hardware‑verified):**

| Command | Returns |
|---|---|
| `wifi scan [-hidden]` | `OK {"networks":[{ssid,rssi,ch,bssid,enc}]}` |
| `wifi info` | `OK {connected,ssid,ip,rssi,ch,bssid,mac}` |
| `wifi connect "<ssid>" "<pwd>"` | `OK/ERR {…,ok}` |
| `wifi disconnect` | `OK {connected:false}` |
| `wifi ap ["<ssid>" "<pwd>"]` | `OK {ap,ip}` |
| `wifi mac random\|default\|set <MAC>` | `OK {mac}` |
| `wifi saved` | `OK {saved:[ssid,…]}` (SSIDs only, never passwords) |
| `wifi start <feature> [arg]` | `OK {status:"queued",feature}` (single‑slot runner) |
| `wifi stop` / `wifi status` | `OK {state,feature}` |

**Verbs the app needs that the firmware must still grow (see §12):**

- **Multi‑slot parallel runner** — today's runner is single‑feature. The app's
  parallel model (§7) needs per‑feature start/stop and per‑feature status, honoring
  the radio‑role matrix.
- **Host/client scan → JSON** — `arp`/scan‑hosts currently print human text; the
  app needs `OK {hosts:[{ip,mac,vendor?,…}]}` to feed Targets ▸ Devices.
- **File manager verbs** — reuse Bruce's `storage` serial command
  (`list/read/write/mkdir/remove`) over serial/BLE, and/or the web‑UI
  `/listfiles /file /edit /upload` routes for bulk upload (USB faster than BLE).
- **Attack feature start payloads** — each attack's params (target AP/clients,
  SSID source list, portal template, channel, thresholds) marshalled into
  `wifi start <feature> "<json-args>"`.

The `:protocol` codec already encodes/decodes the Phase 0–2 verbs. Extend it as
each verb above lands, test‑first against the simulator.

## 5. Transport layer

A `Transport` interface with two implementations, swappable at runtime exactly like
the firmware swaps its `serialDevice` pointer.

```kotlin
interface Transport {
    val lines: Flow<String>          // inbound, newline‑framed
    suspend fun send(line: String)   // outbound, appends newline
    val state: StateFlow<LinkState>  // Disconnected / Connecting / Up(kind) / Lost
    suspend fun connect(); fun close()
}
```

- **UsbSerialTransport** — [`usb-serial-for-android`](https://github.com/mik3y/usb-serial-for-android).
  Handles the `USB_PERMISSION` intent, CDC/CP210x/CH34x drivers, 115200 8N1,
  OTG attach/detach broadcasts.
- **BleNusTransport** — Nordic UART Service. Service `6E400001‑B5A3‑F393‑E0A9‑E50E24DCCA9E`,
  **RX (write)** `…0002…`, **TX (notify)** `…0003…`. Reassemble notifications into
  lines. Requires the device‑side toggle **Config → Advanced → Toggle BLE API**
  (off by default; absent in LITE builds) — surface that instruction in‑app.
- **TransportManager** — owns the active transport, exposes one line stream +
  `send`, drives reconnect, and emits **link‑lost** (mock: red banner, halts running
  attacks, Reconnect). On Android 12+ request `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`;
  pre‑12, location for scan.

**Request/response discipline:** commands are serialized (one in flight) with a
timeout → `ERR timeout` surfaces as the failed‑command state (§10). `EVT` lines are
routed to whichever running attack/subscriber they belong to. Never log `OK`/`ERR`
payloads that can contain secrets (creds, saved‑net passwords) — mirror
`bruce_serial.py`, which prints only protocol lines, not echoed secrets.

## 6. Domain model (`:protocol` + app)

```
Network(ssid, rssi, ch, bssid, enc)
Device(ip, mac, vendor, host, role, os, ports[], ap, rssi)      // Targets ▸ Devices
Attack(key, title, icon, bleOk, radioRole, description, spec)   // catalog
RadioRole = AP | STA | EXCL
RunningAttack(key, sent, unit, selection, startedAt)
Credential(ssid, user?, pwd, source, time)                     // Results
Handshake(ssid, bssid, eapol, size, source, time)
SdFile(path, size, type)  /  SdTree
ActivityEvent(time, feature, message)
LinkState / SdState(usedPct) / RunnerState
```

Keep these in `:protocol` where they're transport‑shaped (serializable with
kotlinx.serialization); app‑only view state (selection, expanded card) lives in
ViewModels.

## 7. Attack catalog + parallel model (the core logic)

Nine WiFi features (Channel Analyzer was removed). Each has a **radio role** that
bounds concurrency, because there is one radio:

| Feature | key | role | unit |
|---|---|---|---|
| Beacon Spam | `beacon_spam` | EXCL | beacons |
| Deauth Flood | `deauth_flood` | EXCL | frames |
| Deauth Target | `deauth_target` | EXCL | frames |
| Evil Portal | `evil_portal` | **AP** | visitors |
| Karma | `karma` | EXCL | probes |
| Sniffer | `sniffer` | EXCL (USB) | packets |
| Handshake | `handshake` | EXCL (USB) | bursts |
| NetCut / ARP | `netcut` | **STA** | cuts |
| Jam Detect | `jam_detect` | EXCL (USB) | alerts |

**Compatibility (`canAdd`)** — APSTA shares one channel, so at most **one AP** +
any number of **STA** may run together; an **EXCL** feature runs **only by itself**:

- EXCL needs an empty running set; nothing may be added while an EXCL runs.
- AP needs no existing AP; STA needs no running EXCL.
- Evil Portal's built‑in "deauth real AP" is internal to it (the evil‑twin combo),
  not a second EXCL slot.
- While the link is down, nothing can be armed.

**Runner (app side):** a `RunningAttacks` map (key → RunningAttack) fed by `EVT`
counters. UI: a **Running tray** (Home + top of Attacks), a tab badge, and tiles in
one of three states — **running** (red), **ready**, **blocked** (greyed + the exact
reason, e.g. "needs the radio alone — stop Evil Portal"). Stop is per‑feature.

**Runner (firmware side):** needs the multi‑slot upgrade in §12. AP‑serving features
run background‑mode; STA features on their own tasks; EXCL stays exclusive; AP+STA
combos use APSTA on one channel.

## 8. Screens (→ Compose)

Each maps 1:1 to a section in `docs/ui-mock.html`. Bottom tab bar: **Home · Targets
· Attacks · Results · Settings** (5 tabs). Secondary screens route under a tab.

| Screen | Tab | Content |
|---|---|---|
| **Connect** (entry overlay) | — | pick USB / BLE link |
| **Home** | Home | link status, station/IP/MAC, running tray, tiles (Targets, Attacks, Files, AP, MAC, Saved) |
| **Targets** | Targets | segmented **Networks** (scan list, connect) / **Devices** (collapsible host cards: IP·host·role, expand → MAC/vendor/OS/ports, quick Deauth/ARP‑cut/Portscan; search bar) |
| **Attacks** | Attacks | running tray + compatibility‑aware tile grid |
| **Attack control** | Attacks | title + **"What it does"** description, auth warning, target picker(s), params, runner state/counter, live view, Arm/Stop/Retry |
| **Target picker** (sheet) | — | reusable multi/single select over Networks or Devices, "ALL / BROADCAST", filtered by AP where relevant |
| **Results hub** | Results | four cards → curated screens, "N attacks running" |
| **Credentials** | Results | rows (ssid·user/pwd·source·time), Export CSV → `/BruceEvilCreds`, Clear (confirm) |
| **Handshakes** | Results | pcap rows, per‑file **Crack** (→ `/wordlists` picker), Export, Delete (confirm) |
| **Hosts** | Results | last ARP‑sweep snapshot → deep‑links to Targets ▸ Devices |
| **Activity** | Results | source‑tagged timeline of all attack events |
| **Files** | Home | SD browser (breadcrumb, `/evil_portals /wordlists /BrucePCAP /BruceEvilCreds /BruceJS`, `ssid_list.txt`, `bruce.conf`), text editor + Save, Upload, **SD capacity meter**, SD‑full handling |
| **Settings** | Settings | theme switch (neon/phosphor), preferred transport, BLE‑API hint, (dev) error‑state previews |
| **AP / MAC / Saved** | Home | soft‑AP start, MAC randomize/restore, saved‑SSID list |

## 9. State, loading & error states

The mock already designs these — port them, don't invent new ones:

- **Skeleton loaders** on network scan + ARP sweep (not spinners).
- **Lost link** — red banner, halts running attacks, logs it, greys all arm actions,
  Reconnect flow.
- **Failed command** — runner ERROR state with the `ERR <msg>` text + Retry.
- **SD full** — capacity meter + blocked upload + inline warning.
- **Empty states that teach** (e.g. Devices before a scan explains how to scan).
- **Destructive actions confirm** (clear creds, delete handshake).

## 10. Theming & accessibility

- **Two in‑app themes:** *neon* (cyan `#00F0FF` / magenta `#FF2A6D`) and *phosphor*
  (green `#39FF14` / amber `#FFB000`), switchable in Settings; a theme‑independent
  **armed red `#FF003C`** for offensive/running state. Model as a Compose
  `ColorScheme` + a role token for `armed`. No Material dynamic color.
- **Font:** JetBrains Mono throughout (committed terminal brief) + Orbitron for the
  display headings. Bundle them; don't rely on system fonts.
- **Accessibility floor (already fixed in the mock, keep it):** secondary text ≥
  4.5:1 in both themes (tint from the theme hue, not gray); visible focus on every
  control; real touch targets (≥48dp); honor reduced motion; content descriptions
  on icon‑only controls.
- **Known debt:** the mock's icon layer is Unicode glyphs — the real app should ship
  a proper single‑stroke icon set (vector drawables). Treat as its own task.

## 11. Testing

- **`:protocol` unit tests** (exist) — encode/decode every verb. Extend per new verb.
- **Simulator conformance** — `python3 simulator/test_bruce_sim.py`; the fake‑Bruce
  lets ViewModels/repositories be integration‑tested with no device.
- **Instrumented UI** — Compose tests for the parallel‑runner compatibility rules,
  target picker, and each error state.
- **Live hardware** — *we* build/flash/auto‑test; the **user** runs live attacks on
  their own gear. Each firmware phase has a hardware‑verification checkpoint.
- **Build/JDK gotcha:** Kotlin 2.0.21 needs **JDK 17** (a Homebrew JDK 21+/27 default
  throws "Internal compiler error"). Run:
  `JAVA_HOME=$(/usr/libexec/java_home -v 17) ./gradlew :protocol:test`.

## 12. Firmware work this app depends on

Tracked in `../bruce-wifi-firmware`. Order:

1. **Multi‑slot parallel runner** honoring the radio‑role matrix (replaces the
   single‑slot `wifi_api.cpp`). *Gate: live beacon‑spam test, then this.*
2. **Host/client scan → JSON** verbs feeding Targets ▸ Devices.
3. **File‑manager verbs** (`storage` serial command / web‑UI upload routes).
4. **Attack features** wired to `wifi start <feature> <json>`: deauth (flood/target),
   evil portal, netcut, sniffer, handshake, karma, jam detect.

Each is build+flash+auto‑test by us; the user runs the live offensive test at its
checkpoint before we move on.

## 13. Deferred (post‑V1)

- **Bluetooth attacks** (BLE spam, BLE scan, Bad‑BLE). Natural fit but out of the
  WiFi V1 scope, and **must be USB‑driven** (a BLE attack seizes the same radio the
  BLE control link uses). Revisit as a separate "Bluetooth" surface in V2.

## 14. Phased build plan (app)

> Each phase ends with a verification checkpoint. Don't start the next until its
> checks pass. Keep `:protocol` Android‑free throughout.

- [ ] **P0 — Android skeleton.** Add `:app` (Compose, min SDK 26 / target 35),
      wire `settings.gradle.kts`, bottom‑nav scaffold, two‑theme `ColorScheme`,
      fonts. *Check: app launches, tabs switch, both themes render.*
- [ ] **P1 — Transport + protocol.** `Transport` interface, `UsbSerialTransport`,
      `TransportManager`, request/response with timeout. Connect screen.
      *Check: against the Python simulator over a loopback/USB, `wifi scan` and
      `wifi info` round‑trip and render on Home + Targets ▸ Networks.*
- [ ] **P2 — Targets.** Networks (scan/connect) + Devices (host cards, search,
      quick actions). *Check: scan populates; device detail expands; search filters.*
- [ ] **P3 — Attacks + parallel runner.** Catalog, `canAdd`, running tray, tiles,
      attack‑control (descriptions, pickers, params, live view, arm/stop/retry).
      *Check: compatibility rules match §7; EVT counters drive the tray.*
- [ ] **P4 — Results hub.** Credentials / Handshakes / Hosts / Activity, confirms,
      exports deep‑link to Files. *Check: running attacks feed each screen.*
- [ ] **P5 — Files.** SD browser, editor, upload, capacity + SD‑full. *Check: browse,
      edit+save, upload, full‑state.*
- [ ] **P6 — BLE transport.** `BleNusTransport`, permissions, the BLE‑API hint, the
      "capture is lossy over BLE" guidance. *Check: same round‑trips as P1 over BLE.*
- [ ] **P7 — States + a11y polish.** Lost‑link, failed‑command, skeletons, reduced
      motion, contrast, focus, icon set. *Check: `/impeccable critique` ≥ 35/40.*

## 15. Pointers

- UI spec: [`docs/ui-mock.html`](ui-mock.html) (the Bruce Deck mock).
- Codec: `protocol/src/main/kotlin/com/brucewifi/protocol/Protocol.kt` (+ tests).
- Simulator: `simulator/bruce_sim.py`, `simulator/test_bruce_sim.py`.
- Host client: `tools/bruce_serial.py`.
- Firmware fork: `../bruce-wifi-firmware` (Phase 0–2 hardware‑verified).
