package com.keymapper

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Profiles are JSON files in the app's private folder.
 *
 * Actions (all positions are fractions 0..1 of the landscape screen):
 *   {"type":"none"}
 *   {"type":"tap","x":0.5,"y":0.5,"ms":60}
 *   {"type":"swipe","x1":..,"y1":..,"x2":..,"y2":..,"ms":300}
 *   {"type":"layout","name":"Backpack"}
 *   {"type":"global","what":"back"}       back | home | recents
 */
object Store {
    val BUTTONS = listOf(
        "A", "B", "X", "Y", "LB", "RB", "LT", "RT", "START", "BACK",
        "L3", "R3", "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT"
    )

    private lateinit var dir: File
    private lateinit var prefs: SharedPreferences

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        dir = File(ctx.filesDir, "profiles")
        dir.mkdirs()
        prefs = ctx.getSharedPreferences("km", Context.MODE_PRIVATE)
        if (names().isEmpty()) {
            save(defaultProfile("My first game"))
            setActive("My first game")
        }
    }

    // ------------------------------------------------------------- prefs
    fun enabled(): Boolean = prefs.getBoolean("enabled", true)
    fun setEnabled(v: Boolean) = prefs.edit().putBoolean("enabled", v).apply()
    fun active(): String {
        val a = prefs.getString("active", null)
        return if (a != null && names().contains(a)) a else names().first()
    }
    fun setActive(n: String) = prefs.edit().putString("active", n).apply()

    // ---------------------------------------------------------- file ops
    private fun fileFor(name: String) =
        File(dir, name.replace(Regex("[^\\w .-]"), "_").trim() + ".json")

    fun names(): List<String> {
        val out = ArrayList<String>()
        for (f in (dir.listFiles() ?: emptyArray()).sortedBy { it.name }) {
            if (!f.name.endsWith(".json")) continue
            try {
                out.add(JSONObject(f.readText()).getString("name"))
            } catch (e: Exception) {
            }
        }
        return out
    }

    fun load(name: String): JSONObject = normalize(JSONObject(fileFor(name).readText()))
    fun save(p: JSONObject) = fileFor(p.getString("name")).writeText(p.toString(2))
    fun delete(name: String) {
        fileFor(name).delete()
    }

    fun rename(old: String, new: String) {
        val p = load(old)
        delete(old)
        p.put("name", new)
        save(p)
        if (prefs.getString("active", "") == old) setActive(new)
    }

    fun duplicate(name: String, copy: String) {
        val p = load(name)
        p.put("name", copy)
        save(p)
    }

    fun exportText(name: String): String = load(name).toString(2)

    fun importText(text: String): String {
        val p = normalize(JSONObject(text))
        val existing = names().toSet()
        val base = p.getString("name")
        var n = 2
        while (existing.contains(p.getString("name"))) {
            p.put("name", "$base ($n)")
            n++
        }
        save(p)
        return p.getString("name")
    }

    // ------------------------------------------------------------ models
    fun tapAction(x: Double, y: Double, ms: Long = 60) =
        JSONObject().put("type", "tap").put("x", x).put("y", y).put("ms", ms)

    fun noneAction() = JSONObject().put("type", "none")

    fun newLayout(name: String, rows: Int, cols: Int) = JSONObject()
        .put("name", name).put("rows", rows).put("cols", cols).put("boxes", JSONObject())

    fun layouts(p: JSONObject): List<JSONObject> {
        val a = p.getJSONArray("layouts")
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    fun layoutNames(p: JSONObject) = layouts(p).map { it.getString("name") }

    fun layout(p: JSONObject, name: String?): JSONObject {
        val all = layouts(p)
        return all.firstOrNull { it.getString("name") == name } ?: all.first()
    }

    fun defaultProfile(name: String): JSONObject {
        val bind = JSONObject()
        // Placeholder positions: edit them for each game in the Buttons tab.
        bind.put("A", tapAction(0.88, 0.78))
        bind.put("B", tapAction(0.95, 0.62))
        bind.put("X", tapAction(0.80, 0.62))
        bind.put("Y", tapAction(0.88, 0.46))
        bind.put("RT", tapAction(0.70, 0.80))
        for (b in BUTTONS) if (!bind.has(b)) bind.put(b, noneAction())

        val backpack = newLayout("Backpack", 3, 5)
        val boxes = backpack.getJSONObject("boxes")
        for (c in 0 until 5) {
            boxes.put(
                "2,$c", JSONObject().put("label", "Slot ${c + 1}")
                    .put("action", tapAction(0.30 + c * 0.10, 0.92))
            )
        }
        val menu = newLayout("Menu", 2, 3)

        return JSONObject()
            .put("format", "android")
            .put("name", name)
            .put("bindings", bind)
            .put(
                "settings", JSONObject()
                    .put("cursor_speed", 18)
                    .put("deadzone", 0.2)
                    .put("home_fallback", false)
                    .put("stick_capture", true)   // left stick = move, right stick = aim
                    .put("joystick", JSONObject().put("x", 0.15).put("y", 0.72).put("r", 0.12))
                    .put("camera", JSONObject().put("x", 0.70).put("y", 0.40).put("r", 0.18).put("speed", 14))
            )
            .put(
                "pause", JSONObject()
                    .put("when", "overlay")      // overlay | menu | never
                    .put("mode", "tap")          // tap | back | none
                    .put("x", 0.96).put("y", 0.06)
            )
            .put("layouts", JSONArray().put(backpack).put(menu))
            .put("default_layout", "Backpack")
            .put("combos", JSONArray())
    }

    /** Fill in anything missing so shared or older files still load. */
    fun normalize(p: JSONObject): JSONObject {
        val d = defaultProfile(p.optString("name", "Imported"))
        for (k in d.keys()) {
            if (!p.has(k)) p.put(k, d.get(k))
        }
        for (sec in listOf("settings", "pause")) {
            val have = p.getJSONObject(sec)
            val def = d.getJSONObject(sec)
            for (k in def.keys()) if (!have.has(k)) have.put(k, def.get(k))
        }
        val b = p.getJSONObject("bindings")
        for (name in BUTTONS) if (!b.has(name)) b.put(name, noneAction())
        if (p.getJSONArray("layouts").length() == 0) {
            p.getJSONArray("layouts").put(newLayout("Backpack", 3, 5))
        }
        if (!layoutNames(p).contains(p.getString("default_layout"))) {
            p.put("default_layout", layoutNames(p).first())
        }
        return p
    }
}
