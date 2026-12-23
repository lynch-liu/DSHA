# S-2-EMU (t15) - app-process dlopen semantics, end to end on emulator-5554

Date: 2026-12-23. Device: emulator-5554 (API 35, x86_64 + libndk_translation,
arm64-v8a translated). APK: `tools/s2-emu-host/build/s2emu-test.apk`
(148,255,686 B, sha256 C13F44861915CC5D3CC04ADA40F7E78E5129EA71F1D205141507B9E30418C46A).

## Question answered

The R4 probe (repo@1e0e26a, see `../R4-PROBE/README.md`) proved arm64
translation executes but only in the **shell domain** (uid=2000): its
unmodified `libnode.so` failed to dlopen there ("cannot locate symbol
`__android_log_print`") and needed a liblogshim. The open question was
whether an **APK app process** behaves the same. This run answers it with
t9's new libnode (DT_NEEDED now includes liblog.so) and t9's linked addon.

## Result: green, without any shim

App process `com.dsh.s2emu` (arm64 code running through the translation
bridge), from `02-loadlibrary-logcat.txt` / `03-dlopen-probes.txt`:

| probe | result |
|---|---|
| `System.loadLibrary("node")` | OK (nativeLibraryDir -> app linker namespace clns-*) |
| P1 `dlopen(libnode.so, RTLD_NOW\|RTLD_GLOBAL)` | ok |
| P2 `__android_log_print` via `dlsym(RTLD_DEFAULT)` + call | sym found, call rc=1 |
| P3 linked addon (DT_NEEDED libnode.so, t9 artifact 18b2348c...) | dlopen ok, `napi_register_module_v1` exported |
| P4 standard-form addon (no DT_NEEDED) | FAIL: cannot locate symbol "napi_create_function" - the contrast case, as on the shell domain |
| P5 `node::Start()` | rc=0; `NODE_RESULT` = v24.22.3, arch arm64, addon hello=world version="napi 10" |

So: **an APK app process can dlopen libnode.so and a DT_NEEDED-libnode addon
with no shim at all** - the shell-domain defect does not transfer. The
standard-form addon fails in the app process exactly like it does in the
shell domain: the Android linker does not resolve `napi_*` from a
previously-loaded libnode, so **DT_NEEDED: libnode.so is mandatory** (this is
the rule `SECURITY.md` now states as verified).

## One mandatory bundling finding

The first APK bundled only `libs2emu.so` + `libnode.so` and
`System.loadLibrary("node")` failed:

    dlopen failed: library "libc++_shared.so" not found: needed by
    .../lib/arm64/libnode.so in namespace clns-7

`libnode.so`'s DT_NEEDED pulls in `libc++_shared.so`, which the app linker
namespace cannot resolve from the system apex. The APK must bundle
`libc++_shared.so` (staged from the NDK sysroot, zipalign-page-aligned).
After adding it, everything above went green. This is a packaging assertion
for T103: **libnode + libc++_shared both go in the APK's lib/<abi>/.**

## WebView side (C part, T103 hard-assertion shape)

`05-webview-probe.json` + `05-webview-cdp-events.jsonl`: the page
(`assets/index.html`, served by `serve.py` from the tool dir) renders into
`<div id="root">` with the full probe JSON; the hashed page script
(`./f6d4c6b1...6250e.js`) loads (no failed request, 509 ms); the JS bridge
`S2Bridge.engineFetch('/api/engine-pong')` returned **http 200** with the
engine-side body. UA confirms the WebView: Chrome/124.0.6367.219 (API 35
sample, matches EMU-17).

## Reproduce

    powershell -NoProfile -ExecutionPolicy Bypass -File tools/s2-emu-host/build.ps1
    powershell -NoProfile -ExecutionPolicy Bypass -File tools/s2-emu-host/run.ps1

Evidence (append-only, this directory): `01-apk-install.txt`,
`02-loadlibrary-logcat.txt`, `03-dlopen-probes.txt`, `05-tombstones.txt`,
`05-webview-probe.json`, `05-webview-cdp-events.jsonl`, `05b-target.json`,
`05c-webview-logcat.txt`, `06-manifest.txt`.

## Boundary

Emulator numbers are **not** performance or ROM evidence (software
rendering, translation overhead); they answer dlopen semantics only. Real
16 KB-page devices, OEM kills and power figures remain open - see the
device acceptance checklist.
