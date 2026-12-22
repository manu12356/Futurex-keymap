package com.keymapper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** The draggable ball. Tap it to open the small menu; drag it anywhere. */
class FloatingBall(private val ctx: Context, private val host: Host) {
    interface Host {
        fun onEdit()
        fun onNextLayout()
        fun onToggleMouse()
        fun onToggleMapper()
        fun onHide()
        fun layoutName(): String
        fun mouseOn(): Boolean
        fun mapperOn(): Boolean
        fun appName(): String
    }

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val d = ctx.resources.displayMetrics.density
    private val size = (50 * d).toInt()
    private var ballView: BallView? = null
    private var ballLp: WindowManager.LayoutParams? = null
    private var panel: Panel? = null
    private var land = false

    private fun screenW(): Int = ctx.resources.displayMetrics.widthPixels
    private fun screenH(): Int = ctx.resources.displayMetrics.heightPixels

    /** Keep the ball on screen after the phone turns (portrait and landscape have separate spots). */
    fun sync() {
        val v = ballView ?: return
        val lp = ballLp ?: return
        val nl = screenW() > screenH()
        val ox = lp.x
        val oy = lp.y
        if (nl != land) {
            land = nl
            lp.x = Store.ballX(nl)
            lp.y = Store.ballY(nl)
        }
        lp.x = lp.x.coerceIn(0, Math.max(0, screenW() - size))
        lp.y = lp.y.coerceIn(0, Math.max(0, screenH() - size))
        if (lp.x != ox || lp.y != oy) {
            try {
                wm.updateViewLayout(v, lp)
            } catch (e: Exception) {
            }
        }
    }

    private inner class BallView(c: Context) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val emoji = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 26 * d
        }

        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(size, size)

        override fun onDraw(c: Canvas) {
            val r = size / 2f
            paint.color = Color.parseColor("#CC16181D")
            c.drawCircle(r, r, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3 * d
            paint.color = ORANGE
            c.drawCircle(r, r, r - 2 * d, paint)
            paint.style = Paint.Style.FILL
            c.drawText("\uD83C\uDFAE", r, r + 9 * d, emoji)
        }
    }

    private inner class Panel(c: Context) : LinearLayout(c) {
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.action == MotionEvent.ACTION_OUTSIDE) closePanel()
            return super.onTouchEvent(e)
        }
    }

    fun show() {
        if (ballView != null) return
        val v = BallView(ctx)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        land = screenW() > screenH()
        lp.x = Store.ballX(land).coerceIn(0, Math.max(0, screenW() - size))
        lp.y = Store.ballY(land).coerceIn(0, Math.max(0, screenH() - size))
        var startX = 0f
        var startY = 0f
        var baseX = 0
        var baseY = 0
        var dragging = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX
                    startY = e.rawY
                    baseX = lp.x
                    baseY = lp.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - startX
                    val dy = e.rawY - startY
                    if (dragging || Math.abs(dx) > 10 * d || Math.abs(dy) > 10 * d) {
                        dragging = true
                        lp.x = baseX + dx.toInt()
                        lp.y = baseY + dy.toInt()
                        try {
                            wm.updateViewLayout(v, lp)
                        } catch (ex: Exception) {
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        Store.setBall(land, lp.x, lp.y)
                    } else if (panel != null) {
                        closePanel()
                    } else {
                        openPanel()
                    }
                }
            }
            true
        }
        try {
            wm.addView(v, lp)
            ballView = v
            ballLp = lp
        } catch (e: Exception) {
        }
    }

    fun hide() {
        closePanel()
        val v = ballView ?: return
        try {
            wm.removeView(v)
        } catch (e: Exception) {
        }
        ballView = null
        ballLp = null
    }

    /** Hide while the editor is open, show again afterwards. */
    fun setVisible(visible: Boolean) {
        ballView?.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) closePanel()
    }

    private fun item(text: String, onClick: () -> Unit): TextView {
        val t = TextView(ctx)
        t.text = text
        t.setTextColor(Color.WHITE)
        t.textSize = 15f
        t.typeface = Typeface.DEFAULT_BOLD
        t.setPadding((16 * d).toInt(), (11 * d).toInt(), (16 * d).toInt(), (11 * d).toInt())
        t.setOnClickListener {
            closePanel()
            onClick()
        }
        return t
    }

    private fun openPanel() {
        val bl = ballLp ?: return
        val p = Panel(ctx)
        p.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#F016181D"))
        bg.setStroke((2 * d).toInt(), ORANGE)
        bg.cornerRadius = 12 * d
        p.background = bg
        val head = TextView(ctx)
        head.text = host.appName()
        head.setTextColor(ORANGE)
        head.textSize = 12f
        head.setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), 0)
        p.addView(head)
        p.addView(item("Edit controls") { host.onEdit() })
        p.addView(item("Layout: " + host.layoutName() + "  \u25B6") { host.onNextLayout() })
        p.addView(item("Virtual mouse: " + (if (host.mouseOn()) "ON" else "OFF")) { host.onToggleMouse() })
        p.addView(item("Mapper: " + (if (host.mapperOn()) "ON" else "OFF")) { host.onToggleMapper() })
        p.addView(item("Hide ball") { host.onHide() })

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = bl.x + size + (6 * d).toInt()
        lp.y = Math.max(0, bl.y - (20 * d).toInt())
        try {
            wm.addView(p, lp)
            panel = p
        } catch (e: Exception) {
        }
    }

    fun closePanel() {
        val p = panel ?: return
        panel = null
        try {
            wm.removeView(p)
        } catch (e: Exception) {
        }
    }
}
