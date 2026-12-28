package com.goosessh.app.ssh

data class ClipboardRequest(
    val id: Long,
    val text: String,
)

sealed interface RemoteClipboardGateAction {
    data class Copy(val text: String) : RemoteClipboardGateAction
    data class Ask(val request: ClipboardRequest) : RemoteClipboardGateAction
    data object Ignore : RemoteClipboardGateAction
}

/**
 * Default-deny gate for OSC 52 clipboard writes. The first blocked request in a
 * session produces one prompt; dismissing it keeps the setting off without nagging.
 */
internal class RemoteClipboardGate(initialAllowed: Boolean = false) {
    @Volatile
    var allowed: Boolean = initialAllowed
        private set

    private var noticeShown = false
    private var nextId = 0L

    @Synchronized
    fun onRemoteCopy(text: String): RemoteClipboardGateAction {
        if (allowed) return RemoteClipboardGateAction.Copy(text)
        if (noticeShown) return RemoteClipboardGateAction.Ignore
        noticeShown = true
        return RemoteClipboardGateAction.Ask(ClipboardRequest(++nextId, text))
    }

    @Synchronized
    fun allow() {
        allowed = true
    }
}
