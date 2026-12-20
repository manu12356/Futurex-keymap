package com.keymapper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper

/**
 * Android only lets an accessibility service send one gesture at a time, and a
 * new gesture cancels the old one. To hold several "fingers" at once (move
 * stick + aim stick + fire button) every finger is kept in ONE continuing
 * gesture that is re-sent in short pieces (about 50 ms each).
 *
 * Fingers have names: "L" move stick, "R" aim stick, "B<button>" button holds,
 * "T<n>" one-shot taps. Positions are fractions 0..1 of the screen.
 */
class TouchComposer(
    private val svc: AccessibilityService,
    private val screen: () -> Pair<Double, Double>
) {
    private class Ptr(var tx: Double, var ty: Double) {
        var lx = tx
        var ly = ty
        var stroke: GestureDescription.StrokeDescription? = null
        var ending = false
        var finalSent = false
    }

    private val ptrs = LinkedHashMap<String, Ptr>()
    private val handler = Handler(Looper.getMainLooper())
    private var inFlight = false
    private var tapSeq = 0

    companion object {
        const val PIECE_MS = 50L
    }

    fun down(id: String, x: Double, y: Double) {
        val p = ptrs[id]
        if (p != null) {
            p.ending = false
            p.finalSent = false
            p.tx = x
            p.ty = y
            return
        }
        ptrs[id] = Ptr(x, y)
        pump()
    }

    fun move(id: String, x: Double, y: Double) {
        val p = ptrs[id] ?: return
        p.tx = x
        p.ty = y
    }

    fun up(id: String) {
        val p = ptrs[id] ?: return
        p.ending = true
        pump()
    }

    fun tap(x: Double, y: Double, ms: Long) {
        val id = "T" + (tapSeq++)
        down(id, x, y)
        handler.postDelayed({ up(id) }, ms.coerceAtLeast(PIECE_MS))
    }

    fun swipe(x1: Double, y1: Double, x2: Double, y2: Double, ms: Long) {
        val id = "T" + (tapSeq++)
        down(id, x1, y1)
        handler.postDelayed({ move(id, x2, y2) }, PIECE_MS + 10)
        handler.postDelayed({ up(id) }, ms.coerceAtLeast(PIECE_MS * 3))
    }

    fun releaseAll() {
        for (p in ptrs.values) p.ending = true
        pump()
    }

    private fun pump() {
        if (inFlight || ptrs.isEmpty()) return
        val size = screen()
        val sw = size.first
        val sh = size.second
        val b = GestureDescription.Builder()
        var n = 0
        val max = GestureDescription.getMaxStrokeCount()
        for (p in ptrs.values) {
            if (n >= max) break
            val path = Path()
            path.moveTo((p.lx * sw).toFloat(), (p.ly * sh).toFloat())
            if (p.tx != p.lx || p.ty != p.ly) {
                path.lineTo((p.tx * sw).toFloat(), (p.ty * sh).toFloat())
            }
            val more = !p.ending
            val prev = p.stroke
            val s = if (prev == null) {
                GestureDescription.StrokeDescription(path, 0, PIECE_MS, more)
            } else {
                prev.continueStroke(path, 0, PIECE_MS, more)
            }
            b.addStroke(s)
            p.stroke = s
            p.lx = p.tx
            p.ly = p.ty
            p.finalSent = p.ending
            n++
        }
        inFlight = true
        val ok = try {
            svc.dispatchGesture(b.build(), object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    finished(false)
                }

                override fun onCancelled(g: GestureDescription?) {
                    finished(true)
                }
            }, null)
        } catch (e: Exception) {
            false
        }
        if (!ok) {
            inFlight = false
            ptrs.clear()
        }
    }

    private fun finished(cancelled: Boolean) {
        inFlight = false
        val it = ptrs.entries.iterator()
        while (it.hasNext()) {
            val p = it.next().value
            if (p.finalSent || (cancelled && p.ending)) {
                it.remove()
            } else if (cancelled) {
                p.stroke = null          // touch was lost: start it again
            }
        }
        if (ptrs.isNotEmpty()) handler.post { pump() }
    }
}
