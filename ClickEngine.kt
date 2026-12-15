package com.neontap.app

import android.os.Handler
import android.util.Log
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/** Abstraction over "perform one tap". Implemented by the AccessibilityService. */
interface GestureDispatcher {
    /**
     * Queue one tap. Returns false if it could not be queued. When true is returned,
     * [onResult] is invoked exactly once on the main thread (true = completed).
     */
    fun dispatchTap(x: Float, y: Float, durationMs: Long, onResult: (Boolean) -> Unit): Boolean
}

/** maxTaps == 0 means "unlimited". */
data class TapSpec(val x: Float, val y: Float, val intervalMs: Long, val maxTaps: Int = 0)

enum class StopReason { USER, COMPLETED, ERROR, SERVICE_LOST }

interface EngineListener {
    fun onStateChanged(id: Int, active: Boolean, reason: StopReason?)
    fun onStats(id: Int, cps: Double) {}
}

/**
 * UI-independent click scheduler. Main-thread only.
 *
 * Safety rules:
 *  - at most ONE gesture is in flight at any time (shared by all buttons) -> never overlapping dispatches
 *  - the next tap is scheduled only after the previous gesture's completion callback
 *  - each session owns at most one pending runnable -> no unbounded queues
 *  - no catch-up bursts: if the system is slower than the interval, the effective interval grows
 *  - repeated cancelled/failed gestures stop the session
 *
 * Android note: dispatchGesture() documents that any gesture in progress (the user's, ours or another
 * service's) is cancelled when a gesture is dispatched, and a real touch arriving while our gesture is
 * in flight cancels OUR gesture. A cancelled tap is therefore an expected result while the user also
 * touches the screen, not an error: it is retried after a short back-off. Only a long unbroken run of
 * cancellations (a target app that refuses injected input) stops the session.
 */
class ClickEngine(private val dispatcherProvider: () -> GestureDispatcher?) {

    private class Session(val id: Int, val spec: TapSpec) {
        var running = true
        var fired = 0
        var failures = 0
        var startedAt = 0L
        var nextDue = 0L
        var statAt = 0L
        var statFired = 0
        lateinit var tick: Runnable
    }

    private val handler = Handler(Looper.getMainLooper())
    private val sessions = LinkedHashMap<Int, Session>()
    private val listeners = CopyOnWriteArrayList<EngineListener>()
    private val cps = HashMap<Int, Double>()

    private var busy = false
    private var busySince = 0L
    private var gen = 0

    fun addListener(l: EngineListener) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: EngineListener) {
        listeners.remove(l)
    }

    fun isActive(id: Int): Boolean = sessions.containsKey(id)
    fun activeCount(): Int = sessions.size
    fun activeIds(): Set<Int> = sessions.keys.toSet()
    fun lastCps(id: Int): Double = cps[id] ?: 0.0

    /** Starts immediately (first tap fires synchronously). Returns false if it can't start. */
    fun start(id: Int, spec: TapSpec): Boolean {
        if (sessions.containsKey(id)) return false
        if (dispatcherProvider() == null) return false
        val s = Session(id, spec)
        s.tick = Runnable { fire(s) }
        s.startedAt = SystemClock.uptimeMillis()
        s.nextDue = s.startedAt
        sessions[id] = s
        cps[id] = 0.0
        for (l in listeners) l.onStateChanged(id, true, null)
        fire(s)
        return true
    }

    fun stop(id: Int, reason: StopReason = StopReason.USER) {
        val s = sessions.remove(id) ?: return
        s.running = false
        handler.removeCallbacks(s.tick)
        val elapsed = SystemClock.uptimeMillis() - s.startedAt
        if (s.fired >= 2 && (cps[id] ?: 0.0) <= 0.0 && elapsed > 0) {
            cps[id] = s.fired * 1000.0 / elapsed
        }
        for (l in listeners) l.onStateChanged(id, false, reason)
    }

    fun stopAll(reason: StopReason = StopReason.USER) {
        for (id in sessions.keys.toList()) stop(id, reason)
        if (reason == StopReason.SERVICE_LOST || reason == StopReason.ERROR) {
            gen++
            busy = false
        }
    }

    private fun fire(s: Session) {
        if (!s.running) return
        val now = SystemClock.uptimeMillis()
        if (busy && now - busySince > WATCHDOG_MS) {
            // The completion callback never arrived; recover instead of hanging forever.
            gen++
            busy = false
        }
        if (busy) {
            handler.postDelayed(s.tick, 2L)
            return
        }
        val d = dispatcherProvider()
        if (d == null) {
            stop(s.id, StopReason.SERVICE_LOST)
            return
        }
        val myGen = ++gen
        busy = true
        busySince = now
        val tapMs = (s.spec.intervalMs / 2).coerceIn(1L, 40L)
        val queued = try {
            d.dispatchTap(s.spec.x, s.spec.y, tapMs) { ok -> onGestureResult(s, myGen, ok) }
        } catch (e: Exception) {
            false
        }
        if (!queued) {
            busy = false
            stop(s.id, StopReason.ERROR)
        }
    }

    private fun onGestureResult(s: Session, myGen: Int, ok: Boolean) {
        if (myGen != gen) return
        busy = false
        if (!s.running) return
        if (ok) {
            s.failures = 0
            s.fired++
            updateStats(s)
        } else {
            s.failures++
            Log.d(TAG, "session ${s.id}: tap cancelled (${s.failures} in a row)")
            if (s.failures >= MAX_CONSECUTIVE_FAILURES) {
                stop(s.id, StopReason.ERROR)
                return
            }
        }
        if (s.spec.maxTaps > 0 && s.fired >= s.spec.maxTaps) {
            stop(s.id, StopReason.COMPLETED)
            return
        }
        val now = SystemClock.uptimeMillis()
        s.nextDue += s.spec.intervalMs
        if (s.nextDue < now) s.nextDue = now
        // After a cancelled tap (usually the user touching the game) don't hammer the input pipeline.
        if (!ok && s.nextDue < now + CANCEL_BACKOFF_MS) s.nextDue = now + CANCEL_BACKOFF_MS
        val delay = s.nextDue - now
        if (delay <= 0L) handler.post(s.tick) else handler.postDelayed(s.tick, delay)
    }

    private fun updateStats(s: Session) {
        val now = SystemClock.uptimeMillis()
        if (s.statAt == 0L) {
            s.statAt = now
            s.statFired = s.fired
            return
        }
        val dt = now - s.statAt
        if (dt >= 500L) {
            val value = (s.fired - s.statFired) * 1000.0 / dt
            cps[s.id] = value
            s.statAt = now
            s.statFired = s.fired
            for (l in listeners) l.onStats(s.id, value)
        }
    }

    companion object {
        private const val WATCHDOG_MS = 2000L
        private const val MAX_CONSECUTIVE_FAILURES = 25
        private const val CANCEL_BACKOFF_MS = 30L
        private const val TAG = "NeonTap"
    }
}
