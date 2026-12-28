package com.goosessh.app.plugins.history

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRedactorTest {
    @Test
    fun redactsRecognisedSecretShapes() {
        val samples = listOf(
            "export GITHUB_TOKEN=ghp_abcdefghijklmnopqrstuvwxyz0123456789" to "GITHUB_TOKEN=[REDACTED]",
            "curl -H 'Authorization: Bearer abcdefghijklmnop.qrstuv' https://api.example.com" to "Bearer [REDACTED]",
            "curl https://user:supersecret@example.com/repo.git" to "user:[REDACTED]@example.com",
            "OPENAI_API_KEY=sk-proj-abcdefghijklmnopqrstuvwxyz012345" to "[REDACTED]",
            "slack token xoxb-1234567890-abcdefghijkl" to "[REDACTED]",
            "aws configure set aws_secret_access_key AKIAIOSFODNN7EXAMPLE" to "[REDACTED]",
            "mysql --password=hunter2 -u root" to "--password=[REDACTED]",
            "mysql -p hunter2 -u root" to "-p [REDACTED]",
            "some-tool -pMySecretValue --host x" to "-p[REDACTED]",
            "echo -----BEGIN OPENSSH PRIVATE KEY-----\\nabc\\n-----END OPENSSH PRIVATE KEY-----" to "[REDACTED_PEM]",
        )
        for ((input, expectedFragment) in samples) {
            val result = SecretRedactor.redact(input)
            assertTrue("Expected redaction for: $input -> ${result.command}", result.redacted)
            assertTrue(
                "Expected '$expectedFragment' in: ${result.command}",
                result.command.contains(expectedFragment),
            )
        }
    }

    @Test
    fun leavesOrdinaryCommandsUntouched() {
        val samples = listOf(
            "ls -la",
            "git status",
            "ssh -p 2222 deploy@example.com",
            "docker run -p 8080:80 nginx",
            "curl https://example.com/api?q=hello",
            "echo 'token handling documentation'",
            "grep -R 'password' src/",
            "scp ./file user@example.com:/tmp/file",
        )
        for (input in samples) {
            val result = SecretRedactor.redact(input)
            assertFalse("Unexpected redaction for: $input -> ${result.command}", result.redacted)
            assertTrue(result.command == input)
        }
    }
}
