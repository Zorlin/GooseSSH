package com.goosessh.app.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Non-secret navigation routes that can be restored after process death or an app update. */
sealed interface ResumedScreen {
    data object Home : ResumedScreen
    data class AddressBook(val initialTab: Int) : ResumedScreen
    data class ConnectionEditor(val connectionId: String?) : ResumedScreen
    data class IdentityEditor(val identityId: String?) : ResumedScreen
    data object Snippets : ResumedScreen
    data class SnippetEditor(val snippetId: String?) : ResumedScreen
    data class PortForwardEditor(val portForwardId: String?) : ResumedScreen
    data object Settings : ResumedScreen
    data object KnownHosts : ResumedScreen
    data class PluginScreen(val pluginId: String, val screenId: String) : ResumedScreen
}

/**
 * Persists the non-terminal navigation back stack in a small app-private JSON file.
 * Deliberately never persists terminal session specs, credentials, or form drafts.
 */
class NavigationResumeStore(private val file: File) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "goosessh_resume.json"))

    private var lastWritten: String? = null

    fun save(screens: List<ResumedScreen>) {
        val json = encode(screens)
        if (json == lastWritten && file.exists()) return
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json)
            if (!temp.renameTo(file)) {
                file.writeText(json)
                temp.delete()
            }
            lastWritten = json
        }
    }

    fun load(): List<ResumedScreen> {
        if (!file.exists()) return emptyList()
        return runCatching { decode(file.readText()) }.getOrDefault(emptyList())
    }

    private fun encode(screens: List<ResumedScreen>): String {
        val array = JSONArray()
        screens.forEach { screen ->
            val obj = JSONObject()
            when (screen) {
                is ResumedScreen.Home -> obj.put("type", "home")
                is ResumedScreen.AddressBook -> {
                    obj.put("type", "hosts")
                    obj.put("tab", screen.initialTab)
                }
                is ResumedScreen.ConnectionEditor -> {
                    obj.put("type", "connection_editor")
                    obj.put("id", screen.connectionId ?: JSONObject.NULL)
                }
                is ResumedScreen.IdentityEditor -> {
                    obj.put("type", "identity_editor")
                    obj.put("id", screen.identityId ?: JSONObject.NULL)
                }
                ResumedScreen.Snippets -> obj.put("type", "snippets")
                is ResumedScreen.SnippetEditor -> {
                    obj.put("type", "snippet_editor")
                    obj.put("id", screen.snippetId ?: JSONObject.NULL)
                }
                is ResumedScreen.PortForwardEditor -> {
                    obj.put("type", "port_forward_editor")
                    obj.put("id", screen.portForwardId ?: JSONObject.NULL)
                }
                ResumedScreen.Settings -> obj.put("type", "settings")
                ResumedScreen.KnownHosts -> obj.put("type", "known_hosts")
                is ResumedScreen.PluginScreen -> {
                    obj.put("type", "plugin_screen")
                    obj.put("plugin_id", screen.pluginId)
                    obj.put("screen_id", screen.screenId)
                }
            }
            array.put(obj)
        }
        return JSONObject().put("version", 1).put("screens", array).toString()
    }

    private fun decode(raw: String): List<ResumedScreen> {
        val root = JSONObject(raw)
        if (root.optInt("version", -1) != 1) return emptyList()
        val array = root.optJSONArray("screens") ?: return emptyList()
        val result = mutableListOf<ResumedScreen>()
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val id = obj.optString("id").takeIf { it.isNotBlank() && it != "null" }
            val screen = when (obj.optString("type")) {
                "home" -> ResumedScreen.Home
                "hosts" -> ResumedScreen.AddressBook(obj.optInt("tab", 0).coerceIn(0, 2))
                "connection_editor" -> ResumedScreen.ConnectionEditor(id)
                "identity_editor" -> ResumedScreen.IdentityEditor(id)
                "snippets" -> ResumedScreen.Snippets
                "snippet_editor" -> ResumedScreen.SnippetEditor(id)
                "port_forward_editor" -> ResumedScreen.PortForwardEditor(id)
                "settings" -> ResumedScreen.Settings
                "known_hosts" -> ResumedScreen.KnownHosts
                "plugin_screen" -> {
                    val pluginId = obj.optString("plugin_id")
                    val screenId = obj.optString("screen_id")
                    if (pluginId.isNotBlank() && screenId.isNotBlank()) {
                        ResumedScreen.PluginScreen(pluginId, screenId)
                    } else {
                        null
                    }
                }
                else -> null
            }
            if (screen != null) result += screen
        }
        return result
    }
}
