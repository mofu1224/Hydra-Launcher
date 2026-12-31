package dev.hydralauncher

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CELL = 8f
private const val LEVELS = 9
private const val INK = 0.09f

/** A line from ([x1], [y1]) to ([x2], [y2]), in grid cells. */
data class Segment(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

/** Smooth made-up ground, always the same, roughly between -1 and 1. */
fun groundHeight(x: Float, y: Float): Float {
    val bend = 1.4f * sin(y * 0.031f + 0.7f)
    return 0.5f * sin(x * 0.075f + bend) * cos(y * 0.052f - 0.4f) +
        0.3f * sin(x * 0.041f - y * 0.067f + 2.1f) +
        0.2f * cos(x * 0.13f + y * 0.09f + bend)
}

/** Where a [columns] by [rows] grid of [height] crosses [level] (marching squares). */
fun contour(columns: Int, rows: Int, level: Float, height: (x: Int, y: Int) -> Float): List<Segment> = buildList {
    for (y in 0 until rows) for (x in 0 until columns) {
        val corners = floatArrayOf(height(x, y), height(x + 1, y), height(x + 1, y + 1), height(x, y + 1))
        val crossings = ArrayList<Offset>(4)
        for (side in 0 until 4) {
            val a = corners[side]
            val b = corners[(side + 1) % 4]
            if ((a < level) == (b < level)) continue
            val t = (level - a) / (b - a)
            crossings += when (side) {
                0 -> Offset(x + t, y.toFloat())
                1 -> Offset(x + 1f, y + t)
                2 -> Offset(x + 1 - t, y + 1f)
                else -> Offset(x.toFloat(), y + 1 - t)
            }
        }
        crossings.chunked(2) { (from, to) -> add(Segment(from.x, from.y, to.x, to.y)) }
    }
}

/** Only opacity, so one picture serves both themes. */
private fun drawTerrain(width: Int, height: Int, density: Float): ImageBitmap {
    val cell = CELL * density
    val columns = (width / cell).toInt() + 1
    val rows = (height / cell).toInt() + 1
    val ground = FloatArray((columns + 1) * (rows + 1)) { groundHeight((it % (columns + 1)).toFloat(), (it / (columns + 1)).toFloat()) }
    val image = ImageBitmap(width, height, ImageBitmapConfig.Alpha8)
    val canvas = Canvas(image)
    val paint = Paint().apply {
        color = Color.Black
        style = PaintingStyle.Stroke
    }
    for (index in 0 until LEVELS) {
        val path = Path()
        contour(columns, rows, -0.8f + 1.6f * index / (LEVELS - 1)) { x, y -> ground[y * (columns + 1) + x] }.forEach {
            path.moveTo(it.x1 * cell, it.y1 * cell)
            path.lineTo(it.x2 * cell, it.y2 * cell)
        }
        // Maps draw some of the lines heavier.
        paint.strokeWidth = (if (index % 4 == 0) 1.6f else 0.8f) * density
        canvas.drawPath(path, paint)
    }
    return image
}

/** Faint contour lines behind the whole screen. They are drawn once per size, off the main thread. */
@Composable
fun Terrain(modifier: Modifier = Modifier) = BoxWithConstraints(modifier) {
    val density = LocalDensity.current.density
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val image by produceState<ImageBitmap?>(null, width, height, density) {
        if (width > 0 && height > 0) value = withContext(Dispatchers.Default) { drawTerrain(width, height, density) }
    }
    val ink = LocalPalette.current.text
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            image?.let { drawImage(it, alpha = INK, colorFilter = ColorFilter.tint(ink)) }
        },
    )
}
