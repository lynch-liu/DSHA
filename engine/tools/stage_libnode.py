#!/usr/bin/env python3
"""Stage libnode.so and the public Node/V8/uv headers into engine/prebuilts."""
import argparse
import hashlib
import json
import os
import shutil


def digest(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(4 * 1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--node-src", required=True)
    ap.add_argument("--prebuilts", required=True)
    ap.add_argument("--abi", default="arm64-v8a")
    a = ap.parse_args()
    src = os.path.abspath(a.node_src)
    stage = os.path.join(os.path.abspath(a.prebuilts), a.abi)
    lib = os.path.join(src, "out", "Release", "lib", "libnode.so")
    if not os.path.isfile(lib) or os.path.getsize(lib) < 1024 * 1024:
        raise SystemExit("libnode.so missing or too small: " + lib)
    os.makedirs(os.path.join(stage, "include"), exist_ok=True)
    inc = os.path.join(stage, "include", "node")
    if os.path.isdir(inc):
        shutil.rmtree(inc)
    os.makedirs(inc)
    # Official tools/install.py public header set: the same Node version that
    # just produced libnode.so supplies N-API/C++ addon headers.
    flat = ["config.gypi", "common.gypi", "src/node.h", "src/node_api.h",
            "src/js_native_api.h", "src/js_native_api_types.h", "src/node_api_types.h",
            "src/node_buffer.h", "src/node_object_wrap.h", "src/node_version.h",
            "deps/zlib/zconf.h", "deps/zlib/zlib.h"]
    for name in flat:
        shutil.copy2(os.path.join(src, name), os.path.join(inc, os.path.basename(name)))
    for name in os.listdir(os.path.join(src, "deps", "v8", "include")):
        p = os.path.join(src, "deps", "v8", "include", name)
        if os.path.isfile(p) and name.endswith(".h"):
            shutil.copy2(p, os.path.join(inc, name))
    shutil.copytree(os.path.join(src, "deps", "uv", "include"), inc, dirs_exist_ok=True)
    shutil.copy2(lib, os.path.join(stage, "libnode.so"))
    for suffix in (".TOC",):
        p = os.path.join(src, "out", "Release", "lib", "libnode.so" + suffix)
        if os.path.isfile(p):
            shutil.copy2(p, os.path.join(stage, "libnode.so" + suffix))
    files = []
    for root, _, names in os.walk(stage):
        for name in sorted(names):
            if name in ("SHA256SUMS.json",):
                continue
            p = os.path.join(root, name)
            files.append({"path": os.path.relpath(p, stage).replace("\\", "/"),
                          "bytes": os.path.getsize(p), "sha256": digest(p)})
    files.sort(key=lambda x: x["path"])
    manifest = {"abi": a.abi, "node_version": "v24.22.3",
                "node_commit": "e63cab040c09d43ceef8cb35508c40044614e906",
                "files": files}
    with open(os.path.join(stage, "SHA256SUMS.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(manifest, f, indent=2)
        f.write("\n")
    big = next(x for x in files if x["path"] == "libnode.so")
    print("staged %s: libnode.so %d bytes sha256=%s; %d headers" %
          (stage, big["bytes"], big["sha256"], len(files) - 1))


if __name__ == "__main__":
    main()
