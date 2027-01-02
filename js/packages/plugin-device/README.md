# @dsh-android/plugin-device

The dsh side of the DSHA capability channel: it opens the socketpair end named by `DSH_BRIDGE_FD` (the JNI socketpair the Kotlin `CapabilityHub` hands the engine process) and registers the app's device tools as dsh tools, with risk-based approval.

- `capability/list` (newline JSON-RPC 2.0 over the fd) → every `ToolDescriptor` from the app is registered as a dsh tool; the set is replaced wholesale on `capability/changed`.
- `capability/invoke` results map to dsh tool content; images go through the attachment store when the current model accepts image input.
- `read` tools run directly; `write` / `sensitive` / `dangerous` return an `ask` decision from the `tools/pre-execute` waterfall. `dangerous` always asks, even under full access (`SECURITY.md`).
- Without `DSH_BRIDGE_FD` the plugin logs once and registers nothing — a desktop-only profile never pays for the bridge.

## dsh 0.4.0-rc.1 adaptation status

Ported from DSH-Android `js/packages/plugin-device` (dsh 0.2.2-rc.5). Originally verified against the 0.3 contracts; the rc.1 engine tree was re-checked on 2026-12-30 (`tools.register`/`get`, `tools/pre-execute`, `saveImage`, `resolveModelInfo` still present) and the manifest now declares `0.4.0-rc.1`. Table rows below describe the original port:

| Upstream surface | 0.3 status | Port action |
|---|---|---|
| `ToolDefinition.output` `{schema, render}` | unchanged | none |
| `ToolRegistry.register()` disposer, `ctx.tools.get()` collision check | unchanged | none |
| `tools/pre-execute` waterfall `(exec, next)` | unchanged | none |
| `ToolExecutionInput.parent` token → `ToolCallParent {token, host}` (PRD §4.4-B) | changed | JS side never reads `exec.parent`; the Kotlin `CapabilityHub` carries the adaptation |
| `llm.resolveModelInfo` / `attachments.saveImage` shapes | build-dependent | probed defensively; a missing service degrades results to text, never crashes |

## Loader row

The `dsh-mobile` profile patch layer inserts this plugin (T101 owns the row; the shape):

```yaml
- insert:
    - id: android-device
      name: '@dsh-android/plugin-device'
```

`EngineManager` sets `DSH_BRIDGE_FD` to one end of a socketpair before spawning the engine process; the Kotlin side keeps the other end. The fd is process-local — never serialized into config or logs.

## Tests

`repo/js/test/capability-list.snapshot.test.mjs` (run with the workspace Node):

```
node --test repo/js/test/capability-list.snapshot.test.mjs
```

Covers: manifest registration, the committed `snapshots/capability-list.snapshot.json` drift guard (tampering the snapshot fails the test — verified by mutation), one `capability/invoke` round trip, the pre-execute risk waterfall, and the no-fd no-op. The app side is a fake CapabilityHub over a real socket; real device round trips land with the device2 work (after t27 + t29).

## 14-tool manifest

`capability-manifest.json` pins the proposed T104 acceptance list; `repo/docs/T104-tools-14.md` derives it and records what it is not (the PermissionCatalog's 14 permissions and the full 62-tool `capability/list` catalog are different口径).
