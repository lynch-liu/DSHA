"""Bounded poll for Android boot completion; avoids an unbounded adb shell."""
import subprocess
import sys
import time

ADB = r"C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe"
serial = sys.argv[1] if len(sys.argv) > 1 else "emulator-5556"
timeout = int(sys.argv[2]) if len(sys.argv) > 2 else 240
start = time.monotonic()
while time.monotonic() - start < timeout:
    elapsed = round(time.monotonic() - start, 1)
    try:
        state = subprocess.run([ADB, "-s", serial, "get-state"], capture_output=True, timeout=4).stdout.decode("utf-8", "replace").strip()
        boot = ""
        if state == "device":
            boot = subprocess.run([ADB, "-s", serial, "shell", "getprop", "sys.boot_completed"], capture_output=True, timeout=4).stdout.decode("utf-8", "replace").strip()
        print(f"{time.strftime('%H:%M:%S')} +{elapsed}s state={state} boot_completed={boot}", flush=True)
        if boot == "1":
            sys.exit(0)
    except subprocess.TimeoutExpired:
        print(f"{time.strftime('%H:%M:%S')} +{elapsed}s adb command timed out", flush=True)
    time.sleep(5)
sys.exit(1)
