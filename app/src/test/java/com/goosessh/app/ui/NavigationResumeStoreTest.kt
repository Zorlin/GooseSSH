package com.goosessh.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NavigationResumeStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun roundTripsResumableScreensWithoutSecrets() {
        val file = File(tempFolder.root, "resume.json")
        val store = NavigationResumeStore(file)
        val screens = listOf(
            ResumedScreen.Home,
            ResumedScreen.AddressBook(initialTab = 2),
            ResumedScreen.ConnectionEditor("conn-1"),
            ResumedScreen.IdentityEditor(null),
            ResumedScreen.Snippets,
            ResumedScreen.SnippetEditor("snip-1"),
            ResumedScreen.PortForwardEditor(null),
            ResumedScreen.Settings,
            ResumedScreen.KnownHosts,
            ResumedScreen.PluginScreen("com.goosessh.history", "history"),
        )
        store.save(screens)
        val loaded = NavigationResumeStore(file).load()
        assertEquals(screens, loaded)
    }

    @Test
    fun corruptOrMissingFilesLoadAsEmpty() {
        val file = File(tempFolder.root, "missing.json")
        assertTrue(NavigationResumeStore(file).load().isEmpty())

        file.writeText("{bad json")
        assertTrue(NavigationResumeStore(file).load().isEmpty())

        file.writeText("""{"version":99,"screens":[]}""")
        assertTrue(NavigationResumeStore(file).load().isEmpty())
    }

    @Test
    fun skipsUnknownEntriesButKeepsValidOnes() {
        val file = File(tempFolder.root, "resume.json")
        file.writeText(
            """
            {"version":1,"screens":[
              {"type":"settings"},
              {"type":"future_screen"},
              {"type":"plugin_screen","plugin_id":"","screen_id":"x"},
              {"type":"hosts","tab":99}
            ]}
            """.trimIndent(),
        )
        val loaded = NavigationResumeStore(file).load()
        assertEquals(
            listOf(ResumedScreen.Settings, ResumedScreen.AddressBook(initialTab = 2)),
            loaded,
        )
    }
}
