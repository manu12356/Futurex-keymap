package com.keymapper

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var content: LinearLayout
    private lateinit var tabButtons: List<Button>
    private var tab = 0
    private var pendingExport: String? = null
    private val tabNames = listOf("Setup", "Profiles", "Settings", "Help")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(DARK)
        root.setPadding(dp(12), dp(28), dp(12), dp(8))

        val title = label("CONTROLLER KEYMAPPER", 18f, ORANGE)
        title.setTypeface(title.typeface, Typeface.BOLD)
        root.addView(title)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val bl = ArrayList<Button>()
        for ((i, n) in tabNames.withIndex()) {
            val b = button(n) {
                tab = i
                show()
            }
            bl.add(b)
            row.addView(b)
        }
        tabButtons = bl
        val hs = HorizontalScrollView(this)
        hs.addView(row)
        root.addView(hs)

        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(0, dp(8), 0, dp(24))
        val sv = ScrollView(this)
        sv.addView(content)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        show()
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) show()
    }

    // ------------------------------------------------------------ helpers
    private fun label(t: String, size: Float = 14f, color: Int = Color.WHITE): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        v.setPadding(0, dp(4), 0, dp(4))
        return v
    }

    private fun button(t: String, accent: Boolean = false, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = t
        b.isAllCaps = false
        b.setOnClickListener { onClick() }
        if (accent) {
            b.setBackgroundColor(ORANGE)
            b.setTextColor(Color.BLACK)
        }
        return b
    }

    private fun check(text: String, value: Boolean, onChange: (Boolean) -> Unit): CheckBox {
        val cb = CheckBox(this)
        cb.text = text
        cb.setTextColor(Color.WHITE)
        cb.isChecked = value
        cb.setOnCheckedChangeListener { _, v -> onChange(v) }
        return cb
    }

    /** "name: value" label plus slider. Slider progress = value - min. */
    private fun seek(name: String, min: Int, max: Int, value: Int, unit: String): SeekBar {
        val l = label("$name: $value$unit")
        val sb = SeekBar(this)
        sb.max = max - min
        sb.progress = (value - min).coerceIn(0, max - min)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?, v: Int, fromUser: Boolean) {
                l.text = "$name: ${v + min}$unit"
            }

            override fun onStartTrackingTouch(b: SeekBar?) {}
            override fun onStopTrackingTouch(b: SeekBar?) {}
        })
        content.addView(l)
        content.addView(sb)
        return sb
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    private fun askText(title: String, initial: String, onOk: (String) -> Unit) {
        val et = EditText(this)
        et.setText(initial)
        AlertDialog.Builder(this).setTitle(title).setView(et)
            .setPositiveButton("OK") { _, _ ->
                val t = et.text.toString().trim()
                if (t.isNotEmpty()) onOk(t)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun serviceOn(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        return s.contains("$packageName/") && s.contains("KeymapService")
    }

    private fun show() {
        for ((i, b) in tabButtons.withIndex()) {
            if (i == tab) {
                b.setBackgroundColor(ORANGE)
                b.setTextColor(Color.BLACK)
            } else {
                b.setBackgroundResource(android.R.drawable.btn_default)
                b.setTextColor(Color.WHITE)
            }
        }
        content.removeAllViews()
        when (tab) {
            0 -> setupTab()
            1 -> profilesTab()
            2 -> settingsTab()
            else -> helpTab()
        }
    }

    // ---------------------------------------------------------------- Setup
    private fun setupTab() {
        val on = serviceOn()
        content.addView(label(if (on) "Accessibility service: ON" else "Accessibility service: OFF", 16f, if (on) ORANGE else Color.RED))
        content.addView(button("Open Accessibility settings", true) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        content.addView(label("In that screen: Installed apps (or Downloaded apps) > Controller Keymapper > turn ON."))
        content.addView(check("Mapper enabled", Store.enabled) {
            Store.enabled = it
            KeymapService.instance?.reloadSettings()
        })
        content.addView(check("Show floating ball", Store.ball) {
            Store.ball = it
            KeymapService.instance?.reloadSettings()
        })
        content.addView(check("Show the ball on the home screen too", Store.ballAlways) {
            Store.ballAlways = it
            KeymapService.instance?.reloadSettings()
        })
        content.addView(label("\nQuick start", 16f, ORANGE))
        content.addView(
            label(
                "1. Turn the service ON (above). A floating ball \uD83C\uDFAE appears.\n" +
                        "2. Connect your controller and open your game. Switch away and back once so the app knows which game it is.\n" +
                        "3. Tap the ball > Edit controls.\n" +
                        "4. Tap a key at the bottom (A, B, L-Stick...) to add it, then drag it on top of the game's matching on-screen button. Tap Save.\n" +
                        "5. Play. Each game gets its own profile, and each profile can have many layouts (shooting, driving...). Tap the ball > Layout to switch, or press Home on the controller."
            )
        )
    }

    // ------------------------------------------------------------- Profiles
    private fun profilesTab() {
        content.addView(button("Import profile file", true) {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            startActivityForResult(i, 1)
        })
        val all = Store.profiles()
        if (all.isEmpty()) {
            content.addView(label("No profiles yet. Open a game, tap the floating ball, choose Edit controls and Save."))
        }
        for (p in all) {
            content.addView(button(p.label + "   (" + p.layouts.size + " layouts)") { profileMenu(p) })
        }
    }

    private fun profileMenu(p: Profile) {
        val items = arrayOf("Rename layouts", "Export to file", "Delete this profile")
        AlertDialog.Builder(this).setTitle(p.label).setItems(items) { _, which ->
            when (which) {
                0 -> renameLayouts(p)
                1 -> {
                    pendingExport = p.pkg
                    val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
                    i.addCategory(Intent.CATEGORY_OPENABLE)
                    i.type = "application/json"
                    i.putExtra(Intent.EXTRA_TITLE, p.pkg + ".json")
                    startActivityForResult(i, 2)
                }
                2 -> AlertDialog.Builder(this).setTitle("Delete " + p.label + "?")
                    .setPositiveButton("Delete") { _, _ ->
                        Store.delete(p.pkg)
                        KeymapService.instance?.reloadProfile()
                        show()
                    }
                    .setNegativeButton("Cancel", null).show()
            }
        }.show()
    }

    private fun renameLayouts(p: Profile) {
        val names = p.layouts.map { it.name }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Rename which layout?").setItems(names) { _, i ->
            askText("Layout name", p.layouts[i].name) { n ->
                p.layouts[i].name = n
                Store.save(p)
                KeymapService.instance?.reloadProfile()
                show()
            }
        }.show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        try {
            if (requestCode == 1) {
                val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                val p = Store.importText(text)
                KeymapService.instance?.reloadProfile()
                toast("Imported " + p.label)
                show()
            } else if (requestCode == 2) {
                val pkg = pendingExport ?: return
                contentResolver.openOutputStream(uri)!!.use { it.write(Store.exportText(pkg).toByteArray()) }
                toast("Exported")
            }
        } catch (e: Exception) {
            toast("That did not work: " + e.message)
        }
    }

    // ------------------------------------------------------------- Settings
    private fun settingsTab() {
        val dz = seek("Stick deadzone (stops drift)", 5, 50, Store.deadzone, "%")
        val cs = seek("Virtual mouse speed", 4, 60, Store.cursorSpeed, "")
        val aim = seek("Aim speed (right stick camera)", 4, 40, Store.aimSpeed, "")
        val pause = check("Tap the game's Pause node when the layout menu opens", Store.pauseOnMenu) { }
        content.addView(pause)
        content.addView(label("Menu key (opens the layout menu, starts Home combos)", 14f, ORANGE))
        content.addView(button("Now: " + menuKeyText(Store.menuKey) + "   (tap to change)") { menuKeyDialog() })
        content.addView(label("If Home does nothing on your controller (Android often keeps it), pick Start or Back here. Wherever this app says Home, it means this key."))
        content.addView(label("Virtual mouse hotkey", 14f, ORANGE))
        content.addView(button("Now: " + hotkeyText(Store.mouseHotkey) + "   (tap to change)") { hotkeyDialog() })
        content.addView(label("Tip: Home + another button is the safest, because Home is never sent to your game. With two ordinary buttons, the first one pressed still reaches the game."))
        content.addView(button("Save settings", true) {
            Store.deadzone = dz.progress + 5
            Store.cursorSpeed = cs.progress + 4
            Store.aimSpeed = aim.progress + 4
            Store.pauseOnMenu = pause.isChecked
            KeymapService.instance?.reloadSettings()
            toast("Saved")
        })
    }

    private fun menuKeyText(k: String): String = when (k) {
        "START" -> "Start"
        "BACK" -> "Back / Select"
        else -> "Home (Guide)"
    }

    private fun menuKeyDialog() {
        val keys = listOf("GUIDE", "START", "BACK")
        AlertDialog.Builder(this).setTitle("Menu key")
            .setItems(keys.map { menuKeyText(it) }.toTypedArray()) { _, i ->
                Store.menuKey = keys[i]
                KeymapService.instance?.reloadSettings()
                toast("Menu key: " + menuKeyText(keys[i]))
                show()
            }.show()
    }

    private fun hotkeyText(spec: String): String = spec.replace("HOME", "Home").replace("+", " + ")

    private fun spinnerOf(items: List<String>, selected: String): android.widget.Spinner {
        val sp = android.widget.Spinner(this)
        val ad = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_item, items)
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        sp.adapter = ad
        val i = items.indexOf(selected)
        if (i >= 0) sp.setSelection(i)
        return sp
    }

    /** Pick "hold" + "press": hold nothing / Home / a button, then press a button. */
    private fun hotkeyDialog() {
        val cur = Store.mouseHotkey.split("+")
        val firstItems = listOf("(nothing)", "HOME", "BACK", "START", "L3", "R3", "LB", "RB", "LT", "RT", "X", "Y", "B")
        val secondItems = listOf("R3", "L3", "START", "BACK", "LB", "RB", "LT", "RT", "X", "Y", "B", "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT")
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(8), dp(16), dp(8))
        val f = spinnerOf(firstItems, if (cur.size == 2) cur[0] else "(nothing)")
        val s = spinnerOf(secondItems, if (cur.size == 2) cur[1] else cur[0])
        box.addView(label("Hold this first (or nothing):"))
        box.addView(f)
        box.addView(label("Then press:"))
        box.addView(s)
        AlertDialog.Builder(this).setTitle("Virtual mouse hotkey").setView(box)
            .setPositiveButton("OK") { _, _ ->
                val a = f.selectedItem as String
                val b = s.selectedItem as String
                if (a == b) {
                    toast("Pick two different buttons")
                } else {
                    Store.mouseHotkey = if (a == "(nothing)") b else "$a+$b"
                    KeymapService.instance?.reloadSettings()
                    toast("Hotkey: " + hotkeyText(Store.mouseHotkey))
                    show()
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ----------------------------------------------------------------- Help
    private fun helpTab() {
        content.addView(
            label(
                "Controls while playing\n" +
                        "- Each controller button holds a touch on its node while you hold the button.\n" +
                        "- Left stick = on-screen move stick (L-Stick node). Right stick = aim (R-Stick node: a camera swipe area). D-Pad node = move stick driven by the D-pad.\n" +
                        "- Home: orange layout menu. LB/RB move, A choose, B close. Home + A also opens it.\n" +
                        "- Virtual mouse: turn it on and off with your own hotkey (Settings > Virtual mouse hotkey, default R3), or from the ball menu. Either stick moves the 🖕 cursor (its fingertip is the touch point). RT or A touches and holds, so you can drag and scroll.\n" +
                        "- Pause node: put it on your game's pause button. It is tapped when the layout menu opens and closes.\n\n" +
                        "Layouts\n" +
                        "A profile belongs to one game and can hold many layouts, for example Shooting, Driving, Building. Create them in the editor with + Layout. Rename them in the Profiles tab.\n\n" +
                        "Android limits\n" +
                        "- Android 10 cannot send keyboard keys or a real mouse, so everything is a screen touch.\n" +
                        "- To read the sticks the app keeps a tiny invisible window in front. A few games pause or mute when they see it. Remove the L-Stick and R-Stick nodes if that happens.\n" +
                        "- If the game is already open when you turn the service on, switch away and back once so the app learns which game it is."
            )
        )
    }
}
