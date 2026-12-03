# Bruce Deck — Structured Test Plan & Status

Status legend: **PASS** · **FAIL** · **BLOCKED** (external/hardware) · **TODO** · **WIP**

Targets: WiFi `TESTNET` (2.4 GHz) / `TESTNET5` (5 GHz ch44) on 192.168.50.0/24 ·
Test host `operator@192.168.50.112` (Ubuntu, 5 GHz client, MAC aa:bb:cc:00:11:22) ·
Bruce STA MAC 24:6f:28:ab:cd:ef · gateway 192.168.50.1 (e8:9c:25:00:00:01).

Three links, each exercising the **same** companion protocol (`wifi …` / `fs …` → `OK/ERR/EVT`):
- **DEMO** (FakeTransport) — app logic only.
- **USB-OTG** (phone ↔ Bruce) — full radio, sustained WiFi assoc OK.
- **BLE NUS** (phone ↔ Bruce) — WiFi+BLE coexistence (SW coex compiled in; NOT mutually exclusive).

Harness lessons (Phase 0): (a) **Never pulse DTR/RTS on this board** — it breaks HWCDC; open and talk with no reset. (b) BLE API is OFF at boot; enable with the new `ble_api` serial cmd (no reset). (c) measure host-impact attacks from the host over SSH (key + passphrase: see `docs/TESTBED.md` / gitignored `docs/TESTBED.local.md`).

---

## Phase 1 — DEMO (FakeTransport)  [app logic]
| # | Test | Status | Evidence |
|---|------|--------|----------|
|1.1| Join → station populates | PASS | TESTNET/192.168.50.203 |
|1.2| Scan hosts → host cards | PASS | 6 devices incl .112, port-22 risk flag |
|1.3| Quick-attack ARP CUT deep-links to netcut pre-targeted | PASS | |
|1.4| Arm attack → runner counters tick | PASS | |
|1.5| Handshake capture → Results → crack → credential | PASS | recovered cred |
|1.6| Credentials export / Files / AP / MAC / themes | PASS | full walkthrough |

## Phase 2 — USB companion protocol (direct serial = what the app sends)
| # | Test | Status | Evidence |
|---|------|--------|----------|
|2.1| `wifi info` | PASS | OK json |
|2.2| `wifi scan` | PASS | networks incl TESTNET ch2 |
|2.3| `wifi saved` / `status` | PASS | OK |
|2.4| `wifi connect TESTNET` | PASS | connected:true ip .203 |
|2.5| `wifi hosts` (SCAN HOSTS) | PASS | 10 hosts incl .112 |
|2.6| `fs list "/"` | PASS | OK |
|2.7| `wifi mac random/default` | PASS | OK |
|2.8| `wifi start beacon_spam` / `stop` | PASS | queued/idle |
|2.9| `wifi start netcut <ip>` / `stop` | PASS | see 3.1 |

## Phase 3 — Host-targeted attacks vs 192.168.50.112 (measured from host via SSH)
| # | Test | Status | Evidence |
|---|------|--------|----------|
|3.1| **netcut** (ARP) | PASS | gw ARP→Bruce MAC, net=DOWN ~34 s, auto-restored |
|3.2| **deauth** | BLOCKED | host on 5 GHz ch44; Bruce 2.4 GHz-only radio |
|3.3| beacon_spam | N/A | not host-targeted (RF noise only) |
|3.4| handshake capture (deauth-assisted) | BLOCKED | same 5 GHz limit + needs 2.4 GHz client |

## Phase 4 — App over BLE  [the user's current focus]
| # | Test | Status | Evidence / Notes |
|---|------|--------|------------------|
|4.1| Discover Bruce over BLE | PASS | app finds it when advertising |
|4.2| Connect + CCCD subscribe → Up | PASS | reaches "No reply to handshake" |
|4.3| **Handshake `wifi info` round-trip** | **PASS** | Fixed: serial `ble_api` cmd now uses non-blocking `setBLEAPIEnabled(true)` (was `enableBLEAPI()` whose `displayInfo(…,true)` keypress-wait wedged the serial-cmds task). App shows "handshake OK" over BLE; firmware processes `COMMAND: wifi info`. (Normal UI-toggle enable was never affected.) |
|4.4| `wifi scan` over BLE | PASS | TARGETS populated 27 networks over BLE |
|4.5| `wifi connect` over BLE (coexistence live-test) | **PASS** | Joined TESTNET over BLE → STATION TESTNET, IPV4 192.168.50.203, MAC 24:6F:28:AB:CD:EF. **Coexistence CONFIRMED** — sustained WiFi assoc while BLE link live. (Earlier "Wifi Offline" was the Gboard auto-space mangling the password, not a radio/RAM limit. post-mode internal heap ~27 KB still sufficed.) |
|4.6| **scan hosts** over BLE (app) | PASS | Tapped SCAN HOSTS over BLE → firmware `COMMAND: wifi hosts` → app DEVICES populated 7 hosts (.1/.23/.51/.74/.181/.182/+1). The original "scan hosts not working" now works through the app over BLE. |
|4.7| **netcut** over BLE (app), measured from host | **PASS** | Full chain over BLE: app join TESTNET → scan hosts → host card → ARP CUT → safety confirm → ARM. Host log: **net=DOWN ~43 s** (34 samples), gateway ARP poisoned to Bruce MAC 24:6f:28:ab:cd:ef; app STOP → **fully restored** (gw back to e8:9c:25:00:00:01, net UP). Required fix F6 (app sends target MAC; firmware now matches MAC or IP). Minor: app "cut" counter stays 0 (runner emits no EVT progress for netcut) — cosmetic. |

## RESULT: Wi-Fi attacks DO work over BLE
Proven live through the app over BLE, end to end: discover → connect+subscribe → `wifi info` → `wifi scan` → `wifi connect` (sustained assoc, coexistence) → **scan hosts** → **netcut** (measured host outage + restore). The earlier "BLE can't do WiFi attacks" belief was wrong.

## Phase 5 — App over USB-OTG (phone ↔ Bruce)
| # | Test | Status | Notes |
|---|------|--------|-------|
|5.1| USB-OTG preflight passes | BLOCKED | needs Bruce re-cabled to phone (one USB-C port; wireless-adb to keep control) |
|5.2| scan hosts + netcut via app over USB-OTG | TODO | protocol already proven (Phase 2) |

## Phase 6 — Remaining feature coverage (real link)
| # | Test | Status | Notes |
|---|------|--------|-------|
|6.1| Files/SD browse + edit | TODO | `fs` API works over serial |
|6.2| AP mode | TODO | |
|6.3| Other attacks (sniffer/karma/evil_portal/jam/deauth) via companion | BLOCKED | firmware runner wires only `beacon_spam`+`netcut`; others return `ERR unknown feature` |

---

## Open findings / bugs
- **F1 (FIXED, firmware):** BLE handshake dead — my `ble_api` serial cmd called `enableBLEAPI()` whose `displayInfo(…,true)` keypress-wait **wedged the serial-commands task**, so BLE input was buffered but never processed. Fix: non-blocking `setBLEAPIEnabled(true)`. (RX write arrived fine — `[BLE-RX]` diag; the task was stuck.)
- **F6 (FIXED, firmware):** app targets netcut by MAC; `netcutApiCutTarget` only accepted an IP (`bad target ip`). Now matches MAC or IP.
- **F2 (fixed, firmware):** `wifi hosts` + `wifi connect wifiConnected` + headless ARPScanner — scan hosts now works.
- **F3 (added, firmware):** headless `netcut` companion feature + `ble_api` serial toggle.
- **F4 (corrected belief):** WiFi attacks over BLE are NOT blocked by coexistence (code + build evidence).
- **F5 (hardware):** deauth can't reach a 5 GHz client from 2.4 GHz Bruce.

## Execution order (next)
1. **4.3** — isolate why the app's BLE RX write doesn't reach the firmware (fix F1).
2. **4.4 → 4.7** — scan + connect + scan-hosts + netcut through the app over BLE, netcut measured from host.
3. **6.x** — files/AP/other-attack coverage as time allows.
