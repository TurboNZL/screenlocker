package com.example.screenlocker

import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Single/multi-target auto clicker. Numbered markers are dragged onto whatever should be tapped;
 * a small floating panel starts/stops, adds/removes markers and closes everything. With several
 * markers they are tapped in order, one per interval.
 */
class AutoClicker(private val svc: ScreenLockerService) {
    private class Target(val view: TextView, val lp: WindowManager.LayoutParams)

    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val d = svc.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = svc.getSharedPreferences("p", Context.MODE_PRIVATE)
    private val tsize = (48 * d).toInt()
    private val targets = mutableListOf<Target>()
    private var panel: LinearLayout? = null
    private var playBtn: TextView? = null
    private var running = false
    private var idx = 0
    private var taps = 0
    private var interval = 500L

    val isShown get() = panel != null

    private fun flags(touchable: Boolean) =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)

    private fun params(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags(true), PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    fun show() {
        if (panel != null) return
        val (sw, sh) = screenSize(svc)
        val saved = mutableListOf<Pair<Int, Int>>()
        for (s in (prefs.getString("ac_targets", "") ?: "").split(";")) {
            val xy = s.split(",")
            val x = xy.getOrNull(0)?.toIntOrNull(); val y = xy.getOrNull(1)?.toIntOrNull()
            if (x != null && y != null) saved += x to y
        }
        if (saved.isEmpty()) saved += (sw - tsize) / 2 to (sh - tsize) / 2
        saved.forEach { addTarget(it.first, it.second) }
        addPanel(sw, sh)
    }

    private fun addTarget(x: Int, y: Int) {
        val tv = TextView(svc).apply {
            gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 16f
            text = "${targets.size + 1}"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(0xAAE53935.toInt()); setStroke((2 * d).toInt(), Color.WHITE)
            }
        }
        val lp = params(tsize, tsize).apply { this.x = x; this.y = y }
        drag(tv, lp, tv) { savePositions() }
        wm.addView(tv, lp)
        targets += Target(tv, lp)
    }

    private fun addPanel(sw: Int, sh: Int) {
        val bar = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply { setColor(0xEE222222.toInt()); cornerRadius = 40 * d }
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
        }
        val lp = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
        lp.x = (16 * d).toInt(); lp.y = sh / 5

        val handle = cell("☰") {}
        val play = cell("▶") { if (running) stop() else start() }
        val add = cell("+") { addMore(sw, sh) }
        val remove = cell("−") { removeLast() }
        val close = cell("✕") { close() }
        listOf(handle, play, add, remove, close).forEach { bar.addView(it) }
        playBtn = play
        drag(handle, lp, bar) {}
        wm.addView(bar, lp)
        panel = bar
    }

    private fun cell(label: String, onClick: () -> Unit) = TextView(svc).apply {
        text = label; gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 20f
        layoutParams = LinearLayout.LayoutParams((46 * d).toInt(), (46 * d).toInt())
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.alpha = 0.4f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.alpha = 1f
            }
            false
        }
        setOnClickListener { onClick() }
    }

    private fun addMore(sw: Int, sh: Int) {
        if (running) return
        val n = targets.size
        addTarget(((sw - tsize) / 2 + n * 30 * d).toInt().coerceIn(0, sw - tsize), ((sh - tsize) / 2 + n * 30 * d).toInt().coerceIn(0, sh - tsize))
        savePositions()
    }

    private fun removeLast() {
        if (running || targets.size <= 1) return
        val t = targets.removeAt(targets.size - 1)
        runCatching { wm.removeView(t.view) }
        savePositions()
    }

    /** Drag [handle] to move the window of [window] described by [lp]. */
    private fun drag(handle: View, lp: WindowManager.LayoutParams, window: View, onDone: () -> Unit) {
        val (sw, sh) = screenSize(svc)
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        handle.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = ev.rawX; sy = ev.rawY; ox = lp.x; oy = lp.y; handle.alpha = 0.6f }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (ox + ev.rawX - sx).toInt().coerceIn(0, (sw - window.width).coerceAtLeast(0))
                    lp.y = (oy + ev.rawY - sy).toInt().coerceIn(0, (sh - window.height).coerceAtLeast(0))
                    runCatching { wm.updateViewLayout(window, lp) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { handle.alpha = 1f; onDone() }
            }
            true
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running || targets.isEmpty()) return
            val t = targets[idx % targets.size]; idx++
            val loc = IntArray(2)
            t.view.getLocationOnScreen(loc)
            val path = Path().apply { moveTo(loc[0] + tsize / 2f, loc[1] + tsize / 2f) }
            val g = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 40)).build()
            svc.dispatchGesture(g, null, null)
            taps++
            val max = prefs.getInt("ac_max", 0)
            if (max in 1..taps) { stop(); return }
            handler.postDelayed(this, interval)
        }
    }

    fun start() {
        if (running || targets.isEmpty()) return
        interval = prefs.getInt("ac_interval", 500).coerceAtLeast(50).toLong()
        running = true; idx = 0; taps = 0
        playBtn?.text = "⏸"
        // Markers must not catch the taps they send.
        targets.forEach {
            it.lp.flags = flags(false); it.view.alpha = 0.45f
            runCatching { wm.updateViewLayout(it.view, it.lp) }
        }
        handler.postDelayed(tick, 300)
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(tick)
        playBtn?.text = "▶"
        targets.forEach {
            it.lp.flags = flags(true); it.view.alpha = 1f
            runCatching { wm.updateViewLayout(it.view, it.lp) }
        }
    }

    private fun savePositions() {
        prefs.edit().putString("ac_targets", targets.joinToString(";") { "${it.lp.x},${it.lp.y}" }).apply()
    }

    fun close() {
        if (panel == null && targets.isEmpty()) return
        stop(); savePositions()
        targets.forEach { runCatching { wm.removeView(it.view) } }
        targets.clear()
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null; playBtn = null
    }
}
