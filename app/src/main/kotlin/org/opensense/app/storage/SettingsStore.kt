package org.opensense.app.storage

import android.content.Context
import org.opensense.core.model.PressureUnit
import org.opensense.core.model.VehicleProfile

enum class Look { DARK, LIGHT, PHONE }

/** Preferences only. Never persists device identifiers, readings or location. */
class SettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("opensense_settings", Context.MODE_PRIVATE)
    /** Left by versions before 0.6.2, which could send connection reports. */
    init { if (preferences.contains("install_id") || preferences.contains("share_diagnostics")) preferences.edit().remove("install_id").remove("share_diagnostics").apply() }
    var look: Look
        get() = Look.entries.find { it.name == preferences.getString("look", null) } ?: if (preferences.getBoolean("dark_theme", true)) Look.DARK else Look.LIGHT
        set(value) { preferences.edit().putString("look", value.name).apply() }
    var welcomed: Boolean
        get() = preferences.getBoolean("welcomed", false)
        set(value) { preferences.edit().putBoolean("welcomed", value).apply() }
    var pressureUnit: PressureUnit
        get() = PressureUnit.entries.find { it.name == preferences.getString("pressure_unit", null) } ?: PressureUnit.PSI
        set(value) { preferences.edit().putString("pressure_unit", value.name).apply() }
    /** Whose EcoSense scores are being collected. Stays on this phone. */
    var driver: String
        get() = preferences.getString("driver", null).orEmpty()
        set(value) { preferences.edit().putString("driver", value).apply() }
    /** Warnings the user does not want to see again today. Tomorrow they are back. */
    var hiddenToday: Set<String>
        get() = if (preferences.getLong("hidden_day", 0) == today()) preferences.getStringSet("hidden", null).orEmpty().toSet() else emptySet()
        set(value) { preferences.edit().putLong("hidden_day", today()).putStringSet("hidden", value).apply() }
    private fun today() = java.time.LocalDate.now().toEpochDay()
    /** Save the parked place when the phone leaves the car. Needs location "all the time", so it is off until asked for. */
    var autoPark: Boolean
        get() = preferences.getBoolean("auto_park", false)
        set(value) { preferences.edit().putBoolean("auto_park", value).apply() }
    /** Connect whenever this phone joins the car. */
    var autoConnect: Boolean
        get() = preferences.getBoolean("auto_connect", true)
        set(value) { preferences.edit().putBoolean("auto_connect", value).apply() }
    /** The source the car is put on when it starts, as the head unit's own number; null leaves it as it is. */
    var startSource: Int?
        get() = preferences.getInt("start_source", BLUETOOTH).takeIf { it in 0..5 }
        set(value) { preferences.edit().putInt("start_source", value ?: -1).apply() }
    private companion object { const val BLUETOOTH = 3 }
    var profile: VehicleProfile?
        get() = runCatching {
            // Older versions also offered Legacy BlueSense, which is no longer supported: ask again.
            if (preferences.getString("family", "NEW") == "LEGACY") null
            else VehicleProfile(preferences.getString("variant", "") ?: "")
        }.getOrNull()
        set(value) {
            preferences.edit().remove("family").putString("variant", value?.variant).apply()
        }
}
