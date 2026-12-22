package com.keymapper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * Full-screen keymap editor drawn over the game: drag the round nodes to where
 * the game's on-screen buttons are. Works on a copy; Save keeps it, Cancel drops it.
 */
class EditorOverlay(private val ctx: Context, private val onDone: (Profile?) -> Unit) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: EditorView? = null

    val isOpen: Boolean get() = view != null

    fun show(p: Profile, appName: String) {
        if (view != null) return
        val v = EditorView(ctx, p.copy(), appName)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        try {
            wm.addView(v, lp)
            view = v
        } catch (e: Exception) {
            onDone(null)
        }
    }

    fun hide() {
        val v = view ?: return
        view = null
        try {
            wm.removeView(v)
        } catch (e: Exception) {
        }
    }

    private fun finish(save: Boolean, p: Profile) {
        hide()
        onDone(if (save) p else null)
    }

    private class Btn(val id: Int, val label: String) {
        val rect = RectF()
    }

    private inner class EditorView(c: Context, val p: Profile, val appName: String) : View(c) {
        private val d = resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        private val btns = ArrayList<Btn>()
        private var sel: String? = null
        private var dragging = false

        private fun layout(): Layout = p.layouts[p.active]

        private fun build(w: Float, h: Float) {
            btns.clear()
            var x = 8 * d
            val top = 8 * d
            val bh = 38 * d
            fun add(id: Int, label: String, bw: Float, atRight: Boolean = false) {
                val b = Btn(id, label)
                if (atRight) {
                    b.rect.set(w - 8 * d - bw, top, w - 8 * d, top + bh)
                } else {
                    b.rect.set(x, top, x + bw, top + bh)
                    x += bw + 6 * d
                }
                btns.add(b)
            }
            add(1, "Exit", 70 * d)
            add(2, "Save & Exit", 120 * d, true)
            x = 8 * d
            val row2 = 54 * d
            fun add3(id: Int, label: String, bw: Float) {
                val b = Btn(id, label)
                b.rect.set(x, row2, x + bw, row2 + bh)
                x += bw + 6 * d
                btns.add(b)
            }
            add3(3, "\u2039", 38 * d)
            x += 80 * d                  // room for the layout name
            add3(4, "\u203A", 38 * d)
            add3(5, "+ Layout", 76 * d)
            add3(6, "Del", 56 * d)

            val s = sel
            if (s != null) {
                var sx = 8 * d
                val y = 100 * d
                fun add2(id: Int, label: String, bw: Float) {
                    val b = Btn(id, label)
                    b.rect.set(sx, y, sx + bw, y + bh)
                    sx += bw + 6 * d
                    btns.add(b)
                }
                if (Keys.isRing(s)) {
                    add2(10, "Size -", 76 * d)
                    add2(11, "Size +", 76 * d)
                }
                add2(12, "Remove", 84 * d)
            }

            val cw = 62 * d
            val ch = 36 * d
            val gap = 6 * d
            val perRow = Math.max(1, ((w - 12 * d) / (cw + gap)).toInt())
            val keys = Keys.ALL
            val rows = (keys.size + perRow - 1) / perRow
            val y0 = h - 8 * d - rows * (ch + gap)
            for (i in keys.indices) {
                val b = Btn(100 + i, Keys.label(keys[i]))
                val col = i % perRow
                val row = i / perRow
                val bx = 6 * d + col * (cw + gap)
                val by = y0 + row * (ch + gap)
                b.rect.set(bx, by, bx + cw, by + ch)
                btns.add(b)
            }
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            build(w.toFloat(), h.toFloat())
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            c.drawColor(Color.parseColor("#88000000"))

            // nodes
            for (n in layout().nodes) {
                val cx = (n.x * w).toFloat()
                val cy = (n.y * h).toFloat()
                val selected = n.key == sel
                if (Keys.isRing(n.key)) {
                    line.color = if (selected) Color.WHITE else ORANGE
                    line.strokeWidth = (if (selected) 4f else 3f) * d
                    c.drawCircle(cx, cy, (n.r * h).toFloat(), line)
                }
                fill.color = if (n.key == Keys.PAUSE) Color.parseColor("#CCDD3333") else Color.parseColor("#DDFF8A00")
                c.drawCircle(cx, cy, 24 * d, fill)
                if (selected) {
                    line.color = Color.WHITE
                    line.strokeWidth = 4 * d
                    c.drawCircle(cx, cy, 24 * d, line)
                }
                text.color = Color.BLACK
                text.textSize = (if (n.key.length > 3) 10f else 15f) * d
                c.drawText(Keys.label(n.key), cx, cy + 5 * d, text)
            }

            // header text
            text.color = ORANGE
            text.textSize = 14 * d
            val lay = layout()
            val nameX = btns.firstOrNull { it.id == 3 }?.rect?.right ?: 0f
            c.drawText(lay.name, nameX + 43 * d, 54 * d + 24 * d, text)
            text.color = Color.WHITE
            text.textSize = 12 * d
            text.textAlign = Paint.Align.LEFT
            val hint = if (sel == null) "Editing: $appName.  Tap a key below to add it, then drag it onto the game's button."
            else "Selected: ${Keys.label(sel!!)}.  Drag it to the right place."
            c.drawText(hint, 8 * d, 100 * d + 38 * d + 22 * d, text)
            text.textAlign = Paint.Align.CENTER

            // buttons
            for (b in btns) {
                val isKey = b.id >= 100
                val key = if (isKey) Keys.ALL[b.id - 100] else ""
                val present = isKey && lay.find(key) != null
                val chosen = isKey && key == sel
                fill.color = when {
                    chosen -> Color.WHITE
                    present -> Color.parseColor("#99FF8A00")
                    else -> Color.parseColor("#EE16181D")
                }
                c.drawRoundRect(b.rect, 8 * d, 8 * d, fill)
                line.color = ORANGE
                line.strokeWidth = 1.5f * d
                c.drawRoundRect(b.rect, 8 * d, 8 * d, line)
                text.color = if (chosen || present) Color.BLACK else Color.WHITE
                text.textSize = (if (isKey) 12f else 14f) * d
                c.drawText(b.label, b.rect.centerX(), b.rect.centerY() + 5 * d, text)
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            val w = width.toFloat()
            val h = height.toFloat()
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    for (b in btns) {
                        if (b.rect.contains(e.x, e.y)) {
                            press(b.id)
                            return true
                        }
                    }
                    var hit: Node? = null
                    for (n in layout().nodes) {
                        val dx = e.x - n.x * w
                        val dy = e.y - n.y * h
                        if (Math.hypot(dx, dy) < 30 * d) hit = n
                    }
                    sel = hit?.key
                    dragging = hit != null
                    build(w, h)
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    val s = sel
                    if (dragging && s != null) {
                        val n = layout().find(s)
                        if (n != null) {
                            n.x = (e.x / w).toDouble().coerceIn(0.02, 0.98)
                            n.y = (e.y / h).toDouble().coerceIn(0.02, 0.98)
                            invalidate()
                        }
                    }
                }
                MotionEvent.ACTION_UP -> dragging = false
            }
            return true
        }

        private fun press(id: Int) {
            val lay = layout()
            when (id) {
                1 -> finish(false, p)
                2 -> finish(true, p)
                3 -> {
                    p.active = (p.active - 1 + p.layouts.size) % p.layouts.size
                    sel = null
                }
                4 -> {
                    p.active = (p.active + 1) % p.layouts.size
                    sel = null
                }
                5 -> {
                    p.layouts.add(Layout("Layout " + (p.layouts.size + 1)))
                    p.active = p.layouts.size - 1
                    sel = null
                }
                6 -> if (p.layouts.size > 1) {
                    p.layouts.removeAt(p.active)
                    p.active = p.active.coerceIn(0, p.layouts.size - 1)
                    sel = null
                }
                10, 11 -> {
                    val n = sel?.let { lay.find(it) }
                    if (n != null) n.r = (n.r + (if (id == 11) 0.02 else -0.02)).coerceIn(0.04, 0.45)
                }
                12 -> {
                    val s = sel
                    if (s != null) lay.nodes.removeAll { it.key == s }
                    sel = null
                }
                else -> {
                    val key = Keys.ALL[id - 100]
                    if (lay.find(key) == null) {
                        val px = if (key == Keys.PAUSE) 0.95 else 0.5
                        val py = if (key == Keys.PAUSE) 0.08 else 0.5
                        lay.nodes.add(Node(key, px, py, Profile.defaultRadius(key)))
                    }
                    sel = key
                }
            }
            build(width.toFloat(), height.toFloat())
            invalidate()
        }
    }
}
