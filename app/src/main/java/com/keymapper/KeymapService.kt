package com.keymapper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.InputDevice
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Reads controller buttons (before the game sees them), turns them into
 * screen taps and swipes, and draws the overlay.
 */
class KeymapService : AccessibilityService(), Output {

    companion object {
        var instance: KeymapService? = null

        fun buttonName(code: Int): String? = when (code) {
            KeyEvent.KEYCODE_BUTTON_A -> "A"
            KeyEvent.KEYCODE_BUTTON_B -> "B"
            KeyEvent.KEYCODE_BUTTON_X -> "X"
            KeyEvent.KEYCODE_BUTTON_Y -> "Y"
            KeyEvent.KEYCODE_BUTTON_L1 -> "LB"
            KeyEvent.KEYCODE_BUTTON_R1 -> "RB"
            KeyEvent.KEYCODE_BUTTON_L2 -> "LT"
            KeyEvent.KEYCODE_BUTTON_R2 -> "RT"
            KeyEvent.KEYCODE_BUTTON_START -> "START"
            KeyEvent.KEYCODE_BUTTON_SELECT -> "BACK"
            KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"
            KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
            KeyEvent.KEYCODE_BUTTON_MODE -> "GUIDE"
            KeyEvent.KEYCODE_DPAD_UP -> "DPAD_UP"
            KeyEvent.KEYCODE_DPAD_DOWN -> "DPAD_DOWN"
            KeyEvent.KEYCODE_DPAD_LEFT -> "DPAD_LEFT"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "DPAD_RIGHT"
            else -> null
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var engine: Engine? = null
    private var overlay: OverlayManager? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Store.init(this)
        overlay = OverlayManager(this) { x, y -> engine?.onStick(x, y) }
        reloadProfile()
    }

    /** Called by the app whenever a profile changes or is switched. */
    fun reloadProfile() {
        val ov = overlay ?: return
        val p = Store.load(Store.active())
        val e = engine
        if (e == null) {
            engine = Engine(p, this, ov)
        } else {
            e.setProfile(p)
        }
    }

    private fun screen(): Pair<Double, Double> {
        val dm = DisplayMetrics()
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        return Pair(dm.widthPixels.toDouble(), dm.heightPixels.toDouble())
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val e = engine ?: return false
        if (!Store.enabled()) return false
        if ((event.source and (InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_DPAD or InputDevice.SOURCE_JOYSTICK)) == 0) {
            return false
        }
        val name = buttonName(event.keyCode) ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) {
            return e.isConsuming(name) || name == "GUIDE"
        }
        val isDown = event.action == KeyEvent.ACTION_DOWN
        val s = screen()
        e.screenW = s.first
        e.screenH = s.second
        val used = e.onButton(name, isDown, SystemClock.uptimeMillis())
        if (e.comboPending()) {
            handler.postDelayed({ e.tick(SystemClock.uptimeMillis()) }, 560)
        }
        return used
    }

    // ------------------------------------------------------------- Output
    private fun gesture(p: Path, ms: Long) {
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, ms.coerceAtLeast(1)))
            .build()
        dispatchGesture(g, null, null)
    }

    override fun tap(x: Double, y: Double, ms: Long) {
        val s = screen()
        val p = Path()
        p.moveTo((x * s.first).toFloat(), (y * s.second).toFloat())
        gesture(p, ms)
    }

    override fun swipe(x1: Double, y1: Double, x2: Double, y2: Double, ms: Long) {
        val s = screen()
        val p = Path()
        p.moveTo((x1 * s.first).toFloat(), (y1 * s.second).toFloat())
        p.lineTo((x2 * s.first).toFloat(), (y2 * s.second).toFloat())
        gesture(p, ms)
    }

    override fun global(what: String) {
        performGlobalAction(
            when (what) {
                "home" -> GLOBAL_ACTION_HOME
                "recents" -> GLOBAL_ACTION_RECENTS
                else -> GLOBAL_ACTION_BACK
            }
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        engine?.shutdown()
        overlay?.destroy()
        instance = null
        super.onDestroy()
    }
}
