"""Minimal serial client for driving a Bruce device's companion API from the
host — the same wire protocol the Android app uses. Reusable across phases.

Usage: bruce_serial.py <port> <cmd> [<cmd> ...]
  e.g. bruce_serial.py /dev/cu.usbmodem1101 "wifi scan" "wifi info"
Prints each command, the raw lines seen, and the first OK/ERR reply.
Exit code 0 if every command got an OK, 1 otherwise.
"""

import sys
import time

import serial  # pyserial


def run(port: str, cmds: list[str]) -> int:
    ser = serial.Serial(port, 115200, timeout=0.3)
    time.sleep(1.5)  # let any boot chatter settle
    ser.reset_input_buffer()
    failures = 0
    for cmd in cmds:
        print(f">>> {cmd}", flush=True)
        ser.write((cmd + "\n").encode())
        ser.flush()
        reply = None
        deadline = time.time() + 10
        while time.time() < deadline:
            line = ser.readline().decode(errors="replace").strip()
            if not line:
                continue
            # Only surface protocol lines; the firmware shares this stream with
            # verbose debug output (which can echo secrets), so suppress the rest.
            if line.startswith(("OK ", "ERR", "EVT ")) or line == "OK":
                print(f"    {line}", flush=True)
            if line.startswith("OK ") or line == "OK":
                reply = line
                break
            if line.startswith("ERR"):
                reply = line
                break
        if reply is None:
            print("    (no OK/ERR within timeout)", flush=True)
            failures += 1
        elif reply.startswith("ERR"):
            failures += 1
    ser.close()
    return 1 if failures else 0


if __name__ == "__main__":
    if len(sys.argv) < 3:
        print(__doc__)
        raise SystemExit(2)
    raise SystemExit(run(sys.argv[1], sys.argv[2:]))
