package com.goosessh.app.plugins

import com.goosessh.app.plugins.history.HistoryPlugin

/**
 * Registry of plugins compiled into GooseSSH. Plugins are enabled/disabled by
 * the user in Settings; command capture starts disabled by default.
 */
object BuiltInPlugins {
    fun register(host: PluginHost) {
        host.register(HistoryPlugin(), defaultEnabled = false)
    }
}
