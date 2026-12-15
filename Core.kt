package com.neontap.app

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

enum class ClickMode(val label: String, val badge: String) {
    HOLD("Hold", "HOLD"),
    TOGGLE("Toggle", "TOGGLE"),
    SINGLE("Single", "TAP"),
    BURST("Burst", "BURST")
}

object Limits {
    const val MIN_INTERVAL_MS = 5L
    const val MAX_INTERVAL_MS = 60000L
    const val MIN_SIZE_DP = 40
    const val MAX_SIZE_DP = 96
    const val MAX_BURST = 9999
}

/** One floating action button: completely independent configuration. */
data class ButtonConfig(
    val id: Int,
    var enabled: Boolean = false,
    var mode: ClickMode = ClickMode.HOLD,
    var intervalMs: Long = 100L,
    var burstCount: Int = 10,
    var sizeDp: Int = 64,
    var hasTarget: Boolean = false,
    /** Target stored as a fraction of the screen so it survives density changes. */
    var targetXFrac: Float = 0.5f,
    var targetYFrac: Float = 0.5f,
    /** Orientation the target was saved in; targets are refused in the other orientation. */
    var targetLandscape: Boolean = false,
    var posX: Int = -1,
    var posY: Int = -1
)

object SpeedPresets {
    val presets: List<Pair<String, Long>> = listOf(
        "Slow" to 1000L,
        "Normal" to 250L,
        "Fast" to 100L,
        "Very Fast" to 50L,
        "Ultra Fast" to 20L
    )

    fun nameFor(ms: Long): String = presets.firstOrNull { it.second == ms }?.first ?: "Custom"
}

/** Process-wide singleton owner of the (UI-independent) click engine. */
object Automation {
    val engine: ClickEngine = ClickEngine { AccessibilityAutomationService.instance }
}

/** Lets UI components refresh when services connect / disconnect. */
object ServiceState {
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun add(l: () -> Unit) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun remove(l: () -> Unit) {
        listeners.remove(l)
    }

    fun notifyChanged() {
        main.post { for (l in listeners) l() }
    }
}
