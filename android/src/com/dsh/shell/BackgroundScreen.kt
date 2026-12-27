package com.dsh.shell

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplayConfig
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import java.io.File

/**
 * FR-CAP-4 · background screen (virtual display) — M2a gating + degradation, M2b real path.
 *
 * PRD 6.2 FR-CAP-4: on Android 14+ WITH shell identity app_launch auto-creates the
 * background screen; a creation failure carries the reason back as lastDisplayError.
 * D-10 fixes the compat floor: Android 14+ is a RUNTIME gate — API 31-33 must surface
 * lastDisplayError and keep working on the non-virtual path, and minSdk stays 31 (D-4).
 *
 * M2b (this file's createDisplaySeam): on Gate.Available the virtual display is created
 * in-process via DisplayManager.createVirtualDisplay (untrusted tier — no
 * ADD_TRUSTED_DISPLAY is available, the manifest is frozen), the target app is started on
 * it through the shell channel (am start --display, Shizuku or DSH's own ADB, uid 2000),
 * launched apps are muted best-effort, and the display is released after 10 idle minutes
 * (aligned with DSH-Android AgentScreen). attemptBackgroundScreen semantics never change:
 * any failure stores lastDisplayError and the caller continues on the user's screen —
 * the launch must never fail because the background screen is unavailable.
 *
 * Pure decision core (gate) plus Android seams: the hosts below are injected by tests,
 * the real ones touch Android only inside their methods, so the whole object stays
 * JVM-testable on the plain decision + seam-failure paths.
 */
internal object BackgroundScreen {
    /** Android 14 = API 34 — the runtime floor for a virtual display (D-10). */
    const val VIRTUAL_DISPLAY_MIN_SDK = 34

    /** com.android.shell (uid 2000): the identity the shell channel executes as. */
    const val SHELL_PACKAGE = "com.android.shell"

    private const val TAG = "BackgroundScreen"
    private const val BACKGROUND_DISPLAY_NAME = "DSH background screen"

    /** Idle before the background screen is released (DSH-Android AgentScreen: 10 min). */
    const val IDLE_MS = 10 * 60_000L

    /** am start --display timeout through the shell channel. */
    private const val LAUNCH_TIMEOUT_MS = 10_000L

    /** appops muting timeout through the shell channel. */
    private const val MUTE_TIMEOUT_MS = 10_000L

    /** Last failure reason for the virtual-display path; null = no failure recorded. */
    @Volatile
    private var lastDisplayError: String? = null

    /** The reason the latest virtual-display attempt failed (PRD: lastDisplayError). */
    fun lastDisplayError(): String? = lastDisplayError

    /** Drop a stale reason once the background screen is live again. */
    fun clearLastDisplayError() { lastDisplayError = null }

    /** FR-SHK seam: the shell channel (Shizuku or DSH's own ADB) announces readiness. */
    @Volatile
    private var shellChannelReady = false

    fun markShellChannelReady(ready: Boolean) { shellChannelReady = ready }

    /** Shell identity is present only when the shell channel is ready. */
    fun shellIdentityPresent(): Boolean = shellChannelReady

    /** M2b-plus muter seam: inject the shell exec for JVM self-check (null = real DeviceShell.exec). */
    @Volatile
    internal var muterExec: ((String, Long) -> ShellResult?)? = null

    /** M2b-plus muter seam: shell readiness predicate for JVM self-check (null = DeviceShell.readyFlow). */
    @Volatile
    internal var muterShellReady: (() -> Boolean)? = null

    /** M2b-plus muter seam: ledger file for JVM self-check (null = AppContext.filesDir fallback). */
    @Volatile
    internal var muterLedgerFile: File? = null

    /** Runtime gate for one app_launch (pure — JVM-testable, no Android needed). */
    sealed interface Gate {
        /** API 34+ AND shell identity: the virtual display may be attempted. */
        data object Available : Gate

        /** Degrade to the user's screen; [reason] is surfaced as lastDisplayError. */
        data class Degraded(val reason: String) : Gate
    }

    /**
     * Gate one launch: SDK 31-33 always degrade (the background screen needs Android 14+);
     * SDK 34+ degrades without shell identity; only SDK 34+ WITH shell identity may
     * attempt the virtual display. minSdk is untouched (D-10/D-4).
     */
    fun gate(sdk: Int, shellIdentity: Boolean): Gate = when {
        sdk >= VIRTUAL_DISPLAY_MIN_SDK && shellIdentity -> Gate.Available
        sdk >= VIRTUAL_DISPLAY_MIN_SDK -> Gate.Degraded(
            "no shell identity: the background screen needs shell identity (Shizuku or DSH's own ADB channel); app_launch opens on the user's screen"
        )
        else -> Gate.Degraded(
            "the background screen needs Android 14+ (API 34); this device runs API " + sdk + "; app_launch opens on the user's screen"
        )
    }

    /** Result of one virtual-display creation attempt. */
    sealed interface CreateResult {
        data class Created(val displayId: Int) : CreateResult
        data class Failed(val reason: String) : CreateResult
    }

    // ---- M2b seams (injectable; real instances touch Android only inside their methods) ----

    /** One live virtual display; [release] destroys it. */
    internal interface DisplayHandle {
        val displayId: Int
        fun release()
    }

    /** Creates / probes virtual displays (real: DisplayManager). */
    internal interface DisplayHost {
        fun create(name: String, width: Int, height: Int, dpi: Int, flags: Int): DisplayHandle?
        fun isAlive(displayId: Int): Boolean
    }

    /** One am start --display through the shell channel. */
    internal interface ShellLauncher {
        sealed interface ShellLaunch {
            data object Started : ShellLaunch
            data class Failed(val reason: String) : ShellLaunch
        }
        fun launchOnDisplay(displayId: Int, component: String): ShellLaunch
    }

    /** Per-app audio muting while an app is on the background screen. */
    internal interface AudioMuter {
        /**
         * @return true when the app is muted. A muter that cannot mute (no per-app audio
         * policy in-process, no shell service yet) returns false — muting never fails
         * the background screen, it only degrades to "audible".
         */
        fun mute(pkg: String): Boolean
        fun unmute(pkg: String)
    }

    /** Monotonic clock for the idle bookkeeping (real: SystemClock; tests: fake). */
    internal interface Clock {
        fun elapsedMillis(): Long
    }

    @Volatile
    private var displayHost: DisplayHost? = null
    @Volatile
    private var shellLauncher: ShellLauncher? = null
    @Volatile
    private var audioMuter: AudioMuter? = null
    @Volatile
    private var clock: Clock? = null
    @Volatile
    private var realContext: Context? = null

    /** The live background display, or null (nothing created / released). */
    fun liveDisplayId(): Int? = synchronized(this) { slot?.displayId }

    /** The untrusted-tier note for diagnostics (no ADD_TRUSTED_DISPLAY in this build). */
    fun untrustedNote(sdk: Int): String = "untrusted display: no ADD_TRUSTED_DISPLAY, SDK " + sdk

    /**
     * Attempt the background screen for one launch. Returns a note appended to the launch
     * result (empty when the virtual display is live). On any failure the reason is stored
     * as lastDisplayError and the caller continues on the non-virtual path — the launch
     * must never fail because the background screen is unavailable (PRD 6.2, D-10).
     */
    fun attemptBackgroundScreen(context: Context?, sdk: Int): String = when (val g = gate(sdk, shellIdentityPresent())) {
        is Gate.Degraded -> {
            lastDisplayError = g.reason
            " (background screen unavailable: " + g.reason + ")"
        }
        Gate.Available -> when (val r = createDisplaySeam(context)) {
            is CreateResult.Created -> {
                clearLastDisplayError()
                " on background display " + r.displayId
            }
            is CreateResult.Failed -> {
                lastDisplayError = r.reason
                " (background screen unavailable: " + r.reason + ")"
            }
        }
    }

    /**
     * M2b seam: create the virtual display through the shell channel. Default: the real
     * in-process DisplayManager path (untrusted tier) with slot reuse, idle release and
     * muting bookkeeping; a test or a pre-channel build can still override it.
     */
    internal val defaultCreateDisplaySeam: (Context?) -> CreateResult = { ctx ->
        createDisplayReal(ctx)
    }

    internal var createDisplaySeam: (Context?) -> CreateResult = defaultCreateDisplaySeam

    /** M2b: start [component] on the live background display via the shell channel. */
    fun launchOnBackground(displayId: Int, component: String): ShellLauncher.ShellLaunch =
        launcher().launchOnDisplay(displayId, component)

    /**
     * M2b: mute [pkg] after it was started on the background screen. Returns a note
     * suffix ("" when already muted or muted successfully is folded into the note below).
     */
    fun muteLaunched(pkg: String): String = synchronized(this) {
        val s = slot ?: return ""
        if (pkg in s.muted) return ""
        val muted = muter().mute(pkg)
        if (muted) {
            s.muted += pkg
            " (muted)"
        } else {
            " (audio muting unavailable: per-app muting needs the shell service; the app stays audible)"
        }
    }

    /**
     * M2a discipline on the M2b launch path: the am start failed, so the reason replaces
     * lastDisplayError and the caller falls back to the foreground launch. Returns the
     * reason to put on the Outcome.
     */
    fun noteLaunchFallback(reason: String): String {
        lastDisplayError = reason
        return reason
    }

    /** Explicit release (idle timeout, reaper or a future teardown): destroy + unmute. */
    fun releaseBackgroundScreen() {
        synchronized(this) {
            slot?.let { releaseSlot(it, "explicit release") }
        }
    }

    /** Lazy idle check: releases and returns true when the display sat idle for IDLE_MS. */
    fun releaseIfIdle(nowMs: Long): Boolean = synchronized(this) {
        val s = slot ?: return false
        if (nowMs - s.lastUsedMs < IDLE_MS) return false
        releaseSlot(s, "idle after " + (nowMs - s.lastUsedMs) + "ms")
        true
    }

    /** Keep the live display from idle release (a new launch touches it). */
    fun touchBackgroundScreen() = synchronized(this) { slot?.lastUsedMs = now() }

    // ---- real implementation ----

    private fun createDisplayReal(context: Context?): CreateResult {
        if (context != null) realContext = context
        synchronized(this) {
            releaseIfIdle(now())
            slot?.let { s ->
                val h = host()
                if (s.displayId != null && h?.isAlive(s.displayId!!) == true) {
                    s.lastUsedMs = now()
                    return CreateResult.Created(s.displayId!!)
                }
                releaseSlot(s, "display gone")
            }
            val h = host() ?: return CreateResult.Failed("no display host (Android DisplayManager unavailable)")
            // Real path needs the main-screen metrics; the fake-host test path gets sane defaults.
            val metrics = if (displayHost == null) {
                mainMetrics(context ?: return CreateResult.Failed("no context for the main screen")) ?: return CreateResult.Failed("no display metrics for the main screen")
            } else Triple(1080, 2400, 420)
            val handle = runCatching {
                h.create(BACKGROUND_DISPLAY_NAME, metrics.first, metrics.second, metrics.third, baseFlags())
            }.getOrNull() ?: return CreateResult.Failed(
                "DisplayManager.createVirtualDisplay threw (see logcat " + TAG + ")"
            )
            val id = handle.displayId
            if (id <= Display.DEFAULT_DISPLAY) {
                runCatching { handle.release() }
                return CreateResult.Failed("createVirtualDisplay returned display " + id + " (not a new display)")
            }
            runCatching { Log.w(TAG, "background display created: $id (untrusted tier: " + untrustedNote(Build.VERSION.SDK_INT) + ")") }
            val s = Slot()
            s.handle = handle
            s.displayId = id
            s.lastUsedMs = now()
            slot = s
            scheduleReaper()
            return CreateResult.Created(id)
        }
    }

    // Untrusted tier (DisplayTiers parity): public, own content, touch, rotates, destroy-on-remove.
    // The trimmed android-37.2 stub drops the deprecated flag constants, so the raw bit values stand.
    private fun baseFlags(): Int = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
        DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
        FLAG_SUPPORTS_TOUCH or
        FLAG_ROTATES_WITH_CONTENT or
        FLAG_DESTROY_CONTENT_ON_REMOVAL

    private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
    private const val FLAG_ROTATES_WITH_CONTENT = 1 shl 7
    private const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8

    /** Main-screen size for the background screen (DSH-Android AgentScreen parity). */
    private fun mainMetrics(context: Context): Triple<Int, Int, Int>? = runCatching {
        val dm = context.getSystemService(DisplayManager::class.java)
        val m = DisplayMetrics()
        dm.getDisplay(Display.DEFAULT_DISPLAY)?.getRealMetrics(m)
        Triple(m.widthPixels, m.heightPixels, m.densityDpi)
    }.getOrNull()?.takeIf { it.first > 0 && it.second > 0 && it.third > 0 }

    private fun host(): DisplayHost? = displayHost ?: realDisplayHost()

    private fun realDisplayHost(): DisplayHost = object : DisplayHost {
        override fun create(name: String, width: Int, height: Int, dpi: Int, flags: Int): DisplayHandle? {
            val dm = realContext?.getSystemService(DisplayManager::class.java) ?: return null
            val display = runCatching {
                val config = VirtualDisplayConfig.Builder(name, width, height, dpi).setFlags(flags).build()
                dm.createVirtualDisplay(config, mainHandler(), null)
            }.getOrNull() ?: return null
            return object : DisplayHandle {
                override val displayId: Int get() = display.display?.displayId ?: -1
                override fun release() = display.release()
            }
        }

        override fun isAlive(displayId: Int): Boolean = runCatching {
            realContext?.getSystemService(DisplayManager::class.java)?.getDisplay(displayId) != null
        }.getOrDefault(false)
    }

    private fun launcher(): ShellLauncher = shellLauncher ?: realShellLauncher()

    private fun realShellLauncher(): ShellLauncher = object : ShellLauncher {
        override fun launchOnDisplay(displayId: Int, component: String): ShellLauncher.ShellLaunch {
            val result = runCatching {
                DeviceShell.exec("am start --display $displayId --user 0 $component", LAUNCH_TIMEOUT_MS)
            }.getOrNull()
            return when {
                result == null -> ShellLauncher.ShellLaunch.Failed("shell channel unavailable: " +
                    runCatching { DeviceShell.reason() }.getOrNull() ?: "no shell channel")
                result.code == 0 -> ShellLauncher.ShellLaunch.Started
                else -> ShellLauncher.ShellLaunch.Failed(
                    (result.output.lineSequence().lastOrNull { it.isNotBlank() } ?: "am start failed").trim()
                )
            }
        }
    }

    private fun muter(): AudioMuter = audioMuter ?: realAudioMuter()

    internal fun realAudioMuter(): AudioMuter {
        val exec: (String, Long) -> ShellResult? = muterExec ?: { cmd, t ->
            runCatching { DeviceShell.exec(cmd, t) }.getOrNull()
        }
        val ready: () -> Boolean = muterShellReady ?: { DeviceShell.readyFlow }
        val ledgerFile = muterLedgerFile ?: File(
            AppContext.get()?.filesDir ?: File("/data/local/tmp"),
            DisplayOps.MUTE_LEDGER_NAME,
        )
        val ledger = MuteLedger(ledgerFile)
        return object : AudioMuter {
            override fun mute(pkg: String): Boolean {
                if (!ready()) return false
                // Record the ORIGINAL mode before muting so unmute restores it exactly.
                val originalMode = runCatching {
                    val r = exec(DisplayOps.getAudioModeCommand(pkg), MUTE_TIMEOUT_MS)
                    if (r == null || r.code != 0) "default" else MuteLedger.parseMode(r.output)
                }.getOrDefault("default")
                val ok = runCatching {
                    val r = exec(DisplayOps.muteCommand(pkg), MUTE_TIMEOUT_MS)
                    r != null && r.code == 0
                }.getOrDefault(false)
                if (ok) ledger.put(pkg, originalMode, 0)
                return ok
            }

            override fun unmute(pkg: String) {
                if (!ready()) return
                val entry = ledger.get(pkg)
                val mode = if (entry != null) MuteLedger.restoreMode(entry.first) else "allow"
                runCatching { exec(DisplayOps.unmuteCommand(pkg, 0, mode), MUTE_TIMEOUT_MS) }
                ledger.remove(pkg)
            }
        }
    }

    private fun now(): Long = clock?.elapsedMillis() ?: SystemClock.elapsedRealtime()

    private fun mainHandler(): Handler = Handler(Looper.getMainLooper())

    // ---- slot + reaper ----

    private class Slot {
        var handle: DisplayHandle? = null
        var displayId: Int? = null
        var lastUsedMs: Long = 0L
        val muted = LinkedHashSet<String>()
    }

    @Volatile
    private var slot: Slot? = null

    private fun releaseSlot(s: Slot, why: String) {
        s.muted.toList().forEach { runCatching { muter().unmute(it) } }
        runCatching { s.handle?.release() }
        if (slot === s) slot = null
        runCatching { Log.w(TAG, "background display released ($why)") }
    }

    @Volatile
    private var reaper: Handler? = null
    @Volatile
    private var reaperScheduled = false

    /** One-shot idle reaper on the main looper; the lazy releaseIfIdle check covers the rest. */
    private fun scheduleReaper() {
        if (reaperScheduled) return
        reaperScheduled = true
        runCatching {
            val h = reaper ?: Handler(Looper.getMainLooper()).also { reaper = it }
            h.postDelayed({
                reaperScheduled = false
                releaseIfIdle(SystemClock.elapsedRealtime())
            }, IDLE_MS)
        }.onFailure { runCatching { Log.w(TAG, "idle reaper not scheduled", it) } }
    }

    /** Test hook: install fake hosts (never touches Android). */
    fun installForTest(
        host: DisplayHost? = null,
        launcher: ShellLauncher? = null,
        muter: AudioMuter? = null,
        testClock: Clock? = null,
    ) {
        displayHost = host
        shellLauncher = launcher
        audioMuter = muter
        clock = testClock
    }
}
