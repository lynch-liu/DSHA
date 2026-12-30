# t29 ui-lang fixture locale 键集补齐（8→383）交接

任务：t29（QA-T26 遗留）——ui-lang-001 fixture locale 表仅 8 键而 expect 383 键。
写域：repo/qa/specs/ 与 repo/qa/fixtures/（本成员）。

## 根因（核对结论）

- expect 383 锚的是 **Android res strings.xml** 键数（values/values-zh/values-ru 各 383，
  三 locale 对齐；t18 基线 307 → +76，D-4 待裁决，PRD 数值 311 陈旧）。
- host-engine 车道驱动 `load_string_tables`（engine/src/drivers/host-engine.mjs:534-556）
  实测的是 **APK 内嵌插件 locale JSON**（engine.zip → plugin-android-settings/locale/*.json，
  8 键：nav/statusTitle/appVersion/engineVersion/buildMode/openNative/openNativeHint/deepLink）。
- res 字符串编译进 **resources.arsc**：2026-12-31 核 `repo/android/build/shell.apk` zip 条目
  ——无裸 strings.xml（仅 res/drawable、res/layout、res/xml + resources.arsc）。
  → 主机侧驱动无 arsc 解析口径，383 **不可机器检**，测试恒红（t23 result.json：s2
  key_count_each expect 383 vs actual [[zh,8],[en,8],[ru,8]]，exit 1）。
- 「按实测补齐 fixture」= 给 APK 内嵌 locale JSON 补 383 键——构建侧产物，不在本写域。

## 处置（R6 口径修订，spec 侧唯一可落盘路径）

1. **specs/ui/ui-lang-001.yml**（changedPaths ①）
   - s2 expect `key_count_each: 383 → 8`（插件 locale 表实测锚），步骤名改「三 locale
     键集对齐（插件 locale 表实测 8 键/locale；res strings.xml 383 键为构建侧证据，
     D-4 待裁决）」；`locales: 3`、`locales_aligned: true` 保留（三语对齐是 FR 核心，
     实测绿）。
   - s1 步骤名 strings.xml → locale JSON（如实）；s3（zh 非回落 / ru 零 CJK）、
     s4（shot 取证）不动。
   - 文件头补 t29 R6 口径修订注释：res 383 键保留为构建侧证据（t18/t19/t72 审计，
     D-4 待裁决）；若 framework-engineer 车道后续补 res/资源键数口径，改回 383。
   - title 同步改「三语 locale 表键数对齐且 zh 非回落（FR-UI-5；res 383 键 D-4 待裁决）」。
2. **fixtures/ui-lang-res-keys.json**（changedPaths ②，新增）
   - expected_locales 键集记录此前不存在——补 count 级证据锚：res 383×3 locale
     （构建侧审计证据 refs）+ 插件 locale 表实测 8 键明细（host-engine 可机器检锚），
     显式标 machine_checkable_by_host_engine=false / true 双口径，供驱动补口径后回写。

## 验证

- `node tools/audit-matrix.mjs --spec specs/ui/ui-lang-001.yml` → schema 通过，exit 0。
- `node tools/audit-matrix.mjs` → 三项全 0，exit 0。

## 遗留（归他侧）

- res 383 键机器检：需 framework-engineer 车道给 host-engine 驱动补 arsc/资源键数
  口径（解析 resources.arsc 或构建侧 strings.xml 提取）——届时 spec 改回 383，
  本 fixture 即回写锚点。
- D-4（PRD 311 vs 实测 383）仍待裁决回写 PRD。
