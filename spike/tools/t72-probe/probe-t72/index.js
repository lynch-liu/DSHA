// t72 probe B —— api-gateway / remote-access 的 import + activate 显式 try/catch 探针（spike-only）。
//
// t71 已证：GET /api/* 404 是冒烟口径错误（/api 为 POST-only RPC 通道），插件纤维全部 ACTIVE。
// 本探针按 t70 派工口径补上「激活链可见」的一面：把被观察包的模块导入与激活结果用
// try/catch 包住，任何异常都落 $DSH_HOME/engine-probe-t72.log + stderr 镜像。
//
// 三层观测：
//   L1 import  —— 动态 import 两个包（缓存命中即证明模块图可解析），异常即模块导入错误。
//   L2 activate —— 订阅 internal/status，任何纤维 FAILED 迁移带 _error 栈全量落盘。
//   L3 service —— DUMP 节拍对 ctx.get(typertGateway|remoteAccess|webServer|connection) 各做
//                 try/catch，证明服务实例可取（构造函数 + inject 回调已完整跑完）。
//
// 绝不抛错、绝不改组合状态；home 层 cordis.patch.yml 注入（spike 域，不动 bundle/profile 层）。
import { appendFileSync, mkdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { Context } from "@deepseek-ai/cordis";

export const name = "probe-t72";
export const inject = [];

const TAG = "probe-t72";
const DUMP_AT = [2000, 8000, 20000];
const MAX_STACK_LINES = 12;

function nowMs() {
  return new Date().toISOString();
}

export function apply(ctx) {
  const t0 = Date.now();
  let home = process.env.DSH_HOME || "";
  try {
    const pc = ctx.get("profileContext");
    if (!home && pc && pc.home) home = pc.home;
  } catch { /* profileContext 未必可见 */ }
  if (!home) home = join(process.cwd(), "files", "dsh-home");
  const logPath = join(home, "engine-probe-t72.log");
  let fileReady = false;
  try {
    mkdirSync(dirname(logPath), { recursive: true });
    fileReady = true;
  } catch (e) {
    process.stderr.write(`[${TAG}] cannot open log file: ${e && e.message}\n`);
  }
  const rel = () => `+${((Date.now() - t0) / 1000).toFixed(1)}s`;
  const write = (line, mirror = false) => {
    const text = `[${TAG} ${nowMs()} ${rel()}] ${line}`;
    if (mirror) process.stderr.write(`${text}\n`);
    if (fileReady) {
      try {
        appendFileSync(logPath, `${text}\n`);
      } catch { /* 落盘失败不能再影响引擎 */ }
    } else if (!mirror) {
      process.stderr.write(`${text}\n`);
    }
  };
  const safe = (fn, label) => {
    try {
      fn();
    } catch (e) {
      write(`probe ${label} failed: ${e && (e.stack || e.message) || e}`, true);
    }
  };

  const root = ctx[Context.root] || ctx;

  write(`=== t72 probe B boot (plugin) ===`, true);
  write(`home=${home} log=${logPath} fileReady=${fileReady}`);
  write(`pid=${process.pid} node=${process.version}`);

  // ---- L1: import 层 try/catch ----
  const TARGETS = [
    "@deepseek-ai/dsh-api-gateway",
    "@deepseek-ai/dsh-api-remote-access",
  ];
  for (const pkg of TARGETS) {
    safe(async () => {
      const mod = await import(pkg);
      const def = mod.default;
      write(`import OK ${pkg} -> ${mod && mod.url ? String(mod.url) : "(no url)"} default=${def && def.name}`);
    }, `import ${pkg}`);
  }

  // ---- L2: activate 层 —— FAILED 迁移带 _error 栈 ----
  safe(() => {
    root.on("internal/status", (fiber, oldState) => {
      if (fiber && fiber.state === 4 /* FAILED */) {
        const e = fiber._error;
        const stack = String((e && e.stack) || e).split("\n").slice(0, MAX_STACK_LINES).join(" | ");
        write(`status FAILED ${fiber.runtime && fiber.runtime.name}#${fiber.uid} old=${oldState} err=${e && e.message} stack=${stack}`, true);
      }
    });
  }, "status subscribe");

  // ---- L3: service 取回层 try/catch ----
  const dump = (reason) => {
    safe(() => {
      for (const svc of ["typertGateway", "remoteAccess", "webServer", "connection"]) {
        try {
          const s = ctx.get(svc);
          write(`service ${svc}=${s === undefined ? "ABSENT" : "present(" + (s && s.constructor && s.constructor.name) + ")"}`);
        } catch (e) {
          write(`service ${svc} get failed: ${e && (e.stack || e.message) || e}`, true);
        }
      }
      write(`---- DUMP(${reason}) ----`);
    }, "dump");
  };
  for (const ms of DUMP_AT) {
    setTimeout(() => dump(`t+${ms}ms`), ms);
  }
}