package com.keymapper

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.io.File

/** Profiles are JSON files (one per app) and settings live in SharedPreferences. */
object Store {
    private lateinit var dir: File
    private lateinit var prefs: SharedPreferences

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        dir = File(ctx.filesDir, "profiles2")
        dir.mkdirs()
        prefs = ctx.getSharedPreferences("km2", Context.MODE_PRIVATE)
    }

    // ----------------------------------------------------------- profiles
    private fun fileFor(pkg: String) = File(dir, pkg.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json")

    fun load(pkg: String): Profile? {
        val f = fileFor(pkg)
        if (!f.exists()) return null
        return try {
            Profile.fromJson(JSONObject(f.readText()))
        } catch (e: Exception) {
            null
        }
    }

    fun save(p: Profile) = fileFor(p.pkg).writeText(p.toJson().toString(2))

    fun delete(pkg: String) {
        fileFor(pkg).delete()
    }

    fun profiles(): List<Profile> {
        val out = ArrayList<Profile>()
        for (f in (dir.listFiles() ?: emptyArray()).sortedBy { it.name }) {
            if (!f.name.endsWith(".json")) continue
            try {
                out.add(Profile.fromJson(JSONObject(f.readText())))
            } catch (e: Exception) {
            }
        }
        return out
    }

    fun exportText(pkg: String): String = (load(pkg) ?: Profile.empty(pkg, pkg)).toJson().toString(2)

    fun importText(text: String): Profile {
        val p = Profile.fromJson(JSONObject(text))
        save(p)
        return p
    }

    // ----------------------------------------------------------- settings
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()

    var ball: Boolean
        get() = prefs.getBoolean("ball", true)
        set(v) = prefs.edit().putBoolean("ball", v).apply()

    var deadzone: Int            // percent
        get() = prefs.getInt("deadzone", 20)
        set(v) = prefs.edit().putInt("deadzone", v).apply()

    var cursorSpeed: Int
        get() = prefs.getInt("cursor_speed", 18)
        set(v) = prefs.edit().putInt("cursor_speed", v).apply()

    var aimSpeed: Int
        get() = prefs.getInt("aim_speed", 14)
        set(v) = prefs.edit().putInt("aim_speed", v).apply()

    /** "R3" (one button), "BACK+START" (two buttons together) or "HOME+X" (hold Home, press X). */
    var mouseHotkey: String
        get() = prefs.getString("mouse_hotkey", "R3") ?: "R3"
        set(v) = prefs.edit().putString("mouse_hotkey", v).apply()

    var pauseOnMenu: Boolean
        get() = prefs.getBoolean("pause_on_menu", true)
        set(v) = prefs.edit().putBoolean("pause_on_menu", v).apply()

    /** Button that opens the layout menu / starts combos: GUIDE (Home), START or BACK. */
    var menuKey: String
        get() = prefs.getString("menu_key", "GUIDE") ?: "GUIDE"
        set(v) = prefs.edit().putString("menu_key", v).apply()

    /** Show the ball everywhere, including the home screen. */
    var ballAlways: Boolean
        get() = prefs.getBoolean("ball_always", false)
        set(v) = prefs.edit().putBoolean("ball_always", v).apply()

    // the ball keeps one position for portrait and one for landscape
    fun ballX(land: Boolean): Int = prefs.getInt(if (land) "ball_x_l" else "ball_x_p", 0)
    fun ballY(land: Boolean): Int = prefs.getInt(if (land) "ball_y_l" else "ball_y_p", 200)
    fun setBall(land: Boolean, x: Int, y: Int) {
        prefs.edit().putInt(if (land) "ball_x_l" else "ball_x_p", x)
            .putInt(if (land) "ball_y_l" else "ball_y_p", y).apply()
    }
}
