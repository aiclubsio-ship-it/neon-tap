package com.neontap.app

import android.content.Context
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Owns the (up to four) floating action-button windows.
 * Each button is its own window with its own independent config, target and engine session.
 *
 * Play mode : buttons click, never drag (so a drag can never trigger a click).
 * Move mode : buttons drag, never click.
 */
class ActionButtonManager(
    private val ctx: Context,
    private val wm: WindowManager,
    private val repo: ConfigurationRepository
) : EngineListener {

    private class Entry(
        val cfg: ButtonConfig,
        val root: FrameLayout,
        val modeLabel: TextView,
        val warn: Boolean
    )

    private val engine = Automation.engine
    private val entries = HashMap<Int, Entry>()

    var moveMode = false
        private set

    fun attach() {
        engine.addListener(this)
    }

    fun detach() {
        engine.removeListener(this)
        removeAll()
    }

    fun setMoveMode(on: Boolean) {
        if (moveMode == on) return
        engine.stopAll()
        moveMode = on
        applyMoveVisuals()
    }

    /** Rebuilds all windows from stored configuration. Stops automation first for safety. */
    fun rebuild() {
        engine.stopAll()
        removeAll()
        val landscape = ScreenUtil.isLandscape(ctx)
        for (cfg in repo.loadButtons()) {
            if (cfg.enabled) addButton(cfg, landscape)
        }
        applyMoveVisuals()
    }

    private fun removeAll() {
        for (e in entries.values) {
            try {
                wm.removeViewImmediate(e.root)
            } catch (ex: Exception) {
                // already gone
            }
        }
        entries.clear()
    }

    private fun addButton(cfg: ButtonConfig, landscape: Boolean) {
        val size = ThemeManager.dp(ctx, cfg.sizeDp)
        val warn = !cfg.hasTarget || cfg.targetLandscape != landscape

        val root = FrameLayout(ctx)
        root.background = ThemeManager.orb(ctx, false, warn)

        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val num = TextView(ctx).apply {
            text = cfg.id.toString()
            setTextColor(ThemeManager.TEXT)
            typeface = ThemeManager.DISPLAY
            textSize = (cfg.sizeDp * 0.30f).coerceIn(12f, 28f)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        val modeTv = TextView(ctx).apply {
            text = cfg.mode.badge
            setTextColor(ThemeManager.CYAN)
            typeface = ThemeManager.DISPLAY
            textSize = (cfg.sizeDp * 0.13f).coerceIn(7f, 12f)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        col.addView(num)
        col.addView(modeTv)
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // If the window disappears while a finger is down no ACTION_UP is ever delivered: stop here.
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                engine.stop(cfg.id)
            }
        })

        val lp = OverlayUtil.params(size, size)
        val s = ScreenUtil.size(ctx)
        val defX = ThemeManager.dp(ctx, 14)
        val defY = s[1] / 4 + (cfg.id - 1) * (size + ThemeManager.dp(ctx, 12))
        lp.x = (if (cfg.posX >= 0) cfg.posX else defX).coerceIn(0, maxOf(0, s[0] - size))
        lp.y = (if (cfg.posY >= 0) cfg.posY else defY).coerceIn(0, maxOf(0, s[1] - size))

        val drag = DragTouchListener(
            ctx, wm, root, lp,
            onDragEnd = { repo.updatePosition(cfg.id, lp.x, lp.y) }
        )
        root.setOnTouchListener { v, e ->
            if (moveMode) drag.onTouch(v, e) else handlePress(cfg, e)
        }

        try {
            wm.addView(root, lp)
            entries[cfg.id] = Entry(cfg, root, modeTv, warn)
        } catch (ex: Exception) {
            toast("Could not show button ${cfg.id}: overlay permission missing?")
        }
    }

    private fun applyMoveVisuals() {
        for (e in entries.values) {
            e.root.alpha = if (moveMode) 0.7f else 1f
            e.modeLabel.text = if (moveMode) "MOVE" else e.cfg.mode.badge
            e.modeLabel.setTextColor(if (moveMode) ThemeManager.MAGENTA else ThemeManager.CYAN)
        }
    }

    private fun handlePress(cfg: ButtonConfig, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                Log.d(TAG, "button ${cfg.id} DOWN")
                onPress(cfg)
            }
            // Extra fingers landing on / leaving the button are ignored; only the primary pointer
            // controls the session.
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                Log.d(TAG, "button ${cfg.id} ${if (e.actionMasked == MotionEvent.ACTION_UP) "UP" else "CANCEL"}")
                // Hold mode: releasing (or the system cancelling the touch) stops clicking immediately.
                if (cfg.mode == ClickMode.HOLD) engine.stop(cfg.id)
            }
        }
        return true
    }

    private fun onPress(cfg: ButtonConfig) {
        if ((cfg.mode == ClickMode.TOGGLE || cfg.mode == ClickMode.BURST) && engine.isActive(cfg.id)) {
            engine.stop(cfg.id)
            return
        }
        val spec = buildSpec(cfg) ?: return
        when (cfg.mode) {
            ClickMode.HOLD -> engine.start(cfg.id, spec)
            ClickMode.TOGGLE -> engine.start(cfg.id, spec)
            ClickMode.SINGLE -> engine.start(cfg.id, spec.copy(maxTaps = 1))
            ClickMode.BURST -> engine.start(cfg.id, spec.copy(maxTaps = cfg.burstCount))
        }
    }

    private fun buildSpec(cfg: ButtonConfig): TapSpec? {
        if (AccessibilityAutomationService.instance == null) {
            toast("Accessibility service is not connected")
            return null
        }
        if (!cfg.hasTarget) {
            toast("Button ${cfg.id} has no target yet. Set one in the app.")
            return null
        }
        if (cfg.targetLandscape != ScreenUtil.isLandscape(ctx)) {
            toast("Target ${cfg.id} was saved in the other orientation. Re-save it.")
            return null
        }
        val s = ScreenUtil.size(ctx)
        val x = (cfg.targetXFrac * s[0]).coerceIn(0f, (s[0] - 1).toFloat())
        val y = (cfg.targetYFrac * s[1]).coerceIn(0f, (s[1] - 1).toFloat())
        return TapSpec(x, y, cfg.intervalMs, 0)
    }

    override fun onStateChanged(id: Int, active: Boolean, reason: StopReason?) {
        entries[id]?.let { it.root.background = ThemeManager.orb(ctx, active, it.warn) }
        if (reason == StopReason.ERROR) toast("Button $id stopped: gestures were interrupted")
        if (reason == StopReason.SERVICE_LOST) toast("Accessibility service disconnected. Automation stopped.")
    }

    private companion object {
        const val TAG = "NeonTap"
    }

    private fun toast(msg: String) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }
}
