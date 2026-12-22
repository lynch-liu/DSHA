# engine/ · 引擎侧

- `prebuilts/<abi>/`：libnode 产物（gitignore，CI/T001 取）——T001 产出
- 升级目录结构（PRD §4.1）：`files/engine/<sha16>/`（`.installed` 最后写）+ `<previous>` 保留 1 份 + `current` 指针 + `engine-staging` 原子移动；profile 与 plugin-sources 不受升级影响
- 升级流程 9 步与边界条件见 PRD §4.2；有任务不切换、低电 <15% / 存储 <200MB 阻断、App 被杀幂等恢复
