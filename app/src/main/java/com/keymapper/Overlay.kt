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

/** Full-screen, see-through, touch-through picture of the layout menu and mouse cursor. */
class OverlayView(ctx: Context, private val st: UiState) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val emoji = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 44 * d
    }
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (st.menu) drawMenu(c, w, h)
        if (st.mouse) drawCursor(c, w, h)
    }

    private fun drawMenu(c: Canvas, w: Float, h: Float) {
        val items = st.menuItems
        if (items.isEmpty()) return
        val bw = Math.min(150 * d, (w * 0.9f) / items.size - 10 * d)
        val bh = 56 * d
        val total = items.size * (bw + 10 * d) - 10 * d
        val x0 = (w - total) / 2
        val y0 = h / 2 - bh / 2
        fill.color = PANEL
        rect.set(x0 - 24 * d, y0 - 60 * d, x0 + total + 24 * d, y0 + bh + 30 * d)
        c.drawRoundRect(rect, 14 * d, 14 * d, fill)
        text.color = ORANGE
        text.textSize = 14 * d
        c.drawText("CONTROL LAYOUTS   LB / RB move   A choose   B close", w / 2, y0 - 28 * d, text)
        for (i in items.indices) {
            val x = x0 + i * (bw + 10 * d)
            val sel = i == st.menuIndex
            rect.set(x, y0, x + bw, y0 + bh)
            fill.color = if (sel) ORANGE else DARK
            c.drawRoundRect(rect, 8 * d, 8 * d, fill)
            line.color = ORANGE
            line.strokeWidth = (if (sel) 3f else 1.5f) * d
            c.drawRoundRect(rect, 8 * d, 8 * d, line)
            text.color = if (sel) Color.BLACK else Color.WHITE
            text.textSize = 15 * d
            val label = items[i]
            c.drawText(if (label.length > 12) label.substring(0, 11) + "…" else label, rect.centerX(), rect.centerY() + 5 * d, text)
        }
    }

    /** The cursor is the emoji; its fingertip (top of the glyph) is the real touch point. */
    private fun drawCursor(c: Canvas, w: Float, h: Float) {
        val px = (st.cx * w).toFloat()
        val py = (st.cy * h).toFloat()
        c.drawText("\uD83D\uDD95", px, py + 36 * d, emoji)
        fill.color = ORANGE
        c.drawCircle(px, py, 3 * d, fill)
    }
}

/** 1x1 window that takes focus so we can read the controller's sticks. */
class FocusView(ctx: Context, private val onAxes: (Double, Double, Double, Double) -> Unit) : View(ctx) {
    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if ((e.source and (InputDevice.SOURCE_JOYSTICK or InputDevice.SOURCE_GAMEPAD)) != 0 && e.action == MotionEvent.ACTION_MOVE) {
            val lx = e.getAxisValue(MotionEvent.AXIS_X)
            val ly = e.getAxisValue(MotionEvent.AXIS_Y)
            val z = e.getAxisValue(MotionEvent.AXIS_Z)
            val rx = e.getAxisValue(MotionEvent.AXIS_RX)
            val rz = e.getAxisValue(MotionEvent.AXIS_RZ)
            val ry = e.getAxisValue(MotionEvent.AXIS_RY)
            val x = if (Math.abs(z) > Math.abs(rx)) z else rx     // right stick axes differ per pad
            val y = if (Math.abs(rz) > Math.abs(ry)) rz else ry
            onAxes(lx.toDouble(), ly.toDouble(), x.toDouble(), y.toDouble())
            return true
        }
        return super.onGenericMotionEvent(e)
    }
}

class OverlayManager(ctx: Context, st: UiState, private val onSticks: (Double, Double, Double, Double) -> Unit) : Ui {
    private val state = st
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var slx = 0.0
    private var sly = 0.0
    private var srx = 0.0
    private var sry = 0.0
    private val view = OverlayView(ctx, st)
    private val focus = FocusView(ctx) { a, b, c, d ->
        slx = a
        sly = b
        srx = c
        sry = d
    }
    private var focusShown = false
    private var looping = false
    private var tick = 0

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

    // runs about 60 times a second only while the stick window is shown
    private val loop = object : Runnable {
        override fun run() {
            if (!looping) return
            if (++tick % 30 == 0 && focusShown && !focus.hasFocus()) focus.requestFocus()
            onSticks(slx, sly, srx, sry)
            handler.postDelayed(this, 16)
        }
    }

    override fun changed() {
        view.invalidate()
        if (state.capture) showFocus() else hideFocus()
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
