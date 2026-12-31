package com.goosessh.app.ssh

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Base64
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.goosessh.app.R
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.DeviceBoundKeyManager
import com.goosessh.app.data.HostKeyRecord
import com.goosessh.app.data.PortForward
import com.goosessh.app.data.PortForwardMode
import com.goosessh.app.data.SessionSpec
import com.goosessh.app.plugins.PluginHost
import com.goosessh.app.plugins.PluginSessionInfo
import com.goosessh.app.ui.terminal.TerminalPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.AuthHandler
import org.connectbot.sshlib.AuthPublicKey
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.ConnectResult
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.KeyboardInteractiveCallback
import org.connectbot.sshlib.PingResult
import org.connectbot.sshlib.PortForwarder
import org.connectbot.sshlib.PublicKey
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshClientConfig
import org.connectbot.sshlib.SessionExit
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSession
import org.connectbot.sshlib.SshSigning
import org.connectbot.terminal.TerminalDimensions
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong

sealed interface SessionStatus {
    data object Connecting : SessionStatus
    data object Authenticating : SessionStatus
    data class Connected(val host: String, val port: Int) : SessionStatus
    data class Exited(val exit: SessionExit? = null) : SessionStatus
    data class Disconnected(val reason: String? = null) : SessionStatus
    data class Failed(val message: String) : SessionStatus
}

sealed interface TerminalEvent {
    data class Notice(val message: String) : TerminalEvent
    data class OpenBrowser(val localPort: Int) : TerminalEvent
}

data class InputField(
    val label: String,
    val secret: Boolean,
    val initialValue: String = "",
)

sealed interface TerminalPrompt {
    val id: Long

    data class HostKey(
        override val id: Long,
        val host: String,
        val port: Int,
        val algorithm: String,
        val fingerprint: String,
        val changed: Boolean,
        val respond: CompletableDeferred<Boolean>,
    ) : TerminalPrompt

    data class Input(
        override val id: Long,
        val title: String,
        val message: String,
        val fields: List<InputField>,
        val respond: CompletableDeferred<List<String>>,
    ) : TerminalPrompt
}

/**
 * Owns one SSH connection and its libvterm-backed terminal emulator.
 * UI observes [status] and [prompt]; all terminal I/O is bridged here.
 */
class TerminalSession(
    context: Context,
    private val repository: AppRepository,
    val spec: SessionSpec,
    palette: TerminalPalette,
    initialBellMode: Int = 0,
    maxScrollbackLines: Int = 5000,
    private val pluginHost: PluginHost? = null,
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val keyboardInput = Channel<ByteArray>(Channel.UNLIMITED)
    private val promptCounter = AtomicLong(0)
    private val closed = AtomicBoolean(false)
    private val portForwarders = java.util.concurrent.CopyOnWriteArrayList<PortForwarder>()
    private val activeForwardIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val transcriptLock = Any()
    private val transcript = TranscriptBuffer(MAX_TRANSCRIPT_BYTES)
    private val clipboardGate = RemoteClipboardGate(spec.allowRemoteClipboard)
    private val pluginSession = PluginSessionInfo(
        sessionId = spec.sessionKey,
        hostConnectionId = spec.connectionId,
        hostNickname = spec.nickname.ifBlank { spec.host },
        host = spec.host,
        port = spec.port,
    )
    private val lifecycleDisconnected = AtomicBoolean(false)
    @Volatile private var lifecycleAuthenticated = false

    val isClosed: Boolean get() = closed.get()

    private val _status = MutableStateFlow<SessionStatus>(SessionStatus.Connecting)
    val status: StateFlow<SessionStatus> = _status.asStateFlow()

    private val _prompt = MutableStateFlow<TerminalPrompt?>(null)
    val prompt: StateFlow<TerminalPrompt?> = _prompt.asStateFlow()

    private val _stats = MutableStateFlow(SessionStats())
    val stats: StateFlow<SessionStats> = _stats.asStateFlow()

    private val _clipboardRequest = MutableStateFlow<ClipboardRequest?>(null)
    val clipboardRequest: StateFlow<ClipboardRequest?> = _clipboardRequest.asStateFlow()

    private val _events = MutableSharedFlow<TerminalEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<TerminalEvent> = _events.asSharedFlow()

    @Volatile private var bellMode = initialBellMode.coerceIn(0, 2)

    @Volatile private var statsCpu = true
    @Volatile private var statsRam = true
    @Volatile private var statsLatency = true
    @Volatile private var statsLoad = false
    @Volatile private var statsUptime = false
    @Volatile private var statsNetwork = false
    @Volatile private var statsPollingSuspended = false
    private var statsJob: Job? = null
    private var previousCpuTimes: CpuTimes? = null
    private var previousNetRx: Long? = null
    private var previousNetTx: Long? = null
    private var previousNetTimeMs = 0L

    @Volatile
    private var client: SshClient? = null

    @Volatile
    private var sshSession: SshSession? = null

    val emulator: TerminalEmulator = TerminalEmulatorFactory.create(
        initialRows = 24,
        initialCols = 80,
        defaultForeground = Color(palette.foreground),
        defaultBackground = Color(palette.background),
        onKeyboardInput = { data ->
            keyboardInput.trySend(data.copyOf())
        },
        onBell = { ringBell() },
        onResize = { dims -> resizeRemote(dims) },
        onClipboardCopy = { text -> handleRemoteClipboardCopy(text) },
        autoDetectUrls = false,
        boldAsBright = true,
        maxScrollbackLines = maxScrollbackLines.coerceIn(500, 50_000),
        onOscIntercept = { command, payload ->
            pluginHost?.interceptOsc(pluginSession, command, payload.toByteArray(Charsets.UTF_8)) == true
        },
    )

    init {
        applyPalette(palette)
        scope.launch { connectInternal() }
    }

    fun applyPalette(palette: TerminalPalette) {
        emulator.applyColorScheme(palette.ansi, palette.foreground, palette.background)
    }

    fun updateBellMode(mode: Int) {
        bellMode = mode.coerceIn(0, 2)
    }

    fun respondToHostKey(prompt: TerminalPrompt.HostKey, accept: Boolean) {
        if (prompt.respond.complete(accept)) {
            if (_prompt.value === prompt) _prompt.value = null
        }
    }

    fun respondToInput(prompt: TerminalPrompt.Input, values: List<String>) {
        if (prompt.respond.complete(values)) {
            if (_prompt.value === prompt) _prompt.value = null
        }
    }

    fun cancelPrompt(prompt: TerminalPrompt.Input) {
        if (prompt.respond.complete(emptyList())) {
            if (_prompt.value === prompt) _prompt.value = null
        }
    }

    fun runSnippet(text: String) {
        val content = expandSnippetVariables(text, spec).trimEnd()
        if (content.isEmpty()) return
        scope.launch {
            val session = sshSession ?: return@launch
            runCatching { writeToPty(session, (content + "\r").toByteArray(Charsets.UTF_8)) }
        }
    }

    fun transcriptText(): String {
        val raw = synchronized(transcriptLock) { transcript.snapshot() }
        val decoded = String(raw, Charsets.UTF_8)
        val withoutCsi = decoded
            .replace(Regex("\\u001B\\[[0-?]*[ -/]*[@-~]"), "")
            .replace(Regex("\\u001B\\][^\\u0007]*(?:\\u0007|\\u001B\\\\)"), "")
            .replace(Regex("\\u001B[@-Z\\\\-_]"), "")
        return withoutCsi
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .filter { ch -> ch == '\n' || ch == '\t' || ch.code >= 0x20 }
    }

    fun clearTerminal() {
        emulator.clearScreen()
        synchronized(transcriptLock) { transcript.clear() }
    }

    fun injectInput(bytes: ByteArray) {
        if (!closed.get()) keyboardInput.trySend(bytes.copyOf())
    }

    private suspend fun writeToPty(session: SshSession, data: ByteArray) {
        pluginHost?.dispatchTerminalInput(pluginSession, data)
        session.write(data)
    }

    private fun notifyDisconnected(reason: String?) {
        if (!lifecycleAuthenticated) return
        if (lifecycleDisconnected.compareAndSet(false, true)) {
            pluginHost?.dispatchSessionDisconnected(pluginSession, reason)
        }
    }

    fun setStatsPreferences(
        cpu: Boolean,
        ram: Boolean,
        latency: Boolean,
        load: Boolean,
        uptime: Boolean,
        network: Boolean,
    ) {
        val changed = statsCpu != cpu || statsRam != ram || statsLatency != latency ||
            statsLoad != load || statsUptime != uptime || statsNetwork != network
        statsCpu = cpu
        statsRam = ram
        statsLatency = latency
        statsLoad = load
        statsUptime = uptime
        statsNetwork = network
        if (changed) restartStatsPolling()
    }

    fun setStatsPollingSuspended(suspended: Boolean) {
        if (statsPollingSuspended == suspended) return
        statsPollingSuspended = suspended
        restartStatsPolling()
    }

    /** Starts a single enabled forward immediately on an already-connected session. */
    fun startPortForwardNow(forward: PortForward) {
        val ssh = client ?: return
        if (_status.value !is SessionStatus.Connected) return
        if (!activeForwardIds.add(forward.id)) return
        scope.launch {
            val error = launchPortForward(ssh, forward)
            if (error != null) {
                activeForwardIds.remove(forward.id)
                _events.tryEmit(TerminalEvent.Notice("Port forward failed: ${forward.displayName()} — $error"))
            } else {
                notifyForwardActive(forward)
            }
        }
    }

    private fun notifyForwardActive(forward: PortForward) {
        _events.tryEmit(TerminalEvent.Notice("Port forward active: ${forward.displayName()}"))
        if (forward.openInBrowser && forward.mode == PortForwardMode.LOCAL) {
            _events.tryEmit(TerminalEvent.OpenBrowser(forward.localPort))
        }
    }

    private fun recordTranscript(chunk: ByteArray) {
        synchronized(transcriptLock) {
            transcript.append(chunk)
        }
    }

    fun allowRemoteClipboard(request: ClipboardRequest): Boolean {
        clipboardGate.allow()
        if (_clipboardRequest.value?.id != request.id) return false
        _clipboardRequest.value = null
        return copyToClipboard(request.text)
    }

    fun dismissClipboardRequest(request: ClipboardRequest) {
        if (_clipboardRequest.value?.id == request.id) {
            _clipboardRequest.value = null
        }
    }

    private fun handleRemoteClipboardCopy(text: String) {
        when (val action = clipboardGate.onRemoteCopy(text)) {
            is RemoteClipboardGateAction.Copy -> copyToClipboard(action.text)
            is RemoteClipboardGateAction.Ask -> {
                Log.w("TerminalSession", "Blocked OSC 52 clipboard write for ${spec.host}; awaiting user opt-in")
                _clipboardRequest.value = action.request
            }
            RemoteClipboardGateAction.Ignore -> {
                Log.w("TerminalSession", "Blocked OSC 52 clipboard write for ${spec.host}; opt-in is disabled")
            }
        }
    }

    fun disconnect() {
        val active = client
        _status.value = SessionStatus.Disconnected("Disconnected")
        notifyDisconnected("Disconnected")
        restartStatsPolling()
        scope.launch {
            stopPortForwards()
            runCatching { active?.disconnect() }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        notifyDisconnected("Closed")
        val forwards = portForwarders.toList()
        portForwarders.clear()
        activeForwardIds.clear()
        scope.cancel()
        val active = client
        val session = sshSession
        runCatching { session?.close() }
        // Cleanup runs on a short-lived scope because the session scope is already cancelled.
        CoroutineScope(Dispatchers.IO).launch {
            forwards.forEach { forwarder -> runCatching { forwarder.stop() } }
            runCatching { active?.disconnect() }
        }
        runCatching { emulator.close() }
    }

    private suspend fun connectInternal() {
        try {
            _status.value = SessionStatus.Connecting
            if (spec.host.isBlank()) {
                fail("Host is required")
                return
            }
            if (spec.username.isBlank()) {
                fail("Username is required")
                return
            }
            val verifier = RepositoryHostKeyVerifier(spec.host, spec.port)
            val config = SshClientConfig {
                host = spec.host
                port = spec.port.coerceIn(1, 65535)
                clientVersion = "SSH-2.0-GooseSSH_0.1"
                hostKeyVerifier = verifier
                keepAliveIntervalMs = 30_000L
                // Managed by connectWithHandshakeTimeout() so the deadline pauses while
                // an interactive host-key prompt is open.
                handshakeTimeoutMs = 0L
                obscureKeystrokeTimingIntervalMs = 0L
                // Keep the transport alive long enough for exitInfo to report a clean
                // shell exit before the UI tears the session down.
                autoDisconnectOnLastChannelClose = false
            }
            val ssh = SshClient(config)
            client = ssh

            when (val result = connectWithHandshakeTimeout(ssh)) {
                ConnectResult.Success -> Unit
                is ConnectResult.HostKeyRejected -> {
                    fail("Host key rejected")
                    return
                }
                is ConnectResult.AlgorithmMismatch -> {
                    fail("Algorithm negotiation failed: ${result.message}")
                    return
                }
                is ConnectResult.TransportError -> {
                    fail("Connection failed: ${result.cause.message ?: result.cause::class.simpleName}")
                    return
                }
                is ConnectResult.ProtocolError -> {
                    fail("Protocol error: ${result.message}")
                    return
                }
            }

            if (closed.get()) return
            _status.value = SessionStatus.Authenticating
            val auth = authenticate(ssh)
            if (auth !is AuthResult.Success) {
                val reason = when (auth) {
                    is AuthResult.Failure -> "Authentication failed. Allowed methods: ${auth.allowedMethods.joinToString().ifBlank { "none" }}"
                    is AuthResult.Error -> "Authentication error: ${auth.message}"
                    AuthResult.Success -> ""
                }
                fail(reason)
                return
            }

            lifecycleAuthenticated = true
            pluginHost?.dispatchSessionAuthenticated(pluginSession)
            val session = ssh.openSession()
            if (session == null) {
                fail("Could not open an SSH session channel")
                return
            }
            sshSession = session

            val dims = emulator.dimensions
            val ptyOk = session.requestPty(
                terminalType = "xterm-256color",
                widthChars = dims.columns,
                heightRows = dims.rows,
                widthPixels = dims.widthPixels,
                heightPixels = dims.heightPixels,
            )
            if (!ptyOk) {
                // Some appliances refuse PTY requests; attempt a raw shell anyway.
            }
            if (!session.requestShell()) {
                fail("Server refused the shell request")
                return
            }
            _status.value = SessionStatus.Connected(spec.host, spec.port)
            pluginHost?.dispatchSessionConnected(pluginSession)
            repository.markHostConnected(spec.host, spec.port)
            spec.connectionId?.let { connectionId ->
                repository.markConnected(connectionId)
                startPortForwards(ssh, connectionId)
            }
            restartStatsPolling()

            launchWriter(session)
            launchReaders(session)
            launchDisconnectWatcher(ssh)
            launchExitWatcher(session)

            val snippet = spec.runSnippet?.let { expandSnippetVariables(it, spec) }
            if (!snippet.isNullOrBlank()) {
                scope.launch {
                    delay(450)
                    runCatching { writeToPty(session, (snippet.trimEnd() + "\r").toByteArray(Charsets.UTF_8)) }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            fail(e.message ?: "Connection failed")
        }
    }

    private suspend fun connectWithHandshakeTimeout(ssh: SshClient): ConnectResult = coroutineScope {
        val timer = HandshakeTimer()
        val connectJob = async(start = CoroutineStart.UNDISPATCHED) { ssh.connect() }
        var lastTickMs = SystemClock.elapsedRealtime()
        try {
            while (true) {
                val result = withTimeoutOrNull(100L) { connectJob.await() }
                if (result != null) return@coroutineScope result
                val now = SystemClock.elapsedRealtime()
                val promptPaused = _prompt.value != null
                val withinBudget = timer.advance(now - lastTickMs, paused = promptPaused)
                lastTickMs = now
                if (!withinBudget) {
                    connectJob.cancel()
                    try {
                        ssh.disconnect()
                    } catch (_: Exception) {
                    }
                    return@coroutineScope ConnectResult.TransportError(
                        TimeoutException("Connection timed out"),
                    )
                }
            }
            @Suppress("UNREACHABLE_CODE")
            ConnectResult.TransportError(TimeoutException("Connection timed out"))
        } finally {
            if (!connectJob.isCompleted) {
                connectJob.cancel()
            }
        }
    }

    private suspend fun authenticate(ssh: SshClient): AuthResult {
        val user = spec.username
        var last: AuthResult? = null

        val deviceBoundAlias = spec.deviceBoundKeyAlias
        if (!deviceBoundAlias.isNullOrBlank()) {
            return runCatching {
                authenticateWithDeviceBoundKey(ssh, user, deviceBoundAlias)
            }.getOrElse { AuthResult.Error(it.message ?: "Device-bound key authentication failed", it) }
        }

        val privateKey = spec.privateKey
        if (!privateKey.isNullOrBlank()) {
            var passphrase = spec.passphrase
            val encrypted = runCatching { ssh.isPrivateKeyEncrypted(privateKey) }.getOrDefault(false)
            if (encrypted && passphrase.isNullOrBlank()) {
                passphrase = promptFields(
                    title = "Private key passphrase",
                    message = "Enter the passphrase for ${spec.nickname.ifBlank { spec.host }}",
                    fields = listOf(InputField("Passphrase", secret = true)),
                )?.firstOrNull()
            }
            val result = runCatching {
                ssh.authenticatePublicKey(user, privateKey, passphrase?.ifBlank { null })
            }.getOrElse { AuthResult.Error(it.message ?: "Key authentication failed", it) }
            if (result is AuthResult.Success) return result
            last = result
        }

        val password = spec.password
        if (!password.isNullOrEmpty()) {
            val result = runCatching { ssh.authenticatePassword(user, password) }
                .getOrElse { AuthResult.Error(it.message ?: "Password authentication failed", it) }
            if (result is AuthResult.Success) return result
            last = result
        }

        val allowed = (last as? AuthResult.Failure)?.allowedMethods
        val canTryKeyboardInteractive = allowed == null || "keyboard-interactive" in allowed
        if (canTryKeyboardInteractive) {
            val result = runCatching {
                ssh.authenticateKeyboardInteractive(
                    user,
                    object : KeyboardInteractiveCallback {
                        override suspend fun onInfoRequest(
                            name: String,
                            instruction: String,
                            prompts: List<KeyboardInteractiveCallback.Prompt>,
                            respond: suspend (List<String>) -> Unit,
                        ) {
                            val fields = prompts.map { p -> InputField(p.text, secret = !p.echo) }
                            val message = listOf(name, instruction).filter { it.isNotBlank() }.joinToString("\n")
                            val answers = promptFields(
                                title = "Authentication",
                                message = message.ifBlank { "Server requested additional information" },
                                fields = fields,
                            )
                            respond(answers ?: emptyList())
                        }
                    },
                )
            }.getOrElse { AuthResult.Error(it.message ?: "Keyboard-interactive authentication failed", it) }
            if (result is AuthResult.Success) return result
            last = result
        }

        val canTryPassword = allowed == null || "password" in allowed || "keyboard-interactive" in allowed
        if (canTryPassword) {
            val answers = promptFields(
                title = "Password",
                message = "Enter the SSH password for $user@${spec.host}",
                fields = listOf(InputField("Password", secret = true)),
            )
            if (!answers.isNullOrEmpty()) {
                val result = runCatching { ssh.authenticatePassword(user, answers.first()) }
                    .getOrElse { AuthResult.Error(it.message ?: "Password authentication failed", it) }
                if (result is AuthResult.Success) return result
                last = result
            }
        }

        return last ?: AuthResult.Error("No supported authentication method available")
    }

    private suspend fun authenticateWithDeviceBoundKey(
        ssh: SshClient,
        user: String,
        alias: String,
    ): AuthResult {
        val keyManager = DeviceBoundKeyManager(appContext)
        val publicKey = keyManager.authPublicKey(alias)
        return ssh.authenticate(
            user,
            object : AuthHandler {
                override suspend fun onPublicKeysNeeded(): List<AuthPublicKey> = listOf(publicKey)

                override suspend fun onSignatureRequest(
                    key: AuthPublicKey,
                    dataToSign: ByteArray,
                ): ByteArray? = keyManager.sign(alias, key.algorithmName, dataToSign)

                override suspend fun onKeyboardInteractivePrompt(
                    name: String,
                    instruction: String,
                    prompts: List<KeyboardInteractiveCallback.Prompt>,
                ): List<String>? {
                    val fields = prompts.map { prompt -> InputField(prompt.text, secret = !prompt.echo) }
                    val message = listOf(name, instruction).filter { it.isNotBlank() }.joinToString("\n")
                    return promptFields(
                        title = "Authentication",
                        message = message.ifBlank { "Server requested additional information" },
                        fields = fields,
                    ) ?: emptyList()
                }

                override suspend fun onPasswordNeeded(): String? {
                    val saved = spec.password
                    if (!saved.isNullOrEmpty()) return saved
                    return promptFields(
                        title = "Password",
                        message = "Enter the SSH password for $user@${spec.host}",
                        fields = listOf(InputField("Password", secret = true)),
                    )?.firstOrNull()
                }
            },
        )
    }

    private suspend fun promptFields(title: String, message: String, fields: List<InputField>): List<String>? {
        if (closed.get()) return null
        val deferred = CompletableDeferred<List<String>>()
        val prompt = TerminalPrompt.Input(
            id = promptCounter.incrementAndGet(),
            title = title,
            message = message,
            fields = fields,
            respond = deferred,
        )
        _prompt.value = prompt
        return try {
            val result = deferred.await()
            if (result == null) null else result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            if (_prompt.value === prompt) _prompt.value = null
        }
    }

    private inner class RepositoryHostKeyVerifier(
        private val host: String,
        private val port: Int,
    ) : HostKeyVerifier {
        override suspend fun verify(key: PublicKey): Boolean {
            val encoded = Base64.encodeToString(key.encoded, Base64.NO_WRAP)
            val decision = decideHostKey(
                records = repository.state.value.knownHosts,
                host = host,
                port = port,
                algorithm = key.type,
                keyBase64 = encoded,
            )
            if (decision == HostKeyDecision.Trusted) return true
            val changed = decision == HostKeyDecision.Changed
            val fingerprint = KeyFingerprint.sha256(key.encoded)
            val deferred = CompletableDeferred<Boolean>()
            val prompt = TerminalPrompt.HostKey(
                id = promptCounter.incrementAndGet(),
                host = host,
                port = port,
                algorithm = key.type,
                fingerprint = fingerprint,
                changed = changed,
                respond = deferred,
            )
            _prompt.value = prompt
            val accepted = try {
                deferred.await()
            } finally {
                if (_prompt.value === prompt) _prompt.value = null
            }
            if (accepted) {
                repository.addKnownHost(
                    HostKeyRecord(
                        host = host,
                        port = port,
                        algorithm = key.type,
                        keyBase64 = encoded,
                        fingerprintSha256 = fingerprint,
                    ),
                )
            }
            return accepted
        }
    }

    private fun launchWriter(session: SshSession) {
        scope.launch {
            try {
                for (data in keyboardInput) {
                    if (closed.get()) break
                    writeToPty(session, data)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (!closed.get() && _status.value is SessionStatus.Connected) {
                    _status.value = SessionStatus.Disconnected(e.message ?: "Connection closed")
                    notifyDisconnected(e.message ?: "Connection closed")
                    restartStatsPolling()
                }
            }
        }
    }

    private fun launchReaders(session: SshSession) {
        scope.launch {
            try {
                for (chunk in session.stdout) {
                    if (closed.get()) break
                    recordTranscript(chunk)
                    pluginHost?.dispatchTerminalOutput(pluginSession, chunk)
                    emulator.writeInput(chunk)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (!closed.get() && _status.value is SessionStatus.Connected) {
                    _status.value = SessionStatus.Disconnected(e.message ?: "Connection closed")
                    notifyDisconnected(e.message ?: "Connection closed")
                    restartStatsPolling()
                }
            }
        }
        scope.launch {
            try {
                for (chunk in session.stderr) {
                    if (closed.get()) break
                    recordTranscript(chunk)
                    pluginHost?.dispatchTerminalOutput(pluginSession, chunk)
                    emulator.writeInput(chunk)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
        }
    }

    private fun launchExitWatcher(session: SshSession) {
        scope.launch {
            val exit = runCatching { session.exitInfo.await() }.getOrNull()
            if (closed.get()) return@launch
            if (_status.value is SessionStatus.Connected) {
                stopPortForwards()
                _status.value = SessionStatus.Exited(exit)
                notifyDisconnected("Exited")
                restartStatsPolling()
            }
        }
    }

    private fun launchDisconnectWatcher(ssh: SshClient) {
        scope.launch {
            ssh.disconnectedFlow.collect { cause ->
                if (closed.get()) return@collect
                val current = _status.value
                if (current is SessionStatus.Connected) {
                    stopPortForwards()
                    _status.value = SessionStatus.Disconnected(cause?.message ?: "Connection closed by remote host")
                    notifyDisconnected(cause?.message ?: "Connection closed by remote host")
                    restartStatsPolling()
                }
            }
        }
    }

    private fun startPortForwards(ssh: SshClient, connectionId: String) {
        val enabledForwards = repository.state.value.portForwards.filter {
            it.connectionId == connectionId && it.enabled
        }
        if (enabledForwards.isEmpty()) return
        scope.launch {
            for (forward in enabledForwards) {
                if (closed.get()) break
                if (!activeForwardIds.add(forward.id)) continue
                val error = launchPortForward(ssh, forward)
                if (error != null) {
                    activeForwardIds.remove(forward.id)
                    _events.tryEmit(TerminalEvent.Notice("Port forward failed: ${forward.displayName()} — $error"))
                } else {
                    notifyForwardActive(forward)
                }
            }
        }
    }

    /** Returns null on success, or a human-readable error message on failure. */
    private suspend fun launchPortForward(ssh: SshClient, forward: PortForward): String? {
        val result = runCatching {
            when (forward.mode) {
                PortForwardMode.LOCAL -> ssh.localPortForward(
                    bindPort = forward.localPort,
                    remoteHost = forward.remoteHost,
                    remotePort = forward.remotePort,
                )
                PortForwardMode.DYNAMIC -> ssh.dynamicPortForward(bindPort = forward.localPort)
                PortForwardMode.REMOTE -> ssh.remotePortForward(
                    remoteBindAddress = "127.0.0.1",
                    remoteBindPort = forward.localPort,
                    localHost = forward.remoteHost,
                    localPort = forward.remotePort,
                )
            }
        }
        val started = result.getOrElse { error ->
            Log.w("TerminalSession", "Port forward setup failed: ${error.message}")
            return error.message ?: error::class.simpleName ?: "unknown error"
        }
        portForwarders.add(started)
        return null
    }

    private suspend fun stopPortForwards() {
        val active = portForwarders.toList()
        portForwarders.clear()
        activeForwardIds.clear()
        active.forEach { forwarder -> runCatching { forwarder.stop() } }
    }

    private fun resizeRemote(dimensions: TerminalDimensions) {
        if (dimensions.rows <= 0 || dimensions.columns <= 0) return
        scope.launch {
            val session = sshSession ?: return@launch
            runCatching {
                session.resizeTerminal(
                    widthChars = dimensions.columns,
                    heightRows = dimensions.rows,
                    widthPixels = dimensions.widthPixels,
                    heightPixels = dimensions.heightPixels,
                )
            }
        }
    }

    private fun anyStatsEnabled(): Boolean =
        statsCpu || statsRam || statsLatency || statsLoad || statsUptime || statsNetwork

    private fun statsNeedRemote(): Boolean =
        statsCpu || statsRam || statsLoad || statsUptime || statsNetwork

    @Synchronized
    private fun restartStatsPolling() {
        statsJob?.cancel()
        statsJob = null
        val connected = _status.value is SessionStatus.Connected
        val ssh = client
        if (!connected || statsPollingSuspended || !anyStatsEnabled() || closed.get() || ssh == null) {
            if (!connected) {
                _stats.value = SessionStats()
                previousCpuTimes = null
                previousNetRx = null
                previousNetTx = null
                previousNetTimeMs = 0L
            }
            return
        }
        statsJob = scope.launch {
            var firstPoll = true
            while (_status.value is SessionStatus.Connected && !statsPollingSuspended && !closed.get()) {
                try {
                    pollStatsOnce(ssh)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    Log.w("TerminalSession", "Stats poll failed: ${e.message}")
                }
                val waitMs = if (firstPoll) 1000L else 2000L
                firstPoll = false
                delay(waitMs)
            }
        }
    }

    private suspend fun pollStatsOnce(ssh: SshClient) {
        var next = _stats.value
        var remoteElapsedMs: Float? = null
        var pollFailed = false
        if (statsNeedRemote()) {
            val exec = runRemoteCommand(ssh, REMOTE_STATS_COMMAND)
            if (exec != null) {
                remoteElapsedMs = exec.elapsedMs
                next = applyRemoteMetrics(next, exec.output)
            } else {
                pollFailed = true
            }
        }
        if (statsLatency) {
            val ping = runCatching { ssh.ping() }.getOrNull()
            val latencyMs = when (ping) {
                is PingResult.Success -> ping.elapsedNs / 1_000_000f
                else -> {
                    val probe = runRemoteCommand(ssh, "true")
                    if (probe == null && remoteElapsedMs == null) pollFailed = true
                    probe?.elapsedMs ?: remoteElapsedMs
                }
            }
            if (latencyMs != null && latencyMs >= 0f) {
                next = next.copy(
                    latencyMs = latencyMs,
                    latencyHistory = appendHistory(next.latencyHistory, latencyMs),
                )
            }
        }
        val failures = if (pollFailed) (next.connectivityFailures + 1).coerceAtMost(5) else 0
        _stats.value = next.copy(connectivityFailures = failures)
    }

    private suspend fun runRemoteCommand(ssh: SshClient, command: String): RemoteExecResult? {
        val session = try {
            withTimeoutOrNull(4000L) { ssh.openSession() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        val startNs = System.nanoTime()
        return try {
            val accepted = withTimeoutOrNull(2500L) { session.requestExec(command) } ?: false
            if (!accepted) return null
            val output = StringBuilder()
            withTimeoutOrNull(4000L) {
                for (chunk in session.stdout) {
                    if (output.length < 128 * 1024) {
                        output.append(String(chunk, Charsets.UTF_8))
                    }
                }
            }
            RemoteExecResult(
                output = output.toString(),
                elapsedMs = (System.nanoTime() - startNs) / 1_000_000f,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            runCatching { session.close() }
        }
    }

    private fun applyRemoteMetrics(current: SessionStats, raw: String): SessionStats {
        if (raw.isBlank()) return current
        val sections = parseRemoteSections(raw)
        var next = current

        sections["stat"]?.lineSequence()?.firstOrNull { it.trim().startsWith("cpu ") }?.let { line ->
            val parts = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
            if (parts.size >= 4) {
                val total = parts.take(8).sum()
                val idle = parts[3] + (parts.getOrNull(4) ?: 0L)
                val previous = previousCpuTimes
                previousCpuTimes = CpuTimes(total, idle)
                if (previous != null) {
                    val deltaTotal = total - previous.total
                    val deltaIdle = idle - previous.idle
                    if (deltaTotal > 0L) {
                        val percent = ((deltaTotal - deltaIdle).toFloat() / deltaTotal.toFloat() * 100f)
                            .coerceIn(0f, 100f)
                        next = next.copy(
                            cpuPercent = percent,
                            cpuHistory = appendHistory(next.cpuHistory, percent),
                        )
                    }
                }
            }
        }

        sections["mem"]?.let { mem ->
            val values = HashMap<String, Long>()
            for (line in mem.lineSequence()) {
                val index = line.indexOf(':')
                if (index <= 0) continue
                val key = line.substring(0, index).trim()
                val number = line.substring(index + 1).trim()
                    .split(Regex("\\s+")).firstOrNull()?.toLongOrNull() ?: continue
                values[key] = number
            }
            val total = values["MemTotal"]
            val available = values["MemAvailable"] ?: values["MemFree"]?.let { free ->
                free + (values["Buffers"] ?: 0L) + (values["Cached"] ?: 0L)
            }
            if (total != null && total > 0L && available != null) {
                val used = (total - available).coerceAtLeast(0L)
                val percent = (used.toFloat() / total.toFloat() * 100f).coerceIn(0f, 100f)
                next = next.copy(
                    ramPercent = percent,
                    ramUsedBytes = used * 1024L,
                    ramTotalBytes = total * 1024L,
                    ramHistory = appendHistory(next.ramHistory, percent),
                )
            }
        }

        sections["load"]?.lineSequence()?.firstOrNull()?.let { line ->
            val values = line.trim().split(Regex("\\s+")).mapNotNull { it.toFloatOrNull() }
            if (values.isNotEmpty()) {
                val load1 = values.getOrNull(0)
                next = next.copy(
                    load1 = load1,
                    load5 = values.getOrNull(1),
                    load15 = values.getOrNull(2),
                    loadHistory = if (load1 != null) appendHistory(next.loadHistory, load1) else next.loadHistory,
                )
            }
        }

        sections["uptime"]?.lineSequence()?.firstOrNull()?.let { line ->
            val seconds = line.trim().split(Regex("\\s+")).firstOrNull()?.toDoubleOrNull()
            if (seconds != null && seconds >= 0.0) {
                next = next.copy(uptimeSeconds = seconds.toLong())
            }
        }

        sections["net"]?.let { net ->
            var rxTotal = 0L
            var txTotal = 0L
            var anyInterface = false
            for (line in net.lineSequence()) {
                val index = line.indexOf(':')
                if (index <= 0) continue
                val iface = line.substring(0, index).trim()
                if (iface == "lo") continue
                val fields = line.substring(index + 1).trim().split(Regex("\\s+"))
                val rx = fields.getOrNull(0)?.toLongOrNull() ?: continue
                val tx = fields.getOrNull(8)?.toLongOrNull() ?: continue
                rxTotal += rx
                txTotal += tx
                anyInterface = true
            }
            if (anyInterface) {
                val now = SystemClock.elapsedRealtime()
                val prevRx = previousNetRx
                val prevTx = previousNetTx
                val prevTime = previousNetTimeMs
                previousNetRx = rxTotal
                previousNetTx = txTotal
                previousNetTimeMs = now
                if (prevRx != null && prevTx != null && prevTime > 0L && now > prevTime) {
                    val seconds = (now - prevTime) / 1000f
                    val rxBps = ((rxTotal - prevRx).coerceAtLeast(0L) / seconds).toLong()
                    val txBps = ((txTotal - prevTx).coerceAtLeast(0L) / seconds).toLong()
                    next = next.copy(
                        netRxBps = rxBps,
                        netTxBps = txBps,
                        netRxHistory = appendHistory(next.netRxHistory, rxBps),
                        netTxHistory = appendHistory(next.netTxHistory, txBps),
                    )
                }
            }
        }
        return next
    }

    private fun parseRemoteSections(raw: String): Map<String, String> {
        val sections = mutableMapOf<String, StringBuilder>()
        var current: StringBuilder? = null
        for (line in raw.lineSequence()) {
            when (line.trim()) {
                "__GOOSE_STAT__" -> {
                    current = StringBuilder()
                    sections["stat"] = current
                }
                "__GOOSE_MEM__" -> {
                    current = StringBuilder()
                    sections["mem"] = current
                }
                "__GOOSE_LOAD__" -> {
                    current = StringBuilder()
                    sections["load"] = current
                }
                "__GOOSE_UPTIME__" -> {
                    current = StringBuilder()
                    sections["uptime"] = current
                }
                "__GOOSE_NET__" -> {
                    current = StringBuilder()
                    sections["net"] = current
                }
                else -> current?.appendLine(line)
            }
        }
        return sections.mapValues { it.value.toString() }
    }

    private fun <T> appendHistory(history: List<T>, value: T): List<T> =
        if (history.size >= STATS_HISTORY_SIZE) {
            history.drop(history.size - STATS_HISTORY_SIZE + 1) + value
        } else {
            history + value
        }

    private fun fail(message: String) {
        if (closed.get()) return
        val current = _status.value
        if (current is SessionStatus.Disconnected || current is SessionStatus.Failed) return
        _status.value = SessionStatus.Failed(message)
        notifyDisconnected(message)
        restartStatsPolling()
    }

    private fun ringBell() {
        when (bellMode) {
            1 -> vibrateBell()
            2 -> {
                val notificationsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                if (notificationsAllowed) notifyBell() else vibrateBell()
            }
        }
    }

    private fun vibrateBell() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                @Suppress("DEPRECATION")
                vibrator?.vibrate(35)
            }
        }
    }

    private fun notifyBell() {
        runCatching {
            val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    BELL_CHANNEL_ID,
                    "Terminal bell",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Notifications when remote programs ring the terminal bell"
                }
                manager.createNotificationChannel(channel)
            }
            val notification = NotificationCompat.Builder(appContext, BELL_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(spec.displayName())
                .setContentText("Terminal bell")
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            manager.notify(BELL_NOTIFICATION_ID, notification)
        }
    }

    private fun copyToClipboard(text: String): Boolean = runCatching {
        val clipboard = appContext.getSystemService(ClipboardManager::class.java) ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("GooseSSH", text))
        true
    }.getOrDefault(false)
}


private const val STATS_HISTORY_SIZE = 30
private const val MAX_TRANSCRIPT_BYTES = 4 * 1024 * 1024
private const val BELL_CHANNEL_ID = "goosessh_terminal_bell"
private const val BELL_NOTIFICATION_ID = 2001
private const val REMOTE_STATS_COMMAND =
    "echo __GOOSE_STAT__; cat /proc/stat 2>/dev/null; " +
        "echo __GOOSE_MEM__; cat /proc/meminfo 2>/dev/null; " +
        "echo __GOOSE_LOAD__; cat /proc/loadavg 2>/dev/null; " +
        "echo __GOOSE_UPTIME__; cat /proc/uptime 2>/dev/null; " +
        "echo __GOOSE_NET__; cat /proc/net/dev 2>/dev/null"

private data class CpuTimes(val total: Long, val idle: Long)

private data class RemoteExecResult(val output: String, val elapsedMs: Float)
