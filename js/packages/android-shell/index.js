// @dsh-android/android-shell — the ctx.shell provider for the dsh-mobile
// combination tree (t35).
//
// Why this package exists (t32 triple root cause):
//   1. The combination tree has no ShellExecutor row — bash-local / pwsh-local
//      are desktop rows the bundle-mobile layer does not mount, so
//      permission-presets goes `pending (waiting for service: shell)` at boot.
//   2. Android has no bash: the only guaranteed POSIX shell is /system/bin/sh
//      (toybox ash). The dialect stays 'bash' (the seam's calling contract is
//      bash-shaped), but the executable is sh — bash-only syntax (arrays,
//      [[ ]], PROMPT_COMMAND) is NOT supported; commands must stay ash-safe.
//   3. permission-presets activation requires a sandboxed executor
//      (ctx.shell.sandboxMode !== undefined). Android has no Landlock/bwrap,
//      so no in-process kernel confinement exists. This executor declares
//      'danger-full-access' — the honest mode value for "does not confine" —
//      and the composed preset 'android-app-sandbox' (danger-full-access +
//      approval 'ask', added by payload patch 26-android-shell) records the
//      real boundary: the app sandbox plus an approval prompt per command.
//
// Rejected alternatives (rationale in docs/T35-android-shell-combination.md):
//   - Declaring 'workspace-write' to match a preset: a lie — nothing enforces
//     workspace-write on Android; the activation check would pass on a false claim.
//   - Patching the activation check to skip preset matching: hides the
//     misconfiguration instead of expressing the real posture as a preset.
//
// Mechanics: extends LocalBashExecutor (same deadline/cause classification,
// output caps, spill, kill escalation) and only swaps the program identity.
import z from '@deepseek-ai/schemastery'
import { LocalBashExecutor } from '@deepseek-ai/dsh-bash-local'

/** Executable every command spawns; overridable via row config for host tests. */
export const DEFAULT_EXECUTABLE = '/system/bin/sh'

export class AndroidShellExecutor extends LocalBashExecutor {
  // Flat schema mirroring LocalBashExecutor.Config (payload
  // dsh-bash-local lib/index.js:69) plus `executable`. schemastery has no
  // schema composition API, so the field set is copied deliberately; keep it in
  // sync if the base config changes.
  static Config = z.object({
    cwd: z.string().volatile(),
    timeoutMs: z.number().default(120_000).volatile(),
    maxTimeoutMs: z.number().default(600_000).volatile(),
    maxOutputBytes: z.number().default(64_000).volatile(),
    maxSpillBytes: z.number().default(64 * 1024 * 1024).volatile(),
    graceMs: z.number().default(3_000).volatile(),
    executable: z.string().default(DEFAULT_EXECUTABLE),
  })

  /** /system/bin/sh (toybox ash) is the only POSIX shell guaranteed on Android. */
  get program() {
    return { dialect: 'bash', executable: this.config.executable }
  }

  /**
   * Android has no Landlock/bwrap runner: no kernel-level confinement is
   * possible for an in-process executor. 'danger-full-access' is the honest
   * mode value; the compensating control is the composed preset's approval
   * policy ('ask' — every command prompts), not a sandbox claim.
   */
  get sandboxMode() {
    return 'danger-full-access'
  }
}

export default AndroidShellExecutor

/** Plugin row name for the profile patch layer. */
export const name = 'android-shell'
export const inject = ['subprocess']
