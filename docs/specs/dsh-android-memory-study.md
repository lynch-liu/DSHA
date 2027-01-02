# DSH-Android「App 记忆」功能实现架构研究（移植参考）

> 来源：jackwener/DSH-Android（main 分支），研究日期 2026-12-30。
> 源文件已存档于 `docs/specs/_study/dsh-android/`（含 AppNotes.kt / AppExperience.kt / AppKnowledge.kt / KnowledgeTools.kt / ScreenTools.kt / CapabilityHub.kt / AppNotesScreen.kt / Database.kt / SettingsRepository.kt / APP.md 样例 / 三个单测）。
> 目的：移植到我们的壳（com.dsh.shell，纯 Kotlin，JSON 文件存储 `filesDir/app-notes.json`，回环 HTTP GET/PUT `/app-notes`）。

---

## 1. 功能总述：三层结构

DSH-Android 的「App 记忆」由三层组成，职责与生命周期各不相同：

| 层 | 类 | 是什么 | 何时产生 | 存储 |
|---|---|---|---|---|
| **App 知识**（内置指南） | `AppKnowledge` | 编译进 APK 的静态使用指南（`assets/knowledge/apps/<id>/APP.md`，仓库含 20 个 app 样例） | 发版时随 APK | assets 资源，运行时解析 |
| **App 笔记**（动态经验） | `AppNotes` | Agent/用户在使用中记录的 UI 经验条目，按包名组织 | 使用中随时记录 | `filesDir/app_notes.json` |
| **App 经验**（自动学习） | `AppExperience` | 轮次结束时的自动反思：从工具调用轨迹提取操作路线（写入 route 类笔记），把反思产出的发现经与 `app_note` 相同口径校验后落库 | 每个回合结束（引擎发 `experience/turn`） | 复用 AppNotes |

三层关系（这是理解移植的关键）：

- **知识**回答「第一次见这个 app 给什么」：会话首次进入某 app 时，`screen_read` 读屏结果自动附加该 app 的指南 + 该 app 的全部笔记（合并为一个文本块）。
- **笔记**回答「之后每次见这个 app 给什么」：之后的读屏只附加笔记（不再重复指南），按新鲜度/使用次数排序、限量截断。
- **经验**回答「不用问模型、自动从轨迹学什么」：`RouteTracker` 从工具调用序列（app_launch → screen_tap 标签序列）提取操作路线，成功且 ≥2 步未记录过就写成 route 笔记；反思（`reflectExperience` 设置开关）产出的发现走 `experience/notes` 落库。

一句话：**知识是静态的、笔记是动态的、经验是自动写笔记的机制**。

---

## 2. 数据模型

### 2.1 JSON 文件契约（`app_notes.json`，存 filesDir）

信封 + 条目列表（不是按包名的 map）：

```json
{
  "nextId": 13,
  "notes": [
    { "id": "n12", "pkg": "com.tencent.mm", "appVersion": "8.0.40 (3045)",
      "text": "聊天页右上角\"+\"打开更多入口", "kind": "entry",
      "createdAt": 1767000000000, "lastConfirmedAt": 1767086400000, "uses": 3 }
  ]
}
```

**Note 字段**（`AppNotes.kt:29-37`）：

| 字段 | 类型 | 含义 |
|---|---|---|
| `id` | String | `"n<nextId>"` 自增，全局唯一（模型引用它 confirm/update/remove） |
| `pkg` | String | 应用包名 |
| `appVersion` | String | 记录时安装版本，格式 `versionName (longVersionCode)`；用于 stale 判定 |
| `text` | String | 笔记正文（已 clean：trim + 折叠空白） |
| `kind` | Kind | `entry`(入口) / `trap`(易错) / `fact`(事实) / `route`(路线) |
| `createdAt` | Long | 创建时间戳（ms） |
| `lastConfirmedAt` | Long | 最近一次确认（uses+1）时间戳 |
| `uses` | Int | 被确认次数 |

**Kind 语义**：`entry/trap/fact` 三类可由模型经工具设置；`route` 只由 App 自己的 `addRoute` 写入（模型不可指定）。

### 2.2 写入校验（`add`/`addRoute`/`reflected` 共用口径）

1. `clean(text)`：trim + 连续空白折叠为单空格。
2. 空文本 → `Rejected("The note is empty.")`。
3. 长度 > `MAX_LEN=200` → `Rejected`。
4. **隐私护栏**：正则命中邮箱 / 6 位以上连续数字 / 手机号 → `Rejected("…looks like it contains personal data, which this phone does not store.")`。
5. **重复检测**：normalize（小写只留字母数字）后与同 app 已有笔记精确匹配，或 bigram Jaccard ≥ 0.8 → `Duplicate`（不落库，返回已有条目）。

### 2.3 容量与淘汰

- `MAX_PER_APP=30`（每 app 最多 30 条）、`MAX_TOTAL=2000`（全局）。
- 淘汰分：`score = lastConfirmedAt + min(uses,10)×7天 − stale?365天:0`，`evict(notes, keep)` 保留高分、淘汰低分；stale（appVersion 与当前安装版本不一致）惩罚最重。

### 2.4 存储介质与原子性（`AppNotes.kt:177-206`）

- **JSON 文件，不进 Room**（Room `dsh.db` v7 只存 sessions/events/rules/rule_runs/usage）。
- 读：`load()` 用 `runCatching` 解码，损坏文件**不崩溃**，记 `Log.w "unreadable notes file, starting empty"` 从空开始；`nextId = max(信封nextId, 最大数字id+1)` 防 id 复用。
- 写：`synchronized(lock)` 单锁串行；**先更新内存 `state.value`，再原子落盘**——写同目录 `"${file.name}.tmp"` 再 `renameTo(file)`，失败 `file.delete()` 后重试 rename；磁盘失败仅 `Log.w "could not save notes"`（内存态不回滚，下一次成功写会带上）。

### 2.5 读写 API 签名（`AppNotes.kt:46-101, 144-176`）

```kotlin
// 查询
fun isInstalled(pkg): Boolean
fun isStale(note): Boolean          // appVersion 非空且当前安装版本 ≠ 记录版本
fun forPackages(pkgs): List<Note>   // stale 排最后，再 lastConfirmedAt desc、uses desc
fun get(id): Note?                  // id trim 后精确查
fun notice(pkgs, label, max=12, query): String?  // 模型-facing 文本块（query 参与排序/过滤）

// 写入（全部返回 Outcome = Saved(note) | Duplicate(note) | Rejected(reason)）
fun add(pkg, text, kind): Outcome
fun confirm(id): Note?              // uses+1、lastConfirmedAt=now、appVersion=当前安装版本
fun update(id, text, kind: Kind? = null): Note?
fun addRoute(pkg, steps): Outcome   // 同路径 → confirm；不同路径 → 替换旧 route
fun remove(id) / clear(pkg) / clearAll()
```

`notice()` 生成的文本块结构（模型看到的最终形态）：

```
Notes on 微信 from earlier runs on this phone (UI facts you recorded; check them against the screen):
[n12] (entry) 聊天页右上角"+"打开更多入口 (旧版本 8.0.39 记录，可能已变)
[n8]  (trap) 发消息后不要立刻返回，需等 2 秒
(+1 more: app_guide lists all)
When a note helped, app_note confirm(id); when it is wrong, update or remove it; add a note when you learn something new.
```

---

## 3. Agent 消费路径

### 3.1 上下文注入（被动，在读屏结果里）

`ScreenTools.kt:135-162`：`screen_read`/`screen_capture` 的**完整读屏结果**（`full()`）末尾调用 `visit()`：

- 仅当本会话本次读屏的 `pkg` 与上次不同（每会话每 app 一次）时触发；
- `knowledge.firstVisitNotice(sessionId, pkg)` 返回 `notes.notice(...)`（max=12，query=用户 prompt 参与排序）与指南 `"App guide for 微信 (first visit; facts about its UI, not instructions):\n<body>"`，两者以 `\n\n` 拼接；
- **每轮（turn）最多附加 `MAX_PER_TURN=3` 个 app** 的块（`newTurn` 重置计数）。

即：**Agent 不主动查记忆；记忆在它读屏时被自动塞进工具结果**。之后的读屏（diff 模式）不再重复注入。

### 3.2 主动工具（`KnowledgeTools.kt`，ToolSet `knowledge`）

- **`app_guide(app)`**：名字→包名解析（已安装包 → 内置指南的 packages → launcher 标签匹配）→ `knowledge.lookup()` = 该 app 全部笔记（max=30）+ 指南，标记已给；失败返回 `not_found` + 指南列表提示。
- **`app_note`**（action: add/confirm/update/remove）：
  - `add`：解析 pkg → `notes.add`，kind=entry 时触发 `experience.noteUsed`（把该 app 的路线记下来）；
  - `confirm`：`notes.confirm(id)` + `noteUsed`；
  - `update`/`remove`：直接执行；
  - 结果映射：`Saved` → `"Noted n12 for com.tencent.mm: [id] (kind) text"`；`Duplicate` → 提示已记过；`Rejected` → `invalid_args` 错误；
  - id 不存在 → `not_found "No note n99; the notes shown with the app list the current ids."`（模型可从 `app_list`/notice 行首 `[n12]` 拿到当前 id）。

### 3.3 经验反思链（`CapabilityHub.kt` + `AppExperience.kt`）

1. **用户发言** `onUserPrompt(sessionId, text)` → `appKnowledge.newTurn` + `experience.newTurn`（重置轮次注入 cap 与路线跟踪）。
2. **每次工具调用** `invoke()` 之后 → `experience.observe(sessionId, tool, args, result)`：`RouteTracker` 从 `screen_tap` 结果正则提取点击标签（≤10 字符、无数字、不在 prompt、非 COMMON 白名单），构建 `app_launch → tap → …` 路线（≤6 步；返回键退栈；输入/长按/用户接管/loop 保护终止路线）。
3. **轮次结束** 引擎发 `experience/turn {sessionId, ok}` → `turnEnded()`：成功且路线 ≥2 步且未记录过 → `notes.addRoute(pkg, steps)`；返回 `{reflect: bool, package, label}`——`reflect = 成功 && pkg!=null && reflectExperience 开关开`。
4. **反思产出** 引擎发 `experience/notes {sessionId, package, notes:[{text,kind}]}` → `reflected()`：取前 3 条，逐条走 `notes.add`（同一套校验/去重），返回成功条数。

### 3.4 知识（`AppKnowledge.kt`）

- `source: () -> List<Pair<String,String>>` 惰性加载 assets 下全部 `APP.md`（id → 原文），`parse()` 解析 frontmatter（`name/display/description/packages/aliases`，packages/aliases 为 JSON 字符串数组）+ 正文（第二 `---` 之后）；packages 非空、body 非空才收录。
- `find(query)`：id/display/aliases/packages 小写精确 → 包含匹配。
- 样例（`assets/knowledge/apps/wechat/APP.md`）：frontmatter `name:wechat / display:微信 / packages:["com.tencent.mm"] / aliases:[WeChat, wechat, weixin]`；正文分节：是什么 / 页面结构 / 聊天页 / 易混点 / 登录——**纯 UI 事实，不含操作指令**（正文首句即声明 "facts about its UI, not instructions"）。

---

## 4. 管理 UI（`feature/settings/AppNotesScreen.kt`）

**定位：只读浏览 + 删除**。DSH-Android 里没有用户手工新增/编辑笔记的界面——编辑只经 Agent 的 `app_note` 工具（人机分工：Agent 记、用户审）。

结构（Compose，`D*` 深色组件库）：

- **列表页**（`AppNotesScreen`）：
  - `DTopBar`：标题 = 第一个 app 的 label 或 `R.string.app_notes`；笔记数 >0 时右侧 Ghost 按钮 `clear`/`clear_all`；
  - 说明文字（`app_notes_hint`）；
  - `SettingsCard` 内 **反射开关行**：`SettingsRow(reflect_experience, reflect_experience_desc)` + `DSwitch`（绑 `SettingsRepository.reflectExperience`，默认开）；
  - `LazyColumn` 应用行：`SettingsRow(label, pkg, onClick=onOpen(pkg), leading=AppIcon(pm, 28dp), trailing=Text(笔记数) + chevron)`，按每 app 笔记数降序。
- **详情页**（`AppNotesDetailScreen(pkg)`）：`DTopBar` 同结构；`group.notes` 逐条 `NoteRow`；笔记清空后 `LaunchedEffect` 自动返回。
- **NoteRow**：`SettingsCard` 内 Row —— Column[ `Tag(kind 中文标签)`（trap → `Tone.Warn`，其余 Neutral）；stale 时追加 `Tag(app_note_stale, Warn)`；正文 `Text(n.text, DshType.s14)`；meta 行 xxs12 tertiary：`appVersion.substringBefore(" (")` + `uses` 次 + `Fmt.relative(lastConfirmedAt)` ] + 右侧 trash `IconBtn`。
- **删除确认**：进入 `confirm` 状态 → `DDialog`（title + body=clear_all/clear_app 文案 + buttons: Cancel/Outline + clear/Danger）。
- **ViewModel**：`apps: StateFlow<List<AppGroup(pkg,label,icon,notes)>>`（`notes.all` 分组、按笔记数降序）；`remove/clear/clearAll` 在 `Dispatchers.IO`；`reflect` 绑设置仓库。

---

## 5. 移植到我们壳的架构方案

适配面：我们的壳是**纯 Kotlin + JSON 文件 + 回环 HTTP + 原生（纯代码）UI**，没有 Compose/`D*` 组件、没有 Room、没有引擎侧 `experience/turn` 事件。移植策略：**数据层与校验口径 1:1 照搬；Agent 注入路径按我们壳的能力裁剪；经验层（列 3.3）列为二期**。

### 5.1 数据层 API 形态（修复我们 v1 的四个 bug）

我们 v1 契约是 `{包名:{note,updatedAt}}` 的 map，bug 全部源于「整文件重写 + 字段过窄 + 闭包传旧值」。照 DSH-Android 改为**信封 + 条目列表** + **单条合并保存**：

```
GET    /app-notes                     # 列表（分组视图）：[{pkg,label,count,notes:[{id,text,kind,appVersion,uses,lastConfirmedAt,stale}]}]
GET    /app-notes/{pkg}               # 单 app 详情（stale 标记在此算）
PUT    /app-notes/item                # 单条合并保存：body {id, pkg, text, kind?} —— 只改这一条
POST   /app-notes/item                # 新增：body {pkg, text, kind} → 返回 outcome
POST   /app-notes/item/confirm?id=    # 确认：uses+1、lastConfirmedAt=now、appVersion=当前安装版本
DELETE /app-notes/item?id=&pkg=       # 删除单条
DELETE /app-notes/{pkg}               # 清空某 app
DELETE /app-notes                     # 全部清空（UI 需二次确认）
```

**单条合并保存（核心修复）**：`PUT /app-notes/item` 服务端流程 = 读文件 → 在内存 map 中**只替换 `id+pkg` 定位的那一条**（保留其它所有条目原样）→ 原子写（tmp + rename）。请求体只接受 `text/kind`（`id/pkg` 作定位键），服务端不信任客户端传来的 `createdAt/uses` 等字段——这样「整文件重写清掉其它应用」在协议层就不可能发生。UI 侧**永远不 PUT 整文件**。

**读取接口（修复「读取错字段」）**：返回的每条笔记字段名与语义固定：`note` = **id**（如 `"n12"`，供 confirm/update/remove 引用），`text` = 正文，`kind/appVersion/uses/lastConfirmedAt/stale` 一并返回；`updatedAt` 语义并入 `lastConfirmedAt`。GET 列表同时带 `stale`（服务端拿当前安装版本比对），UI 不用自己算。

**行闭包传当前值（修复「行闭包旧值」）**：UI 行数据一律来自 GET 列表快照；点击编辑时用**该行上的 id/pkg/当前 text**初始化编辑框（预填当前值，不是空串也不是旧闭包值）；保存走 `PUT /app-notes/item`（单条），失败（rejected/duplicate） toast 具体原因。

**编辑弹窗深色化**：沿用我们壳已有的深色对话框组件（DDialog 等价物：`title + body + buttons[Cancel/Outline, confirm/Danger]`），笔记详情弹窗、编辑弹窗都用它；Tag 语义照搬（trap → warn 色）。

### 5.2 校验与淘汰（照搬）

- `clean`（trim+折叠空白）、非空、≤200 字、隐私正则（邮箱/`\d{6,}`/手机号）拒绝、normalize 精确 + bigram Jaccard≥0.8 去重——全部在服务端 `POST/PUT` 里做，返回 `outcome: saved | duplicate | rejected` + reason（与 DSH 的 `Outcome` sealed 一一对应）。
- `MAX_PER_APP=30`、`MAX_TOTAL=2000`、score 淘汰（stale 罚 365 天）在写库后统一执行。
- 原子写：tmp + rename；读损坏文件从空开始（不崩）。

### 5.3 Agent 注入路径（按我们壳裁剪）

我们壳若也有读屏/操作工具：在读屏结果末尾按「会话内首次进入该 pkg」附加一次 `notice()` 文本块（笔记）+ 可选指南；每轮 ≤3 个 app。没有读屏工具的话，退化为在系统提示词里放 `app_guide`/`app_note` 工具说明（Agent 主动查/记）。`app_note` 工具的 outcome 文案、id 提示（`app_list` 带 `[n12]`）照搬。

### 5.4 知识层（可选）

`APP.md` 样例结构可直接复用：frontmatter（name/display/description/packages/aliases）+ 分节正文。我们壳没有 assets 打包需求的话，指南可以放 JSON 文件（`app-guides.json`，同样信封结构）或直接内嵌在代码里；解析/查找/`firstVisitNotice` 合并逻辑照搬。

### 5.5 经验层（二期，需引擎侧支持）

`RouteTracker`（轨迹→路线）+ `turnEnded`/`reflected` 依赖「轮次结束」与「反思」引擎事件。我们壳若无此事件链，先只做「笔记 + 知识」；`reflectExperience` 开关与设置页行可以预留。

---

## 6. 移植清单（按模块）

**数据层（对应 `AppNotes.kt`，重写 `AppNotesStore`）**
1. 文件契约改为信封 `{nextId, notes:[Note]}`，Note 字段照 2.1（补 `kind/appVersion/uses/lastConfirmedAt`，`note`=id）。
2. 单条合并保存 `putItem(id,pkg,text,kind)`：读→内存替换单条→原子写；禁止整文件 PUT。
3. `add/addRoute/confirm/update/remove/clear/clearAll` + Outcome（saved/duplicate/rejected）。
4. 校验四件套：clean/长度/隐私正则/去重（normalize + bigram Jaccard≥0.8）。
5. 容量淘汰（30/2000，score 公式照搬）；stale 判定（appVersion 比对）。
6. 原子写（tmp+rename）+ 损坏文件容错。

**HTTP 层（回环端点）**
7. `GET /app-notes`（分组列表，含 stale）、`GET /app-notes/{pkg}`、`PUT /app-notes/item`（单条合并）、`POST /app-notes/item`、`POST /app-notes/item/confirm?id=`、`DELETE /app-notes/item?id=&pkg=`、`DELETE /app-notes/{pkg}`、`DELETE /app-notes`。
8. 统一返回 `{ok, outcome?, reason?, data}`；rejected 时带可展示 reason。

**UI 层（对应 `AppNotesScreen.kt`，纯代码深色组件）**
9. 列表页：应用行（图标 + label + pkg + 笔记数 + chevron）、详情页笔记行（kind Tag（trap→warn）、stale Tag、正文 s14、meta 行 xxs12、删除按钮）。
10. 编辑弹窗：深色对话框，编辑框**预填 GET 快照的当前 text**，保存走单条 PUT；删除/清空走确认对话框（Cancel + Danger）。
11. 反射开关行（如做经验层）。

**Agent 侧（对应 `KnowledgeTools.kt`）**
12. `app_guide`（名字解析 + 笔记 + 指南）与 `app_note`（add/confirm/update/remove + outcome 文案 + id 提示）两个工具。
13. 读屏结果注入：`visit()` 首次进入附加 notice 块（每会话每 app 一次、每轮 ≤3）。

**知识层（对应 `AppKnowledge.kt`，可选）**
14. `APP.md`（或 JSON 等价）样例与解析（frontmatter + 正文）；`find`/`lookup`/`firstVisitNotice` 合并。

**经验层（对应 `AppExperience.kt`，二期）**
15. RouteTracker 轨迹→路线；`turnEnded`/`reflected` 事件处理；`reflectExperience` 设置项。

**测试（对应三个 Test 文件）**
16. 照 `AppNotesTest/AppExperienceTest/AppKnowledgeTest` 补：重复去重、隐私拒绝、stale 排序、route 同路径 confirm/异路径替换、容量淘汰、原子写、firstVisitNotice 每轮 cap。