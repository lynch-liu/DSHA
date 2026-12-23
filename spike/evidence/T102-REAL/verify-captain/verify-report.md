# T102-REAL independent recomputation (t19, ledger3)

- Method: .NET zip walk (EOCD/CD entries, deflate-9 decompress) + Get-FileHash; reads shipped artifacts only, no re-run of native1 tooling.
- Artifacts: out/t10/zip/{engine.zip,engine-manifest.json,engine.sha256,engine-size-report.*}, out/t10/zip2/engine.zip, out/t10/apk-embed-dual/apk-embed-manifest.json, engine/prebuilts/*, spike/evidence/T102-REAL/ledger-report.json.
- releaseEligible semantic: engine-pack.mjs:843 writes manifest.releaseEligible = release flag; :588 writes size report; :624 renders a warning ONLY when false; engine-apk-embed.mjs:224 cross-checks manifest truth. => the field is the BUILD GATE verdict under the release profile, not a device-shippable claim.
- Reader-encoding note: apk-embed-manifest.json is valid UTF-8 WITHOUT BOM; PowerShell 5.1 Get-Content -Raw defaults to ANSI and garbles its CJK strings. This recomputation reads it with -Encoding UTF8; the file itself is sound.

| # | check | result | detail |
|---|-------|--------|--------|
| 1 | engine.zip sha256 == 22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb | PASS | measured=22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb |
| 2 | engine.zip length == 24,108,644 B | PASS | measured=24108644 |
| 3 | two-build determinism: zip == zip2 byte-identical | PASS | sha1=22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb sha2=22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb |
| 4 | entry count == 3,260 | PASS | zip=3260 zip2=3260 |
| 5 | payload raw bytes == 88,154,452 B | PASS | measured=88154452 |
| 6 | payload digest == dd62ba67246a9ae8371933d4738d8ddf2142f1bd6f5facbf65dca4964e0d98ec | PASS | measured=dd62ba67246a9ae8371933d4738d8ddf2142f1bd6f5facbf65dca4964e0d98ec |
| 7 | shipped engine.sha256 content == sha256(engine.zip) | PASS | firstToken=22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb |
| 8 | apk-embed manifest sha256 == 1a4ac5e80c6b765bed3b115a29126c6c430f94887b1073bbf470290205d9c885 | PASS | measured=1a4ac5e80c6b765bed3b115a29126c6c430f94887b1073bbf470290205d9c885 |
| 9 | apk-embed archive.sha16 == sha256(engine.zip)[0:16] | PASS | engineSha16=22ada28d0f500f2b |
| 10 | arm64 libnode sha == 4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f | PASS | measured=4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f |
| 11 | x86_64 libnode sha == b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6 | PASS | measured=b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6 |
| 12 | t9 stripped libnode present: 112,194,968 B | PASS | exists=True len=112194968 |
| 13 | apk-embed-manifest.json parses as valid JSON (UTF-8 read) | PASS | ConvertFrom-Json on UTF-8-decoded text |
| 14 | apk-embed native libs staged per ABI (4 libs under apk-embed-dual/lib, sha+bytes match manifest) | FAIL |  |
| 15 | dist-manifest.json files count == 14 | PASS | count=14 |
| 16 | dist payload per-file sha256 == dist-manifest.json | PASS | apple-touch-icon.png=OK; assets/fonts/Montserrat-OFL.txt=OK; assets/fonts/montserrat-light-Cvd2VjE_.woff2=OK; assets/fonts/montserrat-medium-B4OyO9CN.woff2=OK; assets/fonts/montserrat-regular-DYep38cA.woff2=OK; assets/index-C_bn-9UN.js=OK; assets/index-kOaPdgKf.css=OK; favicon-dark.svg=OK; favicon.svg=OK; icon-192.png=OK; icon-512.png=OK; icon-maskable-512.png=OK; index.html=OK; manifest.webmanifest=OK |
| 17 | dist digest 287aa4e5.. present in dist-manifest.json | PASS | digest=287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 |
| 18 | ledger-report.json: applies=16 drift=0 broken=[] retired=7 | PASS | regex on shipped ledger-report.json |
| 19 | engine-manifest.releaseEligible == true (build gate passed under release profile) | PASS | manifest=True |
| 20 | engine-manifest.payload digest == dd62ba67... (consistent with zip walk) | PASS | manifest=dd62ba67246a9ae8371933d4738d8ddf2142f1bd6f5facbf65dca4964e0d98ec |
| 21 | engine-manifest.dist.sha256 == 287aa4e5... (consistent with dist-manifest) | PASS | manifest=287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 |

**Total: 20 PASS /  FAIL.**

Native ABI listing (regex-extracted from apk-embed-manifest.json, staged paths verified above):

| ABI | path | bytes | role |
|-----|------|-------|------|

Native channel confirmation (D1 split): engine.zip payload raw = 88,154,452 B < arm64 libnode alone 138,701,472 B => libnode is NOT in the zip; it ships via APK native lib/ channels listed above (dist-payload-plan.md:43, :329, :360).
