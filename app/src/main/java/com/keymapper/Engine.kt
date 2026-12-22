package com.keymapper

/** Everything the overlay needs to draw. One object, reused, so drawing makes no garbage. */
class UiState {
    @JvmField var menu = false
    @JvmField var menuItems: List<String> = emptyList()
    @JvmField var menuIndex = 0
    @JvmField var mouse = false
    @JvmField var cx = 0.5
    @JvmField var cy = 0.5
    @JvmField var capture = false      // keep the 1x1 window in front to read the sticks
    @JvmField var mapperOn = true
    @JvmField var layoutName = ""
}

interface Output {
    fun touchDown(id: String, x: Double, y: Double)
    fun touchMove(id: String, x: Double, y: Double)
    fun touchUp(id: String)
    fun tap(x: Double, y: Double, ms: Long)
}

interface Ui {
    fun changed()
}

/**
 * Turns controller input into touches for the current layout.
 *
 * Play mode      buttons hold a touch at their node, L-Stick/D-Pad drive an
 *                on-screen move stick, R-Stick drags the aim area.
 * Menu           (Home, or Home + A): orange layout list, LB/RB move, A choose, B close.
 * Virtual mouse  (hotkey chosen in Settings): either stick moves the cursor,
 *                RT or A touch and hold (drag / scroll).
 */
class Engine(private val out: Output, private val ui: Ui) {
    val state = UiState()
    var profile: Profile = Profile.empty("default", "Default")
        private set
    var screenW = 1920.0
    var screenH = 1080.0

    // settings (copied from Store so the stick loop reads plain fields)
    private var deadzone = 0.2
    private var cursorSpeed = 18.0
    private var aimSpeed = 14.0
    private var mouseFirst = ""      // "" = single button, "HOME" = hold Home, else a button held first
    private var mouseSecond = "R3"
    private var pauseOnMenu = true
    private var menuKey = "GUIDE"

    // current layout, looked up once
    private var lstick: Node? = null
    private var rstick: Node? = null
    private var dpadNode: Node? = null
    private var pauseNode: Node? = null
    private val buttonNodes = HashMap<String, Node>()

    private var joyDown = false
    private var camDown = false
    private var dpadDown = false
    private var camX = 0.0
    private var camY = 0.0
    private var mouseHeldBy: String? = null

    private var homeDown = false
    private var homeUsed = false
    private var homeTime = 0L
    private val down = HashSet<String>()
    private val consumed = HashSet<String>()

    companion object {
        const val TAP_MS = 500L
    }

    init {
        applySettings()
        setProfile(profile)
    }

    // ---------------------------------------------------------------- setup
    fun applySettings() {
        deadzone = Store.deadzone / 100.0
        cursorSpeed = Store.cursorSpeed.toDouble()
        aimSpeed = Store.aimSpeed.toDouble()
        val parts = Store.mouseHotkey.split("+")
        if (parts.size == 2) {
            mouseFirst = parts[0]
            mouseSecond = parts[1]
        } else {
            mouseFirst = ""
            mouseSecond = parts[0]
        }
        pauseOnMenu = Store.pauseOnMenu
        menuKey = Store.menuKey
        state.mapperOn = Store.enabled
        if (!state.mapperOn) releaseTouches()
        refresh()
    }

    fun setProfile(p: Profile) {
        releaseTouches()
        profile = p
        state.menu = false
        state.mouse = false
        rebuild()
        refresh()
    }

    fun setLayout(i: Int) {
        releaseTouches()
        profile.active = i.coerceIn(0, profile.layouts.size - 1)
        rebuild()
        refresh()
    }

    fun nextLayout() = setLayout((profile.active + 1) % profile.layouts.size)

    private fun rebuild() {
        lstick = null
        rstick = null
        dpadNode = null
        pauseNode = null
        buttonNodes.clear()
        val l = profile.layout()
        for (n in l.nodes) {
            when (n.key) {
                Keys.LSTICK -> lstick = n
                Keys.RSTICK -> rstick = n
                Keys.DPAD -> dpadNode = n
                Keys.PAUSE -> pauseNode = n
                else -> buttonNodes[n.key] = n
            }
        }
        state.layoutName = l.name
    }

    private fun refresh() {
        state.capture = state.mapperOn && !state.menu &&
                (state.mouse || lstick != null || rstick != null)
        ui.changed()
    }

    fun toggleMapper() {
        Store.enabled = !Store.enabled
        applySettings()
    }

    // ----------------------------------------------------------------- touch
    private fun releaseTouches() {
        if (joyDown) {
            out.touchUp("L")
            joyDown = false
        }
        if (camDown) {
            out.touchUp("R")
            camDown = false
        }
        if (dpadDown) {
            out.touchUp("D")
            dpadDown = false
        }
        if (mouseHeldBy != null) {
            out.touchUp("M")
            mouseHeldBy = null
        }
        for (n in consumed) out.touchUp("B$n")
        consumed.clear()
        down.clear()
    }

    // -------------------------------------------------------------- hotkeys
    fun toggleMouse() {
        releaseTouches()
        state.mouse = !state.mouse
        if (state.mouse) {
            state.cx = 0.5
            state.cy = 0.5
        }
        refresh()
    }

    private fun tapPause() {
        val n = pauseNode
        if (pauseOnMenu && n != null) out.tap(n.x, n.y, 60)
    }

    fun openMenu() {
        if (state.menu) return
        releaseTouches()
        state.menu = true
        val names = ArrayList<String>()
        for (l in profile.layouts) names.add(l.name)
        state.menuItems = names
        state.menuIndex = profile.active
        tapPause()
        refresh()
    }

    fun closeMenu() {
        if (!state.menu) return
        state.menu = false
        tapPause()
        refresh()
    }

    private fun menuButton(name: String) {
        val n = profile.layouts.size
        when (name) {
            "LB", "DPAD_LEFT" -> state.menuIndex = (state.menuIndex - 1 + n) % n
            "RB", "DPAD_RIGHT" -> state.menuIndex = (state.menuIndex + 1) % n
            "A" -> {
                setLayout(state.menuIndex)
                closeMenu()
                return
            }
            "B" -> {
                closeMenu()
                return
            }
        }
        ui.changed()
    }

    // ----------------------------------------------------------------- input
    /** @return true if the engine used the button (the game should not see it). */
    fun onButton(name: String, isDown: Boolean, now: Long): Boolean {
        if (!state.mapperOn) return false
        if (isDown) down.add(name) else down.remove(name)

        if (name == menuKey) {
            if (isDown && !homeDown) {
                homeDown = true
                homeUsed = false
                homeTime = now
            } else if (!isDown && homeDown) {
                homeDown = false
                if (!homeUsed && now - homeTime < TAP_MS) {
                    if (state.menu) closeMenu() else openMenu()
                }
            }
            return true
        }

        if (!isDown) {
            if (!consumed.remove(name)) return false
            out.touchUp("B$name")
            if (mouseHeldBy == name) {
                out.touchUp("M")
                mouseHeldBy = null
            }
            if (name.startsWith("DPAD_")) updateDpad()
            return true
        }

        // two ordinary buttons together (for example BACK + START) toggle the virtual mouse
        if (mouseFirst.isNotEmpty() && mouseFirst != "HOME" &&
            ((name == mouseSecond && down.contains(mouseFirst)) || (name == mouseFirst && down.contains(mouseSecond)))
        ) {
            consumed.add(name)
            toggleMouse()
            return true
        }

        if (homeDown) {
            homeUsed = true
            consumed.add(name)
            if (mouseFirst == "HOME" && name == mouseSecond) toggleMouse() else if (name == "A") openMenu()
            return true
        }

        // a single button (for example R3) toggles the virtual mouse
        if (mouseFirst.isEmpty() && name == mouseSecond) {
            consumed.add(name)
            toggleMouse()
            return true
        }

        if (state.menu) {
            consumed.add(name)
            menuButton(name)
            return true
        }

        if (state.mouse) {
            if (name == "RT" || name == "A") {
                consumed.add(name)
                if (mouseHeldBy == null) {
                    mouseHeldBy = name
                    out.touchDown("M", state.cx, state.cy)    // hold to drag or scroll
                }
                return true
            }
            if (name.startsWith("DPAD_")) {       // D-pad moves the cursor too
                consumed.add(name)
                return true
            }
            return false
        }

        if (dpadNode != null && name.startsWith("DPAD_")) {
            consumed.add(name)
            updateDpad()
            return true
        }

        val n = buttonNodes[name] ?: return false
        consumed.add(name)
        out.touchDown("B$name", n.x, n.y)            // held while the button is held
        return true
    }

    private fun updateDpad() {
        val n = dpadNode ?: return
        var vx = 0.0
        var vy = 0.0
        if (down.contains("DPAD_LEFT")) vx -= 1.0
        if (down.contains("DPAD_RIGHT")) vx += 1.0
        if (down.contains("DPAD_UP")) vy -= 1.0
        if (down.contains("DPAD_DOWN")) vy += 1.0
        if (vx == 0.0 && vy == 0.0) {
            if (dpadDown) {
                out.touchUp("D")
                dpadDown = false
            }
            return
        }
        val len = Math.hypot(vx, vy)
        vx /= len
        vy /= len
        if (!dpadDown) {
            out.touchDown("D", n.x, n.y)
            dpadDown = true
        }
        out.touchMove("D", n.x + vx * n.r * screenH / screenW, n.y + vy * n.r)
    }

    // ---------------------------------------------------------------- sticks
    /** Called about 60 times a second while the stick-reading window has focus. */
    fun onSticks(lx: Double, ly: Double, rx: Double, ry: Double) {
        if (!state.mapperOn || state.menu) return
        if (state.mouse) {
            // either stick moves the cursor (the one pushed furthest wins)
            val x = if (Math.abs(lx) > Math.abs(rx)) lx else rx
            val y = if (Math.abs(ly) > Math.abs(ry)) ly else ry
            var hx = 0.0
            var hy = 0.0
            if (down.contains("DPAD_LEFT")) hx -= 0.7
            if (down.contains("DPAD_RIGHT")) hx += 0.7
            if (down.contains("DPAD_UP")) hy -= 0.7
            if (down.contains("DPAD_DOWN")) hy += 0.7
            moveCursor(if (hx != 0.0) hx else x, if (hy != 0.0) hy else y)
            return
        }
        val l = lstick
        if (l != null) moveStick(l, lx, ly)
        val r = rstick
        if (r != null) aimStick(r, rx, ry)
    }

    private fun moveStick(n: Node, x: Double, y: Double) {
        if (Math.hypot(x, y) > deadzone) {
            if (!joyDown) {
                out.touchDown("L", n.x, n.y)
                joyDown = true
            }
            // the finger stays down; only its target moves (the composer continues the stroke)
            out.touchMove("L", n.x + x * n.r * screenH / screenW, n.y + y * n.r)
        } else if (joyDown) {
            out.touchUp("L")
            joyDown = false
        }
    }

    private fun aimStick(n: Node, x: Double, y: Double) {
        if (Math.hypot(x, y) > deadzone) {
            if (!camDown) {
                camX = n.x
                camY = n.y
                out.touchDown("R", camX, camY)
                camDown = true
            }
            // the finger drifts in the stick's direction (speed = push strength)
            camX += x * Math.abs(x) * aimSpeed / screenW
            camY += y * Math.abs(y) * aimSpeed / screenH
            if (Math.abs(camX - n.x) > n.r * screenH / screenW || Math.abs(camY - n.y) > n.r) {
                out.touchUp("R")          // reached the edge of the area: lift, then start again at the middle
                camDown = false
            } else {
                out.touchMove("R", camX, camY)
            }
        } else if (camDown) {
            out.touchUp("R")
            camDown = false
        }
    }

    private fun moveCursor(x: Double, y: Double) {
        var dx = 0.0
        var dy = 0.0
        if (Math.abs(x) > deadzone) dx = x * Math.abs(x) * cursorSpeed
        if (Math.abs(y) > deadzone) dy = y * Math.abs(y) * cursorSpeed
        if (dx == 0.0 && dy == 0.0) return
        state.cx = (state.cx + dx / screenW).coerceIn(0.0, 1.0)
        state.cy = (state.cy + dy / screenH).coerceIn(0.0, 1.0)
        if (mouseHeldBy != null) out.touchMove("M", state.cx, state.cy)
        ui.changed()
    }

    fun shutdown() {
        releaseTouches()
        state.menu = false
    }
}
