package com.banglakeyboard.ime

import android.content.Context

class Prefs(c: Context) {
    private val p = c.getSharedPreferences("keyboard", Context.MODE_PRIVATE)
    private fun put(k: String, v: Any) = p.edit().apply { if (v is Boolean) putBoolean(k, v) else putString(k, v as String) }.apply()

    /** The layout the language key returns to. */
    var bangla: Mode get() = Mode.of(p.getString("bangla", null)); set(v) = put("bangla", v.name)
    var mode: Mode get() = Mode.of(p.getString("mode", null)); set(v) = put("mode", v.name)
    var theme: String get() = p.getString("theme", "dark")!!; set(v) = put("theme", v)
    var vibrate: Boolean get() = p.getBoolean("vibrate", true); set(v) = put("vibrate", v)
    var sound: Boolean get() = p.getBoolean("sound", false); set(v) = put("sound", v)
    var recentEmoji: List<String>
        get() = p.getString("emoji", "")!!.split(' ').filter { it.isNotEmpty() }
        set(v) = put("emoji", v.joinToString(" "))
    /** Off: the text is exactly what the Avro letters spell. On: casual spellings are replaced as you type. */
    var smart: Boolean get() = p.getBoolean("smart", false); set(v) = put("smart", v)
    var learn: Boolean get() = p.getBoolean("learn", true); set(v) = put("learn", v)
    var clipboard: Boolean get() = p.getBoolean("clipboard", true); set(v) = put("clipboard", v)
}
