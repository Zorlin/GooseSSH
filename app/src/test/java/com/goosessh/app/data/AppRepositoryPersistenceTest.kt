package com.goosessh.app.data

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

class AppRepositoryPersistenceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeSecretCodec : SecretCodec {
        @Volatile var failDecrypt = false
        @Volatile var failEncrypt = false
        @Volatile var encryptGate: CountDownLatch? = null
        @Volatile var encryptStarted: CountDownLatch? = null
        private val counter = AtomicInteger(0)

        override fun encrypt(plain: String): String {
            if (failEncrypt) error("keystore unavailable")
            encryptStarted?.countDown()
            encryptGate?.await(5, TimeUnit.SECONDS)
            val encoded = Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))
            return "enc1:iv${counter.incrementAndGet()}:$encoded"
        }

        override fun decrypt(value: String): Secret {
            if (failDecrypt) return Secret.Unreadable(value)
            if (value.isEmpty()) return Secret.Absent
            if (!value.startsWith("enc1:")) return Secret.Available(value)
            val parts = value.split(':', limit = 3)
            if (parts.size != 3) return Secret.Unreadable(value)
            return runCatching {
                Secret.Available(String(Base64.getDecoder().decode(parts[2]), Charsets.UTF_8))
            }.getOrElse { Secret.Unreadable(value) }
        }
    }

    private fun newRepository(file: File, codec: SecretCodec, scope: CoroutineScope): AppRepository =
        AppRepository(file = file, cipher = codec, scope = scope)

    private fun newScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Test
    fun unreadableSecretCiphertextSurvivesLaterSaves() {
        val file = File(tempFolder.root, "state.json")
        val scope1 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope1)
            repo.saveIdentity(
                Identity(
                    id = "identity-1",
                    nickname = "prod",
                    username = "alice",
                    password = Secret.Available("hunter2"),
                    privateKey = Secret.Available("PRIVATE KEY"),
                ),
            )
            repo.saveConnection(ConnectionProfile(id = "conn-1", host = "example.com"))
            runBlocking { repo.awaitPersistence() }
        } finally {
            scope1.cancel()
        }

        val firstJson = JSONObject(file.readText())
        val identityBefore = firstJson.getJSONArray("identities").getJSONObject(0)
        val passwordCipher = identityBefore.getString("password")
        val privateKeyCipher = identityBefore.getString("privateKey")
        assert(passwordCipher.startsWith("enc1:"))
        assert(privateKeyCipher.startsWith("enc1:"))
        assert(passwordCipher != "hunter2")

        val scope2 = newScope()
        try {
            val failingCodec = FakeSecretCodec().apply { failDecrypt = true }
            val repo = newRepository(file, failingCodec, scope2)
            val loadedIdentity = repo.state.value.identities.single()
            assertEquals(Secret.Unreadable(passwordCipher), loadedIdentity.password)
            assertEquals(Secret.Unreadable(privateKeyCipher), loadedIdentity.privateKey)

            // Unrelated edits trigger multiple saves; none may blank the ciphertext.
            repo.saveConnection(ConnectionProfile(id = "conn-1", host = "example.com", nickname = "renamed"))
            repo.markConnected("conn-1")
            repo.saveSettings(repo.state.value.settings.copy(terminalFontSizeSp = 17))
            // Saving the identity itself with untouched fields also preserves the ciphertext.
            repo.saveIdentity(
                loadedIdentity.copy(
                    nickname = "prod-renamed",
                    password = mergeEditedSecret(loadedIdentity.password, ""),
                    privateKey = mergeEditedSecret(loadedIdentity.privateKey, ""),
                ),
            )
            runBlocking { repo.awaitPersistence() }

            val afterJson = JSONObject(file.readText())
            val identityAfter = afterJson.getJSONArray("identities").getJSONObject(0)
            assertEquals(passwordCipher, identityAfter.getString("password"))
            assertEquals(privateKeyCipher, identityAfter.getString("privateKey"))
            assertEquals("prod-renamed", identityAfter.getString("nickname"))
            assertEquals("renamed", afterJson.getJSONArray("connections").getJSONObject(0).getString("nickname"))
            assertEquals(17, afterJson.getJSONObject("settings").getInt("terminalFontSizeSp"))
        } finally {
            scope2.cancel()
        }

        val scope3 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope3)
            val restored = repo.state.value.identities.single()
            assertEquals(Secret.Available("hunter2"), restored.password)
            assertEquals(Secret.Available("PRIVATE KEY"), restored.privateKey)
        } finally {
            scope3.cancel()
        }
    }

    @Test
    fun corruptStateFileIsQuarantinedAndNotOverwritten() {
        val file = File(tempFolder.root, "state.json")
        file.writeText("{ definitely not valid json")
        val scope = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope)
            assert(repo.state.value.identities.isEmpty())

            val backups = tempFolder.root.listFiles()
                ?.filter { it.name.startsWith("state.json.corrupt-") }
                .orEmpty()
            assertEquals(1, backups.size)
            assertEquals("{ definitely not valid json", backups.single().readText())
            assert(!file.exists())

            repo.saveConnection(ConnectionProfile(id = "conn-1", host = "example.com"))
            runBlocking { repo.awaitPersistence() }
            assert(file.exists())
            assertEquals("{ definitely not valid json", backups.single().readText())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun failedEncryptionDoesNotOverwriteExistingState() {
        val file = File(tempFolder.root, "state.json")
        val codec = FakeSecretCodec()
        val scope = newScope()
        try {
            val repo = newRepository(file, codec, scope)
            repo.saveConnection(ConnectionProfile(id = "conn-1", host = "example.com"))
            runBlocking { repo.awaitPersistence() }
            val before = file.readText()

            codec.failEncrypt = true
            repo.saveIdentity(
                Identity(id = "identity-1", username = "alice", password = Secret.Available("new-secret")),
            )
            runBlocking { repo.awaitPersistence() }
            assertEquals(before, file.readText())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun writesAreOrderedSoTheLatestSnapshotWins() {
        val file = File(tempFolder.root, "state.json")
        val codec = FakeSecretCodec()
        val started = CountDownLatch(1)
        val gate = CountDownLatch(1)
        codec.encryptStarted = started
        codec.encryptGate = gate
        val scope = newScope()
        try {
            val repo = newRepository(file, codec, scope)
            repo.saveIdentity(Identity(id = "identity-1", password = Secret.Available("one")))
            // Wait until the first snapshot is mid-serialization (blocked in encrypt).
            assert(started.await(3, TimeUnit.SECONDS))
            repo.saveIdentity(Identity(id = "identity-1", password = Secret.Available("two")))
            repo.saveIdentity(Identity(id = "identity-1", password = Secret.Available("three")))
            gate.countDown()
            runBlocking { repo.awaitPersistence() }

            val reloaded = newRepository(file, FakeSecretCodec(), newScope())
            assertEquals("three", reloaded.state.value.identities.single().passwordText)
        } finally {
            gate.countDown()
            scope.cancel()
        }
    }

    @Test
    fun remoteClipboardOptInDefaultsOffAndRoundTrips() {
        val file = File(tempFolder.root, "state.json")
        val scope1 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope1)
            repo.saveConnection(ConnectionProfile(id = "conn-off", host = "a.example"))
            repo.saveConnection(
                ConnectionProfile(id = "conn-on", host = "b.example", allowRemoteClipboard = true),
            )
            runBlocking { repo.awaitPersistence() }
        } finally {
            scope1.cancel()
        }

        val scope2 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope2)
            val off = repo.state.value.connections.single { it.id == "conn-off" }
            val on = repo.state.value.connections.single { it.id == "conn-on" }
            assertEquals(false, off.allowRemoteClipboard)
            assertEquals(true, on.allowRemoteClipboard)
            assertEquals(false, repo.buildSpec(off).allowRemoteClipboard)
            assertEquals(true, repo.buildSpec(on).allowRemoteClipboard)
            assertEquals(false, ConnectionProfile().allowRemoteClipboard)
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun terminalSettingsRoundTrip() {
        val file = File(tempFolder.root, "state.json")
        val scope1 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope1)
            repo.saveSettings(
                repo.state.value.settings.copy(
                    bellMode = 2,
                    rightAltMode = 1,
                    scrollbackLines = 10_000,
                ),
            )
            runBlocking { repo.awaitPersistence() }
        } finally {
            scope1.cancel()
        }
        val scope2 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope2)
            val settings = repo.state.value.settings
            assertEquals(2, settings.bellMode)
            assertEquals(1, settings.rightAltMode)
            assertEquals(10_000, settings.scrollbackLines)
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun customIconMetadataRoundTrips() {
        val file = File(tempFolder.root, "state.json")
        val scope1 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope1)
            repo.saveConnection(
                ConnectionProfile(
                    id = "conn-icon",
                    host = "router.lan",
                    iconKind = "builtin",
                    iconValue = "router",
                    iconColorArgb = 0xFFFFE24C,
                ),
            )
            repo.saveConnection(
                ConnectionProfile(id = "conn-emoji", host = "tv.lan", iconKind = "emoji", iconValue = "📺"),
            )
            runBlocking { repo.awaitPersistence() }
        } finally {
            scope1.cancel()
        }
        val scope2 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope2)
            val builtin = repo.state.value.connections.single { it.id == "conn-icon" }
            assertEquals("builtin", builtin.iconKind)
            assertEquals("router", builtin.iconValue)
            assertEquals(0xFFFFE24C, builtin.iconColorArgb)
            val emoji = repo.state.value.connections.single { it.id == "conn-emoji" }
            assertEquals("emoji", emoji.iconKind)
            assertEquals("📺", emoji.iconValue)
            assertEquals(null, emoji.iconColorArgb)
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun pinningNewHostKeyReplacesAllAlgorithmPinsForEndpoint() {
        val file = File(tempFolder.root, "state.json")
        val scope = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope)
            repo.addKnownHost(
                HostKeyRecord(
                    host = "example.com",
                    port = 22,
                    algorithm = "ssh-rsa",
                    keyBase64 = "old-rsa",
                    fingerprintSha256 = "SHA256:rsa",
                ),
            )
            repo.addKnownHost(
                HostKeyRecord(
                    host = "example.com",
                    port = 22,
                    algorithm = "ssh-ed25519",
                    keyBase64 = "new-ed25519",
                    fingerprintSha256 = "SHA256:ed",
                ),
            )
            assertEquals(1, repo.state.value.knownHosts.size)
            assertEquals("ssh-ed25519", repo.state.value.knownHosts.single().algorithm)
        } finally {
            scope.cancel()
        }
    }
}
