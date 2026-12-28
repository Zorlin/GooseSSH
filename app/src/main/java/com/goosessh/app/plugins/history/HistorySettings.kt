package com.goosessh.app.plugins.history

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistorySettings(
    val captureEnabled: Boolean = true,
    val manualPaused: Boolean = false,
    val optedOutHostIds: Set<String> = emptySet(),
)

object HistorySettingsStore {
    fun load(file: File): HistorySettings {
        if (!file.exists()) return HistorySettings()
        return runCatching {
            val json = JSONObject(file.readText())
            val optedOut = mutableSetOf<String>()
            json.optJSONArray("opted_out_host_ids")?.let { array ->
                for (index in 0 until array.length()) {
                    val id = array.optString(index)
                    if (id.isNotBlank()) optedOut += id
                }
            }
            HistorySettings(
                captureEnabled = json.optBoolean("capture_enabled", true),
                manualPaused = json.optBoolean("manual_paused", false),
                optedOutHostIds = optedOut,
            )
        }.getOrDefault(HistorySettings())
    }

    fun save(file: File, settings: HistorySettings) {
        file.parentFile?.mkdirs()
        val json = JSONObject().apply {
            put("capture_enabled", settings.captureEnabled)
            put("manual_paused", settings.manualPaused)
            put("opted_out_host_ids", JSONArray().apply {
                settings.optedOutHostIds.sorted().forEach { put(it) }
            })
        }
        file.writeText(json.toString(2))
    }
}
