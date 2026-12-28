package com.goosessh.app.shortcuts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Base64
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.drawable.IconCompat
import com.caverock.androidsvg.SVG
import com.goosessh.app.R
import com.goosessh.app.data.ConnectionProfile
import com.goosessh.app.ui.components.ConnectionIconCatalog
import com.goosessh.app.ui.theme.BrandInk
import com.goosessh.app.ui.theme.BrandYellow
import kotlin.math.min

/**
 * Renders a connection's chosen icon into a launcher shortcut tile so pinned
 * home-screen shortcuts match the host's current icon in the app.
 */
object ShortcutIcons {
    private const val ICON_SIZE_PX = 192
    private const val ICON_PADDING_FRACTION = 0.20f
    private val tileBackground = BrandInk.toArgb()
    private val defaultAccent = BrandYellow.toArgb()

    fun forConnection(context: Context, connection: ConnectionProfile): IconCompat {
        val bitmap = runCatching { render(connection) }.getOrNull()
        return if (bitmap != null) {
            IconCompat.createWithBitmap(bitmap)
        } else {
            IconCompat.createWithResource(context, R.drawable.ic_shortcut)
        }
    }

    internal fun render(connection: ConnectionProfile): Bitmap? {
        val customTint = connection.iconColorArgb?.toInt()
        val fallback = { renderVector(Icons.Default.Terminal, customTint ?: defaultAccent) }
        return when (connection.iconKind) {
            "builtin" -> {
                val vector = ConnectionIconCatalog.builtIn(connection.iconValue)?.icon
                if (vector != null) renderVector(vector, customTint ?: defaultAccent) else fallback()
            }
            "emoji" -> renderEmoji(connection.iconValue)
            "image" -> renderImage(connection.iconValue)
            "svg" -> renderSvg(connection.iconValue, customTint)
            else -> fallback()
        }
    }

    private fun renderVector(
        vector: ImageVector,
        tintArgb: Int,
        paddingFraction: Float = ICON_PADDING_FRACTION,
    ): Bitmap? = runCatching {
        val image = ImageBitmap(ICON_SIZE_PX, ICON_SIZE_PX)
        val canvas = ComposeCanvas(image)
        val density = Density(1f)
        val iconSize = ICON_SIZE_PX * (1f - paddingFraction * 2f)
        val offset = ICON_SIZE_PX * paddingFraction
        val scale = iconSize / maxOf(vector.viewportWidth, vector.viewportHeight).coerceAtLeast(1f)
        val offsetX = offset + (iconSize - vector.viewportWidth * scale) / 2f
        val offsetY = offset + (iconSize - vector.viewportHeight * scale) / 2f
        val tint = Color(tintArgb)
        CanvasDrawScope().draw(
            density = density,
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = Size(ICON_SIZE_PX.toFloat(), ICON_SIZE_PX.toFloat()),
        ) {
            drawRect(color = Color(tileBackground))
            withTransform({
                translate(left = offsetX, top = offsetY)
                scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
            }) {
                drawVectorGroup(vector.root, tint)
            }
        }
        image.asAndroidBitmap()
    }.getOrNull()

    private fun DrawScope.drawVectorGroup(group: VectorGroup, tint: Color) {
        val clipPath = if (group.clipPathData.isNotEmpty()) {
            PathParser().addPathNodes(group.clipPathData).toPath()
        } else {
            null
        }
        withTransform({
            translate(left = group.translationX, top = group.translationY)
            if (group.rotation != 0f) {
                rotate(degrees = group.rotation, pivot = Offset(group.pivotX, group.pivotY))
            }
            if (group.scaleX != 1f || group.scaleY != 1f) {
                scale(
                    scaleX = group.scaleX,
                    scaleY = group.scaleY,
                    pivot = Offset(group.pivotX, group.pivotY),
                )
            }
            if (clipPath != null) clipPath(clipPath)
        }) {
            group.forEach { child -> drawVectorNode(child, tint) }
        }
    }

    private fun DrawScope.drawVectorNode(node: VectorNode, tint: Color) {
        when (node) {
            is VectorGroup -> drawVectorGroup(node, tint)
            is VectorPath -> drawVectorPath(node, tint)
        }
    }

    private fun DrawScope.drawVectorPath(vectorPath: VectorPath, tint: Color) {
        val path: Path = PathParser().addPathNodes(vectorPath.pathData).toPath()
        if (vectorPath.fill != null || vectorPath.stroke == null) {
            drawPath(
                path = path,
                color = tint.copy(alpha = tint.alpha * vectorPath.fillAlpha),
                style = Fill,
            )
        }
        if (vectorPath.stroke != null) {
            drawPath(
                path = path,
                color = tint.copy(alpha = tint.alpha * vectorPath.strokeAlpha),
                style = Stroke(
                    width = vectorPath.strokeLineWidth,
                    miter = vectorPath.strokeLineMiter,
                    cap = vectorPath.strokeLineCap,
                    join = vectorPath.strokeLineJoin,
                ),
            )
        }
    }

    private fun renderEmoji(value: String): Bitmap? = runCatching {
        val emoji = value.ifBlank { "?" }
        val tile = newTile()
        val canvas = AndroidCanvas(tile)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = defaultAccent
            textAlign = Paint.Align.CENTER
            textSize = ICON_SIZE_PX * 0.56f
            typeface = Typeface.DEFAULT
        }
        val metrics = paint.fontMetrics
        val baseline = ICON_SIZE_PX / 2f - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(emoji, ICON_SIZE_PX / 2f, baseline, paint)
        tile
    }.getOrNull()

    private fun renderImage(base64: String): Bitmap? {
        val source = runCatching {
            val bytes = Base64.decode(base64, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull() ?: return null
        val tile = newTile()
        val canvas = AndroidCanvas(tile)
        val available = ICON_SIZE_PX * (1f - ICON_PADDING_FRACTION * 2f)
        val scale = min(available / source.width, available / source.height)
        val width = source.width * scale
        val height = source.height * scale
        val left = (ICON_SIZE_PX - width) / 2f
        val top = (ICON_SIZE_PX - height) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, null, RectF(left, top, left + width, top + height), paint)
        return tile
    }

    private fun renderSvg(svgText: String, tintArgb: Int?): Bitmap? = runCatching {
        val tile = newTile()
        val canvas = AndroidCanvas(tile)
        val iconSize = (ICON_SIZE_PX * (1f - ICON_PADDING_FRACTION * 2f)).toInt()
        val svg = SVG.getFromString(svgText).apply {
            setDocumentWidth(iconSize.toFloat())
            setDocumentHeight(iconSize.toFloat())
        }
        val rendered = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888)
        svg.renderToCanvas(AndroidCanvas(rendered))
        val offset = (ICON_SIZE_PX - iconSize) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            if (tintArgb != null) {
                colorFilter = PorterDuffColorFilter(tintArgb, PorterDuff.Mode.SRC_IN)
            }
        }
        canvas.drawBitmap(rendered, offset, offset, paint)
        tile
    }.getOrNull()

    private fun newTile(): Bitmap =
        Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888).also { tile ->
            AndroidCanvas(tile).drawColor(tileBackground)
        }
}
