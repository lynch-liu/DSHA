#!/usr/bin/env python3
"""Prepare Node v24.22.3's Android/arm64 Ninja graph on a Windows host.

This is the deterministic front half of engine/build-libnode.sh.  It clones
and patches the pinned source, runs configure.py, fixes gyp's Windows-host
toolset output, extracts the explicit command list, and compiles NDK's
cpufeatures archive (a missing dependency of gyp's bundled zlib link).

The back half is libnode_exec.py, which runs those commands without relying
on ninja's job server (ninja 1.10/1.13 hangs on this machine's gyp actions).
"""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
NODE_URL = "https://github.com/nodejs/node"
NODE_TAG = "v24.22.3"
NODE_COMMIT = "e63cab040c09d43ceef8cb35508c40044614e906"
PATCHES = [
    os.path.join(HERE, "patches", "node-v24.22.3-mingw-host.patch"),
    os.path.join(HERE, "patches", "node-v24.22.3-win-path-identifiers.patch"),
]


def run(argv, cwd=None, env=None, log=None):
    cp = subprocess.run(argv, cwd=cwd, env=env, stdout=subprocess.PIPE,
                        stderr=subprocess.STDOUT)
    text = cp.stdout.decode("utf-8", errors="replace")
    if log:
        with open(log, "w", encoding="utf-8", newline="\n") as f:
            f.write("$ " + subprocess.list2cmdline(argv) + "\n" + text)
    return cp.returncode, text


def must(argv, **kw):
    rc, text = run(argv, **kw)
    if rc:
        sys.stderr.write(text[-12000:] + "\n")
        raise SystemExit("command failed rc=%s: %r" % (rc, argv[:4]))
    return text


def apply_source_patch(src, logdir):
    # Apply each patch independently so a partially prepared tree can be
    # resumed without re-applying an already-applied compatibility patch.
    for patch in PATCHES:
        # Already applied? (the working tree, not the index, contains it)
        rc, _ = run(["git", "-C", src, "apply", "--reverse", "--check", patch])
        if rc == 0:
            print("[prepare] %s already applied" % os.path.basename(patch))
            continue
        rc, text = run(["git", "-C", src, "apply", "--check", patch])
        if rc:
            sys.stderr.write(text + "\n")
            raise SystemExit("Node source differs from pinned upstream plus T001 patches")
        must(["git", "-C", src, "apply", patch],
             log=os.path.join(logdir, "apply-%s.log" % os.path.basename(patch)))
        print("[prepare] applied %s" % os.path.basename(patch))


def build_shims(shim_dir, mingw_bin, ndk_bin, api):
    # gyp asks the target compiler for its identity during configure.  The
    # command list only needs the wrapper name aarch64-linux-android26-clang;
    # libnode_exec.py invokes NDK clang directly with argv (no cmd quoting).
    os.makedirs(shim_dir, exist_ok=True)
    shim_c = os.path.join(HERE, "host-clang-shim", "shim.c")
    gcc = os.path.join(mingw_bin, "gcc.exe")
    for name, real in (("clang.exe", "clang.exe"), ("clang++.exe", "clang++.exe")):
        out = os.path.join(shim_dir, "aarch64-linux-android%s-%s" % (api, name))
        must([gcc, "-O2", '-DSHIM_CLANG="%s"' % real,
              '-DSHIM_TARGET="aarch64-linux-android%s"' % api,
              "-o", out, shim_c])
    # configure.py parses CC/CXX with shlex.split(); Windows backslash paths
    # are eaten as escapes and make OpenSSL header probing fail with
    # WinError 2 (openssl_version then becomes 0).  Forward-slash paths are
    # accepted by CreateProcess on Windows and survive shlex intact.
    return (os.path.join(shim_dir, "aarch64-linux-android%s-clang.exe" % api)
            .replace("\\", "/")), \
        (os.path.join(shim_dir, "aarch64-linux-android%s-clang++.exe" % api)
         .replace("\\", "/"))


def patch_host_toolset(ninja_file, mingw_root, ndk_bin):
    def winpath(p):
        return p.replace("\\", "\\\\")
    values = {"cc_host": winpath(mingw_root + r"\gcc.exe"),
              "cxx_host": winpath(mingw_root + r"\c++.exe"),
              "readelf_host": winpath(ndk_bin + r"\llvm-readelf.exe")}
    lines = open(ninja_file, encoding="utf-8").read().splitlines(keepends=True)
    seen = set()
    for i, line in enumerate(lines):
        for key, val in values.items():
            if line.startswith(key + " = ") and key not in seen:
                lines[i] = key + " = " + val + "\n"
                seen.add(key)
    if len(seen) != 3:
        raise SystemExit("build.ninja host tool variables missing: %r" % (values.keys() - seen))
    open(ninja_file, "w", encoding="utf-8", newline="").write("".join(lines))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--node-src", required=True)
    ap.add_argument("--work-dir", required=True)
    ap.add_argument("--ndk-root", required=True)
    ap.add_argument("--mingw-bin", required=True)
    ap.add_argument("--python", default=sys.executable)
    ap.add_argument("--ninja", required=True)
    ap.add_argument("--api", default="26")
    ap.add_argument("--tag", default=NODE_TAG)
    ap.add_argument("--reconfigure", action="store_true")
    a = ap.parse_args()

    src = os.path.abspath(a.node_src)
    work = os.path.abspath(a.work_dir)
    os.makedirs(work, exist_ok=True)
    ndk_bin = os.path.join(a.ndk_root, "toolchains", "llvm", "prebuilt",
                           "windows-x86_64", "bin")
    mingw_bin = os.path.abspath(a.mingw_bin)
    if not os.path.isfile(os.path.join(mingw_bin, "g++.exe")):
        raise SystemExit("MinGW g++ not found in " + mingw_bin)
    if not os.path.isfile(os.path.join(ndk_bin, "clang++.exe")):
        raise SystemExit("NDK LLVM bin not found: " + ndk_bin)

    if not os.path.isdir(os.path.join(src, ".git")):
        print("[prepare] cloning Node %s" % a.tag)
        must(["git", "clone", "--branch", a.tag, "--depth", "1", NODE_URL, src],
             log=os.path.join(work, "clone.log"))
    head = must(["git", "-C", src, "rev-parse", "HEAD"]).strip()
    if a.tag == NODE_TAG and head != NODE_COMMIT:
        raise SystemExit("Node HEAD %s != pinned %s" % (head, NODE_COMMIT))
    print("[prepare] source %s @ %s" % (a.tag, head))
    apply_source_patch(src, work)

    out = os.path.join(src, "out", "Release")
    commands = os.path.join(work, "ninja-commands.txt")
    meta = os.path.join(work, "build-meta.json")
    if os.path.exists(commands) and os.path.exists(os.path.join(out, "obj", "libnode.ninja")) and not a.reconfigure:
        print("[prepare] configured command list exists; reusing it")
    else:
        if os.path.isdir(out):
            shutil.rmtree(out)
        shim_dir = os.path.join(work, "shims")
        cc, cxx = build_shims(shim_dir, mingw_bin, ndk_bin, a.api)
        env = os.environ.copy()
        pybin = os.path.dirname(os.path.abspath(a.python))
        env["PATH"] = os.pathsep.join([mingw_bin, ndk_bin, pybin,
                                       os.path.dirname(os.path.abspath(a.ninja)), env.get("PATH", "")])
        env["CC"], env["CXX"] = cc, cxx
        # The shims live in the scratch work directory; point them at NDK clang.
        env["SHIM_CLANG_REAL"] = os.path.join(ndk_bin, "clang.exe")
        env["SHIM_CLANGXX_REAL"] = os.path.join(ndk_bin, "clang++.exe")
        env["GYP_DEFINES"] = ("OS=android host_os=win target_arch=arm64 v8_target_arch=arm64 "
                              "android_ndk_path=" + a.ndk_root.replace("\\", "/"))
        reconf = os.path.join(work, "configure.log")
        print("[prepare] configure.py --dest-os=android --dest-cpu=arm64 --ninja --shared "
              "--without-node-snapshot --openssl-no-asm")
        rc, text = run([a.python, "configure.py", "--dest-os=android", "--dest-cpu=arm64",
                        "--ninja", "--shared", "--without-node-snapshot", "--openssl-no-asm"],
                       cwd=src, env=env, log=reconf)
        if rc:
            sys.stderr.write(text[-12000:] + "\n")
            raise SystemExit("configure.py failed; see " + reconf)
        patch_host_toolset(os.path.join(out, "build.ninja"), os.path.dirname(mingw_bin), ndk_bin)
        must([a.python, os.path.join(HERE, "fixup-ninja-dups.py"), src],
             log=os.path.join(work, "fixup-ninja.log"))
        text = must([a.ninja, "-C", out, "-t", "commands", "lib/libnode.so"],
                    log=os.path.join(work, "extract-commands.log"))
        # extract-commands.log contains a command echo + captured stdout; write stdout alone.
        rc, text = run([a.ninja, "-C", out, "-t", "commands", "lib/libnode.so"])
        open(commands, "w", encoding="utf-8", newline="\n").write(text)
        print("[prepare] extracted %d ninja commands" % len(text.splitlines()))

    # zlib's Android CPU feature probe calls android_getCpuFeatures, supplied
    # by NDK's out-of-tree cpufeatures library (gyp emits the include path but
    # no library dependency).  Compile it target-side once for the link stage.
    zlib_obj = os.path.join(out, "obj", "deps", "zlib")
    os.makedirs(zlib_obj, exist_ok=True)
    cpu_src = os.path.join(a.ndk_root, "sources", "android", "cpufeatures", "cpu-features.c")
    cpu_o = os.path.join(zlib_obj, "zlib.cpu-features.ndk.o")
    cpu_a = os.path.join(zlib_obj, "libcpufeatures.a")
    must([os.path.join(ndk_bin, "clang.exe"), "--target=aarch64-linux-android" + a.api,
          "-O2", "-fPIC", "-I", os.path.join(a.ndk_root, "sources", "android", "cpufeatures"),
          "-c", cpu_src, "-o", cpu_o])
    if os.path.exists(cpu_a):
        os.remove(cpu_a)
    must([os.path.join(ndk_bin, "llvm-ar.exe"), "rcs", cpu_a, cpu_o])
    print("[prepare] NDK cpufeatures archive: %d bytes" % os.path.getsize(cpu_a))

    info = {"node_version": a.tag, "node_commit": head, "android_api": a.api,
            "abi": "arm64-v8a", "configure_args": ["--dest-os=android", "--dest-cpu=arm64", "--ninja",
                    "--shared", "--without-node-snapshot", "--openssl-no-asm"],
            "source_patch_sha256": hashlib.sha256(open(PATCHES[0], "rb").read()).hexdigest(),
            "commands": len(open(commands, encoding="utf-8").read().splitlines())}
    open(meta, "w", encoding="utf-8", newline="\n").write(json.dumps(info, indent=2) + "\n")
    print("[prepare] OK; build metadata -> " + meta)


if __name__ == "__main__":
    main()
