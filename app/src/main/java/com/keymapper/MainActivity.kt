package com.keymapper

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** Tap on a screen-shaped rectangle to choose a position (0..1, 0..1). */
class PosPicker(ctx: Context, var px: Double, var py: Double) : View(ctx) {
    private val aspect: Double
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        val dm = resources.displayMetrics
        aspect = Math.min(dm.widthPixels, dm.heightPixels).toDouble() /
                Math.max(dm.widthPixels, dm.heightPixels).toDouble()
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (width * aspect).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#2B2F3A")
        c.drawRect(0f, 0f, w, h, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = ORANGE
        c.drawRect(0f, 0f, w, h, paint)
        val x = (px * w).toFloat()
        val y = (py * h).toFloat()
        paint.strokeWidth = 2f
        c.drawLine(x, 0f, x, h, paint)
        c.drawLine(0f, y, w, y, paint)
        paint.style = Paint.Style.FILL
        c.drawCircle(x, y, 14f, paint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        px = (e.x / width).toDouble().coerceIn(0.0, 1.0)
        py = (e.y / height).toDouble().coerceIn(0.0, 1.0)
        invalidate()
        return true
    }
}

class MainActivity : Activity() {
    private lateinit var content: LinearLayout
    private lateinit var tabButtons: List<Button>
    private lateinit var profile: JSONObject
    private var tab = 0
    private var curLayout = ""
    private var pendingExport: String? = null
    private val tabNames = listOf("Setup", "Profiles", "Layouts", "Buttons", "Combos", "Settings")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        profile = Store.load(Store.active())
        curLayout = profile.getString("default_layout")

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(DARK)
        root.setPadding(dp(12), dp(28), dp(12), dp(8))

        val title = label("CONTROLLER KEYMAPPER", 18f, ORANGE)
        title.setTypeface(title.typeface, android.graphics.Typeface.BOLD)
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

    private fun spinner(items: List<String>, selected: String?, onSel: (String) -> Unit): Spinner {
        val sp = Spinner(this)
        val ad = ArrayAdapter(this, android.R.layout.simple_spinner_item, items)
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        sp.adapter = ad
        val idx = items.indexOf(selected)
        if (idx >= 0) sp.setSelection(idx)
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                onSel(items[pos])
            }

            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        return sp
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

    private fun commit() {
        Store.save(profile)
        KeymapService.instance?.reloadProfile()
    }

    private fun useProfile(name: String) {
        Store.setActive(name)
        profile = Store.load(name)
        curLayout = profile.getString("default_layout")
        KeymapService.instance?.reloadProfile()
        show()
    }

    private fun actionText(a: JSONObject?): String {
        if (a == null) return "-"
        return when (a.optString("type", "none")) {
            "tap" -> "Tap %.2f, %.2f".format(a.optDouble("x"), a.optDouble("y"))
            "swipe" -> "Swipe"
            "layout" -> "Open layout: " + a.optString("name")
            "global" -> "System: " + a.optString("what")
            else -> "-"
        }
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
            2 -> layoutsTab()
            3 -> buttonsTab()
            4 -> combosTab()
            else -> settingsTab()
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
        val cb = CheckBox(this)
        cb.text = "Mapper enabled"
        cb.setTextColor(Color.WHITE)
        cb.isChecked = Store.enabled()
        cb.setOnCheckedChangeListener { _, v -> Store.setEnabled(v) }
        content.addView(cb)
        content.addView(label("Active profile: " + Store.active(), 15f, ORANGE))
        content.addView(
            label(
                "\nHow it works\n" +
                        "- Connect your controller by Bluetooth or USB, then open your game.\n" +
                        "- Buttons become taps on the screen (held while you hold the button). Set each position in the Buttons tab.\n" +
                        "- Left stick moves your on-screen move stick. Right stick aims (camera swipe). Set both places in Settings.\n" +
                        "- Tap Home: backpack layout. LB/RB move, A use, B close. The game pauses.\n" +
                        "- Home + A: orange layout menu (LB/RB, A choose, B close).\n" +
                        "- Home + X: virtual mouse on or off. Right stick moves it, RT = tap, LT = long press.\n" +
                        "- Hold Home, then two buttons: your combos.\n\n" +
                        "Android limits\n" +
                        "- Android 10 cannot send keyboard keys or a real mouse, so everything is a screen touch.\n" +
                        "- To read the sticks, the app keeps a tiny invisible window in front. A few games may pause or mute when they see this. Turn 'Use sticks' off in Settings if that happens.\n" +
                        "- If your controller's Home button is taken by Android, turn on 'BACK + START = Home' in Settings."
            )
        )
    }

    // ------------------------------------------------------------- Profiles
    private fun profilesTab() {
        content.addView(button("New profile", true) {
            askText("New profile", "") { n ->
                Store.save(Store.defaultProfile(n))
                useProfile(n)
            }
        })
        content.addView(button("Import profile file") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            startActivityForResult(i, 1)
        })
        content.addView(label("Tap a profile for options."))
        for (n in Store.names()) {
            val isActive = n == Store.active()
            content.addView(button(if (isActive) "$n   (active)" else n, isActive) {
                profileMenu(n)
            })
        }
    }

    private fun profileMenu(n: String) {
        val items = arrayOf("Use this profile", "Rename", "Duplicate", "Export to file", "Delete")
        AlertDialog.Builder(this).setTitle(n).setItems(items) { _, which ->
            when (which) {
                0 -> useProfile(n)
                1 -> askText("Rename", n) { new ->
                    Store.rename(n, new)
                    useProfile(Store.active())
                }
                2 -> askText("Name of the copy", "$n copy") { new ->
                    Store.duplicate(n, new)
                    show()
                }
                3 -> {
                    pendingExport = n
                    val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
                    i.addCategory(Intent.CATEGORY_OPENABLE)
                    i.type = "application/json"
                    i.putExtra(Intent.EXTRA_TITLE, "$n.json")
                    startActivityForResult(i, 2)
                }
                4 -> {
                    if (n == Store.active() || Store.names().size < 2) {
                        toast("Switch to another profile first")
                    } else {
                        Store.delete(n)
                        show()
                    }
                }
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
                useProfile(Store.importText(text))
            } else if (requestCode == 2) {
                val n = pendingExport ?: return
                contentResolver.openOutputStream(uri)!!.use { it.write(Store.exportText(n).toByteArray()) }
                toast("Exported")
            }
        } catch (e: Exception) {
            toast("That did not work: " + e.message)
        }
    }

    // -------------------------------------------------------- action dialog
    private fun actionDialog(initial: JSONObject?, title: String, onOk: (JSONObject) -> Unit) {
        val a = initial ?: Store.noneAction()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(8), dp(16), dp(8))

        val tapPick = PosPicker(this, a.optDouble("x", 0.5), a.optDouble("y", 0.5))
        val tapMs = EditText(this)
        tapMs.inputType = InputType.TYPE_CLASS_NUMBER
        tapMs.setText(a.optLong("ms", 60).toString())
        val tapPanel = LinearLayout(this)
        tapPanel.orientation = LinearLayout.VERTICAL
        tapPanel.addView(label("Touch where the tap should happen (box = your screen):"))
        tapPanel.addView(tapPick)
        tapPanel.addView(label("Press time in ms (60 = quick tap, 700 = long press)"))
        tapPanel.addView(tapMs)

        val swA = PosPicker(this, a.optDouble("x1", 0.3), a.optDouble("y1", 0.5))
        val swB = PosPicker(this, a.optDouble("x2", 0.7), a.optDouble("y2", 0.5))
        val swPanel = LinearLayout(this)
        swPanel.orientation = LinearLayout.VERTICAL
        swPanel.addView(label("Swipe starts here:"))
        swPanel.addView(swA)
        swPanel.addView(label("Swipe ends here:"))
        swPanel.addView(swB)

        val laySp = spinner(Store.layoutNames(profile), a.optString("name"), {})
        val layPanel = LinearLayout(this)
        layPanel.orientation = LinearLayout.VERTICAL
        layPanel.addView(label("Open this layout:"))
        layPanel.addView(laySp)

        val glSp = spinner(listOf("back", "home", "recents"), a.optString("what", "back"), {})
        val glPanel = LinearLayout(this)
        glPanel.orientation = LinearLayout.VERTICAL
        glPanel.addView(label("Android system button:"))
        glPanel.addView(glSp)

        fun showPanel(t: String) {
            tapPanel.visibility = if (t == "tap") View.VISIBLE else View.GONE
            swPanel.visibility = if (t == "swipe") View.VISIBLE else View.GONE
            layPanel.visibility = if (t == "layout") View.VISIBLE else View.GONE
            glPanel.visibility = if (t == "global") View.VISIBLE else View.GONE
        }

        val types = listOf("none", "tap", "swipe", "layout", "global")
        val typeSp = spinner(types, a.optString("type", "none")) { showPanel(it) }
        box.addView(label("What should it do?"))
        box.addView(typeSp)
        box.addView(tapPanel)
        box.addView(swPanel)
        box.addView(layPanel)
        box.addView(glPanel)
        showPanel(a.optString("type", "none"))

        val sv = ScrollView(this)
        sv.addView(box)
        AlertDialog.Builder(this).setTitle(title).setView(sv)
            .setPositiveButton("OK") { _, _ ->
                val r: JSONObject = when (typeSp.selectedItem as String) {
                    "tap" -> Store.tapAction(tapPick.px, tapPick.py, tapMs.text.toString().toLongOrNull() ?: 60L)
                    "swipe" -> JSONObject().put("type", "swipe")
                        .put("x1", swA.px).put("y1", swA.py)
                        .put("x2", swB.px).put("y2", swB.py).put("ms", 300)
                    "layout" -> JSONObject().put("type", "layout")
                        .put("name", (laySp.selectedItem as? String) ?: "")
                    "global" -> JSONObject().put("type", "global").put("what", glSp.selectedItem as String)
                    else -> Store.noneAction()
                }
                onOk(r)
            }
            .setNegativeButton("Cancel", null).show()
    }

    // -------------------------------------------------------------- Buttons
    private fun buttonsTab() {
        content.addView(label("Tap a button to choose what it does in your game."))
        val bind = profile.getJSONObject("bindings")
        for (b in Store.BUTTONS) {
            content.addView(button("$b   >   " + actionText(bind.optJSONObject(b))) {
                actionDialog(bind.optJSONObject(b), b) { r ->
                    bind.put(b, r)
                    commit()
                    show()
                }
            })
        }
    }

    // -------------------------------------------------------------- Layouts
    private fun layoutsTab() {
        val names = Store.layoutNames(profile)
        if (!names.contains(curLayout)) curLayout = names.first()
        val lay = Store.layout(profile, curLayout)

        content.addView(spinner(names, curLayout) {
            if (it != curLayout) {
                curLayout = it
                show()
            }
        })
        content.addView(button("Layout options (new, rename, resize, delete)") { layoutMenu(lay) })
        content.addView(label("Tap a box to set its name and action. Long-press to clear it."))

        val rows = lay.getInt("rows")
        val cols = lay.getInt("cols")
        val grid = GridLayout(this)
        grid.columnCount = cols
        val boxes = lay.getJSONObject("boxes")
        val cell = Math.min(dp(84), (resources.displayMetrics.widthPixels - dp(40)) / cols)
        for (r in 0 until rows) for (c in 0 until cols) {
            val key = "$r,$c"
            val box = boxes.optJSONObject(key)
            val b = Button(this)
            b.isAllCaps = false
            b.textSize = 11f
            b.text = if (box != null) box.optString("label") + "\n" + actionText(box.optJSONObject("action")) else "(empty)"
            b.setOnClickListener {
                askText("Box name", box?.optString("label") ?: "") { label ->
                    actionDialog(box?.optJSONObject("action"), "Box action") { act ->
                        boxes.put(key, JSONObject().put("label", label).put("action", act))
                        commit()
                        show()
                    }
                }
            }
            b.setOnLongClickListener {
                boxes.remove(key)
                commit()
                show()
                true
            }
            val lp = GridLayout.LayoutParams(GridLayout.spec(r), GridLayout.spec(c))
            lp.width = cell
            lp.height = cell
            lp.setMargins(2, 2, 2, 2)
            grid.addView(b, lp)
        }
        content.addView(grid)
    }

    private fun layoutMenu(lay: JSONObject) {
        val items = arrayOf("New layout", "Rename", "Resize grid", "Make start layout", "Delete")
        AlertDialog.Builder(this).setTitle(lay.getString("name")).setItems(items) { _, which ->
            when (which) {
                0 -> askText("New layout", "") { n ->
                    if (Store.layoutNames(profile).contains(n)) {
                        toast("That name exists")
                    } else {
                        profile.getJSONArray("layouts").put(Store.newLayout(n, 3, 5))
                        curLayout = n
                        commit()
                        show()
                    }
                }
                1 -> askText("Rename layout", lay.getString("name")) { n ->
                    val old = lay.getString("name")
                    lay.put("name", n)
                    if (profile.getString("default_layout") == old) profile.put("default_layout", n)
                    curLayout = n
                    commit()
                    show()
                }
                2 -> resizeDialog(lay)
                3 -> {
                    profile.put("default_layout", lay.getString("name"))
                    commit()
                    toast("Start layout set")
                }
                4 -> {
                    val all = profile.getJSONArray("layouts")
                    if (all.length() < 2) {
                        toast("Keep at least one layout")
                    } else {
                        val keep = JSONArray()
                        for (i in 0 until all.length()) {
                            if (all.getJSONObject(i) !== lay) keep.put(all.getJSONObject(i))
                        }
                        profile.put("layouts", keep)
                        if (profile.getString("default_layout") == lay.getString("name")) {
                            profile.put("default_layout", keep.getJSONObject(0).getString("name"))
                        }
                        curLayout = profile.getString("default_layout")
                        commit()
                        show()
                    }
                }
            }
        }.show()
    }

    private fun resizeDialog(lay: JSONObject) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(8), dp(16), dp(8))
        val r = EditText(this)
        r.inputType = InputType.TYPE_CLASS_NUMBER
        r.setText(lay.getInt("rows").toString())
        val c = EditText(this)
        c.inputType = InputType.TYPE_CLASS_NUMBER
        c.setText(lay.getInt("cols").toString())
        box.addView(label("Rows (1-8)"))
        box.addView(r)
        box.addView(label("Columns (1-8)"))
        box.addView(c)
        AlertDialog.Builder(this).setTitle("Resize grid").setView(box)
            .setPositiveButton("OK") { _, _ ->
                val nr = (r.text.toString().toIntOrNull() ?: 3).coerceIn(1, 8)
                val nc = (c.text.toString().toIntOrNull() ?: 5).coerceIn(1, 8)
                lay.put("rows", nr)
                lay.put("cols", nc)
                val boxes = lay.getJSONObject("boxes")
                val drop = ArrayList<String>()
                for (k in boxes.keys()) {
                    val parts = k.split(",")
                    if (parts[0].toInt() >= nr || parts[1].toInt() >= nc) drop.add(k)
                }
                for (k in drop) boxes.remove(k)
                commit()
                show()
            }
            .setNegativeButton("Cancel", null).show()
    }

    // --------------------------------------------------------------- Combos
    private fun combosTab() {
        content.addView(label("Hold Home, then press the two buttons in order."))
        content.addView(button("Add combo", true) {
            comboDialog(null) { c ->
                profile.getJSONArray("combos").put(c)
                commit()
                show()
            }
        })
        val arr = profile.getJSONArray("combos")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val seq = c.getJSONArray("seq")
            content.addView(button("Home, ${seq.getString(0)}, ${seq.getString(1)}   >   " + actionText(c.optJSONObject("action"))) {
                AlertDialog.Builder(this).setTitle("Combo").setItems(arrayOf("Edit", "Delete")) { _, w ->
                    if (w == 0) {
                        comboDialog(c) { n ->
                            arr.put(i, n)
                            commit()
                            show()
                        }
                    } else {
                        val keep = JSONArray()
                        for (j in 0 until arr.length()) if (j != i) keep.put(arr.getJSONObject(j))
                        profile.put("combos", keep)
                        commit()
                        show()
                    }
                }.show()
            })
        }
    }

    private fun comboDialog(existing: JSONObject?, onSave: (JSONObject) -> Unit) {
        val first = arrayOf(existing?.getJSONArray("seq")?.getString(0) ?: "X")
        val second = arrayOf(existing?.getJSONArray("seq")?.getString(1) ?: "A")
        val act = arrayOf<JSONObject>(existing?.optJSONObject("action") ?: Store.noneAction())
        val btns = Store.BUTTONS
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(8), dp(16), dp(8))
        box.addView(label("Home, then:"))
        box.addView(spinner(btns, first[0]) { first[0] = it })
        box.addView(label("then:"))
        box.addView(spinner(btns, second[0]) { second[0] = it })
        val actBtn = Button(this)
        actBtn.isAllCaps = false
        actBtn.text = "Action: " + actionText(act[0])
        actBtn.setOnClickListener {
            actionDialog(act[0], "Combo action") { r ->
                act[0] = r
                actBtn.text = "Action: " + actionText(r)
            }
        }
        box.addView(actBtn)
        AlertDialog.Builder(this).setTitle("Combo").setView(box)
            .setPositiveButton("Save") { _, _ ->
                onSave(
                    JSONObject().put("seq", JSONArray().put(first[0]).put(second[0]))
                        .put("action", act[0])
                )
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ------------------------------------------------------------- Settings
    /** Adds "name: value" and a slider to the page. progress = value - min. */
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

    private fun settingsTab() {
        val s = profile.getJSONObject("settings")
        val p = profile.getJSONObject("pause")

        val speedLabel = label("Virtual mouse speed: " + s.optInt("cursor_speed", 18))
        val speed = SeekBar(this)
        speed.max = 58
        speed.progress = (s.optInt("cursor_speed", 18) - 2).coerceIn(0, 58)
        speed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                speedLabel.text = "Virtual mouse speed: " + (v + 2)
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        content.addView(speedLabel)
        content.addView(speed)

        val fb = CheckBox(this)
        fb.text = "BACK + START together act as Home (use if Home does not work)"
        fb.setTextColor(Color.WHITE)
        fb.isChecked = s.optBoolean("home_fallback", false)
        content.addView(fb)

        val sc = CheckBox(this)
        sc.text = "Use sticks: left = move, right = aim"
        sc.setTextColor(Color.WHITE)
        sc.isChecked = s.optBoolean("stick_capture", true)
        content.addView(sc)

        val joy = s.getJSONObject("joystick")
        val cam = s.getJSONObject("camera")
        content.addView(label("Where is your game's on-screen MOVE stick? (touch its center)", 14f, ORANGE))
        val joyPick = PosPicker(this, joy.optDouble("x", 0.15), joy.optDouble("y", 0.72))
        content.addView(joyPick)
        val joyR = seek("Move stick reach", 3, 30, (joy.optDouble("r", 0.12) * 100).toInt(), "%")
        content.addView(label("Where should AIM swipes start? (middle of the camera area)", 14f, ORANGE))
        val camPick = PosPicker(this, cam.optDouble("x", 0.7), cam.optDouble("y", 0.4))
        content.addView(camPick)
        val camR = seek("Aim area size", 5, 40, (cam.optDouble("r", 0.18) * 100).toInt(), "%")
        val camSpeed = seek("Aim speed", 4, 40, cam.optInt("speed", 14), "")

        content.addView(label("Pause the game when"))
        val whenSp = spinner(listOf("overlay", "menu", "never"), p.optString("when", "overlay"), {})
        content.addView(whenSp)
        content.addView(label("overlay = while any layout or the menu is open\nmenu = only while the layout menu is open"))
        content.addView(label("Pause method"))
        val modeSp = spinner(listOf("tap", "back", "none"), p.optString("mode", "tap"), {})
        content.addView(modeSp)
        content.addView(label("tap = tap your game's pause button (set its place below)\nback = press Android's Back button"))
        content.addView(label("Where is the pause button in your game?"))
        val pick = PosPicker(this, p.optDouble("x", 0.96), p.optDouble("y", 0.06))
        content.addView(pick)

        content.addView(label("Start layout"))
        val startSp = spinner(Store.layoutNames(profile), profile.getString("default_layout"), {})
        content.addView(startSp)

        content.addView(button("Save settings", true) {
            s.put("cursor_speed", speed.progress + 2)
            s.put("home_fallback", fb.isChecked)
            s.put("stick_capture", sc.isChecked)
            joy.put("x", joyPick.px).put("y", joyPick.py).put("r", joyR.progress / 100.0 + 0.03)
            cam.put("x", camPick.px).put("y", camPick.py)
                .put("r", camR.progress / 100.0 + 0.05).put("speed", camSpeed.progress + 4)
            p.put("when", whenSp.selectedItem as String)
            p.put("mode", modeSp.selectedItem as String)
            p.put("x", pick.px)
            p.put("y", pick.py)
            (startSp.selectedItem as? String)?.let { profile.put("default_layout", it) }
            commit()
            toast("Saved")
        })
    }
}
