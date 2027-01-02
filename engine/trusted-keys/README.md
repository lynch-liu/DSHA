# 受信发布密钥表（trusted-keys）

本目录存放**公钥**（可公开）：壳构建时把这里的 JSON 拷进 APK assets/engine/，
App 首启由 `EngineInstaller.seedTrustedKeys` 写入 `files/engine-trusted-keys.json`，
清单验签按 `sig.keyId` 取钥（`EngineKeys.load`）。

## dsh-prod-20261228（生产发布密钥 · Ed25519）

- `dsh-prod-20261228.json`：生产发布签名密钥的公钥（SubjectPublicKeyInfo base64）。
- **私钥不在本仓库**：加密保管于仓库外 `C:\LOCAL\DSHA\private\engine-signing-key.prod.pem.enc`
  （AES-256-GCM，备份 `C:\LOCAL\DSHA\private\backup\` 同名文件），口令与交接说明见
  `C:\LOCAL\DSHA\private\钥匙交接单.md`（用户本人保管，仓库与日志中均无明文）。
- 发布签名：`node engine/tools/publish-engine.mjs sign --manifest <engine-latest.json> --key-id dsh-prod-20261228`
  （私钥经 `ENGINE_SIGN_KEY_FILE` 环境变量传入，用完即删临时 PEM）。

## 换钥流程（万一需要）

1. 生成新钥对（同 gen-prod-key.mjs 口径），新 keyId；
2. 新公钥 JSON 加入本目录 → 出新 App 包（公钥进包）；
3. 旧 keyId 从清单停止使用；旧公钥可保留在表中（壳按 keyId 取钥，多钥共存安全）。
