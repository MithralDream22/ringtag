package app.ringtag

import android.content.Context

/** Small persistent settings. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("ringtag", Context.MODE_PRIVATE)

    /** Show a separate "SIM 2 ringtone" slot (dual-SIM phones). */
    var sim2Enabled: Boolean
        get() = sp.getBoolean("sim2_enabled", false)
        set(value) = sp.edit().putBoolean("sim2_enabled", value).apply()

    /** System-settings key the OEM uses for the SIM 2 ringtone. */
    var sim2Key: String
        get() = sp.getString("sim2_key", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_SIM2_KEY
        set(value) = sp.edit().putString("sim2_key", value.trim()).apply()

    /** Last pattern used for "tags from filename". */
    var filenamePattern: String
        get() = sp.getString("filename_pattern", null) ?: "%artist% - %title%"
        set(value) = sp.edit().putString("filename_pattern", value).apply()

    companion object {
        const val DEFAULT_SIM2_KEY = "ringtone2"
    }
}
