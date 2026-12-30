# QA-T27 交接：CI self-hosted runner 注册成功（test-architect）

- 任务：t30，attempt 4f932850-a079-4280-958b-eec26e70de15
- 日期：2026-12-31 06:01 · 用户已放行（PAT 就位 + github.com 网络可达）
- 验收：**GET /repos/lynch-liu/DSHA/actions/runners → HTTP 200，dsha-runner-win status=online，标签 [self-hosted, Windows, X64, adb]**（橙色节点可见）✓

## 一、仓库口径（任务要求先查）

- git remote origin = `https://github.com/lynch-liu/DSHA.git`（fetch+push）；另有 gitcode 远端（gitcode 凭据不适用于 GitHub Actions runner）。
- `repo/.github/workflows/ci.yml` runs-on `[self-hosted, windows, adb]` → runner 必须打齐三标签；注册目标 = **github.com/lynch-liu/DSHA**（用户仓库，非组织）。

## 二、注册实录（按 t21 交接六步清单执行）

1. **PAT**：`C:\LOCAL\key\githubSuperKey.txt`（40 字符 ghp_ 前缀，只读；全程未写入任何产物/交接/commit。过程失误留痕：曾误写一个临时文件，已即时删除，目录内无残留）。
2. **网络**：`GET https://api.github.com/user`（带 PAT）→ 200，owner=lynch-liu；github.com 可达（t21 时 300s 超时的阻断已解除）。
3. **安装 runner**：
   - 版本：`actions/runner v2.339.1`（官方 releases 最新版），`actions-runner-win-x64-2.339.1.zip`（75MB）下载 → 解压 `C:\actions-runner`。
   - 过程坑 1：首次 Move-Item 迁移时 **`bin` 目录丢失**（config.cmd 报 "The system cannot find the path specified"），重新解压补回 bin 后通过。
   - 过程坑 2：**PAT 直连 `POST /actions/runner-registration` 返回 404**（token 有 repo admin 权限、repo 可访问，非权限问题）。改用经典端点 `POST /repos/lynch-liu/DSHA/actions/runners/registration-token`（PAT 换取 1 小时有效的注册 token）→ config.cmd 注册成功：`√ Runner successfully added`，`.runner`/`.credentials` 落盘（runner 自身凭据存储，标准行为）。
   - 注册命令形态（token 值脱敏）：
     ```
     config.cmd --url https://github.com/lynch-liu/DSHA --token <registration-token> --name dsha-runner-win --labels self-hosted,windows,adb
     ```
   - **服务模式未装成**：新版 runner（2.339）已移除 `svc.cmd`；`RunnerService.exe install` 挂起无输出、未注册出 Windows 服务（Get-Service/sc query 均无）。**当前以分离进程运行**：`cmd /c run.cmd`（cmd PID 21240 → Runner.Listener PID 28028，06:01 启动，Hidden 窗口），已验证 online。
4. **仓库 Actions Variables（QA_DEVICE_JOBS / QA_EMULATOR_SERIAL / QA_REAL_SERIAL）**：**已设置并验证**（2026-12-31 06:05，用户放行设备作业开启后由 test-architect 补设）：
   - `QA_DEVICE_JOBS = true`
   - `QA_EMULATOR_SERIAL = emulator-5554`
   - `QA_REAL_SERIAL = d25353bb`（USB 口径；WiFi 192.168.31.157:38479 为同机第二 transport，CI 默认走 USB）
   - 创建端点：`POST /repos/lynch-liu/DSHA/actions/variables`，body `{"name":..., "value":...}` → 201 Created ×3；GET 列表回读三个值全部落盘 ✓
   - **404 根因（队长与我先后踩坑）**：`PUT /repos/{owner}/{repo}/actions/variables/{name}` 是**更新已存在**变量的端点，变量不存在时 GitHub 统一回 404 Not Found（而非 403，不泄露存在性）；**创建新变量必须走 POST 集合端点**（官方文档 "Create a repository variable"：POST .../actions/variables → 201）。旧文档/部分博客把创建写成 PUT，是本坑来源。诊断证据：经典 PAT（ghp_，repo 全权限）+ 公开非 fork 仓库 + Actions enabled=True/allowed=all，PUT 仍 404 → 排除权限/仓库状态因素。
5. **验收**：见文首（API 200 + online + 标签齐）。
6. **回滚安全**：Settings → Actions → Runners 移除 dsha-runner-win 即可；runner 目录 `C:\actions-runner` 可整目录删除。

## 三、遗留与建议（报队长）

1. **持久性**：当前 runner 是分离进程（本机重启/注销即失活）。建议后续以管理员身份补服务安装（`RunnerService.exe install` + `start`，或配置计划任务），我这次因 install 挂起未装成——需要时我可以再试（可能需管理员会话）。
2. **runner 位置**：`C:\actions-runner`（含 `_work` 默认工作目录）；zip 临时包已清理。
3. ~~设备 Variables~~ 已补（见 §二.4）。
4. 凭据卫生：PAT 文件权限建议收紧为仅当前用户可读；注册 token 为 1 小时一次性，有效期过后如需重新注册按 §二.3 流程再换。
