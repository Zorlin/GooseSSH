package com.goosessh.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
            if (value.startsWith("bio1:")) return Secret.BiometricLocked(value)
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

    private fun restoreBackup(
        repo: AppRepository,
        backup: String,
        protectBiometricKey: suspend (String) -> Result<String> = {
            Result.failure(BackupFormatException("Unexpected biometric key in test backup"))
        },
        deviceBoundKeyAvailable: (String) -> Boolean = { false },
    ): BackupRestoreResult = runBlocking {
        repo.restoreEncryptedBackup(
            passphrase = "backup-pass",
            envelope = backup,
            protectBiometricKey = protectBiometricKey,
            deviceBoundKeyAvailable = deviceBoundKeyAvailable,
        )
    }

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
    fun appLockSettingsRoundTripWithoutPinFields() {
        val file = File(tempFolder.root, "state.json")
        val scope1 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope1)
            repo.saveSettings(
                repo.state.value.settings.copy(
                    appLockEnabled = true,
                    lockAfterMinutes = 5,
                    hideInRecents = true,
                ),
            )
            runBlocking { repo.awaitPersistence() }
            val settingsJson = JSONObject(file.readText()).getJSONObject("settings")
            assertFalse(settingsJson.has("appLockPinHash"))
            assertFalse(settingsJson.has("lockBiometric"))
            assertEquals(true, settingsJson.getBoolean("appLockEnabled"))
        } finally {
            scope1.cancel()
        }
        val scope2 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope2)
            val settings = repo.state.value.settings
            assertTrue(settings.appLockEnabled)
            assertEquals(5, settings.lockAfterMinutes)
            assertTrue(settings.hideInRecents)
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun legacyPinOnlyAppLockIsDisabledOnLoadWhileBiometricLockSurvives() {
        val pinOnlyFile = File(tempFolder.root, "pin-only.json")
        pinOnlyFile.writeText(
            JSONObject().apply {
                put(
                    "settings",
                    JSONObject().apply {
                        put("appLockEnabled", true)
                        put("appLockPinHash", "pbkdf2-sha256:120000:c2FsdA==:aGFzaA==")
                        put("lockBiometric", false)
                    },
                )
            }.toString(),
        )
        val scope1 = newScope()
        try {
            val repo = newRepository(pinOnlyFile, FakeSecretCodec(), scope1)
            assertFalse(repo.state.value.settings.appLockEnabled)
        } finally {
            scope1.cancel()
        }

        val biometricFile = File(tempFolder.root, "biometric.json")
        biometricFile.writeText(
            JSONObject().apply {
                put(
                    "settings",
                    JSONObject().apply {
                        put("appLockEnabled", true)
                        put("appLockPinHash", "pbkdf2-sha256:120000:c2FsdA==:aGFzaA==")
                        put("lockBiometric", true)
                        put("lockAfterMinutes", 15)
                    },
                )
            }.toString(),
        )
        val scope2 = newScope()
        try {
            val repo = newRepository(biometricFile, FakeSecretCodec(), scope2)
            assertTrue(repo.state.value.settings.appLockEnabled)
            assertEquals(15, repo.state.value.settings.lockAfterMinutes)
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun perConnectionBiometricUnlockRoundTripsInStateAndBackup() {
        val file = File(tempFolder.root, "state.json")
        val scope1 = newScope()
        val backup: String
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope1)
            repo.saveConnection(
                ConnectionProfile(
                    id = "prod",
                    host = "prod.example.com",
                    requireBiometricUnlock = true,
                ),
            )
            repo.saveConnection(ConnectionProfile(id = "lab", host = "lab.lan"))
            runBlocking { repo.awaitPersistence() }
            val connections = JSONObject(file.readText()).getJSONArray("connections")
            assertEquals(true, connections.getJSONObject(0).getBoolean("requireBiometricUnlock"))
            assertEquals(false, connections.getJSONObject(1).getBoolean("requireBiometricUnlock"))
            backup = repo.createEncryptedBackup("backup-pass", emptyMap())
        } finally {
            scope1.cancel()
        }

        val scope2 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope2)
            assertTrue(repo.state.value.connections.single { it.id == "prod" }.requireBiometricUnlock)
            assertFalse(repo.state.value.connections.single { it.id == "lab" }.requireBiometricUnlock)
        } finally {
            scope2.cancel()
        }

        val restoredFile = File(tempFolder.root, "restored.json")
        val scope3 = newScope()
        try {
            val repo = newRepository(restoredFile, FakeSecretCodec(), scope3)
            restoreBackup(repo, backup)
            assertTrue(repo.state.value.connections.single { it.id == "prod" }.requireBiometricUnlock)
            assertFalse(repo.state.value.connections.single { it.id == "lab" }.requireBiometricUnlock)
        } finally {
            scope3.cancel()
        }
    }

    @Test
    fun pluginStatesRoundTripThroughSettings() {
        val file = File(tempFolder.root, "state.json")
        val scope1 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope1)
            repo.saveSettings(
                repo.state.value.settings.copy(
                    pluginStates = mapOf(
                        "com.goosessh.history" to true,
                        "com.example.disabled" to false,
                    ),
                ),
            )
            runBlocking { repo.awaitPersistence() }
            val settingsJson = JSONObject(file.readText()).getJSONObject("settings")
                .getJSONObject("pluginStates")
            assertEquals(true, settingsJson.getBoolean("com.goosessh.history"))
            assertEquals(false, settingsJson.getBoolean("com.example.disabled"))
        } finally {
            scope1.cancel()
        }
        val scope2 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope2)
            assertEquals(
                mapOf("com.goosessh.history" to true, "com.example.disabled" to false),
                repo.state.value.settings.pluginStates,
            )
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
    fun biometricLockedPrivateKeyRoundTripsAndNeedsOverrideForSession() {
        val file = File(tempFolder.root, "state.json")
        val scope1 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope1)
            repo.saveIdentity(
                Identity(
                    id = "bio-id",
                    username = "alice",
                    privateKey = Secret.BiometricLocked("bio1:iv:cipher"),
                ),
            )
            repo.saveConnection(ConnectionProfile(id = "bio-conn", host = "example.com", identityId = "bio-id"))
            runBlocking { repo.awaitPersistence() }
        } finally {
            scope1.cancel()
        }

        val scope2 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope2)
            assertEquals(
                Secret.BiometricLocked("bio1:iv:cipher"),
                repo.state.value.identities.single().privateKey,
            )
            assertEquals(null, repo.sessionSpecFor("bio-conn")?.privateKey)
            assertEquals(
                "UNLOCKED KEY",
                repo.sessionSpecFor("bio-conn", unlockedPrivateKey = "UNLOCKED KEY")?.privateKey,
            )
            // Saving the identity again with blank replacement preserves the locked ciphertext.
            val existing = repo.state.value.identities.single()
            repo.saveIdentity(
                existing.copy(privateKey = mergeEditedSecret(existing.privateKey, "")),
            )
            runBlocking { repo.awaitPersistence() }
            val json = JSONObject(file.readText())
            assertEquals(
                "bio1:iv:cipher",
                json.getJSONArray("identities").getJSONObject(0).getString("privateKey"),
            )
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun encryptedBackupRoundTripRestoresSecretsAndMetadata() {
        val file1 = File(tempFolder.root, "state1.json")
        val file2 = File(tempFolder.root, "state2.json")
        val scope1 = newScope()
        val backup: String
        try {
            val repo = newRepository(file1, FakeSecretCodec(), scope1)
            repo.saveIdentity(
                Identity(
                    id = "identity-1",
                    nickname = "prod",
                    username = "alice",
                    password = Secret.Available("hunter2"),
                    privateKey = Secret.Available("PRIVATE KEY PEM"),
                    passphrase = Secret.Available("key-pass"),
                ),
            )
            repo.saveConnection(
                ConnectionProfile(
                    id = "conn-1",
                    nickname = "web",
                    host = "web.example.com",
                    port = 2222,
                    identityId = "identity-1",
                    iconKind = "builtin",
                    iconValue = "server",
                    iconColorArgb = 0xFF57AB5A,
                    allowRemoteClipboard = true,
                ),
            )
            repo.saveSnippet(Snippet(id = "snip-1", nickname = "hello", content = "echo {{host}}"))
            repo.savePortForward(
                PortForward(id = "pf-1", name = "web", connectionId = "conn-1", localPort = 8080),
            )
            repo.saveSettings(repo.state.value.settings.copy(bellMode = 2, scrollbackLines = 10_000))
            runBlocking { repo.awaitPersistence() }
            backup = repo.createEncryptedBackup("backup-pass", emptyMap())
        } finally {
            scope1.cancel()
        }

        val scope2 = newScope()
        try {
            val repo = newRepository(file2, FakeSecretCodec(), scope2)
            restoreBackup(repo, backup)
            runBlocking { repo.awaitPersistence() }
            val state = repo.state.value
            val identity = state.identities.single()
            assertEquals(Secret.Available("hunter2"), identity.password)
            assertEquals(Secret.Available("PRIVATE KEY PEM"), identity.privateKey)
            assertEquals(Secret.Available("key-pass"), identity.passphrase)
            val connection = state.connections.single()
            assertEquals("web", connection.nickname)
            assertEquals("builtin", connection.iconKind)
            assertEquals(0xFF57AB5A, connection.iconColorArgb)
            assertEquals(true, connection.allowRemoteClipboard)
            assertEquals("echo {{host}}", state.snippets.single().content)
            assertEquals(8080, state.portForwards.single().localPort)
            assertEquals(2, state.settings.bellMode)
            assertEquals(10_000, state.settings.scrollbackLines)
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun deviceBoundKeyBackupRestoresKeystorePointerOnlyWhenKeyExists() {
        val file = File(tempFolder.root, "state.json")
        val scope1 = newScope()
        val backup: String
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope1)
            repo.saveIdentity(
                Identity(
                    id = "device-id",
                    username = "alice",
                    password = Secret.Available("pw"),
                    privateKey = Secret.DeviceBound("device-alias-1"),
                    publicKey = "ecdsa-sha2-nistp256 AAAA goosessh-device",
                ),
            )
            repo.saveConnection(
                ConnectionProfile(id = "device-conn", host = "prod.example.com", identityId = "device-id"),
            )
            runBlocking { repo.awaitPersistence() }
            val json = JSONObject(file.readText())
            assertEquals(
                "dev1:device-alias-1",
                json.getJSONArray("identities").getJSONObject(0).getString("privateKey"),
            )
            backup = repo.createEncryptedBackup("backup-pass", emptyMap())
            val payload = JSONObject(BackupCrypto.decrypt("backup-pass".toCharArray(), backup))
            assertEquals(2, payload.getInt("version"))
            val backedUpIdentity = payload.getJSONArray("identities").getJSONObject(0)
            assertEquals("device_bound", backedUpIdentity.getString("privateKeyProtection"))
            assertEquals("device-alias-1", backedUpIdentity.getString("privateKeyAlias"))
            assertEquals("", backedUpIdentity.getString("privateKey"))
        } finally {
            scope1.cancel()
        }

        val scope2 = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope2)
            val identity = repo.state.value.identities.single()
            assertEquals(Secret.DeviceBound("device-alias-1"), identity.privateKey)
            val spec = repo.sessionSpecFor("device-conn")
            assertNull(spec?.privateKey)
            assertEquals("device-alias-1", spec?.deviceBoundKeyAlias)
            assertEquals(
                "ecdsa-sha2-nistp256 AAAA goosessh-device",
                identity.publicKey,
            )
        } finally {
            scope2.cancel()
        }

        val sameDeviceFile = File(tempFolder.root, "same-device.json")
        val scope3 = newScope()
        try {
            val repo = newRepository(sameDeviceFile, FakeSecretCodec(), scope3)
            val result = restoreBackup(
                repo,
                backup,
                deviceBoundKeyAvailable = { it == "device-alias-1" },
            )
            val restored = repo.state.value.identities.single()
            assertEquals(Secret.DeviceBound("device-alias-1"), restored.privateKey)
            assertEquals(Secret.Available("pw"), restored.password)
            assertEquals("ecdsa-sha2-nistp256 AAAA goosessh-device", restored.publicKey)
            assertEquals(1, result.deviceBoundKeysRestored)
            assertEquals(0, result.unavailableDeviceBoundKeys)
        } finally {
            scope3.cancel()
        }

        val otherDeviceFile = File(tempFolder.root, "other-device.json")
        val scope4 = newScope()
        try {
            val repo = newRepository(otherDeviceFile, FakeSecretCodec(), scope4)
            val result = restoreBackup(repo, backup, deviceBoundKeyAvailable = { false })
            val restored = repo.state.value.identities.single()
            assertEquals(Secret.Absent, restored.privateKey)
            assertEquals(Secret.Available("pw"), restored.password)
            assertEquals("ecdsa-sha2-nistp256 AAAA goosessh-device", restored.publicKey)
            assertEquals(0, result.deviceBoundKeysRestored)
            assertEquals(1, result.unavailableDeviceBoundKeys)
        } finally {
            scope4.cancel()
        }
    }

    @Test
    fun encryptedBackupRequiresUnlockAndRelocksBiometricProtectedKeyOnRestore() {
        val file = File(tempFolder.root, "state.json")
        val scope = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope)
            repo.saveIdentity(
                Identity(
                    id = "bio-id",
                    username = "alice",
                    privateKey = Secret.BiometricLocked("bio1:iv:cipher"),
                ),
            )
            try {
                repo.createEncryptedBackup("backup-pass", emptyMap())
                fail("Expected locked key backup to require unlock")
            } catch (_: IllegalStateException) {
                // expected
            }
            val backup = repo.createEncryptedBackup("backup-pass", mapOf("bio-id" to "PLAINTEXT KEY"))
            val payload = JSONObject(BackupCrypto.decrypt("backup-pass".toCharArray(), backup))
            assertEquals(
                "biometric",
                payload.getJSONArray("identities").getJSONObject(0).getString("privateKeyProtection"),
            )

            val restoredFile = File(tempFolder.root, "restored.json")
            val scope2 = newScope()
            try {
                val restoredRepo = newRepository(restoredFile, FakeSecretCodec(), scope2)
                var promptedPlaintext: String? = null
                val result = restoreBackup(
                    restoredRepo,
                    backup,
                    protectBiometricKey = { plaintext ->
                        promptedPlaintext = plaintext
                        Result.success("bio1:new-iv:rewrapped")
                    },
                )
                assertEquals("PLAINTEXT KEY", promptedPlaintext)
                assertEquals(
                    Secret.BiometricLocked("bio1:new-iv:rewrapped"),
                    restoredRepo.state.value.identities.single().privateKey,
                )
                assertEquals(1, result.biometricKeysRestored)
            } finally {
                scope2.cancel()
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun failedBiometricRelockLeavesExistingStateUntouched() {
        val sourceFile = File(tempFolder.root, "source.json")
        val sourceScope = newScope()
        val backup: String
        try {
            val source = newRepository(sourceFile, FakeSecretCodec(), sourceScope)
            source.saveIdentity(
                Identity(
                    id = "bio-id",
                    username = "alice",
                    privateKey = Secret.BiometricLocked("bio1:iv:cipher"),
                ),
            )
            backup = source.createEncryptedBackup("backup-pass", mapOf("bio-id" to "PLAINTEXT KEY"))
        } finally {
            sourceScope.cancel()
        }

        val targetFile = File(tempFolder.root, "target.json")
        val targetScope = newScope()
        try {
            val target = newRepository(targetFile, FakeSecretCodec(), targetScope)
            target.saveIdentity(Identity(id = "existing", username = "keep-me"))
            try {
                restoreBackup(
                    target,
                    backup,
                    protectBiometricKey = { Result.failure(IllegalStateException("Biometric cancelled")) },
                )
                fail("Expected biometric relock failure to abort import")
            } catch (_: BackupFormatException) {
                // expected
            }
            assertEquals("existing", target.state.value.identities.single().id)
            assertEquals("keep-me", target.state.value.identities.single().username)
        } finally {
            targetScope.cancel()
        }
    }

    @Test
    fun legacyVersionOneBackupRestoresKeysAsStandard() {
        val payload = """
            {
              "format": "goosessh-backup-state",
              "version": 1,
              "identities": [{
                "id": "legacy-id",
                "nickname": "legacy",
                "username": "alice",
                "password": "pw",
                "privateKey": "LEGACY KEY",
                "passphrase": "",
                "publicKey": "ssh-ed25519 AAAA legacy"
              }],
              "connections": [],
              "groups": [],
              "snippets": [],
              "portForwards": [],
              "knownHosts": [],
              "settings": {}
            }
        """.trimIndent()
        val backup = BackupCrypto.encrypt("backup-pass".toCharArray(), payload, iterations = 10_000)
        val file = File(tempFolder.root, "legacy.json")
        val scope = newScope()
        try {
            val repo = newRepository(file, FakeSecretCodec(), scope)
            val result = restoreBackup(repo, backup)
            val identity = repo.state.value.identities.single()
            assertEquals(Secret.Available("LEGACY KEY"), identity.privateKey)
            assertEquals(Secret.Available("pw"), identity.password)
            assertEquals("ssh-ed25519 AAAA legacy", identity.publicKey)
            assertEquals(0, result.biometricKeysRestored)
            assertEquals(0, result.unavailableDeviceBoundKeys)
        } finally {
            scope.cancel()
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
