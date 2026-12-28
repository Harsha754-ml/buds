package com.harsha.buds.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.budsDataStore by preferencesDataStore(name = "buds_settings")

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    TRUE_BLACK("True Black"),
    LIGHT("Light")
}

data class CustomEqPreset(
    val id: String,
    val name: String,
    val gainsMb: List<Int>
)

data class BudsUserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColors: Boolean = false,
    val reducedMotion: Boolean = false,
    val autoApplySoundProfiles: Boolean = false,
    val redactDiagnosticsByDefault: Boolean = true,
    val readOnlyLabDefault: Boolean = true,
    val lastSelectedAddress: String? = null,
    val favoriteAddresses: Set<String> = emptySet(),
    val deviceAliases: Map<String, String> = emptyMap(),
    val customPresets: List<CustomEqPreset> = emptyList(),
    val deviceSoundProfiles: Map<String, String> = emptyMap(), // address -> preset name/id
    val favoriteExperiments: Set<String> = emptySet()
)

class BudsPreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLORS = booleanPreferencesKey("dynamic_colors")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val AUTO_APPLY_PROFILES = booleanPreferencesKey("auto_apply_profiles")
        val REDACT_DIAGNOSTICS = booleanPreferencesKey("redact_diagnostics")
        val READ_ONLY_LAB = booleanPreferencesKey("read_only_lab")
        val LAST_SELECTED = stringPreferencesKey("last_selected_address")
        val FAVORITES = stringSetPreferencesKey("favorite_addresses")
        val ALIASES_JSON = stringPreferencesKey("device_aliases_json")
        val CUSTOM_PRESETS_JSON = stringPreferencesKey("custom_eq_presets_json")
        val DEVICE_PROFILES_JSON = stringPreferencesKey("device_sound_profiles_json")
        val FAVORITE_EXPERIMENTS = stringSetPreferencesKey("favorite_lab_experiments")
    }

    val preferences: Flow<BudsUserPreferences> = context.budsDataStore.data.map { prefs ->
        BudsUserPreferences(
            themeMode = prefs[Keys.THEME_MODE]?.let { name ->
                ThemeMode.entries.firstOrNull { it.name == name }
            } ?: ThemeMode.DARK,
            dynamicColors = prefs[Keys.DYNAMIC_COLORS] ?: false,
            reducedMotion = prefs[Keys.REDUCED_MOTION] ?: false,
            autoApplySoundProfiles = prefs[Keys.AUTO_APPLY_PROFILES] ?: false,
            redactDiagnosticsByDefault = prefs[Keys.REDACT_DIAGNOSTICS] ?: true,
            readOnlyLabDefault = prefs[Keys.READ_ONLY_LAB] ?: true,
            lastSelectedAddress = prefs[Keys.LAST_SELECTED],
            favoriteAddresses = prefs[Keys.FAVORITES].orEmpty(),
            deviceAliases = decodeStringMap(prefs[Keys.ALIASES_JSON]),
            customPresets = decodeCustomPresets(prefs[Keys.CUSTOM_PRESETS_JSON]),
            deviceSoundProfiles = decodeStringMap(prefs[Keys.DEVICE_PROFILES_JSON]),
            favoriteExperiments = prefs[Keys.FAVORITE_EXPERIMENTS].orEmpty()
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.budsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColors(enabled: Boolean) {
        context.budsDataStore.edit { it[Keys.DYNAMIC_COLORS] = enabled }
    }

    suspend fun setReducedMotion(enabled: Boolean) {
        context.budsDataStore.edit { it[Keys.REDUCED_MOTION] = enabled }
    }

    suspend fun setAutoApplySoundProfiles(enabled: Boolean) {
        context.budsDataStore.edit { it[Keys.AUTO_APPLY_PROFILES] = enabled }
    }

    suspend fun setRedactDiagnostics(enabled: Boolean) {
        context.budsDataStore.edit { it[Keys.REDACT_DIAGNOSTICS] = enabled }
    }

    suspend fun setLastSelectedAddress(address: String?) {
        context.budsDataStore.edit {
            if (address == null) it.remove(Keys.LAST_SELECTED)
            else it[Keys.LAST_SELECTED] = address
        }
    }

    suspend fun toggleFavorite(address: String) {
        context.budsDataStore.edit { prefs ->
            val next = prefs[Keys.FAVORITES].orEmpty().toMutableSet()
            if (!next.add(address)) next.remove(address)
            prefs[Keys.FAVORITES] = next
        }
    }

    suspend fun toggleFavoriteExperiment(experimentId: String) {
        context.budsDataStore.edit { prefs ->
            val next = prefs[Keys.FAVORITE_EXPERIMENTS].orEmpty().toMutableSet()
            if (!next.add(experimentId)) next.remove(experimentId)
            prefs[Keys.FAVORITE_EXPERIMENTS] = next
        }
    }

    suspend fun setDeviceAlias(address: String, alias: String?) {
        context.budsDataStore.edit { prefs ->
            val map = decodeStringMap(prefs[Keys.ALIASES_JSON]).toMutableMap()
            val trimmed = alias?.trim().orEmpty()
            if (trimmed.isEmpty()) map.remove(address) else map[address] = trimmed.take(40)
            prefs[Keys.ALIASES_JSON] = encodeStringMap(map)
        }
    }

    suspend fun saveCustomPresets(presets: List<CustomEqPreset>) {
        context.budsDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_PRESETS_JSON] = encodeCustomPresets(presets)
        }
    }

    suspend fun setDeviceSoundProfile(address: String, presetKey: String?) {
        context.budsDataStore.edit { prefs ->
            val map = decodeStringMap(prefs[Keys.DEVICE_PROFILES_JSON]).toMutableMap()
            if (presetKey.isNullOrBlank()) map.remove(address) else map[address] = presetKey
            prefs[Keys.DEVICE_PROFILES_JSON] = encodeStringMap(map)
        }
    }

    companion object {
        fun encodeStringMap(map: Map<String, String>): String {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            return obj.toString()
        }

        fun decodeStringMap(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                val out = LinkedHashMap<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    out[key] = obj.optString(key)
                }
                out
            }.getOrDefault(emptyMap())
        }

        fun encodeCustomPresets(presets: List<CustomEqPreset>): String {
            val root = JSONObject().put("schemaVersion", 1)
            val arr = JSONArray()
            presets.forEach { p ->
                val gains = JSONArray()
                p.gainsMb.forEach { gains.put(it) }
                arr.put(JSONObject().put("id", p.id).put("name", p.name).put("gainsMb", gains))
            }
            root.put("presets", arr)
            return root.toString(2)
        }

        fun decodeCustomPresets(raw: String?): List<CustomEqPreset> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val root = if (raw.trimStart().startsWith("[")) {
                    JSONObject().put("presets", JSONArray(raw))
                } else {
                    JSONObject(raw)
                }
                val arr = root.optJSONArray("presets") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").ifBlank { "custom_$i" }
                        val name = obj.optString("name").trim().ifBlank { "Custom ${i + 1}" }
                        val gainsArr = obj.optJSONArray("gainsMb") ?: continue
                        val gains = List(gainsArr.length()) { idx -> gainsArr.optInt(idx, 0) }
                        if (gains.isNotEmpty()) add(CustomEqPreset(id, name.take(32), gains))
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
