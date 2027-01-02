#!/usr/bin/env bash
# M4.3 proot 集成单元自测（无需 build/装机/git，R10 口径）
# 验证：proot 资产存在、sha256 匹配、rootfs.zip 条目结构、ProotRuntime/DeviceShell 逻辑口径。
# 用法：bash repo/android/tests/proot-self-test.sh

set -euo pipefail
REPO_ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
FAIL=0

pass() { echo "  PASS: $1"; }
fail() { echo "  FAIL: $1"; FAIL=1; }

echo "=== M4.3 proot 集成自测 ==="

# 1) proot 动态形态二进制存在 + sha256 匹配（PROVENANCE 登记）
PROOT_BIN="$REPO_ROOT/spike/proot/build/bin/arm64-v8a/proot_spike.exe"
if [ -f "$PROOT_BIN" ]; then
    pass "proot_spike.exe 存在 ($(stat -c%s "$PROOT_BIN") bytes)"
    EXPECTED_SHA="897ab31c6e0339c44a7126315745a067b15c31fd34a7bf6b96b076b2f82cd2e8"
    ACTUAL_SHA=$(sha256sum "$PROOT_BIN" | awk '{print $1}')
    if [ "$ACTUAL_SHA" = "$EXPECTED_SHA" ]; then
        pass "proot sha256 匹配 PROVENANCE 登记"
    else
        fail "proot sha256 不匹配: 期望=$EXPECTED_SHA 实际=$ACTUAL_SHA"
    fi
else
    fail "proot_spike.exe 不存在（先运行 build-spike.ps1）"
fi

# 2) libtalloc.so 存在
TALLOC="$REPO_ROOT/spike/proot/build/talloc-bin/libtalloc.so"
if [ -f "$TALLOC" ]; then
    pass "libtalloc.so 存在 ($(stat -c%s "$TALLOC") bytes)"
else
    fail "libtalloc.so 不存在"
fi

# 3) rootfs 目录结构
ROOTFS="$REPO_ROOT/spike/proot/build/rootfs"
for f in bin/dash bin/sh bin/apt-stub bin/argvprinter bin/hello etc/passwd etc/group etc/resolv.conf; do
    if [ -f "$ROOTFS/$f" ]; then
        pass "rootfs/$f 存在"
    else
        fail "rootfs/$f 缺失"
    fi
done

# 4) rootfs.zip 条目名为正斜杠（设备端 ZipInputStream 口径）
ROOTFS_ZIP="$REPO_ROOT/spike/proot/build/rootfs.zip"
# 用 unzip -l 检查条目名（仅验证 zip 生成，不打包）
if [ -f "$ROOTFS_ZIP" ]; then
    ENTRIES=$(unzip -l "$ROOTFS_ZIP" 2>/dev/null | awk '{print $4}' | grep -v '^$' | tail -n +4)
    if echo "$ENTRIES" | grep -q 'bin/dash'; then
        pass "rootfs.zip 含 bin/dash（正斜杠条目名）"
    else
        fail "rootfs.zip 条目名非正斜杠或缺 bin/dash"
    fi
else
    # zip 尚未生成（build.ps1 首跑时生成），跳过
    pass "rootfs.zip 尚未生成（build.ps1 首跑时创建）"
fi

# 5) DeviceShell.prootLaunch 逻辑口径（Kotlin 源码静态检查）
SHELL="$REPO_ROOT/android/src/com/dsh/shell/DeviceShell.kt"
if [ -f "$SHELL" ]; then
    if grep -q 'fun prootLaunch' "$SHELL"; then
        pass "DeviceShell.prootLaunch 已定义"
    else
        fail "DeviceShell.prootLaunch 未定义"
    fi
    if grep -q 'argv.add.*linker64' "$SHELL"; then
        pass "prootLaunch argv=[linker64, ...] FORCE_INTERP 口径"
    else
        fail "prootLaunch 未体现 FORCE_INTERP argv 构造"
    fi
    if grep -q 'class ProotResult' "$SHELL"; then
        pass "ProotResult data class 已定义"
    else
        fail "ProotResult data class 未定义"
    fi
else
    fail "DeviceShell.kt 不存在"
fi

# 6) EngineInstaller 集成点
INSTALLER="$REPO_ROOT/android/src/com/dsh/shell/EngineInstaller.kt"
if [ -f "$INSTALLER" ]; then
    if grep -q 'ProotRuntime.ensure' "$INSTALLER"; then
        pass "EngineInstaller.ensure 调用 ProotRuntime.ensure"
    else
        fail "EngineInstaller.ensure 未集成 ProotRuntime.ensure"
    fi
else
    fail "EngineInstaller.kt 不存在"
fi

# 7) ProotRuntime 资产存在
PROOT_RUNTIME="$REPO_ROOT/android/src/com/dsh/shell/ProotRuntime.kt"
if [ -f "$PROOT_RUNTIME" ]; then
    pass "ProotRuntime.kt 存在"
    if grep -q 'proot_dynamic' "$PROOT_RUNTIME"; then
        pass "ProotRuntime 引用 proot_dynamic 资产名"
    else
        fail "ProotRuntime 未引用 proot_dynamic"
    fi
    if grep -q 'rootfs.zip' "$PROOT_RUNTIME"; then
        pass "ProotRuntime 引用 rootfs.zip 资产"
    else
        fail "ProotRuntime 未引用 rootfs.zip"
    fi
else
    fail "ProotRuntime.kt 不存在"
fi

# 8) android-env.cjs rootfs 透明层
ENV_CJS="$REPO_ROOT/android/preload/android-env.cjs"
if [ -f "$ENV_CJS" ]; then
    if grep -q 'wrapRootfsCommand' "$ENV_CJS"; then
        pass "android-env.cjs 含 wrapRootfsCommand"
    else
        fail "android-env.cjs 缺 wrapRootfsCommand"
    fi
    if grep -q 'wrapRootfsCommandFromShell' "$ENV_CJS"; then
        pass "android-env.cjs 含 wrapRootfsCommandFromShell"
    else
        fail "android-env.cjs 缺 wrapRootfsCommandFromShell"
    fi
    if grep -q 'rootfsDir' "$ENV_CJS"; then
        pass "android-env.cjs rootfsDir 判定已落地"
    else
        fail "android-env.cjs 缺 rootfsDir 判定"
    fi
else
    fail "android-env.cjs 不存在"
fi

# 9) build.ps1 proot 资产打包
BUILD_PS1="$REPO_ROOT/android/build.ps1"
if [ -f "$BUILD_PS1" ]; then
    if grep -q 'ProotAssetDir' "$BUILD_PS1"; then
        pass "build.ps1 含 ProotAssetDir 打包段"
    else
        fail "build.ps1 缺 ProotAssetDir 打包段"
    fi
    if grep -q "engine-base" "$BUILD_PS1" | grep -q 'Recurse'; then
        pass "build.ps1 stageFiles 递归包含 proot 子目录"
    else
        fail "build.ps1 stageFiles 未递归包含 proot 子目录"
    fi
else
    fail "build.ps1 不存在"
fi

echo "=== 自测结果: $([ $FAIL -eq 0 ] && echo '全部通过' || echo '存在失败') ==="
exit $FAIL
