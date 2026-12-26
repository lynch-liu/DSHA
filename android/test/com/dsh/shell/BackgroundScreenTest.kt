package com.dsh.shell


/** FR-CAP-4 JVM regression for BackgroundScreen (PRD 6.2 · D-10 runtime gate).
 *
 * Pure JVM decision core (gate / attemptBackgroundScreen / lastDisplayError state);
 * android.jar stubs only satisfy the compile-time Context/Build imports, nothing is
 * called on them. Run with
 *   kotlinc -cp <android.jar> -d out src/com/dsh/shell/BackgroundScreen.kt test/com/dsh/shell/BackgroundScreenTest.kt
 *   java -cp out com.dsh.shell.BackgroundScreenTest
 *
 * Covers: API 31–33 always degrade with a reason (the M2a hard requirement); API 34+
 * without shell identity degrades; API 34+ WITH shell identity attempts creation and
 * surfaces the seam failure as lastDisplayError; a created display clears it; the
 * launch path is never blocked by a background-screen failure.
 */
object BackgroundScreenTest {
    private var failures = 0

    private fun check(name: String, condition: Boolean, detail: () -> String = { "" }) {
        if (condition) println("PASS " + name)
        else { failures += 1; println("FAIL " + name + " :: " + detail()) }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        BackgroundScreen.clearLastDisplayError()

        // 1. API 31–33: the M2a hard requirement — degrade, never raise minSdk, keep going.
        for (sdk in intArrayOf(31, 32, 33)) {
            val g = BackgroundScreen.gate(sdk, shellIdentity = true)
            check("API $sdk degrades even with shell identity", g is BackgroundScreen.Gate.Degraded) { g.toString() }
            val d = g as BackgroundScreen.Gate.Degraded
            check("API $sdk reason mentions Android 14+", d.reason.contains("Android 14+")) { d.reason }
            val note = BackgroundScreen.attemptBackgroundScreen(null, sdk)
            check("API $sdk attempt records lastDisplayError", !BackgroundScreen.lastDisplayError().isNullOrEmpty()) { BackgroundScreen.lastDisplayError().toString() }
            check("API $sdk attempt returns a degradation note", note.startsWith(" (background screen unavailable")) { note }
        }

        // 2. API 34/35 without shell identity: degrade with the shell-identity reason.
        for (sdk in intArrayOf(34, 35, 37)) {
            val g = BackgroundScreen.gate(sdk, shellIdentity = false)
            check("API $sdk without shell identity degrades", g is BackgroundScreen.Gate.Degraded) { g.toString() }
            val d = g as BackgroundScreen.Gate.Degraded
            check("API $sdk reason mentions shell identity", d.reason.contains("shell identity")) { d.reason }
            BackgroundScreen.attemptBackgroundScreen(null, sdk)
            check("API $sdk lastDisplayError set", !BackgroundScreen.lastDisplayError().isNullOrEmpty()) { BackgroundScreen.lastDisplayError().toString() }
        }

        // 3. API 34+ WITH shell identity: gate opens, the M2b seam is attempted.
        BackgroundScreen.markShellChannelReady(true)
        check("shell identity present after channel ready", BackgroundScreen.shellIdentityPresent())
        val available = BackgroundScreen.gate(34, shellIdentity = true)
        check("API 34 with shell identity is Available", available is BackgroundScreen.Gate.Available) { available.toString() }
        val note = BackgroundScreen.attemptBackgroundScreen(null, 34)
        check("seam failure degrades and records lastDisplayError",
            note.startsWith(" (background screen unavailable") && !BackgroundScreen.lastDisplayError().isNullOrEmpty()) { note + " / " + BackgroundScreen.lastDisplayError() }

        // 4. A created display clears the error and reports the display id.
        BackgroundScreen.createDisplaySeam = { _ -> BackgroundScreen.CreateResult.Created(42) }
        BackgroundScreen.attemptBackgroundScreen(null, 34)
        check("created display clears lastDisplayError", BackgroundScreen.lastDisplayError() == null) { BackgroundScreen.lastDisplayError().toString() }
        val liveNote = BackgroundScreen.attemptBackgroundScreen(null, 34)
        check("live display reports its id", liveNote == " on background display 42") { liveNote }

        // 5. Degradation never blocks the caller: attemptBackgroundScreen returns normally.
        BackgroundScreen.createDisplaySeam = { _ -> BackgroundScreen.CreateResult.Failed("boom") }
        BackgroundScreen.markShellChannelReady(false)
        val neverBlocked = runCatching { BackgroundScreen.attemptBackgroundScreen(null, 33) }
        check("degradation path never throws", neverBlocked.isSuccess) { neverBlocked.exceptionOrNull()?.toString() ?: "ok" }

        // 6. Outcome carries lastDisplayError end-to-end (CapabilityFileTools is pure JVM).
        val degraded = CapabilityFileTools.Outcome.ok("launched com.example", "needs Android 14+")
        check("Outcome.ok carries lastDisplayError", degraded.lastDisplayError == "needs Android 14+") { degraded.toString() }
        val plain = CapabilityFileTools.Outcome.ok("launched com.example")
        check("Outcome.ok without display error stays null", plain.lastDisplayError == null) { plain.toString() }
        val failed = CapabilityFileTools.Outcome.err("launch_failed", "denied", "needs Android 14+")
        check("Outcome.err carries lastDisplayError", failed.lastDisplayError == "needs Android 14+" && !failed.ok) { failed.toString() }

        if (failures == 0) println("ALL PASS") else { println(failures.toString() + " FAILURES"); System.exit(1) }
    }

}
