package com.dsh.shell

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.dsh.shell.CapabilityFileTools.Outcome
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Screen tools: dump the focused window tree (screen_read) and tap a coordinate (screen_tap).
 *
 * Both tools need an enabled accessibility service; without one they report `unavailable`
 * with the settings hint instead of failing silently. The system instantiates
 * [DshAccessibilityService]; it registers itself here on connect so the bridge thread can
 * reach the window tree and dispatch gestures.
 */
internal object CapabilityScreenTools {
    private const val TAG = "CapabilityScreenTools"

    const val SERVICE_CLASS_NAME = "com.dsh.shell.DshAccessibilityService"

    private const val DEFAULT_MAX_NODES = 300
    private const val MAX_NODES_CAP = 2000
    private const val MAX_OUT_CHARS = 120_000
    private const val TAP_DURATION_MS = 80L
    private const val TAP_LATCH_TIMEOUT_MS = 3000L
    private const val MAX_COORD = 10_000

    @Volatile
    private var service: DshAccessibilityService? = null

    /** Called by [DshAccessibilityService.onServiceConnected]. */
    fun bind(instance: DshAccessibilityService) {
        service = instance
    }

    /** Called by [DshAccessibilityService.onDestroy]. */
    fun unbind() {
        service = null
    }

    /** [screen_read]: dump the focused window accessibility tree as indented lines. */
    fun screenRead(args: Map<String, Any?>): Outcome {
        val svc = service
        if (svc == null) {
            return Outcome.err(
                "unavailable",
                "accessibility service not enabled: enable DSHA Shell in Settings > Accessibility, or run: adb shell settings put secure enabled_accessibility_services com.dsh.shell/com.dsh.shell.DshAccessibilityService",
            )
        }
        val root = svc.getRootInActiveWindow()
        if (root == null) {
            return Outcome.err(
                "unavailable",
                "no focused window: screen off, keyguard locked, or nothing focused",
            )
        }
        val maxNodes = intArg(args, "maxNodes", DEFAULT_MAX_NODES, MAX_NODES_CAP)
        val counters = Counters()
        val lines = ArrayList<String>()
        collect(root, 0, maxNodes, lines, counters)
        val header = "screen_read: ${counters.nodes} nodes, focused window ${root.className ?: "?"}"
        root.recycle()
        return Outcome.ok((listOf(header) + lines).joinToString("\n"))
    }

    /** [screen_tap]: tap a coordinate through the accessibility gesture dispatcher. */
    fun screenTap(args: Map<String, Any?>, call: CallContext? = null): Outcome {
        val svc = service
        if (svc == null) {
            return Outcome.err(
                "unavailable",
                "accessibility service not enabled: enable DSHA Shell in Settings > Accessibility, or run: adb shell settings put secure enabled_accessibility_services com.dsh.shell/com.dsh.shell.DshAccessibilityService",
            )
        }
        val x = intArg(args, "x", -1, MAX_COORD)
        val y = intArg(args, "y", -1, MAX_COORD)
        if (x < 0 || y < 0) {
            return Outcome.err("bad_args", "x and y are required integer coordinates")
        }
        if (x > MAX_COORD || y > MAX_COORD) {
            return Outcome.err("bad_args", "x/y out of display range (0..$MAX_COORD)")
        }
        // A tap is a real side effect: re-check the call is still live right before the gesture.
        call?.ensureActive()
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_DURATION_MS)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val latch = CountDownLatch(1)
        var rejected: String? = null
        svc.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription) { latch.countDown() }
                override fun onCancelled(gestureDescription: GestureDescription) {
                    latch.countDown()
                    rejected = "gesture cancelled by the system"
                }
            },
            Handler(Looper.getMainLooper()),
        )
        if (!latch.await(TAP_LATCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            return Outcome.err("tap_timeout", "gesture dispatch did not settle within ${TAP_LATCH_TIMEOUT_MS}ms")
        }
        return if (rejected == null) {
            Outcome.ok("tapped ($x, $y) via accessibility dispatchGesture")
        } else {
            Outcome.err("tap_rejected", rejected!!)
        }
    }

    /** Depth-first walk emitting `class | viewId | text | (l,t w×h)` per node. */
    private fun collect(
        node: AccessibilityNodeInfo,
        depth: Int,
        maxNodes: Int,
        lines: ArrayList<String>,
        counters: Counters,
    ) {
        if (counters.nodes >= maxNodes || counters.chars >= MAX_OUT_CHARS) return
        counters.nodes++
        val className = node.className?.toString().orEmpty()
        val viewId = node.viewIdResourceName
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val parts = ArrayList<String>()
        if (className.isNotEmpty()) parts.add(className)
        if (viewId != null) parts.add(viewId)
        if (text.isNotEmpty()) parts.add(text.replace("\n", " "))
        else if (desc.isNotEmpty()) parts.add(desc.replace("\n", " "))
        parts.add("(${bounds.left},${bounds.top} ${bounds.width()}x${bounds.height()})")
        val line = "  ".repeat(depth) + parts.joinToString(" | ")
        lines.add(line)
        counters.chars += line.length + 1
        if (counters.chars >= MAX_OUT_CHARS) return
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            collect(child, depth + 1, maxNodes, lines, counters)
            child.recycle()
            if (counters.chars >= MAX_OUT_CHARS) return
        }
    }

    private class Counters {
        var nodes = 0
        var chars = 0
    }

    private fun intArg(args: Map<String, Any?>, key: String, default: Int, cap: Int): Int {
        val raw = (args[key]?.toString().orEmpty()).trim()
        if (raw.isEmpty()) return default
        val value = raw.toIntOrNull() ?: return default
        return value.coerceIn(0, cap)
    }
}

/** Accessibility service bound by [CapabilityScreenTools]; keeps no state of its own. */
class DshAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        CapabilityScreenTools.bind(this)
        Log.i("CapabilityScreenTools", "accessibility service connected")
    }

    override fun onDestroy() {
        CapabilityScreenTools.unbind()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // The tree dump is pulled on demand; events are not needed.
    }

    override fun onInterrupt() {
        // No interruptible work in this service.
    }
}

