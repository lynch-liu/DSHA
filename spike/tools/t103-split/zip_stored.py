#!/usr/bin/env python3
"""Assemble a split APK with STORED 16KB-page-aligned .so entries.

Reads the aapt2-produced base APK (AndroidManifest.xml + resources.arsc)
and the staged classes.dex / assets / lib entries, then writes the final
APK with:
  - AndroidManifest.xml, resources.arsc, classes.dex, assets/**  -> DEFLATE
  - lib/<abi>/**                                                 -> STORED
The .so entries are later page-aligned by zipalign -P 16 (stored only).
"""
import sys, zipfile, os

def main(base_apk, dex, assets_dir, abi, lib_dir, out_apk):
    with zipfile.ZipFile(base_apk) as z:
        base_infos = {i.filename: i for i in z.infolist()}
        base_names = list(base_infos)
        base_data = {i.filename: z.read(i.filename) for i in z.infolist()}
    os.makedirs(os.path.dirname(out_apk), exist_ok=True)
    with zipfile.ZipFile(out_apk, "w") as z:
        # base entries: AndroidManifest.xml DEFLATE, resources.arsc STORED
        # (Android R+ requires resources.arsc uncompressed + 4-byte aligned;
        #  aapt2 link emits it stored, preserve that).
        for name in base_names:
            store = name == "resources.arsc"
            zi = zipfile.ZipInfo(name)
            zi.compress_type = zipfile.ZIP_STORED if store else zipfile.ZIP_DEFLATED
            z.writestr(zi, base_data[name])
        # assets - DEFLATE (skip ones aapt2 -A already wrote into the base APK)
        # Written BEFORE classes.dex: the device's cert collector chokes on a
        # dex-first layout (INSTALL_PARSE_FAILED_NO_CERTIFICATES "Attempt to get
        # length of null array" observed on emulator-5554, t63); the t43-era
        # arm64 split (assets first) installs cleanly. Order is load-bearing.
        for root, _, files in os.walk(assets_dir):
            for f in files:
                p = os.path.join(root, f)
                arc = os.path.relpath(p, assets_dir).replace(os.sep, "/")
                if ("assets/engine/" + arc) in base_names:
                    continue
                z.write(p, "assets/engine/" + arc, zipfile.ZIP_DEFLATED)
        # classes.dex - DEFLATE
        z.write(dex, "classes.dex", zipfile.ZIP_DEFLATED)
        # lib - STORED (entries prefixed lib/<abi>/)
        for root, _, files in os.walk(lib_dir):
            for f in files:
                p = os.path.join(root, f)
                arc = os.path.relpath(p, lib_dir).replace(os.sep, "/")
                z.write(p, "lib/" + abi + "/" + arc, zipfile.ZIP_STORED)
    # report
    with zipfile.ZipFile(out_apk) as z:
        for i in z.infolist():
            if i.filename.startswith("lib/"):
                print(f"STORED {i.filename} {i.file_size}")
            elif i.filename == "classes.dex":
                print(f"DEFLATE classes.dex {i.file_size}")
    print("wrote", out_apk, os.path.getsize(out_apk))

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4], sys.argv[5], sys.argv[6])
