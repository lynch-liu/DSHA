# DSH-Android 视觉设计研究（复刻规格）

> 来源：jackwener/DSH-Android（main 分支）源码逐文件研读：
> `core/designsystem/{Color,Theme,Primitives,Brand,Content,Format,WindowLayout}.kt`、
> `feature/settings/{SettingsScreen,ShellGuide,LocalAdbCard,ModesUi,ProvidersUi,RemoteUi,DiagnosticsSheet,EnhanceStep}.kt`、`MainActivity.kt`。
> 本应用为**深色优先**设计（浅色为派生），本文以深色值为准；括号内附浅色值。
> 所有数值均从源码抄录，未做推测。

## 1. 设计语言总述

DSH-Android 的观感可以概括为：**「灰阶分层 + 单一蓝色强调 + 发丝级边框」的深色工具型设计**。
整体几乎不用彩色装饰：底色与卡片是同一灰阶家族（#151517 → #232324 → #2C2C2E → #353638 逐层提亮），
全部结构分隔靠 **0.5dp 的白色低透明度发丝线**（#0F~#33 白），而不是阴影或粗边框；
唯一的高饱和色是**信息蓝 #7AAAFF**，只出现在开关选中态、链接、选中分段、强调按钮上，
是全局唯一的"可交互"信号色。文字四级灰阶（#F9FAFB / #CFD3D6 / #ADB2B8 / #81858C）承担全部层级，
状态色（绿 #22C55E / 琥珀 #F59E0B / 红 #F25A5A）只在状态点、Tag、错误文本中出现。
排版用系统默认字体（无自定义字体），字号阶梯极细（10/11/12/13/14/16/20/24），行距紧凑（字号+6~8）。
组件全是**大圆角矩形**（卡片 R20、弹窗 R28、输入框 R12、按钮 R12~16），无 pill 胶囊形（Tag 除外）；
图标统一为 **Material Symbols outline 风格**（`dsw_*` 矢量，16~18dp，次级灰色）。
主按钮是**白底黑字**（#F9FAFB 底 + #0F1115 字），次级按钮是透明底 + 发丝线描边——这是与普通 Material 风格最大的差异点。

## 2. 色板表（深色值，含用途）

### 文字四级（全部界面文字只用这四档 + 白色）
| 用途 | 变量名 | hex |
|---|---|---|
| 标题/主文字 | labelPrimary | `#F9FAFB`（浅色 `#0F1115`） |
| 正文/副标题 | labelSecondary | `#CFD3D6`（浅色 `#61666B`） |
| 次要说明 | labelTertiary | `#ADB2B8`（浅色 `#81858C`） |
| 占位/说明/弱化 | labelCaption | `#81858C`（浅色 `#ADB2B8`） |
| 最弱/禁用底 | labelDimmed | `#43454A`（浅色 `#E1E5EE`） |
| 主按钮上的字 | labelOnPrimary | `#0F1115`（浅色 `#FFFFFF`） |

### 表面分层（页面 → 卡片 → 弹层）
| 用途 | 变量名 | hex |
|---|---|---|
| 页面底色 | bgBase | `#151517`（浅色 `#FFFFFF`） |
| 卡片/弹窗面（SettingsCard、DDialog） | bgLayer2 | `#2C2C2E`（浅色 `#EDF3FE` 仅气泡；卡片用 `#FFFFFF`） |
| 输入框/分段选中/代码横幅 | bgLayer3 | `#353638`（浅色 `#F5F6F7`） |
| 输入框底（DInput、菜单容器） | bgModule | `#353638`（浅色 `#F5F6F7`） |
| 侧栏/代码块 | sidebar / codeBlock | `#1B1B1C`（浅色 `#F9FAFB`） |
| 聊天气泡 | bubble | `#2C2C2E`（浅色 `#EDF3FE`） |
| 骨架屏底 | bgSkeleton | `#14FFFFFF` |
| 悬浮菜单容器 | （DMenu 硬编码） | `#303136`（浅色 `#F8F9FA`） |

### 强调色（唯一彩色系）
| 用途 | 变量名 | hex |
|---|---|---|
| 信息蓝：开关 on、链接、选中态、信息按钮 | info（= business） | `#7AAAFF`（浅色 `#4176E6`） |
| 深潜蓝（品牌渐变端） | deepDiving | `#7D9ADF` |
| 蓝色淡底（Tag Info 底/选中图标底） | businessTertiary | `#34415B`（浅色 `#E4EDFD`） |
| 主按钮底（= brandPrimary） | brandPrimary | `#F9FAFB`（浅色 `#0F1115`） |
| 主按钮淡底（分段选中、侧栏激活） | buttonPrimaryDimmed | `#43454A`（浅色 `#EBEEF2`） |
| 链接 | link | `#7AAAFF` |
| 菜单图标灰 | menuIcon | `#EBEEF2` |

### 状态色
| 用途 | 变量名 | hex |
|---|---|---|
| 成功 | success | `#22C55E`（浅色同） |
| 成功淡底（Tag Success 底） | successTertiary | `#233C2C`（浅色 `#E6FAED`） |
| 成功亮字 | successSecondary | `#4ED17E` |
| 警告 | warn | `#F59E0B` |
| 警告亮字/Tag Warn 字 | warnSecondary / warnLabel | `#F7AD31` / `#DD8629` |
| 警告淡底 | warnTertiary | `#27241F`（浅色 `#FEF5E7`） |
| 错误（文字/按钮底） | error / hoverDanger | `#F25A5A` / `#F25A5A`（浅色 `#EC1313`） |
| 危险确认弹窗底 | errorContainer | `#570C0C` |
| 中性空闲（未连接灰点） | idle | `#545557`（浅色 `#D4D4D4`） |

### 边框与交互反馈（发丝线体系）
| 用途 | 变量名 | hex |
|---|---|---|
| 发丝线 L1（代码卡描边） | borderL1 | `#0FFFFFFF` |
| 发丝线 L2（行分割线、描边） | borderL2 | `#1FFFFFFF` |
| 发丝线 L3（描边按钮描边） | borderL3 | `#29FFFFFF` |
| 发丝线 L4（卡片描边） | borderL4 | `#33FFFFFF` |
| 悬浮 | hover | `#14FFFFFF` |
| 按下 | pressed | `#24FFFFFF` |
| 悬浮实底 | hoverSolid | `#353638` |
| 遮罩（弹窗/底部弹窗） | scrim | `#80000000`（浅色 `#3D000000`） |

### 开关专用
| 状态 | 轨道 | 滑块 |
|---|---|---|
| on | info `#7AAAFF` | White `#FFFFFF` |
| off | labelDimmed `#43454A` | switchThumbOff `#ADB2B8`（浅色 off 滑块 `#FFFFFF`） |

### 其他
- 代码块字/横幅：codeBlock `#1B1B1C`、codeBanner `#2C2C2E`、inlineCode `#292929`、菜单填充 `menuFill #F0303136`、toast 底 `toastBg #43454A`。
- Diff：新增 `#1F22C55E`、删除 `#1FF25A5A`。
- 引擎类型色（kind*）：kindSystem `#ADB2B8`、kindTools `#A78BFA`、kindMessages `#4D93F8`。

## 3. 排版（Theme.kt `DshType`，系统默认字体，无自定义字体）

字号 = size/lineHeight/weight（weight 默认 400）：

| 样式 | 字号 | 行距 | 字重 | 典型用途 |
|---|---|---|---|---|
| xl24 | 24 | 32 | 600 | 引导页大标题、弹窗级标题 |
| l20 | 20 | 28 | 500 | 弹窗标题（DDialog title） |
| base16 | 16 | 24 | 400 | 页面标题、设置行标题（SettingsRow title） |
| base16m | 16 | 24 | 500 | 顶栏标题（DTopBar title） |
| s14 | 14 | 22 | 400 | 正文、输入框文字 |
| s14m | 14 | 22 | 500 | 分组强调、卡片标题 |
| xs13 | 13 | 20 | 400 | 副标题、说明正文 |
| xs13m | 13 | 20 | 500 | 分组标题（SettingsGroupTitle）、Tag 字 |
| xxs12 | 12 | 18 | 400 | 次要说明、版本号、代码 |
| xxs12m | 12 | 18 | 500 | 小按钮文字（Sm） |
| xxxs11 | 11 | 14 | 400 | 字距大的眉标（Wordmark "HARNESS"） |
| xxxs11m | 11 | 14 | 500 | Tag 字（xs13m 亦常用） |
| tiny10 | 10 | 16 | 400 | 极小标注 |
| row13 | 13 | 24 | 400 | 列表行标题（行高更大版本） |
| body / mono11/12/13 | 14/11/12/13 | 24/19/— | 400 | Markdown 正文 / 等宽 |

字距：仅 Wordmark "deepseek" letterSpacing -0.2sp、"HARNESS" +1sp。无全局字距设置。

## 4. 间距与布局

- **页面骨架**：`bgBase` 全底 → 状态栏 padding → 顶栏 56dp → 滚动列（IME + 导航栏 padding）→ 内容区 `padding(horizontal 16dp, bottom 24dp)`；宽屏（≥600dp）内容列最大 760dp 居中（`readable()`）。
- **分组标题**：`padding(start 4, top 20, bottom 8)`，xs13m，labelTertiary。
- **卡片**：SettingsCard = R20（`Radius.xl`）+ bgLayer2 + 0.5dp borderL4 描边，**无阴影**（仅菜单/弹层有 elevation）。
- **行**：左右 16dp、上下 12dp；行间分割线 0.5dp borderL2；行内 leading 图标与文字 12dp 间隔，文字列与尾部控件 12dp 间隔。
- **顶栏**：高 56dp，左右 8dp；返回键 40×40 热区、18dp 图标；标题 base16m。
- **圆角体系**：xs 4 / sm 8 / tile 10 / md 12 / lg 16 / xl 20 / panel 28；发丝线 0.5dp。
- **弹窗**：R28（panel）四角，24dp 内边距，内容列间距 16dp，底部按钮右对齐、间距 8dp。
- **底部弹窗**：上两角 R28、下两角 0；内容左右 16dp、块间距 10dp、底部按钮区 bottom 16dp。
- **Shizuku/ADB 卡**：卡内 padding 16dp，块间距 6dp；操作按钮行 `padding(start/end 16, bottom 14)` 右对齐间距 8dp。
- **编号步骤**：序号列宽 16dp（xs13m labelTertiary），正文 xs13 labelSecondary，顶部对齐。

## 5. 组件规格

### 按钮（DButton，5 变体 × 3 尺寸）
| 尺寸 | 高度 | 左右内边距 | 文字 | 圆角 |
|---|---|---|---|---|
| Sm | 28dp | 10dp | xxs12m | R8 |
| Md（默认） | 36dp | 14dp | s14 | R12 |
| Lg | 44dp | 16dp | s14m | R16 |

| 变体 | 底色 | 字色 | 说明 |
|---|---|---|---|
| Primary | brandPrimary `#F9FAFB`（白） | labelOnPrimary `#0F1115`（黑） | **主按钮是白底黑字**，不是蓝 |
| Outline | 透明 | labelPrimary | 0.5dp borderL3 描边 |
| Ghost | 透明 | labelSecondary | 无描边，弱化操作（删除等） |
| Danger | hoverDanger `#F25A5A` | White | 危险确认 |
| Info | info `#7AAAFF` | White | 蓝色实心（少用） |

- 禁用 alpha 0.4；可带 14dp 前导图标（间隔 4dp）；按下态 pressed `#24FFFFFF` 叠加（浅色 `#1A263148`）。
- 按钮行惯例：取消/次要 = Outline Md，主确认 = Primary Md，右对齐间距 8dp；卡内小操作 = Outline Sm / Primary Sm。

### 行（SettingsRow）
- 结构：左（18dp 图标 labelSecondary 或 6dp 状态点）→ 中（标题 s14 labelPrimary + 副标题 xs13 labelTertiary，纵向间距 2dp）→ 右（开关 / chevron 14dp labelTertiary / 状态文字 xs13 labelTertiary / 小按钮）。
- 整行可点击时 R8 热区 + 涟漪； stacked 变体用于表单项（标题在上、控件在下）。

### 开关（DSwitch）
- 触控区 48×40；轨道 36×20 全圆角；on 轨道 `#7AAAFF`、滑块 White 16dp；off 轨道 `#43454A`、滑块 `#ADB2B8`；滑块内缩 2dp；切换动画 120ms。

### 输入框（DInput）
- 最小高 40dp，R12，底 bgModule `#353638`，0.5dp borderL2 描边，左右 12dp / 上下 9dp；文字 s14 labelPrimary，占位 s14 labelCaption，光标蓝色。

### 弹窗（DDialog）/ 底部弹窗
- DDialog：R28、bgLayer2、0.5dp borderL4、elevation 6dp（阴影 `#14000000`）、内边距 24dp、标题 l20 labelPrimary、正文 s14 labelSecondary（可滚动）、按钮右对齐。确认类弹窗可加勾选门控（RiskConfirmDialog）。
- 底部弹窗：bgLayer2、上 R28、scrim `#80000000`、无 tonalElevation；诊断报告用等宽 mono11 放 R16 codeBlock 底色的可选区。

### Tag（状态标签）
- CircleShape、左右 7dp / 上下 1dp、xxx s11m；五档：Neutral（selector 底/#CFD3D6 字）、Info（businessTertiary/#7AAAFF）、Success（successTertiary/#22C55E）、Warn（warnTertiary/#DD8629）、Error（hoverDanger 底/#F25A5A 字）。

### 状态点（StateDot）
- 6dp 圆点：Done `#22C55E`、Warn `#F59E0B`、Error `#F25A5A`、Idle `#545557`、Info `#7AAAFF`。手机能力页每行左侧用它表达状态。

### 分段控件（Segmented）
- 轨道 R12、底 selector、2dp 内边距；选中段 R8、选中底 bgLayer3（浅色 White）+ 1dp 阴影；文字 xs13m；紧凑模式 padding 12/3。

### 图标
- 全部 Material Symbols **outline** 风格（`dsw_*`，自绘矢量），默认 16~18dp，色 labelSecondary / labelTertiary；导航 chevron 用 `dsw_chevron_right_outline` 14dp labelTertiary；返回用 `dsw_chevron_left_outline` 18dp labelPrimary。
- 品牌鲸鱼 logo `dsw_whale` 34dp（aspect 17.04/23.16）labelPrimary；Wordmark = 24dp 鲸 + "deepseek" 18/24 600 + "HARNESS" 11/14 +1sp labelTertiary。

### 代码卡（CodeCard）
- R16、codeBlock 底、0.5dp borderL1 描边；顶部横幅 codeBanner 底（14dp 左右内边距）放 mono11 labelTertiary 标题 + 32dp 复制按钮；正文 mono11 labelSecondary，可滚动最高 260dp。

## 6. 设置页结构（SettingsScreen.kt + MainActivity.kt）

### 导航模式
单 Activity + NavHost；**每个设置页都是独立导航目的地**，返回 = 退一层，无页内返回逻辑；设置入口在首页导航图，另支持 `EXTRA_SECTION` 深链直达分组。所有设置页共用骨架：bgBase → DTopBar（返回+标题）→ 滚动列（16dp 边距、底部 24dp）。

### 设置首页 = 单卡索引
一张 SettingsCard 内 10 个分组行（行间发丝线）：账号、通用、模型、Agent、扩展、远程、模式、用量、手机、关于（Web 搜索并入 Agent）。每行 = 18dp outline 图标（labelSecondary）+ 分组名 + 14dp chevron（labelTertiary）；扩展行右侧可挂 Info Tag「N 个可更新」。

### 通用页
- 权限预设：Segmented；外观（浅/深/跟随系统）：Segmented；语言、工作详情、忙碌时发送：纯行。
- 悬浮球组：开关 + 状态 Segmented + 大小 Segmented（卡片内）；默认助手（Tag Success「已默认」+ chevron）；语音唤醒开关；语音识别行；允许外部应用开关。

### 模型页
- 供应商卡（R16、bgModule、16dp 内边距）：鲸 logo 20dp + 名称 s14m + 状态 Tag；API key 标签 xs13m + DInput；底部「取消」Outline Sm + 「应用」Primary Sm 右对齐。
- 其后：供应商列表卡（ProvidersCard）、默认模型卡（DefaultModelCard）、标题卡（TitleCard），均为 SettingsCard + SettingsRow。

### Agent 页
- 能力卡：ToolGroup 开关组（文件/应用/屏幕/系统/通知/通讯/媒体/剪贴板/浏览器/规则）。
- 应用备忘、工作目录：chevron 行；循环卡：数值 DInput + 保存 Primary Sm；Web 组：web 搜索/fetch 行 + 状态 Tag。

### 用量页
- 今日统计行（16dp 内边距、24dp 间隔）：数值 l20 + 标签 xxs12；缓存命中行；30 日卡：每日一行（xs13 + mono12 + 4dp 进度条，底 borderL2 填充 kindMessages），行间发丝线。

### 手机页（权限/手机能力/Shizuku 所在的页）
- 引导语 xs13 labelTertiary。
- 权限目录卡：PermissionCatalog 每行 = StateDot（绿=已授权/灰=未授权）+ 标题 + 用途说明 + 尾部「已授权」xs13 或「去授权」Outline Sm；卡下提示行。
- 更多卡：通知应用（chevron）、保活（chevron）。
- **Shizuku 卡（ShellAccessCard）**：StateDot + 标题 xs13m labelTertiary + 状态 Tag（Ready=Success/过旧=Warn/其他=Neutral）→ 状态标题 s14m → 说明 xs13 → 版本号 xxs12 → 开机提示 xs13；底部按钮行（Outline Sm + Primary Sm，右对齐）。
- **直接 ADB 卡（LocalAdbCard）**：同构（StateDot + 标题 + Tag），配对表单两个 DInput（6 码 + 端口，权重 6:4），错误红字。
- 代理屏幕开关。

### 关于页（含引擎相关）
- DSH 行：鲸 22dp + 版本；更新行；**引擎行**：StateDot + 状态文字 + 「重启」Outline Sm；扩展安全模式 Outline Sm；兼容开关 + 引擎选项（可展开，DInput）；免责声明；KeepAliveCard（引擎保活开关 + 厂商行 StateDot + Outline Sm 按钮）；引擎日志 CodeCard。
- 诊断：医生卡（StateDot 行 + 修复 Outline Sm + 重跑）→ chevron 进底部弹窗（DiagnosticSheet）。

### 子页实例（会话模式 / 远程）
- 模式页：内置卡 + 自定义卡（行 = 18dp 图标 + 名 + 摘要 + chevron，「新建」行 plus 图标）；编辑器：名称/图标（36dp 圆形底 selector，选中 businessTertiary）/提示词 DInput（96dp 高）卡、权限预设 Segmented、设备组开关卡、引擎工具开关卡；底部「复制」Outline Sm + 「删除」Ghost Sm + 「保存」Primary Sm 右对齐；删除/全开确认用 DDialog / RiskConfirmDialog。
- 远程页：工作区卡 + 主机卡（StateDot + chevron）；主机页：DSwitch 组 + 主机密钥行 + DDialog 信任确认。

## 7. 给纯代码壳（com.dsh.shell，深色）的复刻要点清单

### 可直接照抄的数值（全部已验证）
- 全部 hex：底色 `#151517`、卡片 `#2C2C2E`、输入/选中 `#353638`、四级文字、info `#7AAAFF`、状态色、发丝线四档（0.5dp）。
- 字号/行距/字重表（DshType 16 档）；圆角 4/8/10/12/16/20/28；发丝线 0.5dp。
- 页面骨架：顶栏 56dp、内容左右 16dp、底部 24dp、行 16×12、分组标题 4/20/8。
- **按钮三尺寸 28/36/44、变体色（主=白底黑字、次=透明+发丝描边）、开关 on `#7AAAFF`/off `#43454A`+滑块 `#ADB2B8`**。
- 弹窗：R28、`#2C2C2E`、0.5dp `#33FFFFFF` 描边、24dp 内边距、标题 20/28/500、正文 14/22、按钮右对齐间距 8dp。
- 行结构：18dp 图标 + s14 标题 + xs13 副标题 + 尾部控件；状态点 6dp；Tag 五档色。

### 需要适配的项
- **图标**：需自制/引入 Material Symbols **outline** 矢量集（`dsw_*`：chevron、user、settings、shield、gauge、whale 等），16~18dp，labelSecondary/labelTertiary；这是风格识别度最高的一项。
- **涟漪/按压**：Compose pressable → Android `selectableItemBackground` 或自定义 pressed `#24FFFFFF` 叠加 drawable；悬浮 `#14FFFFFF` 同法。
- **弹窗**：必须自绘深色 Dialog（rounded 28、#2C2C2E、发丝描边），**禁用系统浅色 Material AlertDialog**；底部弹窗同理（上圆下直、scrim `#80000000`）。
- **阴影**：Compose elevated() 6dp `#14000000` 阴影可简化为渐变或省略（卡片本身靠描边分层）。
- **宽屏 readable()**：≥600dp 时内容列限宽 760dp 居中；折叠屏 besideFold 弹窗避让可先忽略。
- **字体**：用系统默认字体即可，无需引入自定义字体；字重靠 Typeface（400/500/600）实现。
- **分段控件/Tag/状态点**均为小控件，纯代码重绘成本极低，建议一次做齐作为公共控件。
- **引擎管理页**：DSH-Android 没有独立"引擎管理"大页，引擎相关 UI（状态行+重启、兼容开关、引擎选项、日志 CodeCard）都嵌在「关于」页内；我们的引擎管理页可按此结构复刻：StateDot 状态行 + Outline Sm 小按钮 + 可展开选项 + 日志用代码卡（R16、`#1B1B1C` 底、横幅 `#2C2C2E`、mono11）。
- **当前壳的三处硬伤对照修复**：①开关统一为 on 蓝 `#7AAAFF`/白滑块、off `#43454A`/`#ADB2B8`，消除白/橄榄绿混用；②按钮全部替换为五变体体系（主按钮白底黑字 R12 高 36dp），消除灰白默认按钮；③弹窗全部替换为深色 R28 自绘弹窗。
