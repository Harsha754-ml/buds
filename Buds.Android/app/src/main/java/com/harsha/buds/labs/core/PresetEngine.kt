package com.harsha.buds.labs.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Versioned local JSON preset manager for Buds Labs experiments.
 */
object PresetEngine {
    const val CURRENT_SCHEMA_VERSION = 1

    private fun storeFile(context: Context): File {
        val dir = File(context.filesDir, "labs_presets").apply { mkdirs() }
        return File(dir, "presets_v1.json")
    }

    fun loadAll(context: Context): List<LabPreset> {
        val file = storeFile(context)
        if (!file.exists()) return emptyList()
        return runCatching { decodeJson(file.readText()) }.getOrDefault(emptyList())
    }

    fun forExperiment(context: Context, experimentId: String): List<LabPreset> =
        loadAll(context).filter { it.experimentId == experimentId }.sortedByDescending { it.updatedAtMs }

    fun save(context: Context, experimentId: String, name: String, parameters: Map<String, String>): LabPreset {
        val cleanName = name.trim().take(48).ifBlank { "Preset" }
        val existing = loadAll(context).toMutableList()
        val preset = LabPreset(
            id = "lp_${UUID.randomUUID().toString().take(8)}",
            experimentId = experimentId,
            name = cleanName,
            schemaVersion = CURRENT_SCHEMA_VERSION,
            updatedAtMs = System.currentTimeMillis(),
            parameters = parameters
        )
        existing.add(preset)
        persist(context, existing)
        return preset
    }

    fun rename(context: Context, presetId: String, newName: String) {
        val clean = newName.trim().take(48)
        if (clean.isEmpty()) return
        val next = loadAll(context).map {
            if (it.id == presetId) it.copy(name = clean, updatedAtMs = System.currentTimeMillis()) else it
        }
        persist(context, next)
    }

    fun duplicate(context: Context, presetId: String): LabPreset? {
        val all = loadAll(context).toMutableList()
        val src = all.firstOrNull { it.id == presetId } ?: return null
        val copy = src.copy(
            id = "lp_${UUID.randomUUID().toString().take(8)}",
            name = "${src.name} (Copy)".take(48),
            updatedAtMs = System.currentTimeMillis()
        )
        all.add(copy)
        persist(context, all)
        return copy
    }

    fun delete(context: Context, presetId: String) {
        persist(context, loadAll(context).filterNot { it.id == presetId })
    }

    fun exportJson(presets: List<LabPreset>): String = encodeJson(presets)

    fun importJson(context: Context, raw: String): Int {
        val imported = decodeJson(raw)
        if (imported.isEmpty()) return 0
        val current = loadAll(context)
        val ids = current.map { it.id }.toSet()
        val merged = current + imported.map { p ->
            if (p.id in ids) p.copy(id = "lp_${UUID.randomUUID().toString().take(8)}") else p
        }
        persist(context, merged)
        return imported.size
    }

    private fun persist(context: Context, presets: List<LabPreset>) {
        runCatching {
            storeFile(context).writeText(encodeJson(presets))
        }
    }

    fun encodeJson(presets: List<LabPreset>): String {
        val root = JSONObject().put("schemaVersion", CURRENT_SCHEMA_VERSION)
        val arr = JSONArray()
        presets.forEach { p ->
            val paramsObj = JSONObject()
            p.parameters.forEach { (k, v) -> paramsObj.put(k, v) }
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("experimentId", p.experimentId)
                    .put("name", p.name)
                    .put("schemaVersion", p.schemaVersion)
                    .put("updatedAtMs", p.updatedAtMs)
                    .put("parameters", paramsObj)
            )
        }
        root.put("presets", arr)
        return root.toString(2)
    }

    fun decodeJson(raw: String): List<LabPreset> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val root = JSONObject(raw)
            val schema = root.optInt("schemaVersion", CURRENT_SCHEMA_VERSION)
            if (schema > CURRENT_SCHEMA_VERSION + 2) return emptyList()
            val arr = root.optJSONArray("presets") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val expId = obj.optString("experimentId").trim()
                    if (expId.isEmpty()) continue
                    val paramsObj = obj.optJSONObject("parameters") ?: JSONObject()
                    val params = LinkedHashMap<String, String>()
                    val keys = paramsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        params[k] = paramsObj.optString(k)
                    }
                    add(
                        LabPreset(
                            id = obj.optString("id").ifBlank { "lp_imp_$i" },
                            experimentId = expId,
                            name = obj.optString("name").trim().ifBlank { "Imported ${i + 1}" }.take(48),
                            schemaVersion = obj.optInt("schemaVersion", schema),
                            updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
                            parameters = params
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
