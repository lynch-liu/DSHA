# verify-refs-fix.md - t18 spot-check of fixed refs

Each row: the ref as now written | referrer site | resolves | lines ok. PASS = resolves in its tree and cited lines exist.

| ref | referrer site | resolves | lines ok | verdict |
|---|---|---|---|---|
| `engine/dist-payload-plan.md:344` | T103-size-accounting/U-3-decision.md:13 | yes | yes (344 <= 365) | PASS |
| `engine/dist-payload-plan.md:345` | T103-size-accounting/U-3-decision.md:14 | yes | yes (345 <= 365) | PASS |
| `engine/dist-payload-plan.md section 11.3` | T103-size-accounting/U-3-decision.md:29 | yes | section ref | PASS |
| `spike/evidence/T103-size-accounting/account.md section 3` | T103-size-accounting/U-3-decision.md:15 | yes | section ref | PASS |
| `spike/evidence/T103-size-accounting/account.md section 4` | T103-size-accounting/U-3-decision.md:17 | yes | section ref | PASS |
| `engine/dist-payload-plan.md section 11.3` | T103-size-accounting/README.md:59 | yes | section ref | PASS |
| `dsh-src/packages/bundle/web-app/cua.patch.yml:3` | S-3-prep/README.md:140 | yes | yes (3 <= 32) | PASS |
| `dsh-src/packages/bundle/web-app/cua.patch.yml:5` | T101-prep/README.md:48 | yes | yes (5 <= 32) | PASS |
| `dsh-src/packages/bundle/web-app/presets/chat.patch.yml:10` | T101-prep/README.md:73 | yes | yes (10 <= 41) | PASS |
| `dsh-src/packages/bundle/web-app/presets/cordis.patch.yml:38` | S-3-prep/README.md:106 | yes | yes (38 <= 127) | PASS |
| `dsh-src/packages/bundle/web-app/presets/ptc.patch.yml:35` | S-3-prep/README.md:67 | yes | yes (35 <= 124) | PASS |
| `dsh-src/packages/bundle/base/cordis.patch.yml:216` | S-3-prep/README.md:76 | yes | yes (216 <= 569) | PASS |
| `dsh-src/packages/bundle/base/cordis.patch.yml:1` | S-3-prep/README.md:7 | yes | yes (1 <= 569) | PASS |
| `dsh-src/packages/bundle/web-app/cordis.patch.yml:1` | S-3-prep/README.md:7 | yes | yes (1 <= 703) | PASS |
| `engine/dist-payload-plan.md:50` | T101-prep/README.md:79 | yes | yes (50 <= 365) | PASS |
| `spike/evidence/T103-size-accounting/README.md:43-49` | U-3-decision.md:17 | yes | yes (49 <= 59) | PASS |
| `dsh-src/packages/bundle/web-app/presets/{standard,ptc,cordis}.patch.yml` | T101-prep/README.md:61,72 | yes | section ref | PASS |
| `dsh-src/packages/bundle/web-app/presets/{standard,ptc,cordis,minimal}.patch.yml` | files/bundles/dsh-mobile/cordis.patch.yml:161 | yes | section ref | PASS |

PASS 18 / FAIL 0 (fixed refs all resolve; pre-fix these were bare filenames resolving nowhere in repo).

Remaining numeric line FAILs (15) are all in other-line files: S-1 webview-smoke, PRD, M1-readiness, RUNBOOK, R4-RUNNER acceptance-checklist, S-1-recon - registered only, not touched.
Remaining D-class section ref: docs/ENGINE-CONTRACT.md section 2 (PRD:684, another line) - registered only.
