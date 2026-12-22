#!/usr/bin/env python3
"""Fetch the two Windows-host build tools needed by build-libnode.sh.

MinGW-w64 GCC 16.2.0 builds/runs the host generators (V8 mksnapshot etc.);
Ninja 1.13.2 from PyPI is used only for `-t commands` extraction.  The target
compiler is NDK r30.  Archives and their SHA-256 are pinned here so a fresh
work directory needs no manually installed tools.
"""
import argparse
import hashlib
import json
import os
import subprocess
import sys
import urllib.request
import zipfile

MINGW_URL = ("https://github.com/niXman/mingw-builds-binaries/releases/download/"
             "16.2.0-rt_v14-rev1/x86_64-16.2.0-release-posix-seh-ucrt-rt_v14-rev1.7z")
MINGW_SHA256 = "26788998d615856a915e1eeacb0854fce87bc608fa9a0c16f96bcbfdcf3415c0"
NINJA_VERSION = "1.13.2"
NINJA_SHA256 = "1293f4078278b70d0ee4b6cc8f3a9e030656c9b2f59909970343c4fe76070118"


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1024 * 1024), b""):
            h.update(b)
    return h.hexdigest()


def download(url, path, expected=None):
    if os.path.isfile(path) and (expected is None or sha256(path) == expected):
        print("[bootstrap] cache hit " + path)
        return
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = path + ".part"
    req = urllib.request.Request(url, headers={"User-Agent": "dsh-mobile-t001-build"})
    print("[bootstrap] GET " + url)
    with urllib.request.urlopen(req, timeout=180) as r, open(tmp, "wb") as f:
        while True:
            b = r.read(1024 * 1024)
            if not b:
                break
            f.write(b)
    if expected and sha256(tmp) != expected:
        os.remove(tmp)
        raise SystemExit("SHA-256 mismatch for " + url)
    os.replace(tmp, path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tools-dir", required=True)
    ap.add_argument("--cache-dir", default="")
    a = ap.parse_args()
    tools = os.path.abspath(a.tools_dir)
    cache = os.path.abspath(a.cache_dir or os.path.join(tools, "downloads"))
    os.makedirs(tools, exist_ok=True)

    ninja = os.path.join(tools, "ninja.exe")
    if not os.path.isfile(ninja):
        with urllib.request.urlopen("https://pypi.org/pypi/ninja/%s/json" % NINJA_VERSION,
                                    timeout=60) as r:
            meta = json.load(r)
        entry = next(x for x in meta["urls"] if x["filename"].endswith("py3-none-win_amd64.whl"))
        if entry["digests"]["sha256"] != NINJA_SHA256:
            raise SystemExit("PyPI wheel hash changed; refusing unpinned Ninja")
        wheel = os.path.join(cache, entry["filename"])
        download(entry["url"], wheel, NINJA_SHA256)
        with zipfile.ZipFile(wheel) as z:
            member = next(n for n in z.namelist() if n.endswith("/scripts/ninja.exe"))
            with z.open(member) as i, open(ninja + ".part", "wb") as o:
                o.write(i.read())
        os.replace(ninja + ".part", ninja)
        print("[bootstrap] installed " + ninja)
    else:
        print("[bootstrap] reuse " + ninja)

    gxx = os.path.join(tools, "mingw64", "bin", "g++.exe")
    if not os.path.isfile(gxx):
        archive = os.path.join(cache, "mingw-16.2.0-ucrt.7z")
        download(MINGW_URL, archive, MINGW_SHA256)
        # Windows' bundled bsdtar lacks the LZMA codec needed by this archive.
        # Keep an isolated py7zr in the tool directory rather than installing
        # into the user's Python environment.
        pylib = os.path.join(tools, "_extract")
        if not os.path.isdir(os.path.join(pylib, "py7zr")):
            subprocess.run([sys.executable, "-m", "pip", "install", "--disable-pip-version-check",
                            "--no-warn-script-location", "--target", pylib, "py7zr==1.1.4"],
                           check=True)
        print("[bootstrap] extracting MinGW-w64 16.2.0 (py7zr)")
        env = os.environ.copy()
        env["PYTHONPATH"] = pylib + os.pathsep + env.get("PYTHONPATH", "")
        subprocess.run([sys.executable, "-c",
                        "import sys, py7zr; py7zr.SevenZipFile(sys.argv[1]).extractall(sys.argv[2])",
                        archive, tools], check=True, env=env)
    if not os.path.isfile(gxx):
        raise SystemExit("MinGW extraction did not produce " + gxx)
    print("[bootstrap] reuse/exists " + gxx)


if __name__ == "__main__":
    main()
