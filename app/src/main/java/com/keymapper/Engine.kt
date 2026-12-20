package com.keymapper

import org.json.JSONObject

const val NORMAL = "normal"
const val HOME = "home"
const val MENU = "menu"

class UiState(
    val mode: String,
    val layout: JSONObject?,
    val selected: Int,
    val menuItems: List<String>,
    val menuIndex: Int,
    val paused: Boolean,
    val cx: Double,
    val cy: Double
)

interface Output {
    fun tap(x: Double, y: Double, ms: Long)
    fun swipe(x1: Double, y1: Double, x2: Double, y2: Double, ms: Long)
    fun global(what: String)
}

interface Ui {
    fun setState(s: UiState)
}

/**
 * Same ideas as the Windows version:
 *  NORMAL  buttons follow the profile bindings (each becomes a screen tap/swipe)
 *  HOME    tap Home: virtual mouse + backpack layout
 *  MENU    Home + A: layout menu (LB/RB move, A choose, B close)
 * The game is paused whenever an overlay is open (profile "pause").
 */
class Engine(profile: JSONObject, private val out: Output, private val ui: Ui) {
    var profile: JSONObject = profile
        private set
    var mode = NORMAL
        private set
    var paused = false
        private set
    var screenW = 1920.0
    var screenH = 1080.0

    private lateinit var layout: JSONObject
    private var sel = 0
    private var menuIndex = 0
    private var cx = 0.5
    private var cy = 0.5

    private var homeDown = false
    private var homeTime = 0L
    private var homeUsed = false
    private var chordHome = false
    private val combo = ArrayList<String>()
    private var comboDeadline = 0L
    private val down = HashSet<String>()
    private val consumed = HashSet<String>()

    companion object {
        const val TAP_MS = 500L
        const val COMBO_WAIT = 500L
    }

    init {
        setProfile(profile)
    }

    // ---------------------------------------------------------------- setup
    fun setProfile(p: JSONObject) {
        profile = p
        layout = Store.layout(p, p.optString("default_layout"))
        mode = NORMAL
        sel = 0
        homeDown = false
        chordHome = false
        combo.clear()
        comboDeadline = 0
        down.clear()
        consumed.clear()
        applyPause()
        refresh()
    }

    private fun settings() = profile.getJSONObject("settings")

    private fun refresh() {
        ui.setState(
            UiState(
                mode, layout, sel,
                Store.layoutNames(profile), menuIndex, paused, cx, cy
            )
        )
    }

    // ---------------------------------------------------------------- pause
    private fun wantPause(): Boolean {
        val cfg = profile.getJSONObject("pause")
        val whenOpen = cfg.optString("when", "overlay")
        if (whenOpen == "never" || cfg.optString("mode", "tap") == "none") return false
        return if (whenOpen == "menu") mode == MENU else mode != NORMAL
    }

    private fun applyPause() {
        val want = wantPause()
        if (want == paused) return
        paused = want
        val cfg = profile.getJSONObject("pause")
        when (cfg.optString("mode", "tap")) {
            "tap" -> out.tap(cfg.optDouble("x", 0.96), cfg.optDouble("y", 0.06), 60)
            "back" -> out.global("back")
        }
    }

    private fun setMode(m: String) {
        if (m != mode) {
            mode = m
            if (m == HOME) {
                cx = 0.5
                cy = 0.5
            }
            applyPause()
        }
        refresh()
    }

    // --------------------------------------------------------------- actions
    fun runAction(a: JSONObject) {
        when (a.optString("type", "none")) {
            "tap" -> out.tap(a.optDouble("x"), a.optDouble("y"), a.optLong("ms", 60))
            "swipe" -> out.swipe(
                a.optDouble("x1"), a.optDouble("y1"),
                a.optDouble("x2"), a.optDouble("y2"), a.optLong("ms", 300)
            )
            "layout" -> switchLayout(a.optString("name"))
            "global" -> out.global(a.optString("what", "back"))
        }
    }

    private fun switchLayout(name: String) {
        layout = Store.layout(profile, name)
        sel = 0
        if (mode == NORMAL) setMode(HOME) else refresh()
    }

    // ----------------------------------------------------------------- input
    fun comboPending() = comboDeadline > 0L

    fun tick(now: Long) {
        if (comboDeadline in 1..now) resolvePending()
    }

    fun isConsuming(name: String) = consumed.contains(name)

    /** @return true if the engine used the button (the game should not see it). */
    fun onButton(name: String, isDown: Boolean, now: Long): Boolean {
        if (isDown) down.add(name) else down.remove(name)

        if (name == "GUIDE") {
            setHome(isDown, now)
            return true
        }

        val fallback = settings().optBoolean("home_fallback", false)
        if (fallback && (name == "BACK" || name == "START")) {
            val chord = down.contains("BACK") && down.contains("START")
            if (isDown && chord && !homeDown) {
                chordHome = true
                setHome(true, now)
            } else if (!isDown && chordHome) {
                chordHome = false
                setHome(false, now)
            }
            return true
        }

        if (!isDown) return consumed.remove(name)

        if (homeDown) {
            homeUsed = true
            consumed.add(name)
            homeButton(name, now)
            return true
        }
        return when (mode) {
            HOME -> {
                consumed.add(name)
                backpack(name)
                true
            }
            MENU -> {
                consumed.add(name)
                menu(name)
                true
            }
            else -> {
                val a = profile.getJSONObject("bindings").optJSONObject(name)
                if (a == null || a.optString("type", "none") == "none") {
                    false                      // not mapped: the game sees it
                } else {
                    consumed.add(name)
                    runAction(a)
                    true
                }
            }
        }
    }

    private fun setHome(d: Boolean, now: Long) {
        if (d && !homeDown) {
            homeDown = true
            homeTime = now
            homeUsed = false
            combo.clear()
            comboDeadline = 0
        } else if (!d && homeDown) {
            homeDown = false
            resolvePending()
            if (!homeUsed && now - homeTime < TAP_MS) {
                setMode(if (mode != NORMAL) NORMAL else HOME)
            }
            combo.clear()
            comboDeadline = 0
        }
    }

    // ------------------------------------------------ Home + 2 button combos
    private fun hasComboStarting(b: String): Boolean {
        val arr = profile.getJSONArray("combos")
        for (i in 0 until arr.length()) {
            val seq = arr.getJSONObject(i).getJSONArray("seq")
            if (seq.length() == 2 && seq.getString(0) == b) return true
        }
        return false
    }

    private fun homeButton(b: String, now: Long) {
        combo.add(b)
        if (combo.size >= 2) {
            val first = combo[0]
            val second = combo[1]
            combo.clear()
            comboDeadline = 0
            val arr = profile.getJSONArray("combos")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val seq = c.getJSONArray("seq")
                if (seq.getString(0) == first && seq.getString(1) == second) {
                    runAction(c.getJSONObject("action"))
                    return
                }
            }
            return
        }
        if (hasComboStarting(b)) comboDeadline = now + COMBO_WAIT else resolvePending()
    }

    /** A single button after Home: Home + A opens the layout menu. */
    private fun resolvePending() {
        val single = combo.size == 1 && combo[0] == "A"
        combo.clear()
        comboDeadline = 0
        if (single) {
            menuIndex = Store.layoutNames(profile).indexOf(layout.getString("name")).coerceAtLeast(0)
            setMode(MENU)
        }
    }

    // ------------------------------------------------------ HOME (backpack)
    private fun backpack(b: String) {
        val rows = layout.getInt("rows")
        val cols = layout.getInt("cols")
        val total = rows * cols
        when (b) {
            "LB", "DPAD_LEFT" -> sel = (sel - 1 + total) % total
            "RB", "DPAD_RIGHT" -> sel = (sel + 1) % total
            "DPAD_UP" -> sel = (sel - cols + total) % total
            "DPAD_DOWN" -> sel = (sel + cols) % total
            "A" -> {
                val box = layout.getJSONObject("boxes").optJSONObject("${sel / cols},${sel % cols}")
                if (box != null) runAction(box.getJSONObject("action"))
            }
            "B" -> {
                setMode(NORMAL)
                return
            }
            "RT" -> out.tap(cx, cy, 60)      // virtual mouse: click
            "LT" -> out.tap(cx, cy, 700)     // virtual mouse: long press
        }
        refresh()
    }

    /** Right stick -> virtual mouse (only while the backpack is open). */
    fun onStick(rx: Double, ry: Double) {
        if (mode != HOME) return
        val dz = settings().optDouble("deadzone", 0.2)
        val speed = settings().optDouble("cursor_speed", 18.0)
        var dx = 0.0
        var dy = 0.0
        if (Math.abs(rx) > dz) dx = rx * Math.abs(rx) * speed
        if (Math.abs(ry) > dz) dy = ry * Math.abs(ry) * speed   // screen y grows downward
        if (dx == 0.0 && dy == 0.0) return
        cx = (cx + dx / screenW).coerceIn(0.0, 1.0)
        cy = (cy + dy / screenH).coerceIn(0.0, 1.0)
        refresh()
    }

    // ------------------------------------------------------------------ MENU
    private fun menu(b: String) {
        val n = Store.layoutNames(profile).size
        when (b) {
            "LB", "DPAD_LEFT" -> menuIndex = (menuIndex - 1 + n) % n
            "RB", "DPAD_RIGHT" -> menuIndex = (menuIndex + 1) % n
            "A" -> {
                layout = Store.layouts(profile)[menuIndex]
                sel = 0
                setMode(HOME)        // layout shown, game stays paused
                return
            }
            "B" -> {
                setMode(NORMAL)
                return
            }
        }
        refresh()
    }

    fun shutdown() {
        if (paused) {
            mode = NORMAL
            applyPause()
        }
    }
}
