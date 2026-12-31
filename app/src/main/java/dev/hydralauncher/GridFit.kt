package dev.hydralauncher

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** All sizes are in dp. */
data class GridFit(
    val columns: Int,
    val cellHeight: Float,
    val iconSize: Float,
    val showLabels: Boolean,
    val scrolls: Boolean,
    /** Cells are too small to hit reliably, so a tap should enlarge rather than launch. */
    val overview: Boolean = false,
) {
    /** The height [count] apps take up. */
    fun height(count: Int) = ceil(count / columns.toFloat()) * cellHeight

    /** Moves the rows of [count] apps apart to use up [height], as long as they still read as one group. */
    fun spread(count: Int, height: Float): GridFit =
        if (scrolls || count == 0) this
        else copy(cellHeight = (height * columns / count.roundUpTo(columns)).coerceIn(cellHeight, cellHeight * MAX_SPREAD))
}

private fun Int.roundUpTo(step: Int) = (this + step - 1) / step * step

private const val MAX_SPREAD = 1.3f

private const val MAX_ICON = 56f
private const val MIN_LABELLED_WIDTH = 68f
private const val MAX_LABELLED_WIDTH = 85f
private const val LABELLED_PADDING = 18f
private const val MAX_COMPACT_CELL = 64f
private const val MIN_COMPACT_CELL = 36f
private const val MIN_OVERVIEW_CELL = 24f
private const val SCROLLING_CELL = 48f

/**
 * Picks the largest icons that still show every app without scrolling: first with labels,
 * then icons only, then (if [allowOverview]) icons too small to touch but still recognisable.
 * Scrolling is the last resort.
 */
fun fitGrid(
    count: Int,
    width: Float,
    height: Float,
    labelHeight: Float,
    allowOverview: Boolean = false,
): GridFit {
    fun rows(columns: Int) = ceil(count / columns.toFloat())
    fun columnsFor(cell: Float) = floor(width / cell).toInt().coerceAtLeast(1)

    for (columns in columnsFor(MAX_LABELLED_WIDTH)..columnsFor(MIN_LABELLED_WIDTH)) {
        val icon = min(MAX_ICON, width / columns * 0.62f)
        val cellHeight = icon + labelHeight + LABELLED_PADDING
        if (rows(columns) * cellHeight <= height) return GridFit(columns, cellHeight, icon, true, false)
    }
    for (columns in columnsFor(MAX_COMPACT_CELL)..columnsFor(MIN_COMPACT_CELL)) {
        val cell = width / columns
        val icon = cell * 0.78f
        val available = height / rows(columns)
        if (available >= max(MIN_COMPACT_CELL, icon * 1.12f)) {
            return GridFit(columns, min(available, cell * 1.25f), icon, false, false)
        }
    }
    if (allowOverview) {
        for (columns in columnsFor(MIN_COMPACT_CELL)..columnsFor(MIN_OVERVIEW_CELL)) {
            val cell = width / columns
            val available = height / rows(columns)
            if (available >= max(MIN_OVERVIEW_CELL, cell * 0.9f)) {
                return GridFit(columns, min(available, cell * 1.25f), cell * 0.82f, false, false, overview = true)
            }
        }
    }
    val columns = columnsFor(SCROLLING_CELL)
    val cell = width / columns
    return GridFit(columns, cell, cell * 0.78f, false, true)
}

const val PIN_COLUMNS = 5
const val PIN_ROW = 80f
const val COMPACT_PIN_ROW = 52f
const val HOME_GAP = 8f

/** Space the pinned apps and widgets take above the app field, in dp. */
data class TopFit(val pinLabels: Boolean, val widgetHeight: Float) {
    val pinRow get() = if (pinLabels) PIN_ROW else COMPACT_PIN_ROW

    fun height(pinned: Int, hasWidgets: Boolean) =
        (if (pinned > 0) ceil(pinned / PIN_COLUMNS.toFloat()) * pinRow + HOME_GAP else 0f) +
            (if (hasWidgets) widgetHeight + HOME_GAP else 0f)
}

/**
 * Gives up as little as possible for everything to share one screen. [fits] says whether the
 * remaining content works in a given height, with or without an overview-sized app field.
 * Pin names go first; the widget height is the user's choice, so it only shrinks when
 * even an overview would not fit.
 */
fun fitTop(
    available: Float,
    pinned: Int,
    widgetHeight: Float?,
    minWidgetHeight: Float,
    fits: (height: Float, allowOverview: Boolean) -> Boolean,
): TopFit {
    fun rest(top: TopFit) = available - top.height(pinned, widgetHeight != null)

    val chosen = widgetHeight ?: 0f
    val shortest = min(chosen, minWidgetHeight)
    val untouched = listOf(TopFit(true, chosen), TopFit(false, chosen))
    untouched.firstOrNull { fits(rest(it), false) }?.let { return it }
    untouched.firstOrNull { fits(rest(it), true) }?.let { return it }
    var height = chosen
    while (height > shortest) {
        height = max(shortest, height - HOME_GAP)
        TopFit(false, height).let { if (fits(rest(it), true)) return it }
    }
    return TopFit(false, shortest)
}