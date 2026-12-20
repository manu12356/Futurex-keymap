package com.keymapper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

val ORANGE: Int = Color.parseColor("#FF8A00")
val DARK: Int = Color.parseColor("#16181D")
val PANEL: Int = Color.parseColor("#E6232630")

/** Full-screen, see-through, touch-through picture of the menu / backpack. */
class OverlayView(ctx: Context) : View(ctx) {
    var state: UiState? = null
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun box(c: Canvas, r: RectF, selected: Boolean, label: String?, textSize: Float) {
        fill.color = if (selected) ORANGE else DARK
        c.drawRoundRect(r, 8 * d, 8 * d, fill)
        line.color = ORANGE
        line.strokeWidth = (if (selected) 3f else 1.5f) * d
        c.drawRoundRect(r, 8 * d, 8 * d, line)
        if (label != null) {
            text.color = if (selected) Color.BLACK else Color.WHITE
            text.textSize = textSize
            val shown = if (label.length > 10) label.substring(0, 9) + "…" else label
            c.drawText(shown, r.centerX(), r.centerY() + textSize / 3, text)
        }
    }

    override fun onDraw(c: Canvas) {
        val s = state ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (s.mode == NORMAL) {
            if (s.mouse) drawCursor(c, s, w, h)
            return
        }

        if (s.mode == MENU) {
            val items = s.menuItems
            val bw = Math.min(150 * d, (w * 0.9f) / items.size - 10 * d)
            val bh = 56 * d
            val total = items.size * (bw + 10 * d) - 10 * d
            val x0 = (w - total) / 2
            val y0 = h / 2 - bh / 2
            fill.color = PANEL
            c.drawRoundRect(RectF(x0 - 24 * d, y0 - 60 * d, x0 + total + 24 * d, y0 + bh + 30 * d), 14 * d, 14 * d, fill)
            text.color = ORANGE
            text.textSize = 14 * d
            c.drawText("LAYOUTS   LB / RB move   A choose   B close", w / 2, y0 - 28 * d, text)
            for ((i, name) in items.withIndex()) {
                val x = x0 + i * (bw + 10 * d)
                box(c, RectF(x, y0, x + bw, y0 + bh), i == s.menuIndex, name, 15 * d)
            }
        } else {
            val lay = s.layout
            if (lay != null) {
                val rows = lay.getInt("rows")
                val cols = lay.getInt("cols")
                val gap = 8 * d
                val size = Math.min(Math.min(96 * d, (w * 0.9f) / cols - gap), (h * 0.62f) / rows - gap)
                val gw = cols * size + (cols - 1) * gap
                val gh = rows * size + (rows - 1) * gap
                val x0 = (w - gw) / 2
                val y0 = (h - gh) / 2
                fill.color = PANEL
                c.drawRoundRect(RectF(x0 - 20 * d, y0 - 50 * d, x0 + gw + 20 * d, y0 + gh + 20 * d), 14 * d, 14 * d, fill)
                text.color = ORANGE
                text.textSize = 13 * d
                c.drawText(lay.getString("name").uppercase() + "   LB/RB move   A use   B close   Home+A layouts   Home+X mouse", w / 2, y0 - 22 * d, text)
                val boxes = lay.getJSONObject("boxes")
                for (r in 0 until rows) for (col in 0 until cols) {
                    val x = x0 + col * (size + gap)
                    val y = y0 + r * (size + gap)
                    val b = boxes.optJSONObject("$r,$col")
                    box(c, RectF(x, y, x + size, y + size), r * cols + col == s.selected, b?.optString("label"), 12 * d)
                }
            }
        }
        if (s.mouse) drawCursor(c, s, w, h)
        if (s.paused) {
            text.color = ORANGE
            text.textSize = 16 * d
            c.drawText("GAME PAUSED", w / 2, 28 * d, text)
        }
    }

    private fun drawCursor(c: Canvas, s: UiState, w: Float, h: Float) {
        val px = (s.cx * w).toFloat()
        val py = (s.cy * h).toFloat()
        fill.color = ORANGE
        c.drawCircle(px, py, 9 * d, fill)
        line.color = Color.WHITE
        line.strokeWidth = 2 * d
        c.drawCircle(px, py, 14 * d, line)
    }
}

/** 1x1 window that takes focus so we can read the controller's sticks. */
class FocusView(ctx: Context, private val onAxes: (Double, Double, Double, Double) -> Unit) : View(ctx) {
    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if ((e.source and InputDevice.SOURCE_JOYSTICK) != 0 && e.action == MotionEvent.ACTION_MOVE) {
            val lx = e.getAxisValue(MotionEvent.AXIS_X)
            val ly = e.getAxisValue(MotionEvent.AXIS_Y)
            val z = e.getAxisValue(MotionEvent.AXIS_Z)
            val rx = e.getAxisValue(MotionEvent.AXIS_RX)
            val rz = e.getAxisValue(MotionEvent.AXIS_RZ)
            val ry = e.getAxisValue(MotionEvent.AXIS_RY)
            val x = if (Math.abs(z) > Math.abs(rx)) z else rx     // right stick, depends on pad
            val y = if (Math.abs(rz) > Math.abs(ry)) rz else ry
            onAxes(lx.toDouble(), ly.toDouble(), x.toDouble(), y.toDouble())
            return true
        }
        return super.onGenericMotionEvent(e)
    }
}

class OverlayManager(private val ctx: Context, private val onSticks: (Double, Double, Double, Double) -> Unit) : Ui {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var slx = 0.0
    private var sly = 0.0
    private var srx = 0.0
    private var sry = 0.0
    private val view = OverlayView(ctx)
    private val focus = FocusView(ctx) { a, b, c, d ->
        slx = a
        sly = b
        srx = c
        sry = d
    }
    private var focusShown = false
    private var looping = false

    init {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        wm.addView(view, lp)
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!looping) return
            onSticks(slx, sly, srx, sry)
            handler.postDelayed(this, 16)
        }
    }

    override fun setState(s: UiState) {
        view.state = s
        view.invalidate()
        if (s.capture) showFocus() else hideFocus()
    }

    private fun showFocus() {
        if (focusShown) return
        val lp = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        try {
            wm.addView(focus, lp)
            focusShown = true
            focus.post { focus.requestFocus() }
        } catch (e: Exception) {
        }
        slx = 0.0
        sly = 0.0
        srx = 0.0
        sry = 0.0
        if (!looping) {
            looping = true
            handler.removeCallbacks(loop)
            handler.post(loop)
        }
    }

    private fun hideFocus() {
        looping = false
        slx = 0.0
        sly = 0.0
        srx = 0.0
        sry = 0.0
        if (!focusShown) return
        try {
            wm.removeView(focus)
        } catch (e: Exception) {
        }
        focusShown = false
    }

    fun destroy() {
        hideFocus()
        try {
            wm.removeView(view)
        } catch (e: Exception) {
        }
    }
}
