#!/usr/bin/env python3
# S-2-EMU: assemble a flat, npm-style engine tree for the device run.
# Source: C:\LOCAL\DSHA\dsh-src (workspace checkout, lib/ built by S-1a).
# dsh-src layout quirk: root node_modules holds ONLY .pnpm (no top-level links),
# so workspace packages resolve via the workspace globs and externals via .pnpm.
import glob, json, os, re, shutil, sys

SRC = r"C:\LOCAL\DSHA\dsh-src"
REPO = r"C:\LOCAL\DSHA\repo"
OUT = sys.argv[1] if len(sys.argv) > 1 else r"C:\LOCAL\DSHA\repo\out\r4-runner\dist\engine"
DIST_SRC = os.path.join(REPO, "engine", "web-dist")
MOBILE_BUNDLE = os.path.join(REPO, "files", "bundles", "dsh-mobile")
DSH_VERSION = "0.3.0-rc.4"

WORKSPACE_GLOBS = [
    os.path.join(SRC, "packages", "*", "*"),
    os.path.join(SRC, "vendor", "*"),
    os.path.join(SRC, "vendor", "im", "*"),
    os.path.join(SRC, "native", "system", "packages", "*"),
    os.path.join(SRC, "apps", "*"),
]
KEEP_DIRS = {"lib", "dist", "locale", "presets", "scripts", "styles"}
KEEP_FILES = {"package.json", "cordis.patch.yml", "cua.patch.yml", "README.md", "README.zh.md", "LICENSE", "LICENSES.md"}

def pkg_json(pkg_dir):
    with open(os.path.join(pkg_dir, "package.json"), "r", encoding="utf-8") as f:
        return json.load(f)

def is_workspace(spec):
    return spec.startswith("workspace:")

# ---- workspace name map ----
WS = {}
for pattern in WORKSPACE_GLOBS:
    for d in glob.glob(pattern):
        pj = os.path.join(d, "package.json")
        if os.path.isfile(pj):
            try:
                name = pkg_json(d).get("name")
                if name and name not in WS:
                    WS[name] = d
            except Exception:
                pass
print("workspace packages discovered:", len(WS))

PNPM = os.path.join(SRC, "node_modules", ".pnpm")
ext_cache = {}

def semver_ok(v, rng):
    rng = rng.strip()
    if rng.startswith("^"):
        parts = rng[1:].split(".")
        major = int(parts[0])
        return v >= tuple(int(x) for x in parts) and (int(v[0]),) == (major,)
    if rng.startswith("~"):
        parts = rng[1:].split(".")
        return v[:2] == tuple(int(x) for x in parts[:2])
    if rng.startswith(">="):
        return v >= tuple(int(x) for x in rng[2:].split(".")[:3])
    if rng.startswith("="):
        return v[:3] == tuple(int(x) for x in rng[1:].split(".")[:3])
    return True  # * / latest

def vtuple(v):
    try:
        return tuple(int(x) for x in re.findall(r"\d+", v)[:3])
    except Exception:
        return (0, 0, 0)

def resolve_external(name, spec=""):
    """Find .pnpm/<name>@<ver>/node_modules/<name> best matching the range."""
    if name in ext_cache:
        return ext_cache[name]
    if not os.path.isdir(PNPM):
        ext_cache[name] = None
        return None
    key = name.replace("/", "+")  # pnpm escapes scoped names: @img+colour@1.1.0
    best = None
    for entry in os.listdir(PNPM):
        if not entry.startswith(key + "@"):
            continue
        ver = entry[len(key) + 1:]
        cand = os.path.join(PNPM, entry, "node_modules", name)
        if not os.path.isdir(cand):
            continue
        if spec and not semver_ok(vtuple(ver), spec):
            continue
        if best is None or vtuple(ver) > vtuple(best[0]):
            best = (ver, cand)
    ext_cache[name] = best[1] if best else None
    return ext_cache[name]

def resolve(name, spec=""):
    if name in WS:
        return WS[name]
    return resolve_external(name, spec)

closed = {}
# Seed with the CLI, the profile-boot dynamic import graph (workspace packages
# pulled in at runtime, not from the CLI's static deps), and the profile's
# bundle layers (dsh-mobile profile bundles: dsh-base, dsh-web-app, dsh-mobile).
queue = [("@deepseek-ai/dsh", ""),
         ("@deepseek-ai/dsh-app-boot", ""),
         ("@deepseek-ai/dsh-official-bundles", ""),
         ("@deepseek-ai/dsh-home-paths", ""),
         ("@deepseek-ai/dsh-http-proxy", ""),
         ("@deepseek-ai/dsh-launch-environment", ""),
         ("@deepseek-ai/dsh-cmdline", ""),
         ("@deepseek-ai/dsh-base", ""),
         ("@deepseek-ai/dsh-web-app", ""),
         ("@deepseek-ai/dsh-mobile", "")]
while queue:
    name, spec = queue.pop(0)
    if name in closed:
        continue
    src = resolve(name, spec)
    if src is None:
        print("MISSING:", name, spec)
        continue
    closed[name] = src
    try:
        pj = pkg_json(src)
        deps = {}
        for key in ("dependencies", "optionalDependencies"):
            for dep, dspec in (pj.get(key) or {}).items():
                deps.setdefault(dep, dspec)
        # peerDependencies: only workspace: ones are guaranteed present in the
        # flat tree (external peers may be provided by the host profile).
        for dep, dspec in (pj.get("peerDependencies") or {}).items():
            if str(dspec).startswith("workspace:"):
                deps.setdefault(dep, dspec)
    except Exception as e:
        print("WARN no package.json:", name, e)
        continue
    for dep, dspec in deps.items():
        if is_workspace(dspec):
            queue.append((dep, ""))
        else:
            queue.append((dep, dspec))

print("closure size:", len(closed))

total = 0

def slim_copy(src, dst):
    global total
    os.makedirs(dst, exist_ok=True)
    for entry in os.listdir(src):
        s = os.path.join(src, entry)
        if os.path.isdir(s):
            # Skip nested node_modules: workspace packages in dsh-src carry
            # symlinked dep trees that must not be flattened here (the flat
            # tree resolves deps itself). External .pnpm packages keep their
            # deps as siblings, so nothing is lost.
            if entry == "node_modules":
                continue
            slim_copy(s, os.path.join(dst, entry))
        elif entry in KEEP_FILES or entry.endswith((".js", ".cjs", ".mjs", ".json", ".patch.yml")):
            shutil.copy2(s, os.path.join(dst, entry))
            total += os.path.getsize(os.path.join(dst, entry))

NM_OUT = os.path.join(OUT, "node_modules")
os.makedirs(NM_OUT, exist_ok=True)
for name, src in sorted(closed.items()):
    dst = os.path.join(NM_OUT, *name.split("/"))
    slim_copy(src, dst)

# ---- NARB android shim (EMU-1 finding) ----
# Upstream ships no node-addon-require-builtin-android-arm64 optional package and
# no prebuilt require_builtin.node, so cordis-plugin-loader / dsh-app-boot /
# the profile worker die in loadEntry() with "No usable native binding". The
# loader package itself already prefers `createRequire(...)(id)` under
# --expose-internals; the shim synthesizes the optional-package binding the
# same way, satisfying node-addon-native-custom-loader's validation contract
# (requireBuiltin / isAllowedInternalId / getNativeBindingInfo). The engine
# must therefore be started with --expose-internals.
narb_shim = os.path.join(NM_OUT, "node-addon-require-builtin-android-arm64")
if os.path.isdir(narb_shim):
    shutil.rmtree(narb_shim)
os.makedirs(narb_shim, exist_ok=True)
with open(os.path.join(narb_shim, "package.json"), "w", encoding="utf-8") as f:
    json.dump({
        "name": "node-addon-require-builtin-android-arm64",
        "version": "0.0.0-spike-shim",
        "main": "./index.cjs",
    }, f, indent=2)
with open(os.path.join(narb_shim, "index.cjs"), "w", encoding="utf-8") as f:
    f.write(
        "const { createRequire } = require(\"node:module\");\n"
        "const nodeRequire = createRequire(__filename);\n"
        "exports.requireBuiltin = function requireBuiltin(id) {\n"
        "  if (process.execArgv.includes(\"--expose-internals\")) return nodeRequire(id);\n"
        "  throw new Error(`internal module ${id} requires --expose-internals`);\n"
        "};\n"
        "exports.isAllowedInternalId = function isAllowedInternalId(id) {\n"
        "  return typeof id === \"string\" && id.startsWith(\"internal/\");\n"
        "};\n"
        "exports.getNativeBindingInfo = function getNativeBindingInfo() {\n"
        "  return {\n"
        "    mode: \"33188\",\n"
        "    product: \"require-builtin\",\n"
        "    backend: \"nodeabi\",\n"
        "    abi: `node-v${process.versions.modules}`,\n"
        "  };\n"
        "};\n"
    )

# ---- frontend anchor (D1) ----
fe = os.path.join(NM_OUT, "@deepseek-ai", "dsh-web-frontend")
os.makedirs(os.path.join(fe, "dist"), exist_ok=True)
fe_manifest = {
    "name": "@deepseek-ai/dsh-web-frontend",
    "version": DSH_VERSION,
    "type": "module",
    "exports": {"./dist/*": "./dist/*", "./package.json": "./package.json"},
}
with open(os.path.join(fe, "package.json"), "w", encoding="utf-8") as f:
    json.dump(fe_manifest, f, indent=2)
fe_bytes = 0
for root, dirs, files in os.walk(DIST_SRC):
    dirs[:] = [d for d in dirs if d != "preview"]
    for fn in files:
        if fn.endswith(".map") or fn == "preview.html":
            continue
        s = os.path.join(root, fn)
        rel = os.path.relpath(s, DIST_SRC)
        d = os.path.join(fe, "dist", rel)
        os.makedirs(os.path.dirname(d), exist_ok=True)
        shutil.copy2(s, d)
        fe_bytes += os.path.getsize(s)
total += fe_bytes

# ---- our mobile bundle ----
mb = os.path.join(NM_OUT, "@deepseek-ai", "dsh-mobile")
os.makedirs(mb, exist_ok=True)
for fn in ("package.json", "cordis.patch.yml"):
    shutil.copy2(os.path.join(MOBILE_BUNDLE, fn), os.path.join(mb, fn))
    total += os.path.getsize(os.path.join(MOBILE_BUNDLE, fn))

# ---- CLI wrapper ----
wrapper = os.path.join(OUT, "bin", "dsh.mjs")
os.makedirs(os.path.dirname(wrapper), exist_ok=True)
with open(wrapper, "w", encoding="utf-8") as f:
    f.write("#!/usr/bin/env node\n")
    f.write("// S-2-EMU real engine entry: delegates to the flat tree's dsh CLI.\n")
    f.write("import { runCli } from \"../node_modules/@deepseek-ai/dsh/lib/bin.js\";\n")
    f.write("await runCli();\n")
total += os.path.getsize(wrapper)

print("payload bytes:", total)
print("output:", OUT)
