package com.goosessh.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.caverock.androidsvg.SVG
import java.io.ByteArrayOutputStream
import kotlin.math.max

data class BuiltInConnectionIcon(
    val id: String,
    val label: String,
    val icon: ImageVector,
)

data class UploadedConnectionIcon(
    val kind: String,
    val value: String,
)

object ConnectionIconCatalog {
    val builtIns: List<BuiltInConnectionIcon> = listOf(
        BuiltInConnectionIcon("terminal", "Terminal", Icons.Default.Terminal),
        BuiltInConnectionIcon("server", "Server", Icons.Default.Dns),
        BuiltInConnectionIcon("router", "Router", Icons.Default.Router),
        BuiltInConnectionIcon("network", "Network", Icons.Default.Lan),
        BuiltInConnectionIcon("wifi", "Wi-Fi", Icons.Default.Wifi),
        BuiltInConnectionIcon("storage", "Storage", Icons.Default.Storage),
        BuiltInConnectionIcon("computer", "Computer", Icons.Default.Computer),
        BuiltInConnectionIcon("laptop", "Laptop", Icons.Default.Laptop),
        BuiltInConnectionIcon("tv", "TV", Icons.Default.Tv),
        BuiltInConnectionIcon("phone", "Phone", Icons.Default.Smartphone),
        BuiltInConnectionIcon("memory", "Memory", Icons.Default.Memory),
        BuiltInConnectionIcon("board", "SBC / Board", Icons.Default.DeveloperBoard),
        BuiltInConnectionIcon("cloud", "Cloud", Icons.Default.Cloud),
        BuiltInConnectionIcon("security", "Security", Icons.Default.Security),
        BuiltInConnectionIcon("lock", "Lock", Icons.Default.Lock),
        BuiltInConnectionIcon("home", "Home", Icons.Default.Home),
        BuiltInConnectionIcon("business", "Office", Icons.Default.Business),
        BuiltInConnectionIcon("tools", "Tools", Icons.Default.Build),
        BuiltInConnectionIcon("printer", "Printer", Icons.Default.Print),
        BuiltInConnectionIcon("camera", "Camera", Icons.Default.CameraAlt),
        BuiltInConnectionIcon("cctv", "Camera / CCTV", Icons.Default.Videocam),
        BuiltInConnectionIcon("watch", "Watch", Icons.Default.Watch),
        BuiltInConnectionIcon("audio", "Headphones", Icons.Default.Headphones),
        BuiltInConnectionIcon("speaker", "Speaker", Icons.Default.Speaker),
        BuiltInConnectionIcon("code", "Code", Icons.Default.Code),
        BuiltInConnectionIcon("folder", "Folder", Icons.Default.Folder),
        BuiltInConnectionIcon("internet", "Internet", Icons.Default.Public),
        BuiltInConnectionIcon("ethernet", "Ethernet", Icons.Default.SettingsEthernet),
        BuiltInConnectionIcon("cell", "Cellular", Icons.Default.CellTower),
        BuiltInConnectionIcon("sensors", "Sensors", Icons.Default.Sensors),
    )

    fun builtIn(id: String): BuiltInConnectionIcon? = builtIns.firstOrNull { it.id == id }

    val colorChoices: List<Long?> = listOf(
        null,
        0xFFFFE24C,
        0xFF57AB5A,
        0xFF539BF5,
        0xFFB083F0,
        0xFFF0665A,
        0xFFFF8C42,
        0xFF39C5CF,
        0xFFF0D235,
        0xFFFFFFFF,
        0xFF9AA5B1,
    )

    fun readUploadedIcon(context: Context, uri: Uri): Result<UploadedConnectionIcon> = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                total += read
                if (total > 2 * 1024 * 1024) error("Image is too large (max 2 MB)")
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray()
        } ?: error("Could not open selected file")

        val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrDefault("")
        val looksSvg = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("<svg", ignoreCase = true)
        if (looksSvg) {
            if (bytes.size > 256 * 1024) error("SVG is too large (max 256 KB)")
            runCatching { SVG.getFromString(text) }.getOrElse { error("Could not parse SVG") }
            return@runCatching UploadedConnectionIcon(kind = "svg", value = text)
        }

        val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: error("Unsupported image format")
        val scale = minOf(1f, 128f / max(source.width, source.height).toFloat())
        val width = max(1, (source.width * scale).toInt())
        val height = max(1, (source.height * scale).toInt())
        val scaled = if (width == source.width && height == source.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, width, height, true)
        }
        val png = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, png)
        if (png.size() > 256 * 1024) error("Image is too complex (max 256 KB after resizing)")
        UploadedConnectionIcon(
            kind = "image",
            value = Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP),
        )
    }
}

private fun renderSvgBitmap(svgText: String, tintArgb: Long?, sizePx: Int): ImageBitmap? = runCatching {
    val svg = SVG.getFromString(svgText)
    svg.setDocumentWidth(sizePx.toFloat())
    svg.setDocumentHeight(sizePx.toFloat())
    val raw = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    svg.renderToCanvas(Canvas(raw))
    val output = if (tintArgb == null) {
        raw
    } else {
        val tinted = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tinted)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = PorterDuffColorFilter(tintArgb.toInt(), PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(raw, 0f, 0f, paint)
        tinted
    }
    output.asImageBitmap()
}.getOrNull()

@Composable
fun ConnectionIconBadge(
    iconKind: String,
    iconValue: String,
    iconColorArgb: Long?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    tinted: Boolean = false,
) {
    val primary = if (tinted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary
    val customTint = iconColorArgb?.let { Color(it.toInt()) }
    Box(
        modifier = modifier
            .size(size)
            .background(
                color = if (tinted) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                shape = RoundedCornerShape(14.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (iconKind) {
            "builtin" -> {
                val icon = ConnectionIconCatalog.builtIn(iconValue)?.icon ?: Icons.Default.Terminal
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = customTint ?: primary,
                    modifier = Modifier.size(size * 0.54f),
                )
            }
            "emoji" -> {
                Text(
                    text = iconValue.ifBlank { "?" },
                    fontSize = (size.value * 0.52f).sp,
                    maxLines = 1,
                )
            }
            "image" -> {
                val bitmap = remember(iconValue) {
                    runCatching {
                        val bytes = Base64.decode(iconValue, Base64.NO_WRAP)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }.getOrNull()
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(size * 0.62f)
                            .clip(RoundedCornerShape(6.dp)),
                    )
                } else {
                    Icon(Icons.Default.Terminal, contentDescription = null, tint = primary, modifier = Modifier.size(size * 0.54f))
                }
            }
            "svg" -> {
                val bitmap = remember(iconValue, iconColorArgb) {
                    renderSvgBitmap(iconValue, iconColorArgb, 192)
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(size * 0.62f),
                    )
                } else {
                    Icon(Icons.Default.Terminal, contentDescription = null, tint = primary, modifier = Modifier.size(size * 0.54f))
                }
            }
            else -> {
                Icon(
                    imageVector = Icons.Default.Terminal,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(size * 0.54f),
                )
            }
        }
    }
}
