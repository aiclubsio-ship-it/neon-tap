package com.neontap.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast

/**
 * Owns every overlay window: the control panel (collapsible), the action buttons
 * (via ActionButtonManager) and the target editor (via TargetManager).
 */
class OverlayManager(private val service: OverlayService) : EngineListener {

    private val ctx: Context = service
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val repo = ConfigurationRepository(ctx)
    private val buttons = ActionButtonManager(ctx, wm, repo)
    private val targets = TargetManager(ctx, wm, repo)
    private val engine = Automation.engine
    private val handler = Handler(Looper.getMainLooper())

    private var panelRoot: FrameLayout? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var statusDot: View? = null
    private var bubble: View? = null
    private var collapsed = repo.panelCollapsed
    private var shown = false

    private val serviceListener: () -> Unit = { updateStatusDot() }

    private fun dp(v: Int) = ThemeManager.dp(ctx, v)

    fun show() {
        if (shown) return
        shown = true
        buttons.attach()
        engine.addListener(this)
        ServiceState.add(serviceListener)
        buttons.rebuild()
        buildPanel()
    }

    fun refresh() {
        if (!Settings.canDrawOverlays(ctx)) {
            service.stopSelf()
            return
        }
        buttons.rebuild()
    }

    fun beginTargetEdit(id: Int) {
        buttons.setMoveMode(false)
        targets.begin(id) {
            buttons.rebuild()
            ServiceState.notifyChanged()
        }
    }

    /** Rotation / display-size change: saved geometry may no longer be valid. */
    fun onDisplayChanged() {
        engine.stopAll()
        targets.cancel()
        handler.postDelayed({
            if (shown) {
                buttons.rebuild()
                clampPanel()
            }
        }, 250L)
    }

    fun destroy() {
        if (!shown) return
        shown = false
        handler.removeCallbacksAndMessages(null)
        targets.cancel()
        engine.removeListener(this)
        ServiceState.remove(serviceListener)
        buttons.detach()
        panelRoot?.let {
            try { wm.removeViewImmediate(it) } catch (ex: Exception) { }
        }
        panelRoot = null
        panelLp = null
    }

    // ---- control panel -------------------------------------------------------------------

    private fun buildPanel() {
        val root = FrameLayout(ctx)
        val lp = OverlayUtil.params(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        lp.x = if (repo.panelX >= 0) repo.panelX else dp(16)
        lp.y = if (repo.panelY >= 0) repo.panelY else dp(90)
        panelRoot = root
        panelLp = lp
        fillPanel()
        try {
            wm.addView(root, lp)
        } catch (ex: Exception) {
            Toast.makeText(ctx, "Could not show overlay (permission missing?)", Toast.LENGTH_LONG).show()
            service.stopSelf()
            return
        }
        root.post { clampPanel() }
    }

    private fun fillPanel() {
        val root = panelRoot ?: return
        val lp = panelLp ?: return
        root.removeAllViews()
        statusDot = null
        bubble = null
        root.addView(if (collapsed) buildBubble(root, lp) else buildBar(root, lp))
        root.post { clampPanel() }
    }

    private fun clampPanel() {
        val root = panelRoot ?: return
        val lp = panelLp ?: return
        val s = ScreenUtil.size(ctx)
        lp.x = lp.x.coerceIn(0, maxOf(0, s[0] - root.width))
        lp.y = lp.y.coerceIn(0, maxOf(0, s[1] - root.height))
        if (root.isAttachedToWindow) {
            try { wm.updateViewLayout(root, lp) } catch (ex: Exception) { }
        }
    }

    private fun savePanelPos() {
        val lp = panelLp ?: return
        repo.panelX = lp.x
        repo.panelY = lp.y
    }

    private fun buildBubble(root: FrameLayout, lp: WindowManager.LayoutParams): View {
        val size = dp(46)
        val v = FrameLayout(ctx)
        v.layoutParams = FrameLayout.LayoutParams(size, size)
        v.background = ThemeManager.orb(ctx, engine.activeCount() > 0, false)
        val img = ImageView(ctx)
        img.setImageResource(R.drawable.ic_neon_logo)
        val big = (size * 1.5f).toInt()
        v.addView(img, FrameLayout.LayoutParams(big, big, Gravity.CENTER))
        v.setOnTouchListener(
            DragTouchListener(
                ctx, wm, root, lp,
                onTap = {
                    collapsed = false
                    repo.panelCollapsed = false
                    fillPanel()
                },
                onDragEnd = { savePanelPos() }
            )
        )
        bubble = v
        return v
    }

    private fun buildBar(root: FrameLayout, lp: WindowManager.LayoutParams): View {
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ThemeManager.glass(ctx, 22f)
            setPadding(dp(6), dp(6), dp(8), dp(6))
        }

        // Logo = drag handle. Tap (without moving) collapses the panel.
        val handle = FrameLayout(ctx)
        val logo = ImageView(ctx)
        logo.setImageResource(R.drawable.ic_neon_logo)
        handle.addView(logo, FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER))
        val dot = View(ctx)
        statusDot = dot
        handle.addView(
            dot,
            FrameLayout.LayoutParams(dp(9), dp(9), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(3)
                rightMargin = dp(3)
            }
        )
        updateStatusDot()
        handle.setOnTouchListener(
            DragTouchListener(
                ctx, wm, root, lp,
                onTap = {
                    collapsed = true
                    repo.panelCollapsed = true
                    fillPanel()
                },
                onDragEnd = { savePanelPos() }
            )
        )
        bar.addView(handle, LinearLayout.LayoutParams(dp(40), dp(40)))

        val move = ThemeManager.pill(
            ctx, "MOVE",
            if (buttons.moveMode) ThemeManager.PILL_SELECTED else ThemeManager.PILL_NORMAL
        )
        move.setOnClickListener {
            buttons.setMoveMode(!buttons.moveMode)
            fillPanel()
        }
        val stop = ThemeManager.pill(ctx, "STOP ALL", ThemeManager.PILL_DANGER)
        stop.setOnClickListener {
            engine.stopAll()
            Toast.makeText(ctx, "All automation stopped", Toast.LENGTH_SHORT).show()
        }
        val app = ThemeManager.pill(ctx, "APP", ThemeManager.PILL_NORMAL)
        app.setOnClickListener { openApp() }

        for (p in listOf(move, stop, app)) {
            bar.addView(
                p,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = dp(6) }
            )
        }
        return bar
    }

    private fun updateStatusDot() {
        val connected = AccessibilityAutomationService.instance != null
        statusDot?.background = ThemeManager.dot(if (connected) ThemeManager.GOOD else ThemeManager.BAD)
    }

    private fun openApp() {
        val i = Intent(ctx, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        ctx.startActivity(i)
    }

    override fun onStateChanged(id: Int, active: Boolean, reason: StopReason?) {
        bubble?.background = ThemeManager.orb(ctx, engine.activeCount() > 0, false)
    }
}
