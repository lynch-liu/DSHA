package com.dsh.shell

import android.content.Context
import android.os.Build

/**
 * FR-CAP-4 · background screen (virtual display) — M2a scope: runtime gating,
 * degradation semantics and lastDisplayError plumbing.
 *
 * PRD 6.2 FR-CAP-4: on Android 14+ WITH shell identity app_launch auto-creates the
 * background screen; a creation failure carries the reason back as lastDisplayError.
 * D-10 fixes the compat floor: Android 14+ is a RUNTIME gate — API 31–33 must surface
 * lastDisplayError and keep working on the non-virtual path, and minSdk stays 31
 * (D-4 追认 2026-12-24). The full virtual-screen feature (real display creation
 * through the shell channel, am start --display, muting, idle release) lands in M2b;
 * this object owns the decision, the reason strings and the lastDisplayError state so
 * the M2b wiring and the M2a degradation semantics can never drift apart.
 *
 * Pure decision core (gate) plus Android seams: shellIdentityPresent() is driven by the
 * FR-SHK shell channel (t2), createDisplaySeam by the M2b display creation path.
 * Until those land, every device degrades to the user's screen — which is exactly the
 * M2a exit state — and the launch never fails because of it.
 */
internal object BackgroundScreen {
    /** Android 14 = API 34 — the runtime floor for a virtual display (D-10). */
    const val VIRTUAL_DISPLAY_MIN_SDK = 34

    /** com.android.shell (uid 2000): the identity DisplayManager checks. */
    const val SHELL_PACKAGE = "com.android.shell"

    /** Last failure reason for the virtual-display path; null = no failure recorded. */
    @Volatile
    private var lastDisplayError: String? = null

    /** The reason the latest virtual-display attempt failed (PRD: lastDisplayError). */
    fun lastDisplayError(): String? = lastDisplayError

    /** Drop a stale reason once the background screen is live again (M2b). */
    fun clearLastDisplayError() { lastDisplayError = null }

    /** FR-SHK seam: the shell channel (Shizuku or DSH's own ADB) announces readiness. */
    @Volatile
    private var shellChannelReady = false

    fun markShellChannelReady(ready: Boolean) { shellChannelReady = ready }

    /** Shell identity is present only when the shell channel is ready (M2a: not yet). */
    fun shellIdentityPresent(): Boolean = shellChannelReady

    /** Runtime gate for one app_launch (pure — JVM-testable, no Android needed). */
    sealed interface Gate {
        /** API 34+ AND shell identity: the virtual display may be attempted. */
        data object Available : Gate

        /** Degrade to the user's screen; [reason] is surfaced as lastDisplayError. */
        data class Degraded(val reason: String) : Gate
    }

    /**
     * Gate one launch: SDK 31–33 always degrade (the background screen needs Android 14+);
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

    /** Result of one virtual-display creation attempt (M2b seam). */
    sealed interface CreateResult {
        data class Created(val displayId: Int) : CreateResult
        data class Failed(val reason: String) : CreateResult
    }

    /**
     * M2b seam: create the virtual display through the shell channel. Default: no channel
     * registered yet, so the attempt fails with a typed reason and the caller degrades.
     */
    internal var createDisplaySeam: (Context?) -> CreateResult = {
        CreateResult.Failed("no shell channel registered yet (M2b wires Shizuku/ADB here)")
    }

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
}
