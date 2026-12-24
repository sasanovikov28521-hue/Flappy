package dev.flapbot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/** Performs taps for the bot. Must be switched on in Settings > Accessibility. */
class TapService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    fun tap(x: Float, y: Float, durationMs: Long = 90) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val cb = object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { BotLog.add("  tap ok") }
            override fun onCancelled(g: GestureDescription?) { BotLog.add("  tap CANCELLED") }
        }
        val sent = dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), cb, null)
        if (!sent) BotLog.add("  tap NOT SENT")
    }

    companion object { @Volatile var instance: TapService? = null }
}
