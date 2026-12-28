package com.goosessh.app.plugins

import android.content.Context
import com.goosessh.app.data.AppRepository
import java.io.File

class AndroidPluginStorage(
    context: Context,
    private val pluginId: String,
) : PluginStorage {
    private val root = File(context.applicationContext.filesDir, "plugins/$pluginId")

    override val directory: File
        get() {
            root.mkdirs()
            return root
        }

    override fun file(name: String): File {
        val safe = safeName(name)
        root.mkdirs()
        return File(root, safe)
    }

    override fun databaseFile(name: String): File = file(name)

    private fun safeName(name: String): String {
        require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name) {
            "Invalid plugin storage name: $name"
        }
        return name
    }
}

class AndroidPluginEnvironment(
    context: Context,
    private val hostDirectoryProvider: () -> List<PluginHostInfo> = { emptyList() },
    private val sessionInfoProvider: (String) -> PluginSessionInfo? = { null },
    private val inputSender: (String, ByteArray) -> Boolean = { _, _ -> false },
) : PluginEnvironment {
    private val appContext = context.applicationContext

    override fun storageFor(pluginId: String): PluginStorage = AndroidPluginStorage(appContext, pluginId)

    override fun hostDirectory(): List<PluginHostInfo> = hostDirectoryProvider()

    override fun sessionInfo(sessionId: String): PluginSessionInfo? = sessionInfoProvider(sessionId)

    override fun sendTerminalInput(sessionId: String, bytes: ByteArray): Boolean = inputSender(sessionId, bytes)
}

class RepositoryPluginStateStore(private val repository: AppRepository) : PluginStateStore {
    override fun isEnabled(pluginId: String): Boolean? = repository.state.value.settings.pluginStates[pluginId]

    override fun setEnabled(pluginId: String, enabled: Boolean) {
        val settings = repository.state.value.settings
        repository.saveSettings(settings.copy(pluginStates = settings.pluginStates + (pluginId to enabled)))
    }
}
