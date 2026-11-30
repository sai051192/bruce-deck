"""Fake-Bruce simulator: a board-free stand-in that speaks the Bruce WiFi
companion protocol, so the Android app and the protocol codec can be tested
end to end without hardware.

Wire protocol (one UTF-8 line per message, '\\n'-terminated) — identical over
USB serial and the BLE NUS pipe:

  Request   : wifi <verb> [args...]      args are space-separated, quoted when
                                         they contain spaces (SimpleCLI quoting).
  Reply     : OK <json>        success, with data
              ERR <message>    failure
  Async push: EVT <json>       status/results while a long-running feature runs

Requests are simple verbs + values (positional, quote-safe); replies are
structured JSON. This mirrors the firmware's `wifi` SimpleCLI command
(src/core/serial_commands/wifi_commands.cpp), whose parser unquotes arguments.

Verbs:
  scan [-hidden]              -> OK {"networks":[{ssid,rssi,ch,bssid,enc}...]}
  info                       -> OK {"connected",...,"mac"}
  connect <ssid> <pwd>       -> OK {"connected":true,...,"ok":true}
  ap [<ssid> <pwd>]          -> OK {"ap","ip"}
  mac random|default|set <m> -> OK {"mac"}
  saved                      -> OK {"saved":[ssid...]}
  start <feature> [args]     -> OK {"status":"queued","feature"}   (+ EVT stream)
  status                     -> OK {"state",...}
  stop                       -> OK {"state":"idle"}
"""

from __future__ import annotations

import json
import shlex
import sys

# Canned scan result so tests are deterministic. enc is the ESP32
# wifi_auth_mode_t int (0=open, 3=WPA2_PSK, 4=WPA_WPA2), matching
# WiFi.encryptionType(). One SSID has a space, to exercise quoting.
_CANNED_NETWORKS = [
    {"ssid": "HomeNet", "rssi": -42, "ch": 6, "bssid": "AA:BB:CC:11:22:33", "enc": 3},
    {"ssid": "CoffeeShop", "rssi": -67, "ch": 11, "bssid": "AA:BB:CC:44:55:66", "enc": 4},
    {"ssid": "", "rssi": -80, "ch": 1, "bssid": "DE:AD:BE:EF:00:01", "enc": 0},
]

# Features the API can start, and whether they are reliable over BLE.
# RX-capture features lose packets while BLE is active (ESP32 coexistence),
# so the app steers these to USB.
_FEATURES = {
    "beacon_spam": {"ble_ok": True},
    "deauth_flood": {"ble_ok": True},
    "deauth_target": {"ble_ok": True},
    "evil_portal": {"ble_ok": True},
    "karma": {"ble_ok": True},
    "sniffer": {"ble_ok": False},
    "handshake": {"ble_ok": False},
    "channel_analyzer": {"ble_ok": False},
    "jam_detect": {"ble_ok": False},
    "netcut": {"ble_ok": True},
    "scan_hosts": {"ble_ok": True},
}


class BruceSim:
    """Stateful simulator. `handle(line)` returns the response lines for one
    request. `tick()` yields the next async EVT while a feature runs."""

    def __init__(self) -> None:
        self.connected = False
        self.ssid = ""
        self.mac = "24:6F:28:AA:BB:CC"
        self.saved: list[str] = []
        self.ap: str | None = None
        self.running: str | None = None  # feature name or None (idle)
        self._sent = 0
        self._creds: dict | None = None

    # --- request handling -------------------------------------------------

    def handle(self, line: str) -> list[str]:
        line = line.strip()
        if not line:
            return []
        try:
            toks = shlex.split(line)
        except ValueError:
            return ["ERR malformed quoting"]
        if not toks or toks[0] != "wifi":
            return [f"ERR unknown command: {toks[0] if toks else ''}"]
        if len(toks) < 2:
            return ["ERR missing verb"]
        verb = toks[1]
        rest = toks[2:]
        args = [a for a in rest if not a.startswith("-")]
        flags = {a.lstrip("-") for a in rest if a.startswith("-")}
        fn = getattr(self, f"_verb_{verb}", None)
        if fn is None:
            return [f"ERR unknown verb: {verb}"]
        return fn(args, flags)

    def _ok(self, obj: dict) -> list[str]:
        return ["OK " + json.dumps(obj, separators=(",", ":"))]

    def _info(self) -> dict:
        info: dict = {"connected": self.connected, "mac": self.mac}
        if self.connected:
            info.update(ssid=self.ssid, ip="192.168.1.50", rssi=-42, ch=6,
                        bssid="AA:BB:CC:11:22:33")
        return info

    def _verb_scan(self, _args, _flags) -> list[str]:
        return self._ok({"networks": _CANNED_NETWORKS})

    def _verb_info(self, _args, _flags) -> list[str]:
        return self._ok(self._info())

    def _verb_connect(self, args, _flags) -> list[str]:
        if not args or not args[0].strip():
            return ["ERR connect requires ssid"]
        self.ssid = args[0]
        self.connected = True
        if self.ssid not in self.saved:
            self.saved.append(self.ssid)
        info = self._info()
        info["ok"] = True
        return self._ok(info)

    def _verb_disconnect(self, _args, _flags) -> list[str]:
        self.connected = False
        self.ssid = ""
        return self._ok({"connected": False})

    def _verb_ap(self, args, _flags) -> list[str]:
        self.ap = args[0] if args else "BruceNet"
        self.connected = False
        return self._ok({"ap": self.ap, "ip": "192.168.4.1"})

    def _verb_mac(self, args, _flags) -> list[str]:
        mode = args[0] if args else ""
        if mode == "random":
            self.mac = "02:00:00:AB:CD:EF"
        elif mode == "set":
            if len(args) < 2:
                return ["ERR mac set requires a value"]
            self.mac = args[1]
        elif mode == "default":
            self.mac = "24:6F:28:AA:BB:CC"
        else:
            return ["ERR mac mode must be random|set|default"]
        return self._ok({"mac": self.mac})

    def _verb_saved(self, _args, _flags) -> list[str]:
        return self._ok({"saved": self.saved})

    def _verb_start(self, args, _flags) -> list[str]:
        feature = args[0] if args else ""
        if feature not in _FEATURES:
            return [f"ERR unknown feature: {feature}"]
        if self.running is not None:
            return [f"ERR busy: {self.running} already running"]
        self.running = feature
        self._sent = 0
        self._creds = None
        return self._ok({"status": "queued", "feature": feature})

    def _verb_status(self, _args, _flags) -> list[str]:
        if self.running is None:
            return self._ok({"state": "idle"})
        st = {"state": "running", "feature": self.running, "sent": self._sent}
        if self._creds:
            st["creds"] = self._creds
        return self._ok(st)

    def _verb_stop(self, _args, _flags) -> list[str]:
        self.running = None
        self._sent = 0
        return self._ok({"state": "idle"})

    # --- async stream -----------------------------------------------------

    def tick(self) -> str | None:
        """Advance a running feature one step; return an EVT line or None."""
        if self.running is None:
            return None
        self._sent += 1
        evt: dict = {"feature": self.running, "sent": self._sent}
        if self.running == "evil_portal" and self._sent == 3:
            self._creds = {"ssid": self.ssid or "FreeWiFi", "pwd": "hunter2"}
            evt["creds"] = self._creds
        return "EVT " + json.dumps(evt, separators=(",", ":"))


def main() -> None:
    """Line REPL over stdin/stdout, so a PTY or pipe can drive the sim."""
    sim = BruceSim()
    for line in sys.stdin:
        for out in sim.handle(line):
            sys.stdout.write(out + "\n")
        sys.stdout.flush()


if __name__ == "__main__":
    main()
