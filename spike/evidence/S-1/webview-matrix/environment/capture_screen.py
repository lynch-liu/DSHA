"""Capture a binary-safe PNG from the Android emulator via adb exec-out."""
import struct
import subprocess
import sys

ADB = r"C:\LOCAL\DSHA\tools\asdk\platform-tools\adb.exe"
serial, destination = sys.argv[1], sys.argv[2]
result = subprocess.run([ADB, "-s", serial, "exec-out", "screencap", "-p"], capture_output=True, timeout=25)
if result.returncode != 0:
    sys.stderr.buffer.write(result.stderr)
    raise SystemExit(result.returncode)
data = result.stdout
if not data.startswith(b"\x89PNG\r\n\x1a\n") or data[12:16] != b"IHDR":
    raise SystemExit(f"not a PNG: {data[:16]!r}")
width, height = struct.unpack(">II", data[16:24])
if not data.endswith(b"IEND\xaeB`\x82"):
    raise SystemExit("PNG missing IEND")
with open(destination, "wb") as handle:
    handle.write(data)
print(f"{serial}: wrote {destination} bytes={len(data)} width={width} height={height}")
