package com.goosessh.app.ssh

/**
 * Live "Stats for nerds" sample plus short rolling histories for the terminal ribbon.
 * Values are null until the first successful poll (or when the host doesn't expose /proc).
 */
data class SessionStats(
    val cpuPercent: Float? = null,
    val cpuHistory: List<Float> = emptyList(),
    val ramPercent: Float? = null,
    val ramUsedBytes: Long? = null,
    val ramTotalBytes: Long? = null,
    val ramHistory: List<Float> = emptyList(),
    val latencyMs: Float? = null,
    val latencyHistory: List<Float> = emptyList(),
    val load1: Float? = null,
    val load5: Float? = null,
    val load15: Float? = null,
    val loadHistory: List<Float> = emptyList(),
    val uptimeSeconds: Long? = null,
    val netRxBps: Long? = null,
    val netTxBps: Long? = null,
    val netRxHistory: List<Long> = emptyList(),
    val netTxHistory: List<Long> = emptyList(),
    val connectivityFailures: Int = 0,
)
