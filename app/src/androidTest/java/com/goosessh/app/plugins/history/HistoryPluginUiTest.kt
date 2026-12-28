package com.goosessh.app.plugins.history

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.goosessh.app.plugins.AndroidPluginEnvironment
import com.goosessh.app.plugins.PluginHost
import com.goosessh.app.plugins.PluginHostInfo
import com.goosessh.app.plugins.PluginSessionInfo
import com.goosessh.app.plugins.PluginStateStore
import com.goosessh.app.ui.theme.GooseTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class HistoryPluginUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var host: PluginHost
    private lateinit var plugin: HistoryPlugin
    private lateinit var context: android.content.Context
    private lateinit var session: PluginSessionInfo
    private val states = mutableMapOf<String, Boolean>()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.filesDir, "plugins/com.goosessh.history").deleteRecursively()
        val store = object : PluginStateStore {
            override fun isEnabled(pluginId: String): Boolean? = states[pluginId]
            override fun setEnabled(pluginId: String, enabled: Boolean) {
                states[pluginId] = enabled
            }
        }
        host = PluginHost(
            AndroidPluginEnvironment(
                context = context,
                hostDirectoryProvider = {
                    listOf(PluginHostInfo("host-ui", "Prod Box", "prod.example.com"))
                },
            ),
            store,
        )
        plugin = HistoryPlugin()
        host.register(plugin, defaultEnabled = true)
        session = PluginSessionInfo(
            sessionId = "ui-session",
            hostConnectionId = "host-ui",
            hostNickname = "Prod Box",
            host = "prod.example.com",
            port = 22,
        )
        host.dispatchSessionAuthenticated(session)
        host.dispatchTerminalInput(session, "echo hello\r".toByteArray())
    }

    @After
    fun tearDown() {
        plugin.clearHistory()
        host.setEnabled(plugin.id, false)
        File(context.filesDir, "plugins/com.goosessh.history").deleteRecursively()
        states.clear()
    }

    @Test
    fun historyScreenShowsCapturedCommandsAndSearches() {
        composeRule.setContent {
            GooseTheme(themeMode = 2) {
                HistoryScreen(plugin)
            }
        }
        composeRule.onNodeWithText("echo hello").assertIsDisplayed()
        composeRule.onNodeWithText("Capturing commands for Prod Box").assertIsDisplayed()

        composeRule.onNode(hasSetTextAction()).performTextInput("zzzz")
        composeRule.onNodeWithText("No matching commands.").assertIsDisplayed()
    }

    @Test
    fun settingsSectionShowsPausedStateAfterHostOptOut() {
        composeRule.setContent {
            GooseTheme(themeMode = 2) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HistorySettingsSection(plugin)
                }
            }
        }
        composeRule.onNodeWithText("Capture active").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Prod Box").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Prod Box").performScrollTo().performClick()
        composeRule.onNodeWithText("Capture paused: host opted out").performScrollTo().assertIsDisplayed()
    }
}
