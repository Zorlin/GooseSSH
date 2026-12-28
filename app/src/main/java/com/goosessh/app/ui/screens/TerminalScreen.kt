package com.goosessh.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.GooseApp
import com.goosessh.app.VolumeKeyRouter
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.SessionSpec
import com.goosessh.app.data.Snippet
import com.goosessh.app.ssh.InputField
import com.goosessh.app.ssh.SessionStatus
import com.goosessh.app.ssh.TerminalEvent
import com.goosessh.app.ssh.TerminalPrompt
import com.goosessh.app.ssh.TerminalSession
import com.goosessh.app.ui.components.ConnectionStatusDot
import com.goosessh.app.ui.components.MetricHistoryPanel
import com.goosessh.app.ui.components.StatsMetric
import com.goosessh.app.ui.components.StatsRibbon
import com.goosessh.app.ui.terminal.loadTerminalTypeface
import com.goosessh.app.ui.terminal.paletteById
import kotlinx.coroutines.delay
import org.connectbot.sshlib.AuthResult
import org.connectbot.terminal.DelKeyMode
import org.connectbot.terminal.ModifierManager
import org.connectbot.terminal.RightAltMode
import org.connectbot.terminal.SelectionController
import org.connectbot.terminal.SelectionMode
import org.connectbot.terminal.Terminal
import org.connectbot.terminal.VTermKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class StickyState { OFF, ONCE, LOCKED }

private class TerminalModifierTracker : ModifierManager {
    var ctrl by mutableStateOf(StickyState.OFF)
        private set
    var alt by mutableStateOf(StickyState.OFF)
        private set
    var shift by mutableStateOf(StickyState.OFF)
        private set

    fun toggleCtrl() { ctrl = next(ctrl) }
    fun toggleAlt() { alt = next(alt) }
    fun toggleShift() { shift = next(shift) }

    private fun next(state: StickyState) = when (state) {
        StickyState.OFF -> StickyState.ONCE
        StickyState.ONCE -> StickyState.LOCKED
        StickyState.LOCKED -> StickyState.OFF
    }

    fun mask(): Int {
        var mask = 0
        if (shift != StickyState.OFF) mask = mask or 1
        if (alt != StickyState.OFF) mask = mask or 2
        if (ctrl != StickyState.OFF) mask = mask or 4
        return mask
    }

    override fun isCtrlActive(): Boolean = ctrl != StickyState.OFF
    override fun isAltActive(): Boolean = alt != StickyState.OFF
    override fun isShiftActive(): Boolean = shift != StickyState.OFF

    override fun clearTransients() {
        if (ctrl == StickyState.ONCE) ctrl = StickyState.OFF
        if (alt == StickyState.ONCE) alt = StickyState.OFF
        if (shift == StickyState.ONCE) shift = StickyState.OFF
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    repository: AppRepository,
    spec: SessionSpec,
    onBack: () -> Unit,
    onSessionExited: () -> Unit = onBack,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val app = appContext as GooseApp
    val sessionManager = remember(app) { app.sessions }
    val state by repository.state.collectAsStateWithLifecycle()
    val settings = state.settings
    val palette = paletteById(settings.terminalThemeId)
    val typeface = remember(settings.terminalFontId) {
        loadTerminalTypeface(appContext, settings.terminalFontId)
    }
    val pluginUi by app.plugins.uiState.collectAsStateWithLifecycle()
    val sessionKey = sessionManager.keyFor(spec)
    var retryToken by remember(spec) { mutableStateOf(0) }
    val session = remember(spec, retryToken) {
        sessionManager.obtain(
            spec = spec,
            repository = repository,
            palette = palette,
            bellMode = settings.bellMode,
            maxScrollbackLines = settings.scrollbackLines,
            replace = retryToken > 0,
        )
    }
    LaunchedEffect(settings.bellMode) {
        session.updateBellMode(settings.bellMode)
    }
    LaunchedEffect(session) {
        session.events.collect { event ->
            when (event) {
                is TerminalEvent.Notice -> Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                is TerminalEvent.OpenBrowser -> {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, android.net.Uri.parse("http://localhost:${event.localPort}")),
                        )
                    }.onFailure {
                        Toast.makeText(context, "No browser available", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
    LaunchedEffect(sessionKey) {
        sessionManager.foreground(sessionKey)
    }
    LaunchedEffect(palette.id) {
        runCatching { session.applyPalette(palette) }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, sessionKey) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val current = session.status.value
                    if (current is SessionStatus.Connected ||
                        current is SessionStatus.Connecting ||
                        current is SessionStatus.Authenticating
                    ) {
                        sessionManager.background(sessionKey)
                    }
                }
                Lifecycle.Event.ON_START -> sessionManager.foreground(sessionKey)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val status by session.status.collectAsStateWithLifecycle()
    val prompt by session.prompt.collectAsStateWithLifecycle()
    val stats by session.stats.collectAsStateWithLifecycle()
    val clipboardRequest by session.clipboardRequest.collectAsStateWithLifecycle()

    val tracker = remember { TerminalModifierTracker() }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var keyboardVisible by remember { mutableStateOf(true) }
    var imeShowToken by remember { mutableStateOf(0) }
    var didAutoShowKeyboard by remember(sessionKey) { mutableStateOf(false) }
    var selectionController by remember { mutableStateOf<SelectionController?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var showSnippetPicker by remember { mutableStateOf(false) }
    var fnPage by remember { mutableStateOf(false) }
    var toolbarVisible by rememberSaveable(spec) { mutableStateOf(true) }
    var extraKeysHidden by rememberSaveable(spec) { mutableStateOf(false) }
    val savedConnection = remember(sessionKey) {
        repository.state.value.connections.firstOrNull { it.id == spec.connectionId }
    }
    var showCpuStat by remember(sessionKey) { mutableStateOf(savedConnection?.showCpuStat ?: true) }
    var showRamStat by remember(sessionKey) { mutableStateOf(savedConnection?.showRamStat ?: true) }
    var showLatencyStat by remember(sessionKey) { mutableStateOf(savedConnection?.showLatencyStat ?: true) }
    var showLoadStat by remember(sessionKey) { mutableStateOf(savedConnection?.showLoadStat ?: false) }
    var showUptimeStat by remember(sessionKey) { mutableStateOf(savedConnection?.showUptimeStat ?: false) }
    var showNetworkStat by remember(sessionKey) { mutableStateOf(savedConnection?.showNetworkStat ?: false) }
    var expandedMetric by remember(sessionKey) { mutableStateOf<StatsMetric?>(null) }
    var showLeaveDialog by remember { mutableStateOf(false) }
    var showKeepScreenOnPrompt by remember { mutableStateOf(false) }
    var keepScreenOn by remember { mutableStateOf(false) }
    var snippetDialogText by remember { mutableStateOf<String?>(null) }
    val activity = context as? Activity

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }

    val createTranscriptLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(session.transcriptText())
                } ?: error("Could not open output stream")
            }.onSuccess {
                Toast.makeText(context, "Transcript saved", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Could not save transcript: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun hideKeyboard() {
        keyboardVisible = false
        keyboardController?.hide()
        focusManager.clearFocus()
    }

    fun applyStatsPreferences(
        cpu: Boolean,
        ram: Boolean,
        latency: Boolean,
        load: Boolean,
        uptime: Boolean,
        network: Boolean,
    ) {
        showCpuStat = cpu
        showRamStat = ram
        showLatencyStat = latency
        showLoadStat = load
        showUptimeStat = uptime
        showNetworkStat = network
        expandedMetric?.let { metric ->
            val stillShown = when (metric) {
                StatsMetric.CPU -> cpu
                StatsMetric.RAM -> ram
                StatsMetric.LATENCY -> latency
                StatsMetric.LOAD -> load
                StatsMetric.UPTIME -> uptime
                StatsMetric.NETWORK -> network
            }
            if (!stillShown) expandedMetric = null
        }
        val connectionId = spec.connectionId ?: return
        val current = repository.state.value.connections.firstOrNull { it.id == connectionId } ?: return
        repository.saveConnection(
            current.copy(
                showCpuStat = cpu,
                showRamStat = ram,
                showLatencyStat = latency,
                showLoadStat = load,
                showUptimeStat = uptime,
                showNetworkStat = network,
            ),
        )
    }

    LaunchedEffect(
        session,
        showCpuStat,
        showRamStat,
        showLatencyStat,
        showLoadStat,
        showUptimeStat,
        showNetworkStat,
    ) {
        session.setStatsPreferences(
            cpu = showCpuStat,
            ram = showRamStat,
            latency = showLatencyStat,
            load = showLoadStat,
            uptime = showUptimeStat,
            network = showNetworkStat,
        )
    }

    LaunchedEffect(toolbarVisible) {
        if (!toolbarVisible) expandedMetric = null
    }

    LaunchedEffect(status, prompt) {
        when {
            status is SessionStatus.Exited -> {
                hideKeyboard()
                sessionManager.close(sessionKey)
                onSessionExited()
            }
            status is SessionStatus.Connected && prompt == null && !didAutoShowKeyboard -> {
                // Bring the keyboard up by default once the session is ready (for example
                // after trusting a new host key or dismissing an auth prompt).
                didAutoShowKeyboard = true
                // Let the terminal's initial IME visibility callback settle before
                // explicitly showing the keyboard (also handles resumed sessions).
                delay(200)
                keyboardVisible = true
                focusRequester.requestFocus()
                imeShowToken += 1
            }
        }
    }

    DisposableEffect(sessionKey) {
        onDispose { keyboardController?.hide() }
    }

    fun closeAndLeave() {
        hideKeyboard()
        sessionManager.close(sessionKey)
        onBack()
    }

    fun requestLeave() {
        val current = session.status.value
        if (current is SessionStatus.Connected ||
            current is SessionStatus.Connecting ||
            current is SessionStatus.Authenticating
        ) {
            showLeaveDialog = true
        } else {
            closeAndLeave()
        }
    }

    fun setKeyboardVisible(show: Boolean) {
        keyboardVisible = show
        if (show) {
            focusRequester.requestFocus()
            imeShowToken += 1
        } else {
            keyboardController?.hide()
        }
    }

    fun toggleExtraKeysRibbon() {
        if (!settings.showExtraKeys) return
        val bringingBack = extraKeysHidden
        extraKeysHidden = !extraKeysHidden
        if (bringingBack) {
            keyboardVisible = true
            focusRequester.requestFocus()
            imeShowToken += 1
        }
    }

    DisposableEffect(sessionKey, repository) {
        VolumeKeyRouter.onVolumeKey = handler@{ keyCode ->
            val delta = when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> 1
                KeyEvent.KEYCODE_VOLUME_DOWN -> -1
                else -> return@handler false
            }
            val currentSettings = repository.state.value.settings
            val currentSize = currentSettings.terminalFontSizeSp
            val nextSize = (currentSize + delta).coerceIn(8, 30)
            if (nextSize != currentSize) {
                repository.saveSettings(currentSettings.copy(terminalFontSizeSp = nextSize))
                Toast.makeText(context, "Terminal font size ${nextSize}sp", Toast.LENGTH_SHORT).show()
            }
            true
        }
        onDispose { VolumeKeyRouter.onVolumeKey = null }
    }

    DisposableEffect(activity) {
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    BackHandler { requestLeave() }

    val selectionActive = selectionController?.isSelectionActive == true
    val background = Color(palette.background)
    val foreground = Color(palette.foreground)
    val anyStatsShown = showCpuStat || showRamStat || showLatencyStat ||
        showLoadStat || showUptimeStat || showNetworkStat
    val statusSubtitle = when (val s = status) {
        SessionStatus.Connecting -> "Connecting…"
        SessionStatus.Authenticating -> "Authenticating…"
        is SessionStatus.Connected -> "Connected · ${s.host}:${s.port}"
        is SessionStatus.Exited -> "Session ended"
        is SessionStatus.Disconnected -> s.reason?.let { "Disconnected · $it" } ?: "Disconnected"
        is SessionStatus.Failed -> "Connection failed"
    }

    fun copySelection() {
        val text = runCatching { selectionController?.copySelection() }.getOrNull()
        if (text.isNullOrEmpty()) {
            Toast.makeText(context, "No text selected", Toast.LENGTH_SHORT).show()
        } else {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("GooseSSH", text))
            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
        }
    }

    fun pasteFromClipboard() {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString()
        if (!text.isNullOrEmpty()) {
            session.emulator.pasteText(text)
        }
    }

    fun copyTextToClipboard(text: String, successMessage: String) {
        if (text.isEmpty()) {
            Toast.makeText(context, "Nothing to copy", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("GooseSSH", text))
        Toast.makeText(context, successMessage, Toast.LENGTH_SHORT).show()
    }

    fun copyWholeSession() {
        copyTextToClipboard(session.transcriptText(), "Session copied to clipboard")
    }

    fun startSelectionAtCursor() {
        val controller = selectionController ?: return
        if (!controller.isSelectionActive) {
            runCatching {
                controller.startSelection(SelectionMode.CHARACTER)
                controller.finishSelection()
            }
        } else {
            runCatching { controller.finishSelection() }
        }
    }

    fun saveSelectionAsSnippet() {
        val text = runCatching { selectionController?.copySelection() }.getOrNull().orEmpty()
        if (text.isEmpty()) {
            Toast.makeText(context, "No text selected", Toast.LENGTH_SHORT).show()
        } else {
            snippetDialogText = text
        }
    }

    fun shareTranscript() {
        val text = session.transcriptText()
        if (text.isEmpty()) {
            Toast.makeText(context, "Nothing to share yet", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Share transcript"))
        }.onFailure {
            Toast.makeText(context, "No app available to share transcript", Toast.LENGTH_SHORT).show()
        }
    }

    fun clearTerminal() {
        session.clearTerminal()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .pointerInput(toolbarVisible) {
                if (!toolbarVisible) {
                    val topZone = 80.dp.toPx()
                    val revealThreshold = 24.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        if (down.position.y > topZone) return@awaitEachGesture
                        var dx = 0f
                        var dy = 0f
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            dx = change.position.x - down.position.x
                            dy = change.position.y - down.position.y
                            if (dy > revealThreshold && dy > kotlin.math.abs(dx) * 1.2f) {
                                event.changes.forEach { it.consume() }
                                toolbarVisible = true
                                break
                            }
                        }
                    }
                }
            },
    ) {
        Scaffold(
            containerColor = background,
            contentColor = foreground,
            topBar = {
                if (toolbarVisible) {
                    TopAppBar(
                        modifier = Modifier.pointerInput(Unit) {
                            val hideThreshold = 24.dp.toPx()
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial,
                                )
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    if (dy < -hideThreshold && kotlin.math.abs(dy) > kotlin.math.abs(dx)) {
                                        event.changes.forEach { it.consume() }
                                        toolbarVisible = false
                                        break
                                    }
                                }
                            }
                        },
                        title = {
                            Column {
                                Text(
                                    text = spec.displayName(),
                                    maxLines = 1,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (status is SessionStatus.Connected && anyStatsShown) {
                                    StatsRibbon(
                                        stats = stats,
                                        showCpu = showCpuStat,
                                        showRam = showRamStat,
                                        showLatency = showLatencyStat,
                                        showLoad = showLoadStat,
                                        showUptime = showUptimeStat,
                                        showNetwork = showNetworkStat,
                                        foreground = foreground,
                                        onMetricClick = { metric ->
                                            expandedMetric = if (expandedMetric == metric) null else metric
                                        },
                                    )
                                } else {
                                    Text(
                                        text = statusSubtitle,
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = foreground.copy(alpha = 0.72f),
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { requestLeave() }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Close session",
                                    tint = foreground,
                                )
                            }
                        },
                        actions = {
                            ConnectionStatusDot(
                                status = status,
                                stats = stats,
                                modifier = Modifier.padding(start = 4.dp, end = 2.dp),
                            )
                            IconButton(onClick = { toolbarVisible = false }) {
                                Icon(
                                    Icons.Default.Visibility,
                                    contentDescription = "Hide hostname bar",
                                    tint = foreground.copy(alpha = 0.58f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(
                                        Icons.Default.MoreVert,
                                        contentDescription = "Session menu",
                                        tint = foreground,
                                    )
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Select text") },
                                        onClick = {
                                            menuOpen = false
                                            startSelectionAtCursor()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Copy selection") },
                                        enabled = selectionActive,
                                        onClick = {
                                            menuOpen = false
                                            copySelection()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Copy whole session") },
                                        onClick = {
                                            menuOpen = false
                                            copyWholeSession()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Select all") },
                                        onClick = {
                                            menuOpen = false
                                            runCatching { selectionController?.selectAll() }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Paste") },
                                        onClick = {
                                            menuOpen = false
                                            pasteFromClipboard()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Save selection as snippet…") },
                                        enabled = selectionActive,
                                        onClick = {
                                            menuOpen = false
                                            saveSelectionAsSnippet()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Run snippet…") },
                                        enabled = status is SessionStatus.Connected,
                                        onClick = {
                                            menuOpen = false
                                            showSnippetPicker = true
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Save transcript") },
                                        onClick = {
                                            menuOpen = false
                                            val stamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date())
                                            val safeName = spec.displayName().replace(Regex("[^A-Za-z0-9._-]"), "_")
                                            createTranscriptLauncher.launch("${safeName}_$stamp.txt")
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Share transcript") },
                                        onClick = {
                                            menuOpen = false
                                            shareTranscript()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(if (keepScreenOn) "Stop keeping screen on" else "Keep screen on")
                                        },
                                        onClick = {
                                            menuOpen = false
                                            if (keepScreenOn) {
                                                keepScreenOn = false
                                                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                                            } else {
                                                showKeepScreenOnPrompt = true
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Clear terminal") },
                                        onClick = {
                                            menuOpen = false
                                            clearTerminal()
                                        },
                                    )
                                    StatToggleMenuItem(
                                        label = "CPU usage",
                                        checked = showCpuStat,
                                        onClick = {
                                            menuOpen = false
                                            applyStatsPreferences(
                                                cpu = !showCpuStat,
                                                ram = showRamStat,
                                                latency = showLatencyStat,
                                                load = showLoadStat,
                                                uptime = showUptimeStat,
                                                network = showNetworkStat,
                                            )
                                        },
                                    )
                                    StatToggleMenuItem(
                                        label = "RAM usage",
                                        checked = showRamStat,
                                        onClick = {
                                            menuOpen = false
                                            applyStatsPreferences(
                                                cpu = showCpuStat,
                                                ram = !showRamStat,
                                                latency = showLatencyStat,
                                                load = showLoadStat,
                                                uptime = showUptimeStat,
                                                network = showNetworkStat,
                                            )
                                        },
                                    )
                                    StatToggleMenuItem(
                                        label = "Latency",
                                        checked = showLatencyStat,
                                        onClick = {
                                            menuOpen = false
                                            applyStatsPreferences(
                                                cpu = showCpuStat,
                                                ram = showRamStat,
                                                latency = !showLatencyStat,
                                                load = showLoadStat,
                                                uptime = showUptimeStat,
                                                network = showNetworkStat,
                                            )
                                        },
                                    )
                                    StatToggleMenuItem(
                                        label = "Load average",
                                        checked = showLoadStat,
                                        onClick = {
                                            menuOpen = false
                                            applyStatsPreferences(
                                                cpu = showCpuStat,
                                                ram = showRamStat,
                                                latency = showLatencyStat,
                                                load = !showLoadStat,
                                                uptime = showUptimeStat,
                                                network = showNetworkStat,
                                            )
                                        },
                                    )
                                    StatToggleMenuItem(
                                        label = "Uptime",
                                        checked = showUptimeStat,
                                        onClick = {
                                            menuOpen = false
                                            applyStatsPreferences(
                                                cpu = showCpuStat,
                                                ram = showRamStat,
                                                latency = showLatencyStat,
                                                load = showLoadStat,
                                                uptime = !showUptimeStat,
                                                network = showNetworkStat,
                                            )
                                        },
                                    )
                                    StatToggleMenuItem(
                                        label = "Network throughput",
                                        checked = showNetworkStat,
                                        onClick = {
                                            menuOpen = false
                                            applyStatsPreferences(
                                                cpu = showCpuStat,
                                                ram = showRamStat,
                                                latency = showLatencyStat,
                                                load = showLoadStat,
                                                uptime = showUptimeStat,
                                                network = !showNetworkStat,
                                            )
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (extraKeysHidden) "Show extra keys" else "Hide extra keys") },
                                        enabled = settings.showExtraKeys,
                                        onClick = {
                                            menuOpen = false
                                            toggleExtraKeysRibbon()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Hide toolbar") },
                                        onClick = {
                                            menuOpen = false
                                            toolbarVisible = false
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Disconnect") },
                                        enabled = status is SessionStatus.Connected || status is SessionStatus.Connecting || status is SessionStatus.Authenticating,
                                        onClick = {
                                            menuOpen = false
                                            sessionManager.disconnect(sessionKey)
                                        },
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = background,
                            titleContentColor = foreground,
                            navigationIconContentColor = foreground,
                            actionIconContentColor = foreground,
                        ),
                    )
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding(),
            ) {
                if (settings.showExtraKeys && !extraKeysHidden && settings.extraKeysAbove) {
                    ExtraKeys(
                        fnPage = fnPage,
                        onToggleFn = { fnPage = !fnPage },
                        tracker = tracker,
                        foreground = foreground,
                        background = background,
                        keyboardVisible = keyboardVisible,
                        onToggleKeyboard = { setKeyboardVisible(!keyboardVisible) },
                        onKey = { key ->
                            session.emulator.dispatchKey(tracker.mask(), key)
                            tracker.clearTransients()
                        },
                        onChar = { ch ->
                            session.emulator.dispatchCharacter(tracker.mask(), ch.code)
                            tracker.clearTransients()
                        },
                        onToggleCtrl = { tracker.toggleCtrl() },
                        onToggleAlt = { tracker.toggleAlt() },
                        pluginActions = pluginUi.terminalActions,
                        onPluginAction = { registered ->
                            app.plugins.invokeTerminalAction(registered.pluginId, registered.action.id)
                        },
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Terminal(
                        terminalEmulator = session.emulator,
                        modifier = Modifier.fillMaxSize(),
                        typeface = typeface,
                        initialFontSize = settings.terminalFontSizeSp.sp,
                        minFontSize = 6.sp,
                        maxFontSize = 30.sp,
                        backgroundColor = background,
                        foregroundColor = foreground,
                        selectionBackgroundColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                        keyboardEnabled = true,
                        showSoftKeyboard = keyboardVisible,
                        imeShowToken = imeShowToken,
                        focusRequester = focusRequester,
                        modifierManager = tracker,
                        delKeyMode = if (spec.backspaceMode == 1) DelKeyMode.Backspace else DelKeyMode.Delete,
                        rightAltMode = if (settings.rightAltMode == 1) RightAltMode.Meta else RightAltMode.CharacterModifier,
                        onTerminalTap = { toggleExtraKeysRibbon() },
                        onDoubleTap = {
                            toolbarVisible = !toolbarVisible
                        },
                        onAlternateScreenScroll = { key ->
                            session.emulator.dispatchKey(tracker.mask(), key)
                            tracker.clearTransients()
                        },
                        onPasteRequest = { pasteFromClipboard() },
                        onHyperlinkClick = { url ->
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                            }
                        },
                        onSelectionControllerAvailable = { selectionController = it },
                        onImeVisibilityChanged = { visible ->
                            if (keyboardVisible != visible) keyboardVisible = visible
                        },
                    )

                    when (val s = status) {
                        SessionStatus.Connecting -> StatusOverlay(
                            title = "Connecting",
                            message = "${spec.username}@${spec.host}:${spec.port}",
                            showProgress = true,
                        )
                        SessionStatus.Authenticating -> StatusOverlay(
                            title = "Authenticating",
                            message = "Verifying credentials with ${spec.host}",
                            showProgress = true,
                        )
                        is SessionStatus.Failed -> StatusOverlay(
                            title = "Connection failed",
                            message = s.message,
                            actionLabel = "Retry",
                            onAction = { retryToken += 1 },
                            secondaryLabel = "Close",
                            onSecondary = { closeAndLeave() },
                        )
                        is SessionStatus.Disconnected -> StatusBanner(
                            message = s.reason?.let { "Disconnected: $it" } ?: "Disconnected",
                            actionLabel = "Retry",
                            onAction = { retryToken += 1 },
                            onClose = { closeAndLeave() },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(12.dp),
                        )
                        is SessionStatus.Connected, is SessionStatus.Exited -> Unit
                    }

                    clipboardRequest?.let { request ->
                        ClipboardNotice(
                            hostLabel = spec.displayName(),
                            onAllow = {
                                val copied = session.allowRemoteClipboard(request)
                                spec.connectionId?.let { connectionId ->
                                    val current = repository.state.value.connections
                                        .firstOrNull { it.id == connectionId }
                                    if (current != null && !current.allowRemoteClipboard) {
                                        repository.saveConnection(current.copy(allowRemoteClipboard = true))
                                    }
                                }
                                Toast.makeText(
                                    context,
                                    if (copied) "Clipboard updated" else "Remote clipboard allowed",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onDismiss = { session.dismissClipboardRequest(request) },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }

                if (settings.showExtraKeys && !extraKeysHidden && !settings.extraKeysAbove) {
                    ExtraKeys(
                        fnPage = fnPage,
                        onToggleFn = { fnPage = !fnPage },
                        tracker = tracker,
                        foreground = foreground,
                        background = background,
                        keyboardVisible = keyboardVisible,
                        onToggleKeyboard = { setKeyboardVisible(!keyboardVisible) },
                        onKey = { key ->
                            session.emulator.dispatchKey(tracker.mask(), key)
                            tracker.clearTransients()
                        },
                        onChar = { ch ->
                            session.emulator.dispatchCharacter(tracker.mask(), ch.code)
                            tracker.clearTransients()
                        },
                        onToggleCtrl = { tracker.toggleCtrl() },
                        onToggleAlt = { tracker.toggleAlt() },
                        pluginActions = pluginUi.terminalActions,
                        onPluginAction = { registered ->
                            app.plugins.invokeTerminalAction(registered.pluginId, registered.action.id)
                        },
                    )
                }
            }
        }

        val panelMetric = expandedMetric
        if (panelMetric != null && toolbarVisible && status is SessionStatus.Connected) {
            MetricHistoryPanel(
                metric = panelMetric,
                stats = stats,
                onDismiss = { expandedMetric = null },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp, start = 12.dp, end = 12.dp),
            )
        }

        if (!toolbarVisible) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(8.dp),
                shape = RoundedCornerShape(10.dp),
                color = background.copy(alpha = 0.72f),
                contentColor = foreground,
            ) {
                IconButton(onClick = { toolbarVisible = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Show toolbar")
                }
            }
        }
    }

    // Prompt dialogs are shown above everything else.
    when (val activePrompt = prompt) {
        is TerminalPrompt.HostKey -> HostKeyDialog(
            prompt = activePrompt,
            onAccept = { session.respondToHostKey(activePrompt, true) },
            onReject = { session.respondToHostKey(activePrompt, false) },
        )
        is TerminalPrompt.Input -> InputPromptDialog(
            prompt = activePrompt,
            onRespond = { values -> session.respondToInput(activePrompt, values) },
            onCancel = { session.cancelPrompt(activePrompt) },
        )
        null -> Unit
    }

    if (showSnippetPicker) {
        SnippetPickerDialog(
            snippets = state.snippets,
            onDismiss = { showSnippetPicker = false },
            onRun = { snippet ->
                showSnippetPicker = false
                session.runSnippet(snippet.content)
            },
            onManage = {
                showSnippetPicker = false
            },
        )
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            title = { Text("Leave session running?") },
            text = {
                Text(
                    "Do you want to leave this session running in the background?\n\n" +
                        "Background sessions stay connected and post a notification. " +
                        "They keep the device awake and can consume battery.",
                )
            },
            confirmButton = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { showLeaveDialog = false }) { Text("Cancel") }
                    TextButton(
                        onClick = {
                            showLeaveDialog = false
                            closeAndLeave()
                        },
                    ) { Text("Close") }
                    TextButton(
                        onClick = {
                            showLeaveDialog = false
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            hideKeyboard()
                            sessionManager.background(sessionKey)
                            onBack()
                        },
                    ) { Text("Keep running") }
                }
            },
            dismissButton = null,
        )
    }

    if (showKeepScreenOnPrompt) {
        AlertDialog(
            onDismissRequest = { showKeepScreenOnPrompt = false },
            title = { Text("Keep screen on") },
            text = {
                Text(
                    "The screen will now be kept on until this session is closed or sent to the background. " +
                        "This can have a significant impact on battery life.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showKeepScreenOnPrompt = false
                        keepScreenOn = true
                        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showKeepScreenOnPrompt = false }) { Text("Cancel") }
            },
        )
    }

    val pendingSnippetText = snippetDialogText
    if (pendingSnippetText != null) {
        SaveSnippetDialog(
            content = pendingSnippetText,
            onSave = { nickname ->
                repository.saveSnippet(Snippet(nickname = nickname, content = pendingSnippetText))
                Toast.makeText(context, "Snippet saved", Toast.LENGTH_SHORT).show()
                snippetDialogText = null
            },
            onDismiss = { snippetDialogText = null },
        )
    }
}

@Composable
private fun SaveSnippetDialog(
    content: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var nickname by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save as snippet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it },
                    label = { Text("Nickname (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = content.lineSequence().take(4).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(nickname.trim()) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun StatusOverlay(
    title: String,
    message: String,
    showProgress: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF102127)),
            modifier = Modifier.padding(24.dp),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (showProgress) {
                    CircularProgressIndicator(color = com.goosessh.app.ui.theme.BrandYellow)
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f),
                )
                if (actionLabel != null && onAction != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onAction) { Text(actionLabel) }
                        if (secondaryLabel != null && onSecondary != null) {
                            TextButton(onClick = onSecondary) { Text(secondaryLabel) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF3A2020),
        contentColor = Color.White,
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onAction) { Text(actionLabel, color = Color.White) }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
            }
        }
    }
}

@Composable
private fun ClipboardNotice(
    hostLabel: String,
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$hostLabel tried to set your clipboard",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onAllow) { Text("Allow") }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Dismiss clipboard notice",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun StatToggleMenuItem(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Shown",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun ExtraKeys(
    fnPage: Boolean,
    onToggleFn: () -> Unit,
    tracker: TerminalModifierTracker,
    foreground: Color,
    background: Color,
    keyboardVisible: Boolean,
    onToggleKeyboard: () -> Unit,
    onKey: (Int) -> Unit,
    onChar: (Char) -> Unit,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    pluginActions: List<com.goosessh.app.plugins.RegisteredTerminalAction> = emptyList(),
    onPluginAction: (com.goosessh.app.plugins.RegisteredTerminalAction) -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(background.copy(alpha = 0.98f))
            .padding(horizontal = 3.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (pluginActions.isNotEmpty() && !fnPage) {
            KeyRow {
                pluginActions.forEach { registered ->
                    KeyButton(registered.action.label, false, foreground, onClick = { onPluginAction(registered) })
                }
            }
        }
        if (!fnPage) {
            KeyRow {
                // Mirrors the stock JuiceSSH 8-column row: the three symbol keys
                // share a two-column span so the remaining keys line up with row 2.
                KeyButton("ESC", false, foreground, onClick = { onKey(VTermKey.ESCAPE) })
                Row(
                    modifier = Modifier
                        .weight(2f)
                        .height(40.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    KeyButton("/", false, foreground, onClick = { onChar('/') })
                    KeyButton("|", false, foreground, onClick = { onChar('|') })
                    KeyButton("-", false, foreground, onClick = { onChar('-') })
                }
                KeyButton("HOME", false, foreground, onClick = { onKey(VTermKey.HOME) })
                KeyButton("↑", false, foreground, onClick = { onKey(VTermKey.UP) })
                KeyButton("END", false, foreground, onClick = { onKey(VTermKey.END) })
                KeyButton("PGUP", false, foreground, onClick = { onKey(VTermKey.PAGEUP) })
                KeyButton("FN", false, foreground, onClick = onToggleFn)
            }
            KeyRow {
                KeyButton("TAB", false, foreground, onClick = { onKey(VTermKey.TAB) })
                KeyButton("CTRL", tracker.ctrl != StickyState.OFF, foreground, emphasis = tracker.ctrl == StickyState.LOCKED, onClick = onToggleCtrl)
                KeyButton("ALT", tracker.alt != StickyState.OFF, foreground, emphasis = tracker.alt == StickyState.LOCKED, onClick = onToggleAlt)
                KeyButton("←", false, foreground, onClick = { onKey(VTermKey.LEFT) })
                KeyButton("↓", false, foreground, onClick = { onKey(VTermKey.DOWN) })
                KeyButton("→", false, foreground, onClick = { onKey(VTermKey.RIGHT) })
                KeyButton("PGDN", false, foreground, onClick = { onKey(VTermKey.PAGEDOWN) })
                KeyButton("⌨", keyboardVisible, foreground, onClick = onToggleKeyboard)
            }
        } else {
            KeyRow {
                KeyButton("F1", false, foreground, onClick = { onKey(VTermKey.FUNCTION_1) })
                KeyButton("F2", false, foreground, onClick = { onKey(VTermKey.FUNCTION_2) })
                KeyButton("F3", false, foreground, onClick = { onKey(VTermKey.FUNCTION_3) })
                KeyButton("F4", false, foreground, onClick = { onKey(VTermKey.FUNCTION_4) })
                KeyButton("F5", false, foreground, onClick = { onKey(VTermKey.FUNCTION_5) })
                KeyButton("F6", false, foreground, onClick = { onKey(VTermKey.FUNCTION_6) })
                KeyButton("KEYS", false, foreground, onClick = onToggleFn)
            }
            KeyRow {
                KeyButton("F7", false, foreground, onClick = { onKey(VTermKey.FUNCTION_7) })
                KeyButton("F8", false, foreground, onClick = { onKey(VTermKey.FUNCTION_8) })
                KeyButton("F9", false, foreground, onClick = { onKey(VTermKey.FUNCTION_9) })
                KeyButton("F10", false, foreground, onClick = { onKey(VTermKey.FUNCTION_10) })
                KeyButton("F11", false, foreground, onClick = { onKey(VTermKey.FUNCTION_11) })
                KeyButton("F12", false, foreground, onClick = { onKey(VTermKey.FUNCTION_12) })
                KeyButton("⌨", keyboardVisible, foreground, onClick = onToggleKeyboard)
            }
        }
    }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        content = content,
    )
}

@Composable
private fun RowScope.KeyButton(
    label: String,
    active: Boolean,
    foreground: Color,
    emphasis: Boolean = false,
    onClick: () -> Unit,
) {
    val background = when {
        active && emphasis -> MaterialTheme.colorScheme.primary
        active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        else -> foreground.copy(alpha = 0.10f)
    }
    val contentColor = when {
        active && emphasis -> Color(0xFF231B00)
        active -> foreground
        else -> foreground.copy(alpha = 0.92f)
    }
    // A plain Box+clickable instead of material3 clickable Surface: clickable Surface
    // enforces a 48dp minimum touch target that overflows our 40dp dense key rows.
    Box(
        modifier = Modifier
            .weight(1f)
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val glyphSize = when (label) {
            "↑", "↓", "←", "→" -> 20.sp
            "⌨" -> 16.sp
            "/", "|", "-" -> 14.sp
            else -> 12.sp
        }
        Text(
            text = label,
            color = contentColor,
            fontSize = glyphSize,
            fontWeight = if (active || emphasis) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun HostKeyDialog(
    prompt: TerminalPrompt.HostKey,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onReject,
        title = {
            Text(if (prompt.changed) "Host key has changed!" else "New host key")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (prompt.changed) {
                        "The key presented by ${prompt.host}:${prompt.port} differs from the one previously trusted. This may indicate a man-in-the-middle attack unless the server was rebuilt."
                    } else {
                        "First connection to ${prompt.host}:${prompt.port}. Verify the fingerprint before trusting it."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Algorithm: ${prompt.algorithm}", style = MaterialTheme.typography.bodySmall)
                Text(
                    text = prompt.fingerprint,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept) {
                Text(if (prompt.changed) "Trust new key" else "Trust & connect")
            }
        },
        dismissButton = {
            TextButton(onClick = onReject) { Text("Reject") }
        },
    )
}

@Composable
private fun InputPromptDialog(
    prompt: TerminalPrompt.Input,
    onRespond: (List<String>) -> Unit,
    onCancel: () -> Unit,
) {
    key(prompt.id) {
        var values by remember {
            mutableStateOf(prompt.fields.map { it.initialValue }.toMutableList())
        }
        AlertDialog(
            onDismissRequest = onCancel,
            title = { Text(prompt.title) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (prompt.message.isNotBlank()) {
                        Text(prompt.message, style = MaterialTheme.typography.bodyMedium)
                    }
                    prompt.fields.forEachIndexed { index, field ->
                        PromptField(
                            field = field,
                            value = values.getOrElse(index) { "" },
                            onValueChange = { newValue ->
                                while (values.size <= index) values.add("")
                                values[index] = newValue
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onRespond(values.toList()) }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = onCancel) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PromptField(
    field: InputField,
    value: String,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(field.label.ifBlank { "Response" }) },
        singleLine = true,
        visualTransformation = if (field.secret) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SnippetPickerDialog(
    snippets: List<com.goosessh.app.data.Snippet>,
    onDismiss: () -> Unit,
    onRun: (com.goosessh.app.data.Snippet) -> Unit,
    onManage: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Run snippet") },
        text = {
            if (snippets.isEmpty()) {
                Text("No snippets saved yet. Add snippets from the home screen.")
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    snippets.sortedBy { it.displayName().lowercase() }.forEach { snippet ->
                        TextButton(
                            onClick = { onRun(snippet) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(snippet.displayName(), fontWeight = FontWeight.SemiBold)
                                Text(
                                    snippet.content.lineSequence().firstOrNull().orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = {
            if (snippets.isNotEmpty()) {
                TextButton(onClick = onManage) { Text("Manage") }
            }
        },
    )
}
