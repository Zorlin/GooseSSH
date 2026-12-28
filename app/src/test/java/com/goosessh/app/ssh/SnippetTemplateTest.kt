package com.goosessh.app.ssh

import com.goosessh.app.data.SessionSpec
import org.junit.Assert.assertEquals
import org.junit.Test

class SnippetTemplateTest {
    private val spec = SessionSpec(
        nickname = "prod box",
        host = "10.0.0.5",
        port = 2222,
        username = "deploy",
    )

    @Test
    fun expandsKnownVariablesAndSpacing() {
        assertEquals(
            "ssh deploy@10.0.0.5 -p 2222 # prod box/prod box",
            expandSnippetVariables(
                "ssh {{username}}@{{ host }} -p {{ port}} # {{nickname}}/{{connection}}",
                spec,
            ),
        )
    }

    @Test
    fun leavesUnknownVariablesUntouched() {
        assertEquals(
            "echo {{mystery}} 10.0.0.5",
            expandSnippetVariables("echo {{mystery}} {{host}}", spec),
        )
    }

    @Test
    fun blankNicknameFallsBackToHost() {
        val bare = SessionSpec(host = "example.com", port = 22, username = "u")
        assertEquals("example.com example.com", expandSnippetVariables("{{nickname}} {{connection}}", bare))
    }
}
