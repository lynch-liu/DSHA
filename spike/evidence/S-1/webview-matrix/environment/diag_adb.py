"""Bounded diagnostics for an emulator whose adb shell is not returning."""
import subprocess
import sys

ADB = r"C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe"
serial = sys.argv[1] if len(sys.argv) > 1 else "emulator-5556"
commands = [
    ["-s", serial, "emu", "avd", "name"],
    ["-s", serial, "emu", "avd", "status"],
    ["-s", serial, "shell", "echo", "ok"],
    ["-s", serial, "logcat", "-d", "-t", "12"],
]
for args in commands:
    try:
        result = subprocess.run([ADB] + args, capture_output=True, timeout=8)
        print("ARGS", args[2:], "rc", result.returncode)
        print("OUT", result.stdout[:3000].decode("utf-8", "replace"))
        print("ERR", result.stderr[:800].decode("utf-8", "replace"))
    except subprocess.TimeoutExpired:
        print("TIMEOUT after 8s:", args[2:])
