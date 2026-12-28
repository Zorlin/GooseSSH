package com.goosessh.app.data

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSigning
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyPairGenerator

/**
 * Local, offline-first store for connections, identities, snippets, known hosts and settings.
 * Credential fields are encrypted with [SecretCipher] before being written to disk.
 */
class AppRepository(context: Context) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "goosessh_state.json")
    private val cipher = SecretCipher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    private val stateLock = Any()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state.asStateFlow()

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
            it.host.equals(record.host, ignoreCase = true) && it.port == record.port && it.algorithm == record.algorithm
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

    fun sessionSpecFor(connectionId: String): SessionSpec? {
        val snapshot = _state.value
        val connection = snapshot.connections.firstOrNull { it.id == connectionId } ?: return null
        return buildSpec(connection, snapshot)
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
            password = password,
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

    fun buildSpec(connection: ConnectionProfile, snapshot: AppState = _state.value): SessionSpec {
        val identity = snapshot.identities.firstOrNull { it.id == connection.identityId }
        val snippet = snapshot.snippets.firstOrNull { it.id == connection.runSnippetId }
        return SessionSpec(
            connectionId = connection.id,
            nickname = connection.displayName(),
            host = connection.host,
            port = connection.port,
            username = identity?.username.orEmpty(),
            password = identity?.password?.ifEmpty { null },
            privateKey = identity?.privateKey?.ifEmpty { null },
            passphrase = identity?.passphrase?.ifEmpty { null },
            runSnippet = snippet?.content,
            backspaceMode = connection.backspaceMode,
        )
    }

    /**
     * Generates a fresh Ed25519 keypair (with RSA-2048 fallback) and returns
     * (OpenSSH private key PEM, OpenSSH public key line).
     */
    suspend fun generateKeyPair(): Pair<String, String> = withContext(Dispatchers.Default) {
        SshKeys.ensureEd25519Support()
        val pair = try {
            KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        } catch (_: Exception) {
            KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        }
        val privatePem = SshKeys.encodeOpenSshPrivateKey(pair)
        val publicKey = SshSigning.encodePublicKey(pair)
        val publicLine = "${publicKey.algorithmName} ${
            Base64.encodeToString(publicKey.publicKeyBlob, Base64.NO_WRAP)
        } goosessh"
        privatePem to publicLine
    }

    // ---- Persistence ----

    private fun update(transform: (AppState) -> AppState) {
        val snapshot = synchronized(stateLock) {
            val next = transform(_state.value)
            _state.value = next
            next
        }
        persist(snapshot)
    }

    private fun persist(snapshot: AppState) {
        scope.launch {
            writeMutex.withLock {
                runCatching {
                    val parent = file.parentFile
                    if (parent != null && !parent.exists()) parent.mkdirs()
                    file.writeText(serializeState(snapshot))
                }
            }
        }
    }

    private fun load(): AppState {
        if (!file.exists()) return AppState()
        return runCatching {
            val root = JSONObject(file.readText())
            AppState(
                identities = root.optJSONArray("identities").objects().map(::parseIdentity),
                connections = root.optJSONArray("connections").objects().map(::parseConnection),
                groups = root.optJSONArray("groups").objects().map(::parseGroup),
                snippets = root.optJSONArray("snippets").objects().map(::parseSnippet),
                portForwards = root.optJSONArray("portForwards").objects().map(::parsePortForward),
                knownHosts = root.optJSONArray("knownHosts").objects().map(::parseHostKey),
                settings = root.optJSONObject("settings")?.let(::parseSettings) ?: AppSettings(),
            )
        }.getOrElse { AppState() }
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

    private fun encrypt(value: String): String = runCatching { cipher.encrypt(value) }.getOrElse { "" }

    private fun decrypt(value: String): String = runCatching { cipher.decrypt(value) }.getOrElse { "" }

    private fun identityToJson(identity: Identity) = JSONObject().apply {
        put("id", identity.id)
        put("nickname", identity.nickname)
        put("username", identity.username)
        put("password", encrypt(identity.password))
        put("privateKey", encrypt(identity.privateKey))
        put("passphrase", encrypt(identity.passphrase))
        put("publicKey", identity.publicKey)
    }

    private fun parseIdentity(obj: JSONObject) = Identity(
        id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
        nickname = obj.optString("nickname"),
        username = obj.optString("username"),
        password = decrypt(obj.optString("password")),
        privateKey = decrypt(obj.optString("privateKey")),
        passphrase = decrypt(obj.optString("passphrase")),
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
        put("bellVibrate", settings.bellVibrate)
        put("lockAfterMinutes", settings.lockAfterMinutes)
    }

    private fun parseSettings(obj: JSONObject) = AppSettings(
        themeMode = obj.optInt("themeMode", 0),
        terminalThemeId = obj.optString("terminalThemeId", "dark"),
        terminalFontId = obj.optString("terminalFontId", "jetbrains"),
        terminalFontSizeSp = obj.optInt("terminalFontSizeSp", 13),
        showExtraKeys = obj.optBoolean("showExtraKeys", true),
        extraKeysAbove = obj.optBoolean("extraKeysAbove", false),
        bellVibrate = obj.optBoolean("bellVibrate", false),
        lockAfterMinutes = obj.optInt("lockAfterMinutes", 0),
    )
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
