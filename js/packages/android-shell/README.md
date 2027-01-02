# @dsh-android/android-shell

`ctx.shell` provider for the dsh-mobile combination tree (t35). Runs commands
through `/system/bin/sh` (toybox ash) over the `ctx.subprocess` seam, and declares
the honest Android sandbox posture so `permission-presets` composes at boot.

Engine manifest: declares `dsh 0.4.0-rc.1`; the host contract tests were re-run
against the rc.1 engine tree on 2026-12-30 (5/5 pass). The rc.4 manifest entry
previously caused the 0.4 engine gate to disable this provider, leaving
`permission-presets` pending and session permission settings unavailable.

## Why

t32 registered permission-presets as structurally pending with a triple root cause:
no `ShellExecutor` row in the combination tree, no bash on Android, and an activation
check that requires a sandboxed executor while Android has no Landlock/bwrap. This
package closes the first two causes and expresses the third honestly:

- **executor**: extends `LocalBashExecutor` (identical deadline, cause classification,
  output caps, spill files, kill escalation) with `program = { dialect: 'bash',
  executable: '/system/bin/sh' }`. Ash-safe commands only — bash-only syntax is not
  supported (see docs/T35-android-shell-combination.md §方言).
- **sandbox posture**: `sandboxMode = 'danger-full-access'` — the truthful mode value
  for "does not confine" on a platform without a kernel runner. The compensating
  control is the composed preset `android-app-sandbox` (`danger-full-access` +
  approval `ask`, added to the preset table by the profile patch layer's
  id-addressed merge into the existing `permission` row): every command prompts
  for approval.

Declaring `workspace-write` would match a preset but claim kernel enforcement that
does not exist; patching the activation check to skip preset matching would hide the
misconfiguration instead of recording the real posture. Both rejected — rationale in
the design doc.

## Mounting

Profile patch layer (`files/dsh-home/profiles/dsh-mobile/cordis.patch.yml`) — an
id-less `insert` patch appends a new top-level row to the composed tree (the same
mechanism t33 used for `android-device`):

```yaml
- insert:
  - id: android-shell
    name: '@dsh-android/android-shell'
```

`android/build.ps1` copies this package into the payload
(`node_modules/@dsh-android/android-shell`), next to the plugin-device copy.

## Host tests

```powershell
# junction so bare @deepseek-ai/* imports resolve to the payload staging tree
New-Item -ItemType Junction -Path repo\js\packages\android-shell\node_modules -Target <payload-staging>\node_modules
node --test repo\js\packages\android-shell\tests\android-shell.spec.mjs
Remove-Item repo\js\packages\android-shell\node_modules
```

The double-based tests cover program/sandbox posture, `resolve()` defaulting and
caps, and argv construction through a fake `ctx.subprocess`. Real spawn behavior on
device is covered by the t35 device smoke, not here.
