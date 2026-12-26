package com.dsh.shell

import java.util.concurrent.CountDownLatch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * FR-CAP-3 (ENGINE-CONTRACT §3.1 timeouts/cancellation) · per-call job registry.
 *
 * Every capability/invoke bridge call runs in its own job keyed by `sessionId + callId`,
 * so three cancellation sources can target it: the engine's `capability/cancel` notification
 * (rule 4), engine loss (`detach()` / `cancelSession()`, rule 5), and the hub's own
 * deadline of `timeoutMs - 5s` (rule 2: the app answers first).
 *
 * Pure Kotlin (java.util.concurrent only, no Android imports) so the semantics are
 * JVM-testable without a device: android/test/com/dsh/shell/CallRegistryTest.kt.
 */
internal class CallRegistry {
    companion object {
        /** The app answers 5 s before the plugin's bridge timeout (ENGINE-CONTRACT §3.1 rule 2). */
        private const val APP_EARLY_ANSWER_MS = 5_000L
        /** Never answer a call with a zero/negative budget (descriptor bugs must not wedge the bridge). */
        private const val MIN_CALL_BUDGET_MS = 500L
    }

    private val jobs = ConcurrentHashMap<String, CallJob>()

    fun callKey(sessionId: String, callId: String) = sessionId + "\u0000" + callId

    /** In-flight call count (tests + detach logging). */
    fun size(): Int = jobs.size

    /**
     * Begin a call: spawn its job thread and return immediately. The caller (bridge thread)
     * awaits [CallJob.await] with the call's budget; on expiry it cancels the job and answers
     * itself — the worker may still be running, but it will find the call cancelled at its next
     * acting re-check, so a stale side effect can never fire.
     */
    fun begin(
        sessionId: String,
        callId: String,
        tool: String,
        timeoutMs: Long,
        action: (CallContext) -> CapabilityFileTools.Outcome,
    ): CallJob {
        val key = callKey(sessionId, callId)
        val ctx = CallContext(sessionId, callId, tool, timeoutMs, System.currentTimeMillis() + budgetOf(timeoutMs))
        val job = CallJob(key, ctx)
        // A repeated callId must never leave two live jobs for one key.
        jobs.put(key, job)?.cancel("superseded by a new call with the same id")
        val worker = Thread({
            try {
                val outcome = runCatching { action(ctx) }.fold(
                    { it },
                    { error ->
                        if (error is CancelledException || error is InterruptedException) {
                            CapabilityFileTools.Outcome.err("cancelled", "the call was cancelled (${error.message}) before it acted; nothing was done")
                        } else {
                            CapabilityFileTools.Outcome.err("internal_error", tool + " failed: " + error.javaClass.simpleName + ": " + error.message)
                        }
                    },
                )
                job.setOutcome(outcome)
            } catch (e: Throwable) {
                // The bridge thread must never die on a tool worker's throwable.
                job.setOutcome(CapabilityFileTools.Outcome.err("internal_error", tool + " worker crashed: " + e.javaClass.simpleName + ": " + e.message))
            } finally {
                jobs.remove(key, job)
            }
        }, "capability-call").apply { isDaemon = true; start() }
        job.attach(worker)
        return job
    }

    /** Rule 4: cancel one call by callId (+ optional sessionId). Unknown/finished = no-op. */
    fun cancel(callId: String, sessionId: String?): List<CallJob> {
        if (callId.isEmpty()) return emptyList()
        val keys = if (sessionId.isNullOrEmpty()) jobs.keys.filter { it.endsWith("\u0000" + callId) }
            else listOf(callKey(sessionId, callId))
        val cancelled = mutableListOf<CallJob>()
        for (key in keys) jobs[key]?.let { job ->
            job.cancel("cancelled by the engine")
            cancelled.add(job)
        }
        return cancelled
    }

    /** Rule 5: cancel every call of one session. */
    fun cancelSession(sessionId: String): List<CallJob> {
        if (sessionId.isEmpty()) return emptyList()
        val cancelled = mutableListOf<CallJob>()
        for ((key, job) in jobs) {
            if (key.startsWith(sessionId + "\u0000")) {
                job.cancel("session stopped")
                cancelled.add(job)
            }
        }
        return cancelled
    }

    /** Rule 5: engine loss — cancel every bridge call. */
    fun cancelAll(reason: String): List<CallJob> {
        val cancelled = mutableListOf<CallJob>()
        for (job in jobs.values) {
            job.cancel(reason)
            cancelled.add(job)
        }
        return cancelled
    }

    /** The call's own budget: timeoutMs - 5 s (rule 2), floored so a bad descriptor cannot wedge the bridge. */
    fun budgetOf(timeoutMs: Long): Long = (timeoutMs - APP_EARLY_ANSWER_MS).coerceAtLeast(MIN_CALL_BUDGET_MS)
}

/** Per-call cancellation state, handed to the tool implementations. */
class CallContext(
    val sessionId: String,
    val callId: String,
    val tool: String,
    val timeoutMs: Long,
    /** Deadline = now + budgetOf(timeoutMs); waiting-for-user suspensions inside a tool must observe it. */
    val deadlineMs: Long,
) {
    private val cancelReason = AtomicReference<String?>(null)
    val cancelled: Boolean get() = cancelReason.get() != null
    val cancelReasonOrNull: String? get() = cancelReason.get()

    fun cancel(reason: String) { cancelReason.set(reason) }

    fun isLive(): Boolean = !cancelled

    /**
     * Acting re-check (rule 3): call right before a side effect. A call cancelled while it
     * waited must never start acting, so a stale tap / reply / launch / write is impossible.
     */
    fun ensureActive() {
        val reason = cancelReason.get() ?: return
        throw CancelledException(reason)
    }
}

/** Thrown by [CallContext.ensureActive]; mapped to code `cancelled` by the job worker. */
internal class CancelledException(message: String) : RuntimeException(message)

/** One in-flight bridge call: outcome hand-off + cancellation handle. */
internal class CallJob internal constructor(val key: String, val ctx: CallContext) {
    private val latch = CountDownLatch(1)
    private val outcome = AtomicReference<CapabilityFileTools.Outcome?>(null)
    @Volatile private var worker: Thread? = null

    fun attach(thread: Thread) { worker = thread }

    /** Mark cancelled + interrupt the worker so a blocked wait unwinds. */
    fun cancel(reason: String) {
        ctx.cancel(reason)
        worker?.interrupt()
    }

    fun setOutcome(outcome: CapabilityFileTools.Outcome) {
        this.outcome.set(outcome)
        latch.countDown()
    }

    fun outcome(): CapabilityFileTools.Outcome? = outcome.get()

    /** Await the outcome; false = budget expired (the caller answers first, rule 2). */
    fun await(budgetMs: Long): Boolean = latch.await(budgetMs, TimeUnit.MILLISECONDS)
}