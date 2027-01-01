package dev.hydralauncher

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** The height of a line in a list that can scroll. */
const val LIST_ROW = 52f
const val HOME_GAP = 8f

private const val MAX_ROW = 60f

/** Any lower, and a thumb would hit the line above or below. */
private const val MIN_ROW = 44f
private const val MIN_COLUMN = 136f

/** From this width on, one column would leave half the screen empty. */
private const val WIDE = 560f
private const val MANY_PINS = 4

/** How the pinned apps and widgets share the home screen. All sizes are in dp. */
data class HomeFit(val columns: Int, val rowHeight: Float, val widgetHeight: Float, val scrolls: Boolean = false) {
    fun height(pinned: Int) = ceil(pinned / columns.toFloat()) * rowHeight
}

/**
 * Gives up as little as possible for the home screen to fit without scrolling: lines move closer together first,
 * then there are two columns of them. The widget height is the user's choice, so it only shrinks after that,
 * and scrolling is the last resort.
 */
fun fitHome(available: Float, width: Float, pinned: Int, widgetHeight: Float?, minWidgetHeight: Float): HomeFit {
    val columns = (if (width >= WIDE && pinned > MANY_PINS) 2 else 1)..(if (width / 2 >= MIN_COLUMN) 2 else 1)

    fun fit(widget: Float): HomeFit? {
        val rest = available - if (widgetHeight != null) widget + HOME_GAP else 0f
        if (pinned == 0) return if (rest >= 0f) HomeFit(1, MAX_ROW, widget) else null
        return columns.firstNotNullOfOrNull { count ->
            val row = rest / ceil(pinned / count.toFloat())
            if (row >= MIN_ROW) HomeFit(count, min(row, MAX_ROW), widget) else null
        }
    }

    val chosen = widgetHeight ?: 0f
    val shortest = min(chosen, minWidgetHeight)
    var height = chosen
    while (true) {
        fit(height)?.let { return it }
        if (height <= shortest) return HomeFit(columns.last, MIN_ROW, shortest, scrolls = true)
        height = max(shortest, height - HOME_GAP)
    }
}

/**
 * How far from the top a section of [height] starts so that its first app is next to a finger at [finger],
 * without running off a list that is [viewport] tall. Any unit, as long as it is the same one.
 */
fun besideFinger(finger: Float, heading: Float, row: Float, height: Float, viewport: Float): Float =
    (finger - heading - row / 2).coerceAtMost(viewport - height).coerceAtLeast(0f)
