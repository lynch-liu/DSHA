#!/usr/bin/env node
// t71 探针 A/B —— 载荷入口替身（由 spike/tools/t71-probe/inject-probe.ps1 写入，
// 原文件备份为 bin/dsh.mjs.orig-t71；-Revert 还原）。
//
// 相对原入口只做三件事，不改变启动语义：
//   1) 落一份 engine-probe.log（引擎 stdout/stderr 之外第二通道，供 adb pull）；
//   2) 捕获 runCli() 的 reject 与进程级 uncaught/unhandled，写文件 + stderr；
//      原口径（bin-BZbjGkn1.js:220）只对 StartupError 出声，其它异常要么原样抛
//      （runtime 侧输出为纯 ASCII 消息，避免任何 console 端二次编码干扰判读）。
//      要么被 cordis 内部吞掉，t70 实测每 boot 只有 3 行 —— 这里把吞掉的部分接住；
//   3) 保留 `ARGV ...` 行（t70 基线以此判定 tee 生效）。
// 探针 C（组合态/纤维状态）不在这里，而在 @dsh-android/probe-t71 插件里：入口层拿不到 hostCtx。
import { appendFileSync, mkdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { runCli } from "../node_modules/@deepseek-ai/dsh/lib/bin.js";

const HOME = process.env.DSH_HOME || join(process.cwd(), "files", "dsh-home");
const LOG = join(HOME, "engine-probe.log");
const t0 = Date.now();

function emit(line) {
  const text = `[probe-entry ${new Date().toISOString()} +${((Date.now() - t0) / 1000).toFixed(1)}s] ${line}`;
  try { process.stderr.write(`${text}\n`); } catch { }
  try {
    mkdirSync(dirname(LOG), { recursive: true });
    appendFileSync(LOG, `${text}\n`);
  } catch { /* 落盘失败不影响引擎 */ }
}

function show(e) {
  if (!e) return String(e);
  if (typeof e === "object") {
    try {
      return [e.name, e.message, e.code, e.stack && e.stack.split("\n").slice(0, 14).join(" | ")]
        .filter(Boolean).join(": ");
    } catch { return JSON.stringify(e); }
  }
  return String(e);
}

// 诊断构建口径：记录但不终止进程（真机上进程由壳层持有，退出即丢失现场）。
process.on("uncaughtException", (e) => emit(`uncaughtException ${show(e)}`));
process.on("unhandledRejection", (e) => emit(`unhandledRejection ${show(e)}`));

console.error("ARGV " + JSON.stringify(process.argv));
emit(`boot cwd=${process.cwd()} home=${HOME} platform=${process.platform} arch=${process.arch}` +
  ` node=${process.version} execPath=${process.execPath} pid=${process.pid}`);

// 与 t29 原入口一致：bin.js 的 import.meta.main 在被 import 时为 false，必须显式调 runCli。
let outcome;
try {
  outcome = await runCli();
  emit(`runCli resolved (main CLI promise settled) exitCode=${process.exitCode} ${show(outcome)}`);
} catch (error) {
  emit(`runCli REJECTED ${show(error)}`);
  try {
    appendFileSync(LOG, `${error && error.stack ? error.stack : String(error)}\n`);
  } catch { }
  process.exitCode = 1;
}
