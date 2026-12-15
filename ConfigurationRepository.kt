package com.neontap.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Local-only persistence (SharedPreferences). Nothing is ever sent anywhere. */
class ConfigurationRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("neontap_config", Context.MODE_PRIVATE)

    var panelX: Int
        get() = prefs.getInt("panelX", -1)
        set(v) { prefs.edit().putInt("panelX", v).apply() }

    var panelY: Int
        get() = prefs.getInt("panelY", -1)
        set(v) { prefs.edit().putInt("panelY", v).apply() }

    var panelCollapsed: Boolean
        get() = prefs.getBoolean("panelCollapsed", false)
        set(v) { prefs.edit().putBoolean("panelCollapsed", v).apply() }

    var selectedButton: Int
        get() = prefs.getInt("selected", 1).coerceIn(1, 4)
        set(v) { prefs.edit().putInt("selected", v.coerceIn(1, 4)).apply() }

    fun loadButtons(): MutableList<ButtonConfig> {
        val result = MutableList(4) { defaultFor(it + 1) }
        val raw = prefs.getString("buttons", null) ?: return result
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optInt("id", 0)
                if (id in 1..4) result[id - 1] = fromJson(id, o)
            }
        } catch (e: Exception) {
            // Corrupt data: fall back to defaults for anything unreadable.
        }
        return result
    }

    fun saveButtons(list: List<ButtonConfig>) {
        val arr = JSONArray()
        for (b in list) arr.put(toJson(b))
        prefs.edit().putString("buttons", arr.toString()).apply()
    }

    fun getButton(id: Int): ButtonConfig = loadButtons()[id - 1]

    fun updateButton(cfg: ButtonConfig) {
        val l = loadButtons()
        l[cfg.id - 1] = cfg
        saveButtons(l)
    }

    fun updatePosition(id: Int, x: Int, y: Int) {
        val l = loadButtons()
        l[id - 1].posX = x
        l[id - 1].posY = y
        saveButtons(l)
    }

    fun resetPositions() {
        val l = loadButtons()
        for (b in l) { b.posX = -1; b.posY = -1 }
        saveButtons(l)
        panelX = -1
        panelY = -1
    }

    fun resetAll() {
        prefs.edit().clear().apply()
    }

    private fun defaultFor(id: Int): ButtonConfig = ButtonConfig(
        id = id,
        enabled = id == 1,
        mode = when (id) {
            1 -> ClickMode.HOLD
            2 -> ClickMode.TOGGLE
            3 -> ClickMode.SINGLE
            else -> ClickMode.BURST
        },
        intervalMs = if (id == 1 || id == 4) 100L else 250L
    )

    private fun toJson(b: ButtonConfig): JSONObject = JSONObject().apply {
        put("id", b.id)
        put("enabled", b.enabled)
        put("mode", b.mode.name)
        put("intervalMs", b.intervalMs)
        put("burstCount", b.burstCount)
        put("sizeDp", b.sizeDp)
        put("hasTarget", b.hasTarget)
        put("tx", b.targetXFrac.toDouble())
        put("ty", b.targetYFrac.toDouble())
        put("land", b.targetLandscape)
        put("posX", b.posX)
        put("posY", b.posY)
    }

    private fun fromJson(id: Int, o: JSONObject): ButtonConfig {
        val d = defaultFor(id)
        val mode = try {
            ClickMode.valueOf(o.optString("mode", d.mode.name))
        } catch (e: Exception) {
            d.mode
        }
        return ButtonConfig(
            id = id,
            enabled = o.optBoolean("enabled", d.enabled),
            mode = mode,
            intervalMs = o.optLong("intervalMs", d.intervalMs).coerceIn(Limits.MIN_INTERVAL_MS, Limits.MAX_INTERVAL_MS),
            burstCount = o.optInt("burstCount", d.burstCount).coerceIn(1, Limits.MAX_BURST),
            sizeDp = o.optInt("sizeDp", d.sizeDp).coerceIn(Limits.MIN_SIZE_DP, Limits.MAX_SIZE_DP),
            hasTarget = o.optBoolean("hasTarget", false),
            targetXFrac = o.optDouble("tx", 0.5).toFloat().coerceIn(0f, 1f),
            targetYFrac = o.optDouble("ty", 0.5).toFloat().coerceIn(0f, 1f),
            targetLandscape = o.optBoolean("land", false),
            posX = o.optInt("posX", -1),
            posY = o.optInt("posY", -1)
        )
    }
}
