package com.neontap.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/**
 * Only job: dispatch taps requested by the ClickEngine.
 * It declares no event types and canRetrieveWindowContent=false, so it never sees screen contents.
 */
class AccessibilityAutomationService : AccessibilityService(), GestureDispatcher {

    companion object {
        @Volatile
        var instance: AccessibilityAutomationService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ServiceState.notifyChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally empty: NEON TAP does not read the screen.
    }

    override fun onInterrupt() {
        Automation.engine.stopAll(StopReason.SERVICE_LOST)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        if (instance === this) instance = null
        Automation.engine.stopAll(StopReason.SERVICE_LOST)
        ServiceState.notifyChanged()
    }

    override fun dispatchTap(x: Float, y: Float, durationMs: Long, onResult: (Boolean) -> Unit): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(1L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    onResult(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onResult(false)
                }
            },
            null
        )
    }
}
