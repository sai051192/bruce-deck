# Bruce Deck — Hardware Testing Handoff

> **Audience:** you, testing on your own gear. The automated side is done (57
> tests green, app builds, UI renders under Robolectric, `/impeccable` 35/40).
> This covers only what needs a **real Bruce device + your phone** — the P1/P6
> checkpoints and the live offensive tests the build plan assigns to you
> (§2/§11/§14). **Authorized networks and devices you own, only.**

## 0. What you need

- **Bruce device:** LilyGo **T‑Embed CC1101** flashed with the firmware fork
  (`../bruce-wifi-firmware`).
- **Android phone:** USB‑OTG capable (most are), Android 8+ (minSdk 26).
- **A USB‑C ↔ phone cable** (USB‑OTG). For BLE, no cable.
- *(Optional)* a spare phone/laptop as a consenting "victim" for deauth/portal
  tests on **your own** AP.

## 1. Flash the firmware

```sh
cd ../bruce-wifi-firmware
export PATH="$PWD/../.penv/bin:$PATH"        # the repo's pinned PlatformIO
pio run -e lilygo-t-embed-cc1101 -t upload    # build + flash over USB
pio device monitor -b 115200                  # optional: watch the serial log
```

The firmware **compiles clean** (verified). It currently implements the Phase 0–2
verbs: `scan/info/connect/disconnect/ap/mac/saved/start/stop/status`. The §12
verbs (`wifi hosts`, `storage *`, per‑feature `stop`, multi‑slot runner) are **not
in the firmware yet** — the app degrades gracefully where they're missing (see §5).

## 2. Install the app

```sh
cd bruce-deck
export JAVA_HOME=$(/usr/libexec/java_home -v 17) ANDROID_HOME=$HOME/Library/Android/sdk
./gradlew :app:installDebug     # with the phone plugged in + USB debugging on
# or copy app/build/outputs/apk/debug/app-debug.apk to the phone and tap it
```

## 3. Connection (build‑plan **P1** + **P6**)

| Step | Expect |
|---|---|
| Open app → **Connect** overlay | USB‑OTG / BLE / Demo choices |
| Plug Bruce in, tap **USB‑OTG**, approve the USB‑permission dialog | Home shows link chip **USB** lit, `DEVICE STATUS = IDLE` |
| **Targets ▸ Networks ▸ Rescan** | real nearby SSIDs populate (round‑trips `wifi scan`) |
| Home shows **Station / IPv4 / MAC** after `wifi info` | matches the device |
| On the Bruce: **Config → Advanced → Toggle BLE API** (ON), then app → Connect → **BLE** | same round‑trips over BLE (scan/info); **P6 check** |

**P1 pass =** `wifi scan` + `wifi info` round‑trip and render over USB.
**P6 pass =** same over BLE. Capture features (sniffer/handshake) are **lossy over
BLE** by design — prefer USB and the app says so.

## 4. The nine features (build‑plan **P3** live checks)

Arm each from **Attacks**; offensive ones now show an **arm‑confirmation** naming
the target scope. **Run these only against your own AP/devices.**

| Feature | What to verify live | Notes |
|---|---|---|
| Beacon Spam | decoy SSIDs appear in a scanner nearby | EXCL — nothing else can run alongside |
| Deauth Flood | your test client drops off every AP | EXCL; channel‑hops |
| Deauth Target | only the chosen client on the chosen AP drops | pick AP + client in the picker |
| Evil Portal | phone sees the cloned AP; a typed cred shows in **Results ▸ Credentials** | AP role — one STA (NetCut) may run with it |
| Karma | a probing device is lured to connect | EXCL |
| Sniffer *(USB)* | a `.pcap` grows in **Files ▸ /BrucePCAP** | capture — USB |
| Handshake *(USB)* | the 4‑way EAPOL captures on your AP | capture — USB |
| NetCut / ARP | a chosen LAN host loses the gateway, resumes on stop | STA role; needs the Bruce joined to the LAN |
| Jam Detect *(USB)* | the gauge spikes when you run a deauth nearby | passive detector — no arm confirm |

**Parallel/compat check (§7):** start Evil Portal (AP) + NetCut (STA) together →
both run. Try to add any EXCL feature → tile greys out with the exact reason
("needs the radio alone — stop …"). Stop is per‑feature from the running tray.

## 5. Expected graceful‑degradation (until §12 firmware lands)

These are **not bugs** — the app is honest about missing firmware verbs:

- **Targets ▸ Devices ▸ Scan Hosts** → red notice *"Host scan needs a firmware
  update (wifi hosts · §12)."*
- **Files** (`storage` verbs) and **per‑feature stop** fall back / show a notice;
  stopping any single feature still halts the running one (bare `wifi stop`).

The firmware is **mostly there** — most §12 verbs now exist; only two items remain:
- **`wifi stop <feature>` already works** (the firmware's `stop` branch replies
  `OK` and halts the running feature; the app's fallback is belt-and-suspenders).
- **`wifi hosts` is now implemented** (this pass) in `wifi_commands.cpp`, reusing
  `ARPScanner` (a `getHosts()` accessor was added) to emit
  `OK {"hosts":[{ip,mac,host,vendor,rssi}]}`. **Compile-verified** (full firmware
  build SUCCESS); **not yet flash-tested** — verify Targets ▸ Devices on hardware
  (note: a full subnet sweep can take a while; the app's timeout is 6 s).
- **File API is now implemented** (this pass): a dedicated `fs <verb> <path>
  [content]` companion command (list/read/write/mkdir/remove → `OK {"files":…}` /
  `OK {"content":…}`), separate from Bruce's human `storage` CLI so neither breaks.
  The app's `Storage.*` codec now targets `fs`. **Compile-verified**; flash-test the
  Files screen (browse / edit+save / upload).
- **Attack runner wiring + multi-slot** are the remaining firmware work, and both
  need on-hardware iteration (§12 gates them on a live beacon-spam test first):
  - **Only `beacon_spam` is wired into the companion runner today**
    (`modules/wifi/wifi_api.cpp` `isKnownFeature`). So on real hardware,
    `wifi start beacon_spam` runs, but `deauth_flood`/`evil_portal`/etc. return
    *"unknown feature"* — the app shows the arm-ERROR state for those until each is
    wired in (§12 item 4). The app, catalog, pickers, and parallel logic are all
    ready; they just need the firmware feature functions connected.
  - **Multi-slot** can't be a localized change: the attack functions block until
    `EscPress`, own the TFT, and share one global stop flag, so running several at
    once needs each rearchitected (per-instance stop, no TFT ownership, coordinated
    APSTA/channel). That behavior is only verifiable with a radio, so it's left for
    on-device work rather than written blind (a shell that compiles but deadlocks on
    the shared flag/display would be worse than this honest note).

The implemented firmware changes (`wifi hosts` + the `fs` API, in
`src/core/serial_commands/wifi_commands.cpp` and
`src/modules/ethernet/ARPScanner.h`) **compile clean** and are ready to flash +
on-device test (the plan's §12 rule).

## 6. Error states to spot‑check (**P7**)

- Unplug the cable mid‑run → red **LINK LOST** banner, running attacks halt, a
  **Reconnect** flow, and an activity‑log note.
- **Settings ▸ dev** toggles: *Next ARM fails* → ERROR + RETRY; *SD card full* →
  blocked upload + inline warning in Files; *Drop link* → same as unplugging.

## 7. Report back

For each feature: ✅ works / ⚠️ works with caveat / ❌ fails, plus the serial log
(`pio device monitor`) for any ❌. That closes the P1/P3/P6 hardware checkpoints.

**Never erase the device SD card.** Offensive use is gated on authorization —
every attack screen carries the notice for a reason.
