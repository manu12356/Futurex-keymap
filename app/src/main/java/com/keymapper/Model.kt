package com.keymapper

import org.json.JSONArray
import org.json.JSONObject

/** Names of everything that can be placed on the screen in the editor. */
object Keys {
    const val LSTICK = "LSTICK"   // left stick drives an on-screen move stick
    const val RSTICK = "RSTICK"   // right stick aims (camera swipe area)
    const val DPAD = "DPAD"       // D-pad keys drive an on-screen move stick
    const val PAUSE = "PAUSE"     // the game's own pause button (tapped when the menu opens)

    val BUTTONS = listOf(
        "A", "B", "X", "Y", "LB", "RB", "LT", "RT", "L3", "R3",
        "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT"
    )
    val ALL = BUTTONS + listOf(LSTICK, RSTICK, DPAD, PAUSE)

    fun label(k: String): String = when (k) {
        "DPAD_UP" -> "Up"
        "DPAD_DOWN" -> "Down"
        "DPAD_LEFT" -> "Left"
        "DPAD_RIGHT" -> "Right"
        LSTICK -> "L-Stick"
        RSTICK -> "R-Stick"
        DPAD -> "D-Pad"
        PAUSE -> "Pause"
        else -> k
    }

    fun isRing(k: String) = k == LSTICK || k == RSTICK || k == DPAD
}

class Node(var key: String, var x: Double, var y: Double, var r: Double) {
    fun copy() = Node(key, x, y, r)
}

class Layout(var name: String, val nodes: MutableList<Node> = ArrayList()) {
    fun find(key: String): Node? {
        for (n in nodes) if (n.key == key) return n
        return null
    }

    fun copy(): Layout {
        val l = Layout(name)
        for (n in nodes) l.nodes.add(n.copy())
        return l
    }
}

/** One profile per app (package name); each has several control layouts. */
class Profile(var pkg: String, var label: String, val layouts: MutableList<Layout>) {
    var active = 0

    fun layout(): Layout = layouts[active.coerceIn(0, layouts.size - 1)]

    fun copy(): Profile {
        val p = Profile(pkg, label, ArrayList())
        for (l in layouts) p.layouts.add(l.copy())
        p.active = active
        return p
    }

    fun toJson(): JSONObject {
        val ls = JSONArray()
        for (l in layouts) {
            val ns = JSONArray()
            for (n in l.nodes) {
                ns.put(JSONObject().put("key", n.key).put("x", n.x).put("y", n.y).put("r", n.r))
            }
            ls.put(JSONObject().put("name", l.name).put("nodes", ns))
        }
        return JSONObject().put("pkg", pkg).put("label", label).put("active", active).put("layouts", ls)
    }

    companion object {
        fun empty(pkg: String, label: String): Profile {
            val p = Profile(pkg, label, ArrayList())
            p.layouts.add(Layout("Layout 1"))
            return p
        }

        fun defaultRadius(key: String): Double = when (key) {
            Keys.RSTICK -> 0.18
            Keys.LSTICK, Keys.DPAD -> 0.12
            else -> 0.0
        }

        fun fromJson(o: JSONObject): Profile {
            val p = Profile(o.getString("pkg"), o.optString("label", o.getString("pkg")), ArrayList())
            val ls = o.optJSONArray("layouts")
            if (ls != null) {
                for (i in 0 until ls.length()) {
                    val lo = ls.getJSONObject(i)
                    val l = Layout(lo.optString("name", "Layout ${i + 1}"))
                    val ns = lo.optJSONArray("nodes")
                    if (ns != null) {
                        for (j in 0 until ns.length()) {
                            val no = ns.getJSONObject(j)
                            val key = no.getString("key")
                            l.nodes.add(
                                Node(
                                    key, no.optDouble("x", 0.5), no.optDouble("y", 0.5),
                                    no.optDouble("r", defaultRadius(key))
                                )
                            )
                        }
                    }
                    p.layouts.add(l)
                }
            }
            if (p.layouts.isEmpty()) p.layouts.add(Layout("Layout 1"))
            p.active = o.optInt("active", 0).coerceIn(0, p.layouts.size - 1)
            return p
        }
    }
}
