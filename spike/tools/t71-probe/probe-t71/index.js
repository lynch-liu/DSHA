// t71 载荷侧探针 B —— cordis 插件形态的诊断件（spike-only）。
//
// 为什么走插件而不是入口脚本：引擎组合运行时（app.current / hostCtx）只在 profile-boot 的
// boot 回调里存在，入口层拿不到；而 cordis 插件的 apply(ctx) 天然拿到纤维上下文，可以
// 沿 ctx[Context.root] 走到根上下文，读到 registry 里每一条插件纤维的真实状态。
//
// 要回答的三个互斥假设（t69/t70 的“REST /api/* 全 404 且 stdout 零行”只到这一层为止）：
//   H1 组合树里根本没有 typert-gateway / remote-access 行（补丁层没落到、bundle 被 skip）
//   H2 行在、纤维存在，但停在 PENDING（inject 的某个 service 无人实现 —— cordis 的静默路径：
//      fiber.js _refresh() 把 epoch 置 INACTIVE，不抛错、不写日志）
//   H3 行在、纤维激活时抛错（_reload() catch 只 ctx.logger.error，logger 不落 stdout）
// 本探针把三者一次性区分开：H1 看 registry 有没有该 runtime；H2 看 state=PENDING + 缺失
// service 名单；H3 看 state=FAILED + _error 栈。
//
// 输出：DSH_HOME/engine-probe.log 全文；同时把摘要行镜像到 stderr（安卓壳侧 t70 已把
// stdout/stderr tee 到 logcat tag DSH-ENGINE）。绝不抛错、绝不改动组合状态。
import { appendFileSync, existsSync, mkdirSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { Context } from "@deepseek-ai/cordis";

export const name = "probe-t71";
// 不声明任何依赖：无 inject 的纤维在组合树里最先可激活，尽量早于被观察对象。
export const inject = [];

const TAG = "probe-t71";
const STATES = ["PENDING", "LOADING", "ACTIVE", "FAILED", "DISPOSED", "UNLOADING"];
// 观察目标：连接层相关行（base 补丁里的 id + 载荷自建行），命中即全量打印细节。
const WATCH = [
  "@deepseek-ai/dsh-api-gateway",
  "@deepseek-ai/dsh-api-remote-access",
  "@deepseek-ai/dsh-typert-registry",
  "@deepseek-ai/dsh-typert-loader",
  "@deepseek-ai/dsh-host-webserver",
  "@deepseek-ai/dsh-http-proxy",
  "@deepseek-ai/dsh-host-apiproxy",
  "@deepseek-ai/dsh-sdk-jsonrpc-server",
  "@deepseek-ai/dsh-api-workspace-controller",
  "@deepseek-ai/dsh-api-session-controller",
  "@deepseek-ai/dsh-api-terminal-controller",
  "@deepseek-ai/dsh-api-settings-controller",
  "@deepseek-ai/dsh-api-job-controller",
  "@deepseek-ai/dsh-api-remotes",
  "@deepseek-ai/dsh-api-workspace-files",
  "@dsh-android/plugin-device",
  "@dsh-android/android-shell",
];
// 转储节拍（ms）：安卓冷启到组合就绪比主机慢一个量级，最后一档留到 45s 兜底。
const DUMP_AT = [2000, 8000, 20000, 45000];
const MAX_EVENT_LINES = 600;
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
  } catch { /* profileContext 未必可见，忽略 */ }
  if (!home) home = join(process.cwd(), "files", "dsh-home");
  const logPath = join(home, "engine-probe.log");
  let fileReady = false;
  try {
    mkdirSync(dirname(logPath), { recursive: true });
    fileReady = true;
  } catch (e) {
    process.stderr.write(`[${TAG}] cannot open log file: ${e && e.message}\n`);
  }
  const rel = () => `+${((Date.now() - t0) / 1000).toFixed(1)}s`;
  // 全量进文件；摘要级（短行）镜像 stderr，避免 logcat 被长栈刷爆。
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
  const rootFiber = root.fiber;

  write(`=== t71 probe boot (plugin) ===`, true);
  write(`home=${home} log=${logPath} fileReady=${fileReady}`);
  write(`pid=${process.pid} ppid=${process.ppid} platform=${process.platform} arch=${process.arch}` +
    ` node=${process.version} execPath=${process.execPath}`);
  write(`cwd=${process.cwd()} argv=${JSON.stringify(process.argv)}`);
  const envKeys = ["DSH_HOME", "DSH_BRIDGE_FD", "HOME", "TMPDIR", "TMP", "PATH", "NODE_OPTIONS",
    "ANDROID_ROOT", "ANDROID_DATA", "DSH_PORT", "DSH_MOBILE", "LANG", "SHELL"];
  write(`env=${JSON.stringify(envKeys.reduce((a, k) => (a[k] = process.env[k] ?? null, a), {}))}`);
  write(`probe-t71 module=${import.meta.url}`);
  safe(() => {
    const pc = ctx.get("profileContext");
    write(`profileContext=${JSON.stringify(pc)}`);
  }, "profileContext");

  // ---- 事件面：状态迁移全量记录（截断上限防爆） ----
  let eventLines = 0;
  const fiberLabel = (f) => `${describe(f).name}#${f && f.uid}`;
  safe(() => {
    root.on("internal/plugin", (fiber) => {
      if (eventLines++ > MAX_EVENT_LINES) return;
      const d = describe(fiber);
      write(`event plugin +${d.name} uid=${fiber.uid} inject=[${d.inject.join(",")}]`);
    });
    root.on("internal/status", (fiber, oldState) => {
      if (eventLines++ > MAX_EVENT_LINES) return;
      write(`event status ${fiberLabel(fiber)} ${STATES[oldState] ?? oldState} -> ${STATES[fiber.state] ?? fiber.state}` +
        (isWatched(fiber) ? "  <== WATCH" : ""));
    });
    root.on("internal/commit", (fiber) => {
      if (eventLines++ > MAX_EVENT_LINES) return;
      write(`event commit ${fiberLabel(fiber)}`);
    });
  }, "event subscribe");

  function isWatched(fiber) {
    const n = (fiber && fiber.runtime && fiber.runtime.name) || "";
    return WATCH.some((w) => n === w || n.startsWith(w));
  }

  function describe(fiber) {
    const runtime = fiber && fiber.runtime;
    const name = (runtime && runtime.name) || (fiber && fiber.name) || "(anonymous)";
    let inject = [];
    let missing = [];
    let provided = [];
    try {
      inject = Object.keys(fiber.inject || {});
      const store = fiber._store || {};
      missing = inject.filter((k) => !(k in store) || store[k] === undefined);
      provided = Object.keys(store);
    } catch { /* 私有面读不到就留空 */ }
    return { name, uid: fiber && fiber.uid, state: fiber && fiber.state, inject, missing, provided };
  }

  function errorOf(fiber) {
    const e = fiber && fiber._error;
    if (!e) return null;
    const stack = String((e && e.stack) || e).split("\n").slice(0, MAX_STACK_LINES).join(" | ");
    return { message: String((e && e.message) || e), name: e && e.name, cause: e && e.cause ? String(e.cause.message || e.cause) : null, stack };
  }

  function dump(reason) {
    safe(() => {
      const registry = root.registry;
      const runtimes = registry ? [...registry.values()] : [];
      write(`---- DUMP(${reason}) runtimes=${registry ? registry.size : "?"} eventLines=${eventLines}` +
        ` rootState=${STATES[rootFiber ? rootFiber.state : "?"]} ----`, true);
      const byState = {};
      const watched = [];
      const rows = [];
      for (const rt of runtimes) {
        const fibers = rt && rt.fibers ? [...rt.fibers] : [];
        for (const f of fibers) {
          const d = describe(f);
          const st = STATES[d.state] ?? String(d.state);
          byState[st] = (byState[st] || 0) + 1;
          const err = errorOf(f);
          const line = `${st.padEnd(9)} ${d.name}#${d.uid}` +
            (d.missing.length ? ` MISSING=[${d.missing.join(",")}]` : "") +
            (err ? ` ERROR=${err.name}: ${err.message}` : "");
          rows.push(line);
          if (isWatched(f) || d.missing.length || err) watched.push(line + (err ? `\n    stack=${err.stack}\n    inject=[${d.inject.join(",")}] provides=[${d.provided.join(",")}]` : ` inject=[${d.inject.join(",")}] provides=[${d.provided.join(",")}]`));
        }
      }
      // 摘要进 stderr（logcat 可见），明细只进文件
      write(`states=${JSON.stringify(byState)}`, true);
      rows.forEach((line) => write(`fiber ${line}`));
      write(`-- notable (${watched.length}) --`);
      watched.forEach((line) => write(`  ${line}`));
      // H1 判据：WATCH 名单里谁压根没进 registry
      const presentNames = runtimes.map((rt) => (rt && rt.name) || "");
      const absent = WATCH.filter((w) => !presentNames.some((n) => n === w || n.startsWith(w)));
      write(`absent-from-registry=${JSON.stringify(absent)}`, true);
      // 根上下文提供的服务名（判断 webServer / apiGateway 之类是否已落地）
      safe(() => {
        const store = (rootFiber && rootFiber._store) || {};
        write(`root provides=[${Object.keys(store).join(",")}]`);
      }, "root store");
      // 引擎自己可能写盘的日志（logger 出口 / startup-*.log）：列目录 + 尾部内联
      safe(() => {
        const logsDir = join(home, "logs");
        if (!existsSync(logsDir)) {
          write(`logs dir absent: ${logsDir}`);
        } else {
          const files = readdirSync(logsDir).map((n) => join(logsDir, n))
            .filter((p) => { try { return statSync(p).isFile(); } catch { return false; } })
            .sort((a, b) => statSync(b).mtimeMs - statSync(a).mtimeMs);
          write(`logs dir files=${files.length} newest=${files.slice(0, 6).map((p) => `${p.split(/[\\/]/).pop()}(${statSync(p).size}B)`).join(", ")}`);
          for (const p of files.slice(0, 3)) {
            const raw = readFileSync(p, "utf8");
            const tail = raw.length > 6000 ? raw.slice(-6000) : raw;
            write(`tail ${p} (${raw.length}B) >>>`);
            tail.split("\n").slice(-60).forEach((l) => write(`  | ${l}`));
            write(`<<< end ${p}`);
          }
        }
      }, "logs dir");
    }, "dump");
  }

  // 首帧立即一次（记录激活起点），随后按节拍；全部 unref 让探针不拖住退出。
  write(`probe installed; dumps at ${DUMP_AT.join(",")}ms`, true);
  setTimeout(() => dump("t+2s"), DUMP_AT[0]).unref?.();
  DUMP_AT.slice(1).forEach((ms) => setTimeout(() => dump(`t+${ms / 1000}s`), ms).unref?.());
  dump("inline");
}
