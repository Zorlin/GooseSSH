package com.goosessh.app.data

import android.content.Context
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSigning
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyPairGenerator

data class BackupRestoreResult(
    val biometricKeysRestored: Int = 0,
    val deviceBoundKeysRestored: Int = 0,
    val unavailableDeviceBoundKeys: Int = 0,
)

/**
 * Local, offline-first store for connections, identities, snippets, known hosts and settings.
 * Credential fields are encrypted with [SecretCipher] before being written to disk.
 */
class AppRepository internal constructor(
    private val file: File,
    private val cipher: SecretCodec,
    private val scope: CoroutineScope,
) {
    constructor(context: Context) : this(
        file = File(context.applicationContext.filesDir, "goosessh_state.json"),
        cipher = SecretCipher(),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )

    private companion object {
        const val BACKUP_PAYLOAD_VERSION = 2
    }

    private val stateLock = Any()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private val persistLock = Any()
    private var pendingSnapshot: AppState? = null
    private var writerJob: Job? = null

    // ---- Connections ----

    fun saveConnection(profile: ConnectionProfile) = update { state ->
        val list = state.connections.toMutableList()
        val index = list.indexOfFirst { it.id == profile.id }
        if (index >= 0) list[index] = profile else list.add(profile)
        state.copy(connections = list)
    }

    fun deleteConnection(id: String) = update { state ->
        state.copy(
            connections = state.connections.filterNot { it.id == id },
            portForwards = state.portForwards.filterNot { it.connectionId == id },
        )
    }

    fun duplicateConnection(profile: ConnectionProfile): ConnectionProfile {
        val copy = profile.copy(
            id = java.util.UUID.randomUUID().toString(),
            nickname = "Copy of ${profile.displayName()}",
            lastConnectedAt = 0L,
            connectionCount = 0,
        )
        saveConnection(copy)
        return copy
    }

    fun markConnected(connectionId: String) = update { state ->
        val now = System.currentTimeMillis()
        state.copy(
            connections = state.connections.map {
                if (it.id == connectionId) {
                    it.copy(lastConnectedAt = now, connectionCount = it.connectionCount + 1)
                } else {
                    it
                }
            },
        )
    }

    // ---- Identities ----

    fun saveIdentity(identity: Identity) = update { state ->
        val list = state.identities.toMutableList()
        val index = list.indexOfFirst { it.id == identity.id }
        if (index >= 0) list[index] = identity else list.add(identity)
        state.copy(identities = list)
    }

    fun deleteIdentity(id: String) = update { state ->
        state.copy(
            identities = state.identities.filterNot { it.id == id },
            connections = state.connections.map { if (it.identityId == id) it.copy(identityId = null) else it },
        )
    }

    // ---- Groups ----

    fun addGroup(name: String): ConnectionGroup? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        val existing = _state.value.groups.firstOrNull { it.name.equals(clean, ignoreCase = true) }
        if (existing != null) return existing
        val group = ConnectionGroup(name = clean)
        update { it.copy(groups = it.groups + group) }
        return group
    }

    fun deleteGroup(id: String) = update { state ->
        state.copy(
            groups = state.groups.filterNot { it.id == id },
            connections = state.connections.map { c -> c.copy(groupIds = c.groupIds.filterNot { it == id }) },
        )
    }

    // ---- Snippets ----

    fun saveSnippet(snippet: Snippet) = update { state ->
        val list = state.snippets.toMutableList()
        val index = list.indexOfFirst { it.id == snippet.id }
        if (index >= 0) list[index] = snippet else list.add(snippet)
        state.copy(snippets = list)
    }

    fun deleteSnippet(id: String) = update { state ->
        state.copy(
            snippets = state.snippets.filterNot { it.id == id },
            connections = state.connections.map { if (it.runSnippetId == id) it.copy(runSnippetId = null) else it },
        )
    }

    // ---- Port forwards ----

    fun savePortForward(forward: PortForward) = update { state ->
        val list = state.portForwards.toMutableList()
        val index = list.indexOfFirst { it.id == forward.id }
        if (index >= 0) list[index] = forward else list.add(forward)
        state.copy(portForwards = list)
    }

    fun deletePortForward(id: String) = update { state ->
        state.copy(portForwards = state.portForwards.filterNot { it.id == id })
    }

    fun setPortForwardEnabled(id: String, enabled: Boolean) = update { state ->
        state.copy(portForwards = state.portForwards.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    // ---- Known hosts ----

    fun addKnownHost(record: HostKeyRecord) = update { state ->
        val remaining = state.knownHosts.filterNot {
            it.host.equals(record.host, ignoreCase = true) && it.port == record.port
        }
        state.copy(knownHosts = remaining + record)
    }

    fun markHostConnected(host: String, port: Int) = update { state ->
        val now = System.currentTimeMillis()
        state.copy(
            knownHosts = state.knownHosts.map { record ->
                if (record.host.equals(host, ignoreCase = true) && record.port == port) {
                    record.copy(lastConnectedAt = now)
                } else {
                    record
                }
            },
        )
    }

    fun clearKnownHosts() = update { it.copy(knownHosts = emptyList()) }

    fun removeKnownHosts(host: String, port: Int) = update { state ->
        state.copy(
            knownHosts = state.knownHosts.filterNot {
                it.host.equals(host, ignoreCase = true) && it.port == port
            },
        )
    }

    fun removeKnownHostRecords(records: Collection<HostKeyRecord>) = update { state ->
        val selected = records.toSet()
        state.copy(knownHosts = state.knownHosts.filterNot { it in selected })
    }

    // ---- Settings ----

    fun saveSettings(settings: AppSettings) = update { it.copy(settings = settings) }

    // ---- Session helpers ----

    fun sessionSpecFor(connectionId: String, unlockedPrivateKey: String? = null): SessionSpec? {
        val snapshot = _state.value
        val connection = snapshot.connections.firstOrNull { it.id == connectionId } ?: return null
        return buildSpec(connection, snapshot, unlockedPrivateKey)
    }

    fun quickSessionSpec(host: String, port: Int, username: String, password: String): SessionSpec =
        SessionSpec(
            nickname = "$username@$host",
            host = host.trim(),
            port = port.coerceIn(1, 65535),
            username = username.trim(),
            password = password.ifEmpty { null },
        )

    fun saveQuickConnection(host: String, port: Int, username: String, password: String): SessionSpec {
        val identity = Identity(
            nickname = username.trim().ifBlank { host.trim() },
            username = username.trim(),
            password = if (password.isEmpty()) Secret.Absent else Secret.Available(password),
        )
        val connection = ConnectionProfile(
            nickname = "${username.trim()}@${host.trim()}",
            host = host.trim(),
            port = port.coerceIn(1, 65535),
            identityId = identity.id,
        )
        update { it.copy(identities = it.identities + identity, connections = it.connections + connection) }
        return quickSessionSpec(host, port, username, password).copy(
            connectionId = connection.id,
            nickname = connection.nickname,
        )
    }

    fun buildSpec(
        connection: ConnectionProfile,
        snapshot: AppState = _state.value,
        unlockedPrivateKey: String? = null,
    ): SessionSpec {
        val identity = snapshot.identities.firstOrNull { it.id == connection.identityId }
        val snippet = snapshot.snippets.firstOrNull { it.id == connection.runSnippetId }
        var deviceBoundKeyAlias: String? = null
        val privateKeyValue = when (val key = identity?.privateKey) {
            is Secret.Available -> key.value.ifEmpty { null }
            is Secret.BiometricLocked -> unlockedPrivateKey
            is Secret.DeviceBound -> {
                deviceBoundKeyAlias = key.alias
                null
            }
            else -> null
        }
        return SessionSpec(
            connectionId = connection.id,
            nickname = connection.displayName(),
            host = connection.host,
            port = connection.port,
            username = identity?.username.orEmpty(),
            password = identity?.passwordText?.ifEmpty { null },
            privateKey = privateKeyValue,
            passphrase = identity?.passphraseText?.ifEmpty { null },
            deviceBoundKeyAlias = deviceBoundKeyAlias,
            runSnippet = snippet?.content,
            backspaceMode = connection.backspaceMode,
            allowRemoteClipboard = connection.allowRemoteClipboard,
        )
    }

    /**
     * Generates a fresh Ed25519 keypair (with RSA-2048 fallback) and returns
     * (OpenSSH private key PEM, OpenSSH public key line).
     */
    suspend fun generateKeyPair(algorithm: KeyAlgorithm = KeyAlgorithm.ED25519): Pair<String, String> = withContext(Dispatchers.Default) {
        val pair = when (algorithm) {
            KeyAlgorithm.ED25519 -> {
                SshKeys.ensureEd25519Support()
                try {
                    KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
                } catch (_: Exception) {
                    KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                }
            }
            KeyAlgorithm.RSA_2048 -> KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            KeyAlgorithm.RSA_4096 -> KeyPairGenerator.getInstance("RSA").apply { initialize(4096) }.generateKeyPair()
            KeyAlgorithm.ECDSA_P256 -> KeyPairGenerator.getInstance("EC").apply {
                initialize(java.security.spec.ECGenParameterSpec("secp256r1"))
            }.generateKeyPair()
        }
        val privatePem = SshKeys.encodeOpenSshPrivateKey(pair)
        val publicKey = SshSigning.encodePublicKey(pair)
        val publicLine = "${publicKey.algorithmName} ${
            Base64.encodeToString(publicKey.publicKeyBlob, Base64.NO_WRAP)
        } goosessh"
        privatePem to publicLine
    }

    // ---- Encrypted backup ----

    fun createEncryptedBackup(passphrase: String, unlockedPrivateKeys: Map<String, String>): String {
        val snapshot = _state.value
        val payload = serializeBackupPayload(snapshot, unlockedPrivateKeys)
        return BackupCrypto.encrypt(passphrase.toCharArray(), payload)
    }

    suspend fun restoreEncryptedBackup(
        passphrase: String,
        envelope: String,
        protectBiometricKey: suspend (String) -> Result<String>,
        deviceBoundKeyAvailable: (String) -> Boolean,
    ): BackupRestoreResult {
        val payload = withContext(Dispatchers.Default) {
            BackupCrypto.decrypt(passphrase.toCharArray(), envelope)
        }
        val parsed = parseBackupPayload(payload, protectBiometricKey, deviceBoundKeyAvailable)
        synchronized(stateLock) {
            _state.value = parsed.state
        }
        persist(parsed.state)
        return parsed.result
    }

    private data class ParsedBackup(
        val state: AppState,
        val result: BackupRestoreResult,
    )

    private data class ParsedBackupIdentity(
        val identity: Identity,
        val biometricRestored: Boolean = false,
        val deviceBoundRestored: Boolean = false,
        val deviceBoundUnavailable: Boolean = false,
    )

    private fun serializeBackupPayload(state: AppState, unlockedPrivateKeys: Map<String, String>): String {
        val root = JSONObject()
        root.put("format", "goosessh-backup-state")
        root.put("version", BACKUP_PAYLOAD_VERSION)
        root.put("identities", JSONArray().apply {
            state.identities.forEach { put(identityToBackupJson(it, unlockedPrivateKeys)) }
        })
        root.put("connections", JSONArray().apply { state.connections.forEach { put(connectionToJson(it)) } })
        root.put("groups", JSONArray().apply { state.groups.forEach { put(groupToJson(it)) } })
        root.put("snippets", JSONArray().apply { state.snippets.forEach { put(snippetToJson(it)) } })
        root.put("portForwards", JSONArray().apply { state.portForwards.forEach { put(portForwardToJson(it)) } })
        root.put("knownHosts", JSONArray().apply { state.knownHosts.forEach { put(hostKeyToJson(it)) } })
        root.put("settings", settingsToJson(state.settings))
        return root.toString(2)
    }

    private fun identityToBackupJson(identity: Identity, unlockedPrivateKeys: Map<String, String>): JSONObject {
        fun exportSecret(secret: Secret, label: String, unlocked: String? = null): String = when (secret) {
            Secret.Absent -> ""
            is Secret.Available -> secret.value
            is Secret.BiometricLocked -> unlocked
                ?: error("Unlock the biometric-protected $label for ${identity.displayName()} before exporting")
            is Secret.DeviceBound -> ""
            is Secret.Unreadable -> error("The $label for ${identity.displayName()} could not be read; cannot back it up")
        }
        val protection: String
        val privateKeyValue: String
        val deviceBoundAlias: String?
        when (val key = identity.privateKey) {
            is Secret.DeviceBound -> {
                protection = "device_bound"
                privateKeyValue = ""
                deviceBoundAlias = key.alias
            }
            is Secret.BiometricLocked -> {
                protection = "biometric"
                privateKeyValue = exportSecret(key, "private key", unlockedPrivateKeys[identity.id])
                deviceBoundAlias = null
            }
            else -> {
                protection = "standard"
                privateKeyValue = exportSecret(key, "private key", unlockedPrivateKeys[identity.id])
                deviceBoundAlias = null
            }
        }
        return JSONObject().apply {
            put("id", identity.id)
            put("nickname", identity.nickname)
            put("username", identity.username)
            put("password", exportSecret(identity.password, "password"))
            put("privateKey", privateKeyValue)
            put("privateKeyProtection", protection)
            if (deviceBoundAlias != null) {
                put("privateKeyAlias", deviceBoundAlias)
            }
            put("passphrase", exportSecret(identity.passphrase, "passphrase"))
            put("publicKey", identity.publicKey)
        }
    }

    private suspend fun parseBackupPayload(
        payload: String,
        protectBiometricKey: suspend (String) -> Result<String>,
        deviceBoundKeyAvailable: (String) -> Boolean,
    ): ParsedBackup {
        val root = JSONObject(payload)
        val version = root.optInt("version", -1)
        if (root.optString("format") != "goosessh-backup-state" || version !in 1..BACKUP_PAYLOAD_VERSION) {
            throw BackupFormatException("Unsupported backup payload")
        }
        var biometricRestored = 0
        var deviceBoundRestored = 0
        var deviceBoundUnavailable = 0
        val identities = mutableListOf<Identity>()
        for (obj in root.optJSONArray("identities").objects()) {
            val parsed = parseBackupIdentity(
                obj = obj,
                version = version,
                protectBiometricKey = protectBiometricKey,
                deviceBoundKeyAvailable = deviceBoundKeyAvailable,
            )
            identities += parsed.identity
            if (parsed.biometricRestored) biometricRestored++
            if (parsed.deviceBoundRestored) deviceBoundRestored++
            if (parsed.deviceBoundUnavailable) deviceBoundUnavailable++
        }
        val state = AppState(
            identities = identities,
            connections = root.optJSONArray("connections").objects().map(::parseConnection),
            groups = root.optJSONArray("groups").objects().map(::parseGroup),
            snippets = root.optJSONArray("snippets").objects().map(::parseSnippet),
            portForwards = root.optJSONArray("portForwards").objects().map(::parsePortForward),
            knownHosts = root.optJSONArray("knownHosts").objects().map(::parseHostKey),
            settings = root.optJSONObject("settings")?.let(::parseSettings) ?: AppSettings(),
        )
        return ParsedBackup(
            state = state,
            result = BackupRestoreResult(
                biometricKeysRestored = biometricRestored,
                deviceBoundKeysRestored = deviceBoundRestored,
                unavailableDeviceBoundKeys = deviceBoundUnavailable,
            ),
        )
    }

    private suspend fun parseBackupIdentity(
        obj: JSONObject,
        version: Int,
        protectBiometricKey: suspend (String) -> Result<String>,
        deviceBoundKeyAvailable: (String) -> Boolean,
    ): ParsedBackupIdentity {
        fun importSecret(key: String): Secret {
            val value = obj.optString(key)
            return if (value.isEmpty()) Secret.Absent else Secret.Available(value)
        }
        val rawPrivateKey = obj.optString("privateKey")
        val protection = if (version >= 2) {
            obj.optString("privateKeyProtection", "standard").ifBlank { "standard" }.lowercase()
        } else {
            "standard"
        }
        var biometricRestored = false
        var deviceBoundRestored = false
        var deviceBoundUnavailable = false
        val privateKey: Secret = when (protection) {
            "biometric" -> {
                if (rawPrivateKey.isEmpty()) {
                    throw BackupFormatException("Backup is missing a biometric-protected private key")
                }
                val relocked = protectBiometricKey(rawPrivateKey).getOrElse { failure ->
                    throw BackupFormatException(
                        "Could not re-protect biometric key: ${failure.message ?: "biometric authentication failed"}",
                    )
                }
                biometricRestored = true
                Secret.BiometricLocked(relocked)
            }
            "device_bound" -> {
                val alias = obj.optString("privateKeyAlias")
                if (alias.isNotBlank() && deviceBoundKeyAvailable(alias)) {
                    deviceBoundRestored = true
                    Secret.DeviceBound(alias)
                } else {
                    deviceBoundUnavailable = true
                    Secret.Absent
                }
            }
            "standard" -> if (rawPrivateKey.isEmpty()) Secret.Absent else Secret.Available(rawPrivateKey)
            else -> throw BackupFormatException("Unsupported private key protection: $protection")
        }
        val identity = Identity(
            id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
            nickname = obj.optString("nickname"),
            username = obj.optString("username"),
            password = importSecret("password"),
            privateKey = privateKey,
            passphrase = importSecret("passphrase"),
            publicKey = obj.optString("publicKey"),
        )
        return ParsedBackupIdentity(
            identity = identity,
            biometricRestored = biometricRestored,
            deviceBoundRestored = deviceBoundRestored,
            deviceBoundUnavailable = deviceBoundUnavailable,
        )
    }

    // ---- Persistence ----

    internal suspend fun awaitPersistence() {
        while (true) {
            val job = synchronized(persistLock) { writerJob }
            job?.join()
            val settled = synchronized(persistLock) { writerJob == null && pendingSnapshot == null }
            if (settled) return
        }
    }

    private fun update(transform: (AppState) -> AppState) {
        val snapshot = synchronized(stateLock) {
            val next = transform(_state.value)
            _state.value = next
            next
        }
        persist(snapshot)
    }

    private fun persist(snapshot: AppState) {
        synchronized(persistLock) {
            pendingSnapshot = snapshot
            if (writerJob?.isActive == true) return
            val job = scope.launch(start = CoroutineStart.LAZY) { drainPersistQueue() }
            writerJob = job
            job.start()
        }
    }

    private suspend fun drainPersistQueue() {
        while (true) {
            val snapshot = synchronized(persistLock) {
                val next = pendingSnapshot
                pendingSnapshot = null
                if (next == null) {
                    writerJob = null
                    null
                } else {
                    next
                }
            } ?: return
            try {
                writeAtomically(serializeState(snapshot))
            } catch (e: Exception) {
                // Keep the previous on-disk state intact. Encryption or serialization
                // failures must never cause a blank or partial state file to overwrite
                // good credentials.
                Log.e("AppRepository", "Failed to persist state; keeping previous file", e)
            }
        }
    }

    private fun writeAtomically(content: String) {
        val parent = file.parentFile ?: error("State file has no parent directory")
        if (!parent.exists() && !parent.mkdirs()) {
            error("Could not create state directory ${parent.path}")
        }
        val temp = File(parent, "${file.name}.tmp")
        try {
            FileOutputStream(temp).use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
                output.flush()
                output.fd.sync()
            }
            try {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            if (temp.exists()) runCatching { temp.delete() }
        }
    }

    private fun load(): AppState {
        if (!file.exists()) return AppState()
        val raw = try {
            file.readText()
        } catch (e: Exception) {
            quarantineCorruptState(e)
            return AppState()
        }
        return try {
            parseState(raw)
        } catch (e: Exception) {
            quarantineCorruptState(e)
            AppState()
        }
    }

    private fun quarantineCorruptState(reason: Throwable) {
        runCatching {
            val parent = file.parentFile
            var candidate = File(parent, "${file.name}.corrupt-${System.currentTimeMillis()}")
            var suffix = 1
            while (candidate.exists()) {
                candidate = File(parent, "${file.name}.corrupt-${System.currentTimeMillis()}-${suffix++}")
            }
            if (!file.renameTo(candidate)) {
                file.copyTo(candidate, overwrite = false)
            }
            Log.w("AppRepository", "State file could not be loaded; preserved copy at ${candidate.path}", reason)
        }
    }

    private fun parseState(raw: String): AppState {
        val root = JSONObject(raw)
        return AppState(
            identities = root.optJSONArray("identities").objects().map(::parseIdentity),
            connections = root.optJSONArray("connections").objects().map(::parseConnection),
            groups = root.optJSONArray("groups").objects().map(::parseGroup),
            snippets = root.optJSONArray("snippets").objects().map(::parseSnippet),
            portForwards = root.optJSONArray("portForwards").objects().map(::parsePortForward),
            knownHosts = root.optJSONArray("knownHosts").objects().map(::parseHostKey),
            settings = root.optJSONObject("settings")?.let(::parseSettings) ?: AppSettings(),
        )
    }

    private fun serializeState(state: AppState): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("identities", JSONArray().apply { state.identities.forEach { put(identityToJson(it)) } })
        root.put("connections", JSONArray().apply { state.connections.forEach { put(connectionToJson(it)) } })
        root.put("groups", JSONArray().apply { state.groups.forEach { put(groupToJson(it)) } })
        root.put("snippets", JSONArray().apply { state.snippets.forEach { put(snippetToJson(it)) } })
        root.put("portForwards", JSONArray().apply { state.portForwards.forEach { put(portForwardToJson(it)) } })
        root.put("knownHosts", JSONArray().apply { state.knownHosts.forEach { put(hostKeyToJson(it)) } })
        root.put("settings", settingsToJson(state.settings))
        return root.toString(2)
    }

    private fun encryptSecret(secret: Secret): String = when (secret) {
        Secret.Absent -> ""
        is Secret.Unreadable -> secret.ciphertext
        is Secret.BiometricLocked -> secret.ciphertext
        is Secret.DeviceBound -> "dev1:${secret.alias}"
        is Secret.Available -> if (secret.value.isEmpty()) "" else cipher.encrypt(secret.value)
    }

    private fun decryptSecret(value: String): Secret {
        if (value.isEmpty()) return Secret.Absent
        if (value.startsWith("dev1:")) return Secret.DeviceBound(value.removePrefix("dev1:"))
        return runCatching { cipher.decrypt(value) }.getOrElse { Secret.Unreadable(value) }
    }

    private fun identityToJson(identity: Identity) = JSONObject().apply {
        put("id", identity.id)
        put("nickname", identity.nickname)
        put("username", identity.username)
        put("password", encryptSecret(identity.password))
        put("privateKey", encryptSecret(identity.privateKey))
        put("passphrase", encryptSecret(identity.passphrase))
        put("publicKey", identity.publicKey)
    }

    private fun parseIdentity(obj: JSONObject) = Identity(
        id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
        nickname = obj.optString("nickname"),
        username = obj.optString("username"),
        password = decryptSecret(obj.optSecretString("password")),
        privateKey = decryptSecret(obj.optSecretString("privateKey")),
        passphrase = decryptSecret(obj.optSecretString("passphrase")),
        publicKey = obj.optString("publicKey"),
    )

    private fun connectionToJson(connection: ConnectionProfile) = JSONObject().apply {
        put("id", connection.id)
        put("nickname", connection.nickname)
        put("host", connection.host)
        put("port", connection.port)
        put("protocol", connection.protocol.name)
        put("identityId", connection.identityId ?: JSONObject.NULL)
        put("groupIds", JSONArray().apply { connection.groupIds.forEach { put(it) } })
        put("runSnippetId", connection.runSnippetId ?: JSONObject.NULL)
        put("backspaceMode", connection.backspaceMode)
        put("moshCommand", connection.moshCommand)
        put("lastConnectedAt", connection.lastConnectedAt)
        put("connectionCount", connection.connectionCount)
        put("showCpuStat", connection.showCpuStat)
        put("showRamStat", connection.showRamStat)
        put("showLatencyStat", connection.showLatencyStat)
        put("showLoadStat", connection.showLoadStat)
        put("showUptimeStat", connection.showUptimeStat)
        put("showNetworkStat", connection.showNetworkStat)
        put("allowRemoteClipboard", connection.allowRemoteClipboard)
        put("requireBiometricUnlock", connection.requireBiometricUnlock)
        put("iconKind", connection.iconKind)
        put("iconValue", connection.iconValue)
        if (connection.iconColorArgb != null) {
            put("iconColorArgb", connection.iconColorArgb)
        } else {
            put("iconColorArgb", JSONObject.NULL)
        }
    }

    private fun parseConnection(obj: JSONObject) = ConnectionProfile(
        id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
        nickname = obj.optString("nickname"),
        host = obj.optString("host"),
        port = obj.optInt("port", 22),
        protocol = runCatching { ConnectionProtocol.valueOf(obj.optString("protocol", "SSH")) }
            .getOrDefault(ConnectionProtocol.SSH),
        identityId = obj.optString("identityId").takeIf { it.isNotBlank() && it != "null" },
        groupIds = obj.optJSONArray("groupIds").toStrList(),
        runSnippetId = obj.optString("runSnippetId").takeIf { it.isNotBlank() && it != "null" },
        backspaceMode = obj.optInt("backspaceMode", 0),
        moshCommand = obj.optString("moshCommand"),
        lastConnectedAt = obj.optLong("lastConnectedAt", 0L),
        connectionCount = obj.optInt("connectionCount", 0),
        showCpuStat = obj.optBoolean("showCpuStat", true),
        showRamStat = obj.optBoolean("showRamStat", true),
        showLatencyStat = obj.optBoolean("showLatencyStat", true),
        showLoadStat = obj.optBoolean("showLoadStat", false),
        showUptimeStat = obj.optBoolean("showUptimeStat", false),
        showNetworkStat = obj.optBoolean("showNetworkStat", false),
        allowRemoteClipboard = obj.optBoolean("allowRemoteClipboard", false),
        requireBiometricUnlock = obj.optBoolean("requireBiometricUnlock", false),
        iconKind = obj.optString("iconKind", "default").ifBlank { "default" },
        iconValue = obj.optString("iconValue"),
        iconColorArgb = if (obj.has("iconColorArgb") && !obj.isNull("iconColorArgb")) {
            obj.optLong("iconColorArgb")
        } else {
            null
        },
    )

    private fun groupToJson(group: ConnectionGroup) = JSONObject().apply {
        put("id", group.id)
        put("name", group.name)
    }

    private fun parseGroup(obj: JSONObject) = ConnectionGroup(
        id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
        name = obj.optString("name"),
    )

    private fun snippetToJson(snippet: Snippet) = JSONObject().apply {
        put("id", snippet.id)
        put("nickname", snippet.nickname)
        put("content", snippet.content)
    }

    private fun parseSnippet(obj: JSONObject) = Snippet(
        id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
        nickname = obj.optString("nickname"),
        content = obj.optString("content"),
    )

    private fun portForwardToJson(forward: PortForward) = JSONObject().apply {
        put("id", forward.id)
        put("name", forward.name)
        put("connectionId", forward.connectionId)
        put("mode", forward.mode.name)
        put("localPort", forward.localPort)
        put("remoteHost", forward.remoteHost)
        put("remotePort", forward.remotePort)
        put("openInBrowser", forward.openInBrowser)
        put("enabled", forward.enabled)
    }

    private fun parsePortForward(obj: JSONObject) = PortForward(
        id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
        name = obj.optString("name"),
        connectionId = obj.optString("connectionId"),
        mode = runCatching { PortForwardMode.valueOf(obj.optString("mode", "LOCAL")) }
            .getOrDefault(PortForwardMode.LOCAL),
        localPort = obj.optInt("localPort", 8080),
        remoteHost = obj.optString("remoteHost", "localhost"),
        remotePort = obj.optInt("remotePort", 80),
        openInBrowser = obj.optBoolean("openInBrowser", false),
        enabled = obj.optBoolean("enabled", false),
    )

    private fun hostKeyToJson(record: HostKeyRecord) = JSONObject().apply {
        put("host", record.host)
        put("port", record.port)
        put("algorithm", record.algorithm)
        put("keyBase64", record.keyBase64)
        put("fingerprintSha256", record.fingerprintSha256)
        put("addedAt", record.addedAt)
        put("lastConnectedAt", record.lastConnectedAt)
    }

    private fun parseHostKey(obj: JSONObject): HostKeyRecord {
        val addedAt = obj.optLong("addedAt", 0L)
        return HostKeyRecord(
            host = obj.optString("host"),
            port = obj.optInt("port", 22),
            algorithm = obj.optString("algorithm"),
            keyBase64 = obj.optString("keyBase64"),
            fingerprintSha256 = obj.optString("fingerprintSha256"),
            addedAt = addedAt,
            lastConnectedAt = obj.optLong("lastConnectedAt", addedAt),
        )
    }

    private fun settingsToJson(settings: AppSettings) = JSONObject().apply {
        put("themeMode", settings.themeMode)
        put("terminalThemeId", settings.terminalThemeId)
        put("terminalFontId", settings.terminalFontId)
        put("terminalFontSizeSp", settings.terminalFontSizeSp)
        put("showExtraKeys", settings.showExtraKeys)
        put("extraKeysAbove", settings.extraKeysAbove)
        put("bellMode", settings.bellMode)
        put("rightAltMode", settings.rightAltMode)
        put("scrollbackLines", settings.scrollbackLines)
        put("lockAfterMinutes", settings.lockAfterMinutes)
        put("appLockEnabled", settings.appLockEnabled)
        put("hideInRecents", settings.hideInRecents)
        put("pluginStates", JSONObject().apply {
            settings.pluginStates.forEach { (id, enabled) -> put(id, enabled) }
        })
    }

    private fun parseSettings(obj: JSONObject): AppSettings {
        val bellMode = if (obj.has("bellMode")) {
            obj.optInt("bellMode", 0)
        } else if (obj.optBoolean("bellVibrate", false)) {
            1
        } else {
            0
        }
        // Old PIN-based app locks are intentionally not carried forward: app lock is
        // biometric-only now, so a legacy PIN-only lock is disabled without a lockout.
        val legacyPinOnlyLock = obj.has("appLockPinHash") && !obj.optBoolean("lockBiometric", false)
        return AppSettings(
            themeMode = obj.optInt("themeMode", 0),
            terminalThemeId = obj.optString("terminalThemeId", "dark"),
            terminalFontId = obj.optString("terminalFontId", "jetbrains"),
            terminalFontSizeSp = obj.optInt("terminalFontSizeSp", 13),
            showExtraKeys = obj.optBoolean("showExtraKeys", true),
            extraKeysAbove = obj.optBoolean("extraKeysAbove", false),
            bellMode = bellMode.coerceIn(0, 2),
            rightAltMode = obj.optInt("rightAltMode", 0).coerceIn(0, 1),
            scrollbackLines = obj.optInt("scrollbackLines", 5000).coerceIn(500, 50_000),
            lockAfterMinutes = obj.optInt("lockAfterMinutes", 0).coerceAtLeast(0),
            appLockEnabled = obj.optBoolean("appLockEnabled", false) && !legacyPinOnlyLock,
            hideInRecents = obj.optBoolean("hideInRecents", false),
            pluginStates = obj.optJSONObject("pluginStates")?.let { states ->
                buildMap {
                    states.keys().forEach { id -> put(id, states.optBoolean(id)) }
                }
            } ?: emptyMap(),
        )
    }
}

private fun JSONObject.optSecretString(name: String): String {
    if (!has(name) || isNull(name)) return ""
    return optString(name)
}

private fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return buildList {
        for (i in 0 until length()) {
            optJSONObject(i)?.let { add(it) }
        }
    }
}

private fun JSONArray?.toStrList(): List<String> {
    if (this == null) return emptyList()
    return buildList {
        for (i in 0 until length()) add(optString(i))
    }
}
