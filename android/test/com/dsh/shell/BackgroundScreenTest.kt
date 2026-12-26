package com.dsh.shell


/** FR-CAP-4 JVM regression for BackgroundScreen (PRD 6.2 · D-10 runtime gate, M2b seam).
 *
 * Pure JVM decision core (gate / attemptBackgroundScreen / lastDisplayError state) plus
 * the M2b seam (display host / shell launcher / muter / clock are fakes — android.jar
 * stubs only satisfy the compile-time imports, nothing is called on them). Run with
 *   kotlinc -jvm-target 17 -cp <android.jar> -d out src/.../BackgroundScreen.kt src/.../CallRegistry.kt src/.../CapabilityFileTools.kt test/.../BackgroundScreenTest.kt
 *   java -cp out;<kotlin-stdlib> com.dsh.shell.BackgroundScreenTest
 *
 * Covers: API 31-33 always degrade with a reason (the M2a hard requirement); API 34+
 * without shell identity degrades; API 34+ WITH shell identity attempts creation and
 * surfaces the seam failure as lastDisplayError; a created display clears it; the launch
 * path is never blocked by a background-screen failure. M2b: the real seam creates the
 * display (untrusted flags), reuses it while alive, releases it after the idle timeout,
 * recreates a lost display, launches via am start --display, mutes launched apps
 * best-effort and unmutes on release.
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
        // The real seam touches the monotonic clock; keep it fake so the JVM run never
        // reaches an android.jar stub.
        BackgroundScreen.installForTest(testClock = FakeClock())

        // 1. API 31-33: the M2a hard requirement — degrade, never raise minSdk, keep going.
        for (sdk in intArrayOf(31, 32, 33)) {
            val g = BackgroundScreen.gate(sdk, shellIdentity = true)
            check("API " + sdk + " degrades even with shell identity", g is BackgroundScreen.Gate.Degraded) { g.toString() }
            val d = g as BackgroundScreen.Gate.Degraded
            check("API " + sdk + " reason mentions Android 14+", d.reason.contains("Android 14+")) { d.reason }
            val note = BackgroundScreen.attemptBackgroundScreen(null, sdk)
            check("API " + sdk + " attempt records lastDisplayError", !BackgroundScreen.lastDisplayError().isNullOrEmpty()) { BackgroundScreen.lastDisplayError().toString() }
            check("API " + sdk + " attempt returns a degradation note", note.startsWith(" (background screen unavailable")) { note }
        }

        // 2. API 34/35 without shell identity: degrade with the shell-identity reason.
        for (sdk in intArrayOf(34, 35)) {
            val g = BackgroundScreen.gate(sdk, shellIdentity = false)
            check("API " + sdk + " without shell identity degrades", g is BackgroundScreen.Gate.Degraded) { g.toString() }
            val d = g as BackgroundScreen.Gate.Degraded
            check("API " + sdk + " reason mentions shell identity", d.reason.contains("shell identity")) { d.reason }
            BackgroundScreen.attemptBackgroundScreen(null, sdk)
            check("API " + sdk + " lastDisplayError set", !BackgroundScreen.lastDisplayError().isNullOrEmpty()) { BackgroundScreen.lastDisplayError().toString() }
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

        // ---- M2b: real seam with fake hosts ----

        // 7. Available + real seam: create the display, note + live id, error cleared.
        BackgroundScreen.createDisplaySeam = BackgroundScreen.defaultCreateDisplaySeam
        BackgroundScreen.clearLastDisplayError()
        val host = FakeHost()
        val launcher = FakeLauncher()
        val muter = FakeMuter()
        val clock = FakeClock()
        BackgroundScreen.installForTest(host, launcher, muter, clock)
        BackgroundScreen.markShellChannelReady(true)
        BackgroundScreen.attemptBackgroundScreen(null, 34)
        check("M2b liveDisplayId is the created id", BackgroundScreen.liveDisplayId() == 7) { BackgroundScreen.liveDisplayId().toString() }
        check("M2b host.create called once", host.createCount == 1) { host.createCount.toString() }
        check("M2b untrusted tier flags used", host.lastFlags == 457) { host.lastFlags.toString() }
        check("M2b display name recorded", host.lastName == "DSH background screen") { host.lastName }

        // 8. Reuse: a live display is reused, not re-created.
        BackgroundScreen.attemptBackgroundScreen(null, 34)
        check("M2b live display reused", host.createCount == 1 && BackgroundScreen.liveDisplayId() == 7) { host.createCount.toString() + "/" + BackgroundScreen.liveDisplayId() }

        // 9. Idle release: after IDLE_MS the display is released and re-created on next use.
        check("M2b fresh display is not idle-released", !BackgroundScreen.releaseIfIdle(clock.now)) { "released too early" }
        clock.now += BackgroundScreen.IDLE_MS + 1
        BackgroundScreen.attemptBackgroundScreen(null, 34)
        check("M2b idle display released", host.releasedIds.contains(7)) { host.releasedIds.toString() }
        check("M2b idle display re-created", host.createCount == 2 && BackgroundScreen.liveDisplayId() == 8) { host.createCount.toString() + "/" + BackgroundScreen.liveDisplayId() }

        // 10. A display Android dropped is re-created.
        host.kill(8)
        BackgroundScreen.attemptBackgroundScreen(null, 34)
        check("M2b lost display re-created", host.createCount == 3 && BackgroundScreen.liveDisplayId() == 9) { host.createCount.toString() + "/" + BackgroundScreen.liveDisplayId() }

        // 11. Launch: am start --display through the shell channel.
        val launch = BackgroundScreen.launchOnBackground(9, "com.example/.Main")
        check("M2b launch Started", launch is BackgroundScreen.ShellLauncher.ShellLaunch.Started) { launch.toString() }
        check("M2b am start command recorded", launcher.commands.size == 1 && launcher.commands[0] == "am start --display 9 --user 0 com.example/.Main") { launcher.commands.toString() }

        // 12. Launch failure keeps the M2a discipline: typed reason, fallback on the caller.
        launcher.failWith("Activity class com.example.Main does not exist")
        val failedLaunch = BackgroundScreen.launchOnBackground(9, "com.example/.Main")
        check("M2b launch failure is typed", failedLaunch is BackgroundScreen.ShellLauncher.ShellLaunch.Failed) { failedLaunch.toString() }
        val reason = (failedLaunch as BackgroundScreen.ShellLauncher.ShellLaunch.Failed).reason
        check("M2b launch failure reason is the shell output", reason == "Activity class com.example.Main does not exist") { reason }
        check("M2b fallback records lastDisplayError", BackgroundScreen.noteLaunchFallback(reason) == reason && BackgroundScreen.lastDisplayError() == reason) { BackgroundScreen.lastDisplayError().toString() }

        // 13. Muting: launched apps are muted once, unmuted on release; failure degrades quietly.
        check("M2b launched app muted", BackgroundScreen.muteLaunched("com.example") == " (muted)") { "note" }
        check("M2b muter saw the package", muter.muted == listOf("com.example")) { muter.muted.toString() }
        check("M2b repeated mute is a no-op", BackgroundScreen.muteLaunched("com.example") == "") { "note" }
        muter.failMute = true
        check("M2b muter failure degrades quietly", BackgroundScreen.muteLaunched("com.other").startsWith(" (audio muting unavailable")) { "note" }
        check("M2b muter failure never throws", runCatching { BackgroundScreen.muteLaunched("com.third") }.isSuccess) { "threw" }

        // 14. Explicit release: display destroyed, mutes restored, slot cleared.
        BackgroundScreen.releaseBackgroundScreen()
        check("M2b release drops the live display", BackgroundScreen.liveDisplayId() == null) { BackgroundScreen.liveDisplayId().toString() }
        check("M2b release unmutes the apps", muter.unmuted.contains("com.example")) { muter.unmuted.toString() }
        check("M2b release destroyed the display", host.releasedIds.contains(9)) { host.releasedIds.toString() }

        // 15. Untrusted-tier diagnostics.
        check("M2b untrusted note names the missing permission", BackgroundScreen.untrustedNote(37) == "untrusted display: no ADD_TRUSTED_DISPLAY, SDK 37") { BackgroundScreen.untrustedNote(37) }

        // 16. The seam override stays honored (M2a contract unchanged).
        BackgroundScreen.createDisplaySeam = { _ -> BackgroundScreen.CreateResult.Created(99) }
        BackgroundScreen.attemptBackgroundScreen(null, 34)
        check("M2b seam override still wins", BackgroundScreen.lastDisplayError() == null) { BackgroundScreen.lastDisplayError().toString() }
        BackgroundScreen.createDisplaySeam = BackgroundScreen.defaultCreateDisplaySeam

        if (failures == 0) println("ALL PASS") else { println(failures.toString() + " FAILURES"); System.exit(1) }
    }

    private class FakeHost : BackgroundScreen.DisplayHost {
        var createCount = 0
        var lastName = ""
        var lastFlags = 0
        var nextId = 7
        private val alive = LinkedHashSet<Int>()
        val releasedIds = LinkedHashSet<Int>()

        override fun create(name: String, width: Int, height: Int, dpi: Int, flags: Int): BackgroundScreen.DisplayHandle? {
            createCount += 1
            lastName = name
            lastFlags = flags
            val id = nextId++
            alive += id
            return object : BackgroundScreen.DisplayHandle {
                override val displayId: Int = id
                override fun release() { releasedIds += id; alive -= id }
            }
        }

        override fun isAlive(displayId: Int): Boolean = displayId in alive

        fun kill(displayId: Int) { alive -= displayId }
    }

    private class FakeLauncher : BackgroundScreen.ShellLauncher {
        val commands = mutableListOf<String>()
        private var failure: String? = null

        override fun launchOnDisplay(displayId: Int, component: String): BackgroundScreen.ShellLauncher.ShellLaunch {
            commands += "am start --display " + displayId + " --user 0 " + component
            val fail = failure
            failure = null
            return if (fail == null) BackgroundScreen.ShellLauncher.ShellLaunch.Started
            else BackgroundScreen.ShellLauncher.ShellLaunch.Failed(fail)
        }

        fun failWith(reason: String) { failure = reason }
    }

    private class FakeMuter : BackgroundScreen.AudioMuter {
        val muted = mutableListOf<String>()
        val unmuted = mutableListOf<String>()
        var failMute = false

        override fun mute(pkg: String): Boolean {
            if (failMute) return false
            muted += pkg
            return true
        }

        override fun unmute(pkg: String) { unmuted += pkg }
    }

    private class FakeClock : BackgroundScreen.Clock {
        var now = 1_000_000L
        override fun elapsedMillis(): Long = now
    }

}