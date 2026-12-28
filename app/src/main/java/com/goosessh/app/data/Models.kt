package com.goosessh.app.data

import java.util.UUID

enum class ConnectionProtocol(val label: String) {
    SSH("SSH"),
    MOSH("Mosh"),
    TELNET("Telnet"),
    LOCAL("Local"),
}

enum class KeyAlgorithm(val label: String) {
    ED25519("Ed25519"),
    RSA_2048("RSA 2048"),
    RSA_4096("RSA 4096"),
    ECDSA_P256("ECDSA P-256"),
}

enum class KeyProtectionLevel(val label: String) {
    STANDARD("Standard (exportable)"),
    BIOMETRIC("Biometric protected"),
    DEVICE_BOUND("Device bound (non-exportable)"),
}

enum class PortForwardMode(val label: String) {
    LOCAL("Local"),
    REMOTE("Remote"),
    DYNAMIC("Dynamic (SOCKS)"),
}

data class Identity(
    val id: String = UUID.randomUUID().toString(),
    val nickname: String = "",
    val username: String = "",
    val password: Secret = Secret.Absent,
    val privateKey: Secret = Secret.Absent,
    val passphrase: Secret = Secret.Absent,
    val publicKey: String = "",
) {
    val passwordText: String get() = password.plaintext
    val privateKeyText: String get() = privateKey.plaintext
    val passphraseText: String get() = passphrase.plaintext

    fun displayName(): String = nickname.ifBlank { username.ifBlank { "Unnamed identity" } }
}

data class ConnectionProfile(
    val id: String = UUID.randomUUID().toString(),
    val nickname: String = "",
    val host: String = "",
    val port: Int = 22,
    val protocol: ConnectionProtocol = ConnectionProtocol.SSH,
    val identityId: String? = null,
    val groupIds: List<String> = emptyList(),
    val runSnippetId: String? = null,
    val backspaceMode: Int = 0,
    val moshCommand: String = "",
    val lastConnectedAt: Long = 0L,
    val connectionCount: Int = 0,
    val showCpuStat: Boolean = true,
    val showRamStat: Boolean = true,
    val showLatencyStat: Boolean = true,
    val showLoadStat: Boolean = false,
    val showUptimeStat: Boolean = false,
    val showNetworkStat: Boolean = false,
    val allowRemoteClipboard: Boolean = false,
    val requireBiometricUnlock: Boolean = false,
    val iconKind: String = "default", // default | builtin | emoji | image | svg
    val iconValue: String = "",
    val iconColorArgb: Long? = null,
) {
    fun displayName(): String = nickname.ifBlank { host.ifBlank { "New connection" } }

    fun endpoint(): String = if (port == 22) host else "$host:$port"
}

data class ConnectionGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
)

data class Snippet(
    val id: String = UUID.randomUUID().toString(),
    val nickname: String = "",
    val content: String = "",
) {
    fun displayName(): String = nickname.ifBlank { content.lineSequence().firstOrNull()?.take(32).orEmpty().ifBlank { "Unnamed snippet" } }
}

data class PortForward(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val connectionId: String = "",
    val mode: PortForwardMode = PortForwardMode.LOCAL,
    val localPort: Int = 8080,
    val remoteHost: String = "localhost",
    val remotePort: Int = 80,
    val openInBrowser: Boolean = false,
    val enabled: Boolean = false,
) {
    fun displayName(): String = name.ifBlank { "${mode.label} :$localPort" }

    fun summary(): String = when (mode) {
        PortForwardMode.LOCAL -> "localhost:$localPort → $remoteHost:$remotePort"
        PortForwardMode.REMOTE -> "remote :$localPort → localhost:$remotePort"
        PortForwardMode.DYNAMIC -> "SOCKS5 on localhost:$localPort"
    }
}

data class HostKeyRecord(
    val host: String,
    val port: Int,
    val algorithm: String,
    val keyBase64: String,
    val fingerprintSha256: String,
    val addedAt: Long = System.currentTimeMillis(),
    val lastConnectedAt: Long = 0L,
)

data class AppSettings(
    val themeMode: Int = 0, // 0 = follow system, 1 = light, 2 = dark
    val terminalThemeId: String = "dark",
    val terminalFontId: String = "jetbrains",
    val terminalFontSizeSp: Int = 13,
    val showExtraKeys: Boolean = true,
    val extraKeysAbove: Boolean = false,
    val bellMode: Int = 0, // 0 = off, 1 = vibrate, 2 = notification
    val rightAltMode: Int = 0, // 0 = character modifier (AltGr), 1 = Meta
    val scrollbackLines: Int = 5000,
    val lockAfterMinutes: Int = 0,
    val appLockEnabled: Boolean = false,
    val hideInRecents: Boolean = false,
    val pluginStates: Map<String, Boolean> = emptyMap(),
)

data class AppState(
    val identities: List<Identity> = emptyList(),
    val connections: List<ConnectionProfile> = emptyList(),
    val groups: List<ConnectionGroup> = emptyList(),
    val snippets: List<Snippet> = emptyList(),
    val portForwards: List<PortForward> = emptyList(),
    val knownHosts: List<HostKeyRecord> = emptyList(),
    val settings: AppSettings = AppSettings(),
)

data class SessionSpec(
    val connectionId: String? = null,
    val nickname: String = "",
    val host: String = "",
    val port: Int = 22,
    val username: String = "",
    val password: String? = null,
    val privateKey: String? = null,
    val passphrase: String? = null,
    val deviceBoundKeyAlias: String? = null,
    val runSnippet: String? = null,
    val backspaceMode: Int = 0,
    val allowRemoteClipboard: Boolean = false,
    val sessionKey: String = UUID.randomUUID().toString(),
) {
    fun displayName(): String = nickname.ifBlank { host }
}
