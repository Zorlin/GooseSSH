package com.goosessh.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goosessh.app.ssh.SessionStats
import com.goosessh.app.ssh.SessionStatus
import java.util.Locale
import kotlin.math.roundToInt

enum class StatsMetric(val title: String) {
    CPU("CPU usage"),
    RAM("RAM usage"),
    LATENCY("Latency"),
    LOAD("Load average"),
    UPTIME("Uptime"),
    NETWORK("Network throughput"),
}

private val StatGood = Color(0xFF5BC98A)
private val StatWarn = Color(0xFFF0B44C)
private val StatHot = Color(0xFFF0665A)
private val StatIdle = Color(0xFF8C9AA5)

private fun pressureColor(percent: Float?): Color = when {
    percent == null -> StatIdle
    percent < 55f -> StatGood
    percent < 80f -> StatWarn
    else -> StatHot
}

private fun latencyColor(ms: Float?): Color = when {
    ms == null -> StatIdle
    ms < 80f -> StatGood
    ms < 160f -> StatWarn
    else -> StatHot
}

private fun metricColor(metric: StatsMetric, stats: SessionStats): Color = when (metric) {
    StatsMetric.CPU -> pressureColor(stats.cpuPercent)
    StatsMetric.RAM -> pressureColor(stats.ramPercent)
    StatsMetric.LATENCY -> latencyColor(stats.latencyMs)
    StatsMetric.LOAD -> pressureColor(stats.load1?.let { (it / 4f * 100f).coerceIn(0f, 100f) })
    StatsMetric.UPTIME -> StatGood
    StatsMetric.NETWORK -> StatGood
}

private fun historyFor(metric: StatsMetric, stats: SessionStats): List<Float> = when (metric) {
    StatsMetric.CPU -> stats.cpuHistory
    StatsMetric.RAM -> stats.ramHistory
    StatsMetric.LATENCY -> stats.latencyHistory
    StatsMetric.LOAD -> stats.loadHistory
    StatsMetric.UPTIME -> emptyList()
    StatsMetric.NETWORK -> stats.netRxHistory.map { it.toFloat() }
}

internal fun formatRate(bytesPerSecond: Long): String {
    val value = bytesPerSecond.coerceAtLeast(0L)
    return when {
        value < 1024L -> "${value}B/s"
        value < 1024L * 1024L -> "${value / 1024L}k/s"
        value < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1fM/s", value / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.1fG/s", value / (1024.0 * 1024.0 * 1024.0))
    }
}

internal fun formatBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L)
    return when {
        value < 1024L -> "${value}B"
        value < 1024L * 1024L -> String.format(Locale.US, "%.1fKB", value / 1024.0)
        value < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1fMB", value / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.1fGB", value / (1024.0 * 1024.0 * 1024.0))
    }
}

internal fun formatUptime(seconds: Long): String {
    val total = seconds.coerceAtLeast(0L)
    val days = total / 86_400L
    val hours = (total % 86_400L) / 3_600L
    val minutes = (total % 3_600L) / 60L
    return when {
        days > 0L -> "${days}d ${hours}h"
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m"
        else -> "${total}s"
    }
}

private fun compactRate(bytesPerSecond: Long): String {
    val value = bytesPerSecond.coerceAtLeast(0L)
    return when {
        value < 1024L -> "${value}B"
        value < 1024L * 1024L -> "${value / 1024L}k"
        value < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1fM", value / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.1fG", value / (1024.0 * 1024.0 * 1024.0))
    }
}

private fun metricValueText(metric: StatsMetric, stats: SessionStats): String = when (metric) {
    StatsMetric.CPU -> stats.cpuPercent?.let { "${it.roundToInt()}% CPU" } ?: "– CPU"
    StatsMetric.RAM -> stats.ramPercent?.let { "${it.roundToInt()}% RAM" } ?: "– RAM"
    StatsMetric.LATENCY -> stats.latencyMs?.let { latency ->
        val ms = latency.roundToInt()
        if (ms < 1) "<1ms" else "${ms}ms"
    } ?: "– ms"

    StatsMetric.LOAD -> stats.load1?.let { String.format(Locale.US, "%.2f load", it) } ?: "– load"
    StatsMetric.UPTIME -> stats.uptimeSeconds?.let { "up ${formatUptime(it)}" } ?: "– up"
    StatsMetric.NETWORK -> if (stats.netRxBps != null || stats.netTxBps != null) {
        "↓${compactRate(stats.netRxBps ?: 0L)} ↑${compactRate(stats.netTxBps ?: 0L)}"
    } else {
        "– net"
    }
}

@Composable
fun ConnectionStatusDot(
    status: SessionStatus,
    stats: SessionStats,
    modifier: Modifier = Modifier,
) {
    val issue: Pair<Color, String>? = when (status) {
        is SessionStatus.Connected -> when {
            stats.connectivityFailures >= 2 -> StatHot to "Connection problems"
            stats.connectivityFailures == 1 -> StatWarn to "Connection unstable"
            stats.latencyMs != null && stats.latencyMs >= 400f -> StatHot to "High latency"
            stats.latencyMs != null && stats.latencyMs >= 160f -> StatWarn to "Slow connection"
            else -> null
        }
        is SessionStatus.Disconnected -> StatHot to "Disconnected"
        is SessionStatus.Failed -> StatHot to "Connection failed"
        is SessionStatus.Exited -> StatHot to "Session ended"
        SessionStatus.Connecting, SessionStatus.Authenticating -> StatWarn to "Connecting"
    }
    if (issue == null) return
    val (targetColor, label) = issue
    val animatedColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 350),
        label = "connectionStatusColor",
    )
    Box(
        modifier = modifier
            .size(24.dp)
            .semantics { contentDescription = "Connection status: $label" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(11.dp)
                .background(animatedColor, CircleShape),
        )
    }
}

@Composable
fun StatsRibbon(
    stats: SessionStats,
    showCpu: Boolean,
    showRam: Boolean,
    showLatency: Boolean,
    showLoad: Boolean,
    showUptime: Boolean,
    showNetwork: Boolean,
    foreground: Color,
    onMetricClick: (StatsMetric) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = remember(showCpu, showRam, showLatency, showLoad, showUptime, showNetwork) {
        buildList {
            if (showCpu) add(StatsMetric.CPU)
            if (showRam) add(StatsMetric.RAM)
            if (showLatency) add(StatsMetric.LATENCY)
            if (showLoad) add(StatsMetric.LOAD)
            if (showUptime) add(StatsMetric.UPTIME)
            if (showNetwork) add(StatsMetric.NETWORK)
        }
    }
    if (metrics.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        metrics.forEach { metric ->
            MetricApplet(
                metric = metric,
                valueText = metricValueText(metric, stats),
                history = historyFor(metric, stats),
                color = metricColor(metric, stats),
                foreground = foreground,
                onClick = { onMetricClick(metric) },
            )
        }
    }
}

@Composable
private fun MetricApplet(
    metric: StatsMetric,
    valueText: String,
    history: List<Float>,
    color: Color,
    foreground: Color,
    onClick: () -> Unit,
) {
    val animatedColor by animateColorAsState(
        targetValue = color,
        animationSpec = tween(durationMillis = 450),
        label = "statColor",
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "$valueText, tap to expand history" }
            .padding(horizontal = 2.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Sparkline(
            values = history,
            color = animatedColor,
            lineWidth = 1.2.dp,
            modifier = Modifier
                .width(18.dp)
                .height(10.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = foreground.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
fun MetricHistoryPanel(
    metric: StatsMetric,
    stats: SessionStats,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = metricColor(metric, stats)
    val history = historyFor(metric, stats)
    val surface = MaterialTheme.colorScheme.surface
    val onSurface = MaterialTheme.colorScheme.onSurface
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = surface,
        contentColor = onSurface,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = metric.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (history.isEmpty()) "Waiting for samples…" else "Recent history · ${history.size} sample(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = metricValueText(metric, stats),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close history",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            if (metric == StatsMetric.NETWORK) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NetworkHistoryColumn(
                        label = "Download",
                        value = formatRate(stats.netRxBps ?: 0L),
                        history = stats.netRxHistory.map { it.toFloat() },
                        color = StatGood,
                        modifier = Modifier.weight(1f),
                    )
                    NetworkHistoryColumn(
                        label = "Upload",
                        value = formatRate(stats.netTxBps ?: 0L),
                        history = stats.netTxHistory.map { it.toFloat() },
                        color = StatWarn,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Sparkline(
                    values = history,
                    color = color,
                    lineWidth = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = summaryLine(metric, stats, history),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NetworkHistoryColumn(
    label: String,
    value: String,
    history: List<Float>,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = color,
            )
        }
        Spacer(Modifier.height(4.dp))
        Sparkline(
            values = history,
            color = color,
            lineWidth = 1.8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp),
        )
    }
}

private fun summaryLine(metric: StatsMetric, stats: SessionStats, history: List<Float>): String = when (metric) {
    StatsMetric.CPU -> rangeSummary(history, "%", fallback = "CPU samples appear once two /proc/stat reads are available.")
    StatsMetric.RAM -> buildString {
        val used = stats.ramUsedBytes
        val total = stats.ramTotalBytes
        if (used != null && total != null && total > 0L) {
            append("Used ${formatBytes(used)} of ${formatBytes(total)}")
            if (history.isNotEmpty()) append(" · ")
        }
        append(rangeSummary(history, "%", fallback = ""))
    }.ifBlank { "Waiting for /proc/meminfo." }

    StatsMetric.LATENCY -> rangeSummary(history, "ms", fallback = "Timing SSH round trips.")
    StatsMetric.LOAD -> {
        val one = stats.load1
        val five = stats.load5
        val fifteen = stats.load15
        if (one != null || five != null || fifteen != null) {
            "1m ${fmtLoad(one)} · 5m ${fmtLoad(five)} · 15m ${fmtLoad(fifteen)}"
        } else {
            "Waiting for /proc/loadavg."
        }
    }
    StatsMetric.UPTIME -> stats.uptimeSeconds?.let {
        "Remote uptime ${formatUptime(it)} (${it}s)"
    } ?: "Waiting for /proc/uptime."

    StatsMetric.NETWORK -> "Down ${formatRate(stats.netRxBps ?: 0L)} · Up ${formatRate(stats.netTxBps ?: 0L)} across non-loopback interfaces."
}

private fun fmtLoad(value: Float?): String = value?.let { String.format(Locale.US, "%.2f", it) } ?: "–"

private fun rangeSummary(history: List<Float>, unit: String, fallback: String): String {
    if (history.isEmpty()) return fallback
    val min = history.minOrNull() ?: return fallback
    val max = history.maxOrNull() ?: return fallback
    val avg = history.average().toFloat()
    fun fmt(value: Float): String = if (unit == "%") {
        "${value.roundToInt()}%"
    } else {
        if (value < 1f) "<1$unit" else "${value.roundToInt()}$unit"
    }
    return "min ${fmt(min)} · avg ${fmt(avg)} · max ${fmt(max)}"
}

@Composable
private fun Sparkline(
    values: List<Float>,
    color: Color,
    modifier: Modifier = Modifier,
    lineWidth: Dp = 1.2.dp,
) {
    Canvas(modifier = modifier) {
        val strokePx = lineWidth.toPx().coerceAtLeast(1f)
        if (values.isEmpty()) {
            drawLine(
                color = color.copy(alpha = 0.35f),
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = strokePx,
            )
            return@Canvas
        }
        if (values.size == 1) {
            drawCircle(color = color, radius = strokePx * 1.1f, center = Offset(size.width - strokePx, size.height / 2f))
            return@Canvas
        }
        val minValue = values.minOrNull() ?: 0f
        val maxValue = values.maxOrNull() ?: 0f
        val range = (maxValue - minValue).let { if (it > 0.0001f) it else 1f }
        val usableHeight = (size.height - strokePx).coerceAtLeast(1f)
        val steps = values.size - 1
        val path = Path()
        var lastPoint = Offset.Zero
        values.forEachIndexed { index, value ->
            val x = size.width * index / steps
            val normalized = ((value - minValue) / range).coerceIn(0f, 1f)
            val y = size.height - strokePx / 2f - normalized * usableHeight
            lastPoint = Offset(x, y)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(
                width = strokePx,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
        drawCircle(color = color, radius = strokePx * 0.9f, center = lastPoint)
    }
}
