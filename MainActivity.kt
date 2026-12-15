package com.neontap.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.LinearGradient
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import java.util.Locale

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

private const val PRIVACY_TEXT =
    "NEON TAP stores its settings only on this device.\n\n" +
        "• It has no internet permission and sends nothing anywhere.\n" +
        "• The accessibility service is used only to perform the taps you start. It declares no events and cannot read screen contents.\n" +
        "• Display-over-other-apps draws the floating buttons.\n" +
        "• A notification is shown while the overlay runs (required by Android for foreground services).\n\n" +
        "Every tap is started by you from a visible button, and STOP ALL is always available."

class MainActivity : AppCompatActivity() {

    private lateinit var repo: ConfigurationRepository
    private val engine = Automation.engine

    private lateinit var dashboardBox: LinearLayout
    private lateinit var configBox: LinearLayout
    private var autoStatusView: TextView? = null
    private var measuredView: TextView? = null
    private var intervalEdit: EditText? = null
    private var selected = 1

    private val serviceListener: () -> Unit = {
        renderDashboard()
        if (currentFocus !is EditText) renderConfig()
    }

    private val engineListener = object : EngineListener {
        override fun onStateChanged(id: Int, active: Boolean, reason: StopReason?) {
            updateLiveStatus()
        }

        override fun onStats(id: Int, cps: Double) {
            updateLiveStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = ConfigurationRepository(this)
        selected = repo.selectedButton
        setContentView(buildRoot())
        renderDashboard()
        renderConfig()
    }

    override fun onStart() {
        super.onStart()
        ServiceState.add(serviceListener)
        engine.addListener(engineListener)
    }

    override fun onResume() {
        super.onResume()
        renderDashboard()
        renderConfig()
    }

    override fun onStop() {
        ServiceState.remove(serviceListener)
        engine.removeListener(engineListener)
        super.onStop()
    }

    // ---- small view helpers ---------------------------------------------------------------

    private fun dp(v: Int) = ThemeManager.dp(this, v)

    private fun lpTop(topDp: Int) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(topDp) }

    private fun label(text: String, sizeSp: Float = 14f, color: Int = ThemeManager.TEXT, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = ThemeManager.DISPLAY
        }

    private fun sectionTitle(text: String): TextView =
        label(text, 12f, ThemeManager.CYAN, true).apply {
            letterSpacing = 0.2f
            setPadding(0, 0, 0, dp(8))
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = ThemeManager.glass(this@MainActivity)
        setPadding(dp(16), dp(14), dp(16), dp(16))
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) }
    }

    private fun statusRow(name: String, value: String, good: Boolean?): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        row.addView(label(name, 13f, ThemeManager.MUTED), LinearLayout.LayoutParams(0, WRAP, 1f))
        val color = when (good) {
            true -> ThemeManager.GOOD
            false -> ThemeManager.BAD
            null -> ThemeManager.TEXT
        }
        row.addView(label(value, 13f, color, true))
        return row
    }

    private fun chipGrid(labels: List<String>, selectedIdx: Int, perRow: Int, onPick: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var i = 0
        while (i < labels.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until perRow) {
                val idx = i + j
                if (idx < labels.size) {
                    val style = if (idx == selectedIdx) ThemeManager.PILL_SELECTED else ThemeManager.PILL_NORMAL
                    val tv = ThemeManager.pill(this, labels[idx], style)
                    tv.setOnClickListener { onPick(idx) }
                    val lp = LinearLayout.LayoutParams(0, WRAP, 1f)
                    lp.setMargins(dp(3), dp(3), dp(3), dp(3))
                    row.addView(tv, lp)
                } else {
                    row.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
            }
            box.addView(row)
            i += perRow
        }
        return box
    }

    private fun numberEditor(initial: String, hint: String, onCreated: ((EditText) -> Unit)?, onCommit: (String) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val et = EditText(this)
        et.inputType = InputType.TYPE_CLASS_NUMBER
        et.setText(initial)
        et.hint = hint
        et.setTextColor(ThemeManager.TEXT)
        et.setHintTextColor(ThemeManager.MUTED)
        et.textSize = 15f
        et.background = ThemeManager.gradientBox(this, 12f, ThemeManager.CHARCOAL, 1f, 120)
        et.setPadding(dp(12), dp(10), dp(12), dp(10))
        et.setSingleLine()
        et.imeOptions = EditorInfo.IME_ACTION_DONE
        et.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard(v)
                onCommit(v.text.toString())
                true
            } else {
                false
            }
        }
        onCreated?.invoke(et)
        val apply = ThemeManager.pill(this, "APPLY", ThemeManager.PILL_PRIMARY)
        apply.setOnClickListener {
            hideKeyboard(et)
            onCommit(et.text.toString())
        }
        row.addView(et, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(apply, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(8) })
        return row
    }

    private fun hideKeyboard(v: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun formatCps(ms: Long): String = String.format(Locale.US, "%.1f", 1000.0 / ms)

    // ---- screen skeleton --------------------------------------------------------------------

    private fun buildRoot(): View {
        val scroll = ScrollView(this)
        scroll.background = ThemeManager.appBackground()
        scroll.isFillViewport = true
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(26), dp(16), dp(40))
        scroll.addView(col, ViewGroup.LayoutParams(MATCH, WRAP))

        col.addView(buildHeader())
        dashboardBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        configBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(dashboardBox, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(configBox, LinearLayout.LayoutParams(MATCH, WRAP))

        val settings = ThemeManager.pill(this, "SETTINGS", ThemeManager.PILL_NORMAL)
        settings.setOnClickListener { showSettings() }
        col.addView(settings, lpTop(18))
        return scroll
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = ImageView(this)
        logo.setImageResource(R.drawable.ic_neon_logo)
        row.addView(logo, LinearLayout.LayoutParams(dp(84), dp(84)))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val name = label("NEON TAP", 30f, ThemeManager.CYAN, true)
        name.letterSpacing = 0.12f
        val w = name.paint.measureText("NEON TAP") * 1.15f
        name.paint.shader = LinearGradient(0f, 0f, w, 0f, ThemeManager.CYAN, ThemeManager.VIOLET, Shader.TileMode.CLAMP)
        val sub = label("FLOATING AUTO-CLICKER", 11f, ThemeManager.MUTED)
        sub.letterSpacing = 0.2f
        col.addView(name)
        col.addView(sub)
        row.addView(col)
        return row
    }

    // ---- dashboard + setup + controls ---------------------------------------------------------

    private fun isAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val cn = ComponentName(this, AccessibilityAutomationService::class.java)
        return enabled.split(':').any {
            it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true)
        }
    }

    private fun renderDashboard() {
        dashboardBox.removeAllViews()
        val overlayOk = Settings.canDrawOverlays(this)
        val accConnected = AccessibilityAutomationService.instance != null
        val accEnabled = isAccessibilityEnabled()
        val overlayRunning = OverlayService.instance != null
        val all = repo.loadButtons()
        val cfg = all[selected - 1]

        val dash = card()
        dash.addView(sectionTitle("DASHBOARD"))
        dash.addView(statusRow("Display over other apps", if (overlayOk) "GRANTED" else "MISSING", overlayOk))
        dash.addView(
            statusRow(
                "Accessibility service",
                when {
                    accConnected -> "CONNECTED"
                    accEnabled -> "ENABLED · NOT CONNECTED"
                    else -> "OFF"
                },
                accConnected
            )
        )
        dash.addView(statusRow("Floating overlay", if (overlayRunning) "RUNNING" else "STOPPED", overlayRunning))
        dash.addView(statusRow("Action buttons configured", "${all.count { it.enabled }} / 4", null))
        dash.addView(statusRow("Button ${cfg.id} mode", cfg.mode.label.uppercase(), null))
        dash.addView(statusRow("Button ${cfg.id} interval", "${cfg.intervalMs} ms · ≈ ${formatCps(cfg.intervalMs)}/s", null))
        val autoRow = statusRow("Active automation", "IDLE", null)
        autoStatusView = autoRow.getChildAt(1) as TextView
        dash.addView(autoRow)
        dashboardBox.addView(dash)

        if (!overlayOk || !accConnected) {
            dashboardBox.addView(buildSetupCard(overlayOk, accConnected))
        }
        dashboardBox.addView(buildControlsCard(overlayRunning))
        updateLiveStatus()
    }

    private fun buildSetupCard(overlayOk: Boolean, accConnected: Boolean): View {
        val c = card()
        c.addView(sectionTitle("SETUP REQUIRED"))
        c.addView(
            label(
                "NEON TAP needs two Android permissions before it can tap for you. You'll see an explanation before each Settings screen opens.",
                13f, ThemeManager.MUTED
            )
        )
        if (!overlayOk) {
            c.addView(label("1 · Display over other apps", 14f, ThemeManager.TEXT, true), lpTop(12))
            c.addView(label("Lets NEON TAP draw its floating buttons above other apps.", 12f, ThemeManager.MUTED))
            val b = ThemeManager.pill(this, "GRANT OVERLAY PERMISSION", ThemeManager.PILL_NORMAL)
            b.setOnClickListener { explainOverlay() }
            c.addView(b, lpTop(8))
        }
        if (!accConnected) {
            c.addView(label("2 · Accessibility service", 14f, ThemeManager.TEXT, true), lpTop(12))
            c.addView(
                label(
                    "Android only lets accessibility services send taps on your behalf. NEON TAP never reads your screen.",
                    12f, ThemeManager.MUTED
                )
            )
            c.addView(
                label(
                    "If the switch is greyed out (\"Restricted setting\"): Settings → Apps → NEON TAP → ⋮ menu → Allow restricted settings, then try again.",
                    12f, ThemeManager.WARN
                ),
                lpTop(4)
            )
            val b = ThemeManager.pill(this, "ENABLE ACCESSIBILITY SERVICE", ThemeManager.PILL_NORMAL)
            b.setOnClickListener { explainAccessibility() }
            c.addView(b, lpTop(8))
        }
        c.addView(
            label(
                "While the overlay runs, Android shows a notification (required for foreground services).",
                12f, ThemeManager.MUTED
            ),
            lpTop(12)
        )
        return c
    }

    private fun buildControlsCard(overlayRunning: Boolean): View {
        val c = card()
        c.addView(sectionTitle("CONTROL"))
        val start = ThemeManager.pill(
            this,
            if (overlayRunning) "STOP OVERLAY" else "START OVERLAY",
            if (overlayRunning) ThemeManager.PILL_NORMAL else ThemeManager.PILL_PRIMARY
        )
        start.textSize = 15f
        start.setPadding(dp(12), dp(15), dp(12), dp(15))
        start.setOnClickListener { onStartStopClicked() }
        c.addView(start, lpTop(2))

        val stopAll = ThemeManager.pill(this, "EMERGENCY STOP ALL", ThemeManager.PILL_DANGER)
        stopAll.setOnClickListener {
            engine.stopAll()
            toast("All automation stopped")
        }
        c.addView(stopAll, lpTop(10))
        return c
    }

    private fun explain(title: String, msg: String, action: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("Continue") { _, _ -> action() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun explainOverlay() {
        explain(
            "Display over other apps",
            "NEON TAP needs this to show its floating buttons on top of other apps.\n\nAndroid will open a Settings screen: find NEON TAP and switch it on."
        ) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    private fun explainAccessibility() {
        explain(
            "Accessibility service",
            "Android only allows taps on your behalf through an accessibility service. NEON TAP uses it solely to perform the taps you start, and never reads your screen.\n\nIn the next screen open NEON TAP and switch it on."
        ) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun onStartStopClicked() {
        if (OverlayService.instance != null) {
            OverlayService.stop(this)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            explainOverlay()
            return
        }
        if (AccessibilityAutomationService.instance == null) {
            explainAccessibility()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
        }
        OverlayService.start(this)
    }

    private fun updateLiveStatus() {
        val ids = engine.activeIds().sorted()
        autoStatusView?.let {
            if (ids.isEmpty()) {
                it.text = "IDLE"
                it.setTextColor(ThemeManager.MUTED)
            } else {
                it.text = "ACTIVE · " + ids.joinToString(" ") { n -> "#$n" }
                it.setTextColor(ThemeManager.GOOD)
            }
        }
        measuredView?.text = measuredText()
    }

    private fun measuredText(): String {
        val c = engine.lastCps(selected)
        return if (c <= 0.0) "Measured: not run yet"
        else "Measured: ${String.format(Locale.US, "%.1f", c)} clicks/s (last run)"
    }

    // ---- per-button configuration ---------------------------------------------------------------

    private fun updateCfg(block: (ButtonConfig) -> Unit) {
        val c = repo.getButton(selected)
        block(c)
        repo.updateButton(c)
        OverlayService.instance?.refresh()
        renderDashboard()
        renderConfig()
    }

    private fun modeDescription(m: ClickMode): String = when (m) {
        ClickMode.HOLD -> "Press and hold the floating button to tap continuously. Release to stop."
        ClickMode.TOGGLE -> "Tap once to start, tap again to stop. The button glows while active."
        ClickMode.SINGLE -> "One press = one tap at the saved target."
        ClickMode.BURST -> "One press runs a fixed number of taps, then stops. Press again to cancel."
    }

    private fun renderConfig() {
        configBox.removeAllViews()
        intervalEdit = null
        val all = repo.loadButtons()
        val cfg = all[selected - 1]

        // 1) Button selector + enable
        val c1 = card()
        c1.addView(sectionTitle("ACTION BUTTONS"))
        val names = all.map { if (it.enabled) "${it.id} ●" else "${it.id}" }
        c1.addView(chipGrid(names, selected - 1, 4) { idx ->
            selected = idx + 1
            repo.selectedButton = selected
            renderDashboard()
            renderConfig()
        })
        val sw = SwitchCompat(this)
        sw.text = "Button ${cfg.id} enabled"
        sw.setTextColor(ThemeManager.TEXT)
        sw.isChecked = cfg.enabled
        sw.setOnCheckedChangeListener { _, checked -> updateCfg { it.enabled = checked } }
        c1.addView(sw, lpTop(8))
        c1.addView(
            label("Every button has its own target, mode, speed, burst count, size and position.", 12f, ThemeManager.MUTED),
            lpTop(6)
        )
        configBox.addView(c1)

        // 2) Mode
        val c2 = card()
        c2.addView(sectionTitle("CLICK MODE · BUTTON ${cfg.id}"))
        val modes = ClickMode.values()
        c2.addView(chipGrid(modes.map { it.label.uppercase() }, cfg.mode.ordinal, 2) { idx ->
            updateCfg { it.mode = modes[idx] }
        })
        c2.addView(label(modeDescription(cfg.mode), 12f, ThemeManager.MUTED), lpTop(6))
        if (cfg.mode == ClickMode.BURST) {
            c2.addView(label("Burst count (1–${Limits.MAX_BURST})", 12f, ThemeManager.TEXT, true), lpTop(10))
            c2.addView(numberEditor(cfg.burstCount.toString(), "taps", null) { text ->
                val v = text.toIntOrNull()
                if (v == null || v < 1 || v > Limits.MAX_BURST) toast("Enter a number from 1 to ${Limits.MAX_BURST}")
                else updateCfg { it.burstCount = v }
            }, lpTop(4))
        }
        configBox.addView(c2)

        // 3) Speed
        val c3 = card()
        c3.addView(sectionTitle("CLICK SPEED · BUTTON ${cfg.id}"))
        val presets = SpeedPresets.presets
        val speedLabels = presets.map { "${it.first}\n${it.second} ms" } + "Custom"
        val presetIdx = presets.indexOfFirst { it.second == cfg.intervalMs }.let { if (it < 0) presets.size else it }
        c3.addView(chipGrid(speedLabels, presetIdx, 3) { idx ->
            if (idx < presets.size) {
                updateCfg { it.intervalMs = presets[idx].second }
            } else {
                intervalEdit?.requestFocus()
            }
        })
        c3.addView(label("Custom interval in ms (${Limits.MIN_INTERVAL_MS}–${Limits.MAX_INTERVAL_MS})", 12f, ThemeManager.TEXT, true), lpTop(10))
        c3.addView(numberEditor(cfg.intervalMs.toString(), "ms", { intervalEdit = it }) { text ->
            val v = text.toLongOrNull()
            if (v == null || v < Limits.MIN_INTERVAL_MS || v > Limits.MAX_INTERVAL_MS) {
                toast("Enter ${Limits.MIN_INTERVAL_MS}–${Limits.MAX_INTERVAL_MS} ms")
            } else {
                updateCfg { it.intervalMs = v }
            }
        }, lpTop(4))
        c3.addView(
            label(
                "Interval ${cfg.intervalMs} ms · ≈ ${formatCps(cfg.intervalMs)} clicks/s · ${SpeedPresets.nameFor(cfg.intervalMs)}",
                13f, ThemeManager.CYAN, true
            ),
            lpTop(10)
        )
        val measured = label(measuredText(), 12f, ThemeManager.MUTED)
        measuredView = measured
        c3.addView(measured, lpTop(2))
        c3.addView(
            label(
                "Android dispatches taps asynchronously, so very fast settings may run slower than configured. The measured rate is what your device actually achieved.",
                11f, ThemeManager.MUTED
            ),
            lpTop(4)
        )
        configBox.addView(c3)

        // 4) Size
        val c4 = card()
        c4.addView(sectionTitle("BUTTON SIZE · BUTTON ${cfg.id}"))
        val sizeLabel = label("${cfg.sizeDp} dp", 13f, ThemeManager.TEXT, true)
        c4.addView(sizeLabel)
        val bar = SeekBar(this)
        bar.max = Limits.MAX_SIZE_DP - Limits.MIN_SIZE_DP
        bar.progress = cfg.sizeDp - Limits.MIN_SIZE_DP
        bar.progressTintList = ColorStateList.valueOf(ThemeManager.CYAN)
        bar.thumbTintList = ColorStateList.valueOf(ThemeManager.MAGENTA)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                sizeLabel.text = "${progress + Limits.MIN_SIZE_DP} dp"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val p = seekBar?.progress ?: return
                updateCfg { it.sizeDp = p + Limits.MIN_SIZE_DP }
            }
        })
        c4.addView(bar, lpTop(4))
        configBox.addView(c4)

        // 5) Target
        val c5 = card()
        c5.addView(sectionTitle("TARGET · BUTTON ${cfg.id}"))
        val s = ScreenUtil.size(this)
        val landscapeNow = s[0] > s[1]
        if (cfg.hasTarget) {
            val x = (cfg.targetXFrac * s[0]).toInt()
            val y = (cfg.targetYFrac * s[1]).toInt()
            val orient = if (cfg.targetLandscape) "landscape" else "portrait"
            c5.addView(label("Saved: X $x · Y $y ($orient)", 13f, ThemeManager.GOOD, true))
            if (cfg.targetLandscape != landscapeNow) {
                c5.addView(
                    label("Saved in $orient but the screen is rotated. Re-save the target in this orientation.", 12f, ThemeManager.WARN),
                    lpTop(4)
                )
            }
        } else {
            c5.addView(label("No target saved. The button cannot click until you set one.", 13f, ThemeManager.WARN, true))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val set = ThemeManager.pill(this, if (cfg.hasTarget) "MOVE TARGET" else "ADD TARGET", ThemeManager.PILL_PRIMARY)
        set.setOnClickListener { beginTargetEdit() }
        row.addView(set, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(4) })
        if (cfg.hasTarget) {
            val del = ThemeManager.pill(this, "DELETE TARGET", ThemeManager.PILL_NORMAL)
            del.setOnClickListener { updateCfg { it.hasTarget = false } }
            row.addView(del, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(4) })
        }
        c5.addView(row, lpTop(10))
        c5.addView(
            label(
                "A marker appears over your screen. Drag it to the spot to tap, then press SAVE.",
                11f, ThemeManager.MUTED
            ),
            lpTop(6)
        )
        configBox.addView(c5)
    }

    private fun beginTargetEdit() {
        if (!Settings.canDrawOverlays(this)) {
            explainOverlay()
            return
        }
        val i = Intent(this, OverlayService::class.java)
            .setAction(OverlayService.ACTION_EDIT_TARGET)
            .putExtra(OverlayService.EXTRA_BUTTON_ID, selected)
        ContextCompat.startForegroundService(this, i)
        toast("Drag the marker to the spot you want, then tap SAVE.")
        moveTaskToBack(true)
    }

    // ---- settings -----------------------------------------------------------------------------------

    private fun showSettings() {
        val items = arrayOf(
            "Reset floating button positions",
            "Reset ALL configuration",
            "Privacy & permissions",
            "About NEON TAP"
        )
        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        repo.resetPositions()
                        OverlayService.instance?.refresh()
                        toast("Positions reset")
                    }
                    1 -> AlertDialog.Builder(this)
                        .setTitle("Reset all configuration?")
                        .setMessage("This clears all buttons, targets, speeds and positions.")
                        .setPositiveButton("Reset") { _, _ ->
                            repo.resetAll()
                            selected = 1
                            OverlayService.instance?.refresh()
                            renderDashboard()
                            renderConfig()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                    2 -> AlertDialog.Builder(this).setTitle("Privacy & permissions").setMessage(PRIVACY_TEXT).setPositiveButton("OK", null).show()
                    3 -> AlertDialog.Builder(this).setTitle("NEON TAP 1.0.0")
                        .setMessage("A floating, gaming-mouse style auto-clicker. Hold, toggle, single and burst modes with up to four independent buttons.\n\nAll automation is started by you and can be stopped at any time with STOP ALL.")
                        .setPositiveButton("OK", null).show()
                    else -> {}
                }
            }
            .show()
    }
}
