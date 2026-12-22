package com.keymapper

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.InputDevice
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * The heart of the app. As an accessibility service it can
 *  - read controller buttons before the game sees them (onKeyEvent),
 *  - touch the screen for you (dispatchGesture, through TouchComposer),
 *  - draw the floating ball, editor and cursor on top of any app,
 *  - notice which app is in front and load that app's profile.
 */
class KeymapService : AccessibilityService(), Output, FloatingBall.Host {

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
            KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_HOME -> "GUIDE"
            KeyEvent.KEYCODE_DPAD_UP -> "DPAD_UP"
            KeyEvent.KEYCODE_DPAD_DOWN -> "DPAD_DOWN"
            KeyEvent.KEYCODE_DPAD_LEFT -> "DPAD_LEFT"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "DPAD_RIGHT"
            else -> null
        }
    }

    private val composer = TouchComposer(this) { screen() }
    private val uiProxy = object : Ui {
        override fun changed() {
            overlay?.changed()
        }
    }
    private lateinit var engine: Engine
    private var overlay: OverlayManager? = null
    private var ball: FloatingBall? = null
    private var editor: EditorOverlay? = null
    private var editing = false
    private var curPkg = "default"
    private var curLabel = "No game yet (open your game)"
    private var ready = false
    private var fgAllowed = true     // false while the home screen or this app is in front

    /** Home screen apps (launchers): the ball is hidden there. */
    private val launchers: Set<String> by lazy {
        try {
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    private fun updateBallVisible() {
        ball?.setVisible(Store.ball && (fgAllowed || Store.ballAlways) && !editing)
        ball?.sync()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Store.init(this)
        goForeground()
        engine = Engine(this, uiProxy)
        overlay = OverlayManager(this, engine.state) { a, b, c, d ->
            if (!editing && fgAllowed) engine.onSticks(a, b, c, d)
        }
        editor = EditorOverlay(this) { p -> editorClosed(p) }
        ball = FloatingBall(this, this)
        ready = true
        handler.removeCallbacks(watch)
        handler.postDelayed(watch, 1500)
        reloadSettings()
        overlay?.changed()
    }

    /** A low-priority notification keeps Android from stopping the service. */
    private fun goForeground() {
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel("km", "Controller Keymapper", NotificationManager.IMPORTANCE_LOW)
            )
            val n = Notification.Builder(this, "km")
                .setContentTitle("Controller Keymapper is running")
                .setContentText("Tap the floating ball in your game to edit controls")
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setOngoing(true)
                .build()
            startForeground(1, n)
        } catch (e: Exception) {
        }
    }

    // ------------------------------------------------------ app interface
    fun reloadSettings() {
        if (!ready) return
        engine.applySettings()
        if (Store.ball) ball?.show() else ball?.hide()
        updateBallVisible()
    }

    /** Re-read the current app's profile from disk (after import or delete). */
    fun reloadProfile() {
        if (!ready || editing) return
        engine.setProfile(Store.load(curPkg) ?: Profile.empty(curPkg, curLabel))
    }

    private fun screen(): Pair<Double, Double> {
        val dm = DisplayMetrics()
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        return Pair(dm.widthPixels.toDouble(), dm.heightPixels.toDouble())
    }

    // ---------------------------------------------------- app switching
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!ready || editing || event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui" || pkg == "android") {
            // the recent-apps screen: no game is in front any more
            val cn = event.className?.toString()?.lowercase() ?: ""
            if (cn.contains("recent")) hideForNoGame()
            return
        }
        if (pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        // ball only over games and other apps: hide it on the home screen and inside this app
        if (pkg == packageName || launchers.contains(pkg)) {
            hideForNoGame()
            return
        }
        fgAllowed = true
        updateBallVisible()
        if (pkg == curPkg) return
        curPkg = pkg
        curLabel = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
        engine.setProfile(Store.load(pkg) ?: Profile.empty(pkg, curLabel))
    }

    private fun hideForNoGame() {
        if (fgAllowed) {
            fgAllowed = false
            engine.shutdown()           // let go of every touch; the controller works normally again
            overlay?.changed()
        }
        updateBallVisible()
    }

    /** Safety net: if a game was swiped away from recents and no event arrived, notice it here. */
    private val watch = object : Runnable {
        override fun run() {
            try {
                if (ready && !editing && fgAllowed && !engine.state.capture) {
                    val p = rootInActiveWindow?.packageName?.toString()
                    if (p != null && launchers.contains(p)) hideForNoGame()
                }
            } catch (e: Exception) {
            }
            handler.postDelayed(this, 1500)
        }
    }
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ball?.sync()
    }

    // ------------------------------------------------------ controller
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!ready || editing || !fgAllowed) return false
        val fromPad = (event.source and (InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_DPAD or InputDevice.SOURCE_JOYSTICK)) != 0
        if (!fromPad && event.keyCode != KeyEvent.KEYCODE_BUTTON_MODE) return false
        val name = buttonName(event.keyCode) ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) {
            return engine.state.mapperOn   // swallow key repeats of buttons we may be using
        }
        val s = screen()
        engine.screenW = s.first
        engine.screenH = s.second
        return engine.onButton(name, event.action == KeyEvent.ACTION_DOWN, SystemClock.uptimeMillis())
    }

    // ---------------------------------------------------------- Output
    override fun touchDown(id: String, x: Double, y: Double) = composer.down(id, x, y)
    override fun touchMove(id: String, x: Double, y: Double) = composer.move(id, x, y)
    override fun touchUp(id: String) = composer.up(id)
    override fun tap(x: Double, y: Double, ms: Long) = composer.tap(x, y, ms)

    // ------------------------------------------------- floating ball host
    override fun onEdit() {
        if (editing) return
        editing = true
        engine.shutdown()
        ball?.setVisible(false)
        editor?.show(engine.profile.let { if (it.pkg == "default") Profile.empty(curPkg, curLabel) else it }, curLabel)
        if (editor?.isOpen != true) editing = false
    }

    private fun editorClosed(p: Profile?) {
        editing = false
        updateBallVisible()
        if (p != null) {
            Store.save(p)
            engine.setProfile(p)
        } else {
            engine.setProfile(engine.profile)
        }
    }

    override fun onNextLayout() = engine.nextLayout()
    override fun onToggleMouse() = engine.toggleMouse()
    override fun onToggleMapper() = engine.toggleMapper()

    override fun onHide() {
        Store.ball = false
        ball?.hide()
    }

    override fun layoutName(): String = engine.state.layoutName
    override fun mouseOn(): Boolean = engine.state.mouse
    override fun mapperOn(): Boolean = engine.state.mapperOn
    override fun appName(): String = curLabel

    override fun onDestroy() {
        handler.removeCallbacks(watch)
        if (ready) engine.shutdown()
        composer.releaseAll()
        ball?.hide()
        editor?.hide()
        overlay?.destroy()
        instance = null
        super.onDestroy()
    }
}
