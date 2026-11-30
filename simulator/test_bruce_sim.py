"""Protocol conformance tests for the fake-Bruce simulator. Run:
    python3 test_bruce_sim.py
Doubles as the executable spec the firmware and the Android codec must match.
"""

import json

from bruce_sim import BruceSim


def _one(sim, line):
    out = sim.handle(line)
    assert len(out) == 1, f"expected 1 line for {line!r}, got {out}"
    return out[0]


def _ok(line):
    assert line.startswith("OK "), f"expected OK, got {line!r}"
    return json.loads(line[3:])


def test_scan_shape():
    data = _ok(_one(BruceSim(), "wifi scan"))
    nets = data["networks"]
    assert len(nets) == 3
    for n in nets:
        assert set(n) == {"ssid", "rssi", "ch", "bssid", "enc"}
        assert isinstance(n["rssi"], int) and isinstance(n["ch"], int)


def test_scan_hidden_flag_accepted():
    assert _ok(_one(BruceSim(), "wifi scan -hidden"))["networks"]


def test_info_before_and_after_connect():
    sim = BruceSim()
    info = _ok(_one(sim, "wifi info"))
    assert info["connected"] is False and "ip" not in info and info["mac"]

    # Quoted SSID with a space must round-trip (SimpleCLI/shlex unquoting).
    res = _ok(_one(sim, 'wifi connect "CoffeeShop" "my pass"'))
    assert res["connected"] is True and res["ssid"] == "CoffeeShop" and res["ok"] is True

    info2 = _ok(_one(sim, "wifi info"))
    assert info2["connected"] is True and info2["ssid"] == "CoffeeShop" and info2["ip"]


def test_connect_requires_ssid():
    assert _one(BruceSim(), "wifi connect").startswith("ERR")


def test_saved_tracks_connects():
    sim = BruceSim()
    assert _ok(_one(sim, "wifi saved"))["saved"] == []
    _one(sim, 'wifi connect "HomeNet" "pw"')
    _one(sim, 'wifi connect "CoffeeShop" "pw"')
    assert _ok(_one(sim, "wifi saved"))["saved"] == ["HomeNet", "CoffeeShop"]


def test_disconnect():
    sim = BruceSim()
    _one(sim, 'wifi connect "HomeNet" "pw"')
    assert _ok(_one(sim, "wifi disconnect")) == {"connected": False}
    assert _ok(_one(sim, "wifi info"))["connected"] is False


def test_ap_mode():
    data = _ok(_one(BruceSim(), 'wifi ap "MyAP" "appass12"'))
    assert data["ap"] == "MyAP" and data["ip"] == "192.168.4.1"


def test_mac_modes():
    sim = BruceSim()
    assert _ok(_one(sim, "wifi mac random"))["mac"] == "02:00:00:AB:CD:EF"
    assert _ok(_one(sim, "wifi mac set DE:AD:BE:EF:00:11"))["mac"] == "DE:AD:BE:EF:00:11"
    assert _ok(_one(sim, "wifi mac default"))["mac"] == "24:6F:28:AA:BB:CC"
    assert _one(sim, "wifi mac bogus").startswith("ERR")


def test_start_status_stop_lifecycle():
    sim = BruceSim()
    assert _ok(_one(sim, "wifi status"))["state"] == "idle"
    assert _ok(_one(sim, "wifi start beacon_spam")) == {"status": "queued", "feature": "beacon_spam"}
    st = _ok(_one(sim, "wifi status"))
    assert st["state"] == "running" and st["feature"] == "beacon_spam"
    assert _one(sim, "wifi start deauth_flood").startswith("ERR busy")
    assert _ok(_one(sim, "wifi stop"))["state"] == "idle"


def test_unknown_feature_and_verb():
    assert _one(BruceSim(), "wifi start nope").startswith("ERR unknown feature")
    assert _one(BruceSim(), "wifi frobnicate").startswith("ERR unknown verb")


def test_evt_stream_and_evil_portal_creds():
    sim = BruceSim()
    _one(sim, "wifi start evil_portal")
    evts = [sim.tick() for _ in range(3)]
    assert all(e.startswith("EVT ") for e in evts)
    last = json.loads(evts[-1][4:])
    assert last["sent"] == 3 and last["creds"]["pwd"] == "hunter2"
    assert _ok(_one(sim, "wifi status"))["creds"]["pwd"] == "hunter2"


def test_tick_idle_is_none():
    assert BruceSim().tick() is None


if __name__ == "__main__":
    import traceback

    tests = [v for k, v in sorted(globals().items()) if k.startswith("test_")]
    failed = 0
    for t in tests:
        try:
            t()
            print(f"PASS {t.__name__}")
        except Exception:
            failed += 1
            print(f"FAIL {t.__name__}")
            traceback.print_exc()
    print(f"\n{len(tests) - failed}/{len(tests)} passed")
    raise SystemExit(1 if failed else 0)
