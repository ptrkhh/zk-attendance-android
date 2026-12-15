package io.github.ptrkhh.zkattendance.data

import android.content.Context

/** What the phone remembers about the terminal and the rules: address, port, comm key, grace and the hide threshold. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var host: String?
        get() = prefs.getString("host", null)
        set(v) = prefs.edit().putString("host", v).apply()
    var port: Int
        get() = prefs.getInt("port", 4370)
        set(v) = prefs.edit().putInt("port", v).apply()
    var commKey: Int
        get() = prefs.getInt("commKey", 0)
        set(v) = prefs.edit().putInt("commKey", v).apply()

    /** Seconds of grace: 0 is strict, 300 is the 5-minute grace. */
    var grace: Int
        get() = prefs.getInt("grace", 0)
        set(v) = prefs.edit().putInt("grace", v).apply()

    /** People with fewer days on record than this are hidden. */
    var hideMin: Int
        get() = prefs.getInt("hideMin", 30)
        set(v) = prefs.edit().putInt("hideMin", v).apply()
}
