#!/usr/bin/env python3
"""Battery check (spec: "Battery check (manual, once per release)").

Run after a normal day of use, with the phone (or emulator) connected over adb:

    make battery                 # read the device's stats and print pass/fail per item
    make battery BUGREPORT=1     # also save `adb bugreport` for Battery Historian

Pass: no wakelocks held by Augur, no location requests while home isn't visible, jobs limited to
the 15-minute backstop (IngestWorker) and charging-time training (ReplayWorker).

Sources: `dumpsys batterystats` (Augur's uid: wakelocks, jobs, wakeup alarms), `dumpsys appops`
(location access and rejects with the uid state they happened in: `top` = home on screen),
`dumpsys jobscheduler` (each job's constraints) and `dumpsys alarm` (Augur's pending alarms).
Wakelocks whose names start with `*` (`*job*`, `*alarm*`, `*launch*`, `*vibrator*` …) are held by the
system on Augur's behalf and are reported but don't fail the check. appops keeps only the latest
access per uid state, so "no background location" is as far back as those entries go.
"""
import argparse
import datetime
import re
import subprocess
import sys

PKG = "com.muthukumar.augur"
ALLOWED_JOBS = {"IngestWorker": "15-minute backstop", "ReplayWorker": "weekly job while charging and idle"}


def adb(*args: str) -> str:
    return subprocess.run(["adb", *args], capture_output=True, text=True, check=True).stdout


def package_info() -> tuple[str, str]:
    """Augur's uid name (u0aNNN) and when this build was installed ("2026-11-28 10:30:01")."""
    out = adb("shell", "dumpsys", "package", PKG)
    m = re.search(r"appId=(\d+)", out)
    if not m:
        sys.exit(f"{PKG} is not installed on the connected device")
    t = re.search(r"lastUpdateTime=([\d-]+ [\d:]+)", out)
    return f"u0a{int(m.group(1)) - 10000}", t.group(1) if t else "0000-00-00 00:00:00"


def uid_section(stats: str, uid: str) -> str:
    """The per-uid block of `dumpsys batterystats` (starts at '  u0aNNN:')."""
    lines = stats.splitlines()
    out, inside = [], False
    for line in lines:
        if re.match(rf"^  {uid}:\s*$", line):
            inside = True
            continue
        if inside and re.match(r"^  \S", line):
            break
        if inside:
            out.append(line)
    return "\n".join(out)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--bugreport", action="store_true", help="also save adb bugreport for Battery Historian")
    ap.add_argument("--since", help='count location entries from this time ("2026-11-28 10:30"); default: when this build was installed')
    a = ap.parse_args()

    uid, installed = package_info()
    since_ts = a.since or installed
    stats = adb("shell", "dumpsys", "batterystats", PKG)
    sec = uid_section(stats, uid)
    since = re.search(r"Time on battery: (.+?) realtime", stats)
    print(f"Augur ({uid}) · battery stats since the last charge/reset: {since.group(1) if since else 'unknown'}\n")
    ok = True

    # 1. Wakelocks.
    wl = re.findall(r"Wake lock (\S+)(.*)", sec)
    own = [(n, rest) for n, rest in wl if not n.startswith("*")]
    print("1. Wakelocks held by Augur:", "none" if not own else "FOUND")
    for n, rest in own:
        print(f"     {n}{rest}")
    for n, rest in wl:
        if n.startswith("*"):
            print(f"     (system, on Augur's behalf) {n}{rest.strip() and ' ' + rest.strip()}")
    ok &= not own

    # 2. Location while home isn't visible.
    ops = adb("shell", "dumpsys", "appops", "--package", PKG)
    bad, seen = [], []
    # One block per op ("      FINE_LOCATION (allow): "), so other ops' entries never count.
    block = re.split(r"\n(?=\s+[A-Z_]+ \(\w+\):)", ops)
    for b in block:
        m = re.match(r"\s+(\w+_LOCATION) \(\w+\):", b)
        if not m:
            continue
        for kind, state, when in re.findall(r"(Access|Reject): \[([\w-]+)\]\s*([\d-]+ [\d:.]+)", b):
            entry = f"{m.group(1)} {kind} [{state}] {when}"
            if when < since_ts:
                continue  # before this build (or --since)
            seen.append(entry)
            if not state.startswith("top"):
                bad.append(entry)
    print(f"\n2. Location requests while home isn't visible (since {since_ts}):", "none" if not bad else "FOUND")
    for e in seen:
        print(f"     {'✗' if e in bad else '✓'} {e}")
    ok &= not bad

    # 3. Jobs.
    jobs = re.findall(r"Job #?([^#@\s]+)#?[^:]*: ([^\n]+)", sec)
    js = adb("shell", "dumpsys", "jobscheduler", PKG)
    unknown = []
    print("\n3. Jobs:")
    for name, rest in jobs:
        if name.startswith("Completions"):
            continue
        label = ALLOWED_JOBS.get(name)
        print(f"     {'✓' if label else '✗'} {name}: {rest.strip()}" + (f"  ({label})" if label else ""))
        if not label:
            unknown.append(name)
    for name in ALLOWED_JOBS:
        m = re.search(rf"#{name}#.*?\n(?:.*\n)*?\s+Required constraints: ([^\n]+)", js)
        if m:
            print(f"       {name} constraints: {m.group(1)}")
    replay = re.search(r"#ReplayWorker#.*?\n(?:.*\n)*?\s+Required constraints: ([^\n]+)", js)
    if replay and "CHARGING" not in replay.group(1):
        unknown.append("ReplayWorker without CHARGING")
    ok &= not unknown

    # 4. Wakeup alarms (informational: WorkManager's own bookkeeping alarm may appear).
    wake = re.findall(r"Wakeup alarm (\S+): (\d+) times", sec)
    print("\n4. Wakeup alarms:", "none" if not wake else ", ".join(f"{n} ×{c}" for n, c in wake))

    if a.bugreport:
        name = f"bugreport-augur-{datetime.datetime.now():%Y%m%d-%H%M}.zip"
        print(f"\nSaving {name} for Battery Historian (takes a minute)…")
        subprocess.run(["adb", "bugreport", name], check=True)
        print(f"Load {name} at Battery Historian (docker run -p 9999:9999 gcr.io/android-battery-historian/stable:3.0 --port 9999).")

    print("\nResult:", "PASS" if ok else "FAIL")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
