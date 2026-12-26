package com.dsh.shell

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** FR-CAP-3 JVM regression for CallRegistry (ENGINE-CONTRACT §3.1).
 *
 * Pure JVM (no Android): run with
 *   kotlinc -d out src/com/dsh/shell/CallRegistry.kt src/com/dsh/shell/CapabilityFileTools.kt test/com/dsh/shell/CallRegistryTest.kt
 *   java -cp out com.dsh.shell.CallRegistryTest
 *
 * Covers: successful call; deadline expiry (app answers first, rule 2); cancel by callId
 * (rule 4); unknown callId no-op; cancelSession (rule 5); cancelAll (engine loss); supersede;
 * and the acting re-check that blocks a stale side effect after cancel (rule 3).
 */
object CallRegistryTest {
    private var failures = 0

    private fun check(name: String, condition: Boolean, detail: () -> String = { "" }) {
        if (condition) println("PASS " + name)
        else { failures += 1; println("FAIL " + name + " :: " + detail()) }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        // 1. happy path: the call completes inside the budget and hands back its outcome.
        val ok = AtomicInteger()
        val registry = CallRegistry()
        val job = registry.begin("s1", "c1", "file_read", 30_000L) { call ->
            call.ensureActive()
            ok.incrementAndGet()
            CapabilityFileTools.Outcome.ok("read ok")
        }
        check("happy-path await", job.await(registry.budgetOf(30_000L)))
        check("happy-path outcome", job.outcome()?.text == "read ok") { job.outcome()?.text.toString() }
        check("happy-path side effect ran once", ok.get() == 1) { "got " + ok.get() }

        // 2. deadline expiry (rule 2): the app answers first; the worker is cancelled at its
        //    next acting re-check so no stale side effect fires.
        val slow = AtomicInteger()
        val slowJob = registry.begin("s2", "c2", "screen_tap", 1_000L) { call ->
            Thread.sleep(2_000)
            call.ensureActive()
            slow.incrementAndGet()
            CapabilityFileTools.Outcome.ok("tapped")
        }
        val budget = registry.budgetOf(1_000L)
        check("deadline budget = timeoutMs - 5s floored", budget == 500L) { "budget=" + budget }
        check("deadline await expired", !slowJob.await(budget))
        slowJob.cancel("deadline expired") // the hub cancels on expiry too
        Thread.sleep(400) // let the worker reach its re-check and die
        check("stale side effect after deadline did not fire", slow.get() == 0) { "got " + slow.get() }
        check("expired job outcome is cancelled", (slowJob.outcome()?.code == "cancelled")) { slowJob.outcome()?.code.toString() }

        // 3. cancel by callId without session (rule 4): keys end with NUL + callId.
        val tap = AtomicInteger()
        val tapJob = registry.begin("s3", "c3", "screen_tap", 60_000L) { call ->
            Thread.sleep(300) // stay in flight so the cancel lands on a live job
            call.ensureActive()
            tap.incrementAndGet()
            CapabilityFileTools.Outcome.ok("tapped")
        }
        val cancelled = registry.cancel("c3", null)
        check("cancel by callId targets the job", cancelled.size == 1) { "got " + cancelled.size }
        check("cancelled job answers quickly", tapJob.await(1_000))
        check("cancelled job outcome is cancelled", (tapJob.outcome()?.code == "cancelled")) { tapJob.outcome()?.code.toString() }
        Thread.sleep(100)
        check("stale tap after cancel did not fire", tap.get() == 0) { "got " + tap.get() }

        // 4. cancel unknown callId = no-op (rule 4).
        check("cancel unknown callId is a no-op", registry.cancel("nope", null).isEmpty())

        // 5. cancelSession (rule 5).
        val a = AtomicInteger()
        val b = AtomicInteger()
        val jobA = registry.begin("sessA", "a1", "file_read", 30_000L) { call ->
            Thread.sleep(300); call.ensureActive(); a.incrementAndGet(); CapabilityFileTools.Outcome.ok("a") }
        val jobB = registry.begin("sessB", "b1", "file_read", 30_000L) { call ->
            Thread.sleep(300); call.ensureActive(); b.incrementAndGet(); CapabilityFileTools.Outcome.ok("b") }
        val nSession = registry.cancelSession("sessA")
        check("cancelSession cancels only that session", nSession.size == 1) { "got " + nSession.size }
        jobA.await(1_000)
        check("session A job cancelled", (jobA.outcome()?.code == "cancelled")) { jobA.outcome()?.code.toString() }
        check("session B job still live", jobB.await(registry.budgetOf(30_000L)) && b.get() == 1) { "b=" + b.get() }

        // 6. cancelAll = engine loss (rule 5).
        val x = AtomicInteger()
        val jobX = registry.begin("s6", "x1", "file_write", 30_000L) { call ->
            Thread.sleep(1_500)
            call.ensureActive()
            x.incrementAndGet()
            CapabilityFileTools.Outcome.ok("wrote") }
        val nAll = registry.cancelAll("engine stopped")
        check("cancelAll cancels every in-flight job", nAll.size == 1) { "got " + nAll.size }
        Thread.sleep(300)
        check("stale write after engine loss did not fire", x.get() == 0) { "got " + x.get() }

        // 7. supersede: a repeated callId must never leave two live jobs for one key.
        val dup = AtomicInteger()
        val first = registry.begin("s7", "same", "file_read", 30_000L) { call ->
            Thread.sleep(1_500)
            call.ensureActive()
            dup.incrementAndGet()
            CapabilityFileTools.Outcome.ok("first") }
        val second = registry.begin("s7", "same", "file_read", 30_000L) { call ->
            call.ensureActive()
            CapabilityFileTools.Outcome.ok("second") }
        check("supersede: exactly one live job", registry.size() == 1) { "size=" + registry.size() }
        check("supersede: new job answers first", second.await(registry.budgetOf(30_000L)))
        check("supersede: old job cancelled", first.await(2_000) && (first.outcome()?.code == "cancelled")) { first.outcome()?.code.toString() }
        Thread.sleep(100)
        check("supersede: only the new call acts", dup.get() == 0) { "got " + dup.get() }

        // 8. acting re-check with a cancelled call inside the action (rule 3).
        val late = AtomicInteger()
        val lateJob = registry.begin("s8", "l1", "notification_reply", 60_000L) { call ->
            Thread.sleep(300)
            call.ensureActive()
            late.incrementAndGet()
            CapabilityFileTools.Outcome.ok("replied") }
        Thread.sleep(50)
        registry.cancel("l1", "s8")
        lateJob.await(registry.budgetOf(60_000L))
        Thread.sleep(200)
        check("cancelled mid-flight call does not act", late.get() == 0) { "got " + late.get() }

        println(if (failures == 0) "ALL PASS" else failures.toString() + " FAILURE(S)")
        if (failures > 0) System.exit(1)
    }
}
