# T001 · libnode 产物线（关键路径第一块硬骨）

**问题**：Node ≥24.22.3 在安卓 bionic 上的预编译产物线怎么建？
**交付**：`engine/prebuilts/<abi>/`（libnode.so + headers + node 可执行 wrapper），CI 可复现构建。

## 方案

Node 官方不发安卓产物 → 自建。两条路线，**先 A 后 B**：

- **A. 源码交叉编译**：clone node v24.22.3+，`./configure --dest-os=android --dest-cpu=arm64 --without-samples ...`，用 Android NDK 的 clang 链出 `libnode.so` + headers。产物语义最干净，排错直接。
- **B. nodejs-mobile 移植线**：若 A 卡在某个补丁（历史上 bionic 的 pthread/OS 适配），改用社区移植线并锁 commit。

## 步骤

1. 构建机装 Node 24（构建自身用）、Android NDK r27+、Python 3.12。
2. clone node，pin `v24.22.3`（与台账硬约束一致）。
3. configure（arm64-v8a 首发）→ make -j → 取 `out/<abi>/libnode.so`、`include/node/*`。
4. **产物验证（hello-addon）**：写一个最小 N-API addon，链 libnode.so，`dlopen` 跑通 → 证明 headers 与 .so 同源。
5. 固化脚本 `engine/build-libnode.sh`（零人工步骤），CI 可复现。
6. x86_64（模拟器用）第二顺位；armeabi-v7a 视包体决定（默认不做）。

## 通过标准

- [ ] arm64-v8a libnode.so + headers 产出，hello-addon 跑通
- [ ] 构建脚本可复现（干净环境重跑一次）
- [ ] 产物入 `engine/prebuilts/`（gitignore，CI 取），README 记录来源 commit 与 NDK 版本

## 风险

- 原生崩溃最难排：hello-addon 是隔离变量的最小用例；失败先看 NDK 版本与 configure 输出，不要先动 dsh。
- 若 A 路线受阻 → B 路线，并在台账记一笔（影响升级链路时 libnode 与 dsh 的 ABI 关系）。
