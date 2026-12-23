# t37 · split APK zip 结构审计（python3，stdlib only）。
# 用法：python zip_audit.py <apk> <abi> <accounting.json>
# 输出 stdout 一行 JSON：{ abi, entryCount, violations[], engineZipShaMatch, libnodeShaMatch,
#                        storedSoCount, libnodeAligned16k, libDirs }
# 违规即 exit 1。
import hashlib
import json
import sys
import zipfile

apk, abi, acc_path = sys.argv[1], sys.argv[2], sys.argv[3]
acc = json.load(open(acc_path, encoding="utf-8-sig"))

violations = []
lib_dirs = set()
stored_so = 0
libnode_aligned = None

with zipfile.ZipFile(apk) as z:
    infos = z.infolist()
    for zi in infos:
        name = zi.filename
        if "\\" in name:
            violations.append("backslash entry name: %s" % name)
        if name.startswith("lib/"):
            parts = name.split("/")
            if len(parts) == 3 and parts[1] != abi:
                violations.append("foreign abi lib entry: %s" % name)
            if len(parts) >= 2:
                lib_dirs.add(parts[1])
        if name.endswith(".so"):
            stored_so += 1
            if zi.compress_type != zipfile.ZIP_STORED:
                violations.append("not STORED: %s (compress_type=%d)" % (name, zi.compress_type))
        if name == "assets/engine/engine.zip":
            got = hashlib.sha256(z.read(zi)).hexdigest()
            if got != acc["engineZip"]["sha256"]:
                violations.append("engine.zip sha mismatch: %s != %s" % (got, acc["engineZip"]["sha256"]))
        if name == "lib/%s/libnode.so" % abi:
            got = hashlib.sha256(z.read(zi)).hexdigest()
            if got != acc["libnode"]["sha256"]:
                violations.append("libnode.so sha mismatch: %s != %s" % (got, acc["libnode"]["sha256"]))
            # zipalign contract: STORED data offset 4-byte aligned at minimum;
            # -p page-aligns to 4096 (t37 build uses -P 16). zipalign writes the
            # padding into the LOCAL header extra field, which can differ from
            # the central-directory extra python exposes - parse the local header.
            with open(apk, "rb") as raw:
                raw.seek(zi.header_offset)
                lh = raw.read(30)
                if lh[:4] != b"PK\x03\x04":
                    violations.append("libnode.so local header signature bad at %d" % zi.header_offset)
                else:
                    name_len = int.from_bytes(lh[26:28], "little")
                    extra_len = int.from_bytes(lh[28:30], "little")
            data_off = zi.header_offset + 30 + name_len + extra_len
            libnode_aligned = (data_off % 16384 == 0)
            libnode_off_info = {"localHeaderOffset": zi.header_offset, "localExtraLen": extra_len, "dataOffset": data_off, "mod4096": data_off % 4096, "mod16384": data_off % 16384}
            if data_off % 4 != 0:
                violations.append("libnode.so data offset not 4-byte aligned: %d" % data_off)

result = {
    "abi": abi,
    "entryCount": len(infos),
    "violations": violations,
    "engineZipShaMatch": not any("engine.zip sha" in v for v in violations),
    "libnodeShaMatch": not any("libnode.so sha" in v for v in violations),
    "storedSoCount": stored_so,
    "libnodeAligned16k": libnode_aligned,
    "libnodeOffset": libnode_off_info,
    "libDirs": sorted(lib_dirs),
}
print(json.dumps(result))
sys.exit(1 if violations else 0)
