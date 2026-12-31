package dev.hydralauncher

import android.graphics.Rect
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.ceil

private val LABEL_SIZE = 11.sp
internal val LABEL_LINE = 16.sp
private val MIN_MARKER = 18.dp
private val MIN_DOT_SLOT = 8.dp
internal val RAIL_WIDTH = 28.dp
internal val RAIL_SLOT = 24.dp
private val MIN_LETTER_SLOT = 12.dp

/** Where something was last drawn. Not observable: it is only read when an app opens. */
private class Spot {
    var coordinates: LayoutCoordinates? = null

    fun place(): Rect? = coordinates?.takeIf { it.isAttached }?.boundsInWindow()?.takeUnless { it.isEmpty }?.roundToIntRect()
        ?.let { Rect(it.left, it.top, it.right, it.bottom) }
}

@Composable
fun AppCell(
    app: AppEntry,
    iconSize: Dp,
    showLabel: Boolean,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
    @StringRes clickLabel: Int = R.string.open,
    initial: String? = null,
    first: Boolean = false,
    fresh: Boolean = false,
    lifted: Boolean = false,
) {
    val press = remember { MutableInteractionSource() }
    val icon = remember { Spot() }
    val palette = LocalPalette.current
    val notified by remember(app) {
        derivedStateOf { app.shortcut == null && (app.component.packageName to app.user) in NotificationDots.apps }
    }
    val states = listOfNotNull(
        if (fresh) stringResource(R.string.new_app) else null,
        if (notified) stringResource(R.string.has_notification) else null,
    )
    val firstMark = Modifier.background(palette.soft.copy(alpha = 0.6f)).brackets(palette.text, 12.dp, 2.dp)
    Column(
        modifier
            .then(if (first) firstMark else Modifier)
            // A dragged app floats over its neighbours, where the pressed tint would cover them.
            .then(if (lifted) Modifier else Modifier.interactive(press))
            .combinedClickable(
                interactionSource = press,
                indication = null,
                role = Role.Button,
                onClickLabel = stringResource(clickLabel),
                onLongClickLabel = stringResource(R.string.app_options),
                onLongClick = { onMenu(app) },
                onClick = { onLaunch(app, icon.place()) },
            )
            .semantics {
                if (!showLabel) contentDescription = app.label
                if (states.isNotEmpty()) stateDescription = states.joinToString()
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(iconSize).onPlaced { icon.coordinates = it }) {
            if (app.icon == null) {
                Spacer(Modifier.fillMaxSize().background(palette.soft, BarShape))
            } else {
                AppImage(app.icon, Modifier.fillMaxSize())
            }
            if (notified) {
                Spacer(
                    Modifier.align(Alignment.TopEnd).size((iconSize * 0.34f).coerceIn(9.dp, 16.dp))
                        .background(palette.accent, DiamondShape).border(1.5.dp, palette.onAccent, DiamondShape),
                )
            }
            if (fresh) {
                Label(
                    "NEW",
                    Modifier.align(Alignment.BottomCenter).wrapContentSize(unbounded = true)
                        .background(palette.accent, TagShape).border(1.dp, palette.onAccent, TagShape)
                        .padding(horizontal = 4.dp).clearAndSetSemantics { },
                    size = with(LocalDensity.current) { (iconSize * 0.22f).coerceIn(7.dp, 11.dp).toSp() },
                    color = palette.onAccent,
                    weight = FontWeight.Bold,
                    font = TechFont,
                )
            }
            if (initial != null) {
                Label(
                    initial,
                    Modifier.align(Alignment.TopStart).offset((-4).dp, (-3).dp)
                        .background(palette.text, TagShape).padding(horizontal = 2.5.dp)
                        .clearAndSetSemantics { },
                    size = with(LocalDensity.current) { (iconSize * 0.3f).coerceIn(7.dp, 9.dp).toSp() },
                    color = palette.page,
                    weight = FontWeight.Bold,
                    font = TechFont,
                )
            }
        }
        if (showLabel) {
            Label(
                app.label,
                // Japanese glyphs come from a taller font, which would lift the icon above its neighbours.
                Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 4.dp)
                    .height(with(LocalDensity.current) { LABEL_LINE.toDp() }).wrapContentHeight(unbounded = true),
                size = LABEL_SIZE,
                align = TextAlign.Center,
            )
        }
    }
}

/**
 * Shows [apps] at the largest size that fits the space, gathered at the bottom within thumb reach.
 * [markFirst] points out the app the keyboard's search key opens.
 * [watermark] names the section on show, in large letters behind the apps.
 * With [allowOverview], a crowded field shrinks instead of scrolling and taps go to [onEnlarge].
 */
@Composable
fun AppField(
    apps: List<AppEntry>,
    fresh: Set<String>,
    filter: String,
    allowOverview: Boolean,
    markFirst: Boolean,
    watermark: String?,
    onEnlarge: (AppEntry) -> Unit,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier, contentAlignment = Alignment.BottomStart) {
    val density = LocalDensity.current
    val labelHeight = with(density) { LABEL_LINE.toDp() }
    val fit = remember(apps.size, maxWidth, maxHeight, labelHeight, allowOverview) {
        val natural = fitGrid(apps.size, maxWidth.value, maxHeight.value, labelHeight.value, allowOverview)
        // The index can be taller than the apps; spreading them avoids a hole under the title.
        if (allowOverview && natural.showLabels) natural.spread(apps.size, maxHeight.value) else natural
    }
    if (watermark != null) {
        val size = with(density) { min(maxHeight * 0.6f, 220.dp).toSp() }
        Label(
            watermark,
            Modifier.align(Alignment.TopStart).clearAndSetSemantics { },
            size = size,
            color = LocalPalette.current.text.copy(alpha = 0.07f),
            weight = FontWeight.Bold,
            font = TechFont,
        )
    }
    val scroll = remember(filter) { ScrollState(0) }
    CellGrid(fit, if (fit.scrolls) Modifier.verticalScroll(scroll) else Modifier) {
        apps.forEachIndexed { index, app ->
            key(app.key) {
                AppCell(
                    app = app,
                    iconSize = fit.iconSize.dp,
                    showLabel = fit.showLabels,
                    onLaunch = if (fit.overview) { tapped, _ -> onEnlarge(tapped) } else onLaunch,
                    onMenu = onMenu,
                    // Without names, the initials show where each part of the alphabet begins.
                    initial = app.section.takeIf { filter.isEmpty() && !fit.showLabels && apps.getOrNull(index - 1)?.section != it },
                    first = markFirst && index == 0,
                    fresh = app.key in fresh,
                    clickLabel = if (fit.overview) R.string.enlarge else R.string.open,
                )
            }
        }
    }
}

/**
 * Nearly always shows everything, so there is nothing for a lazy grid to save. Here one place decides the size of
 * every cell; a lazy grid could leave a cell at an earlier size when the field changed several times in a row.
 */
@Composable
private fun CellGrid(fit: GridFit, modifier: Modifier, cells: @Composable () -> Unit) =
    Layout(cells, modifier.fillMaxWidth()) { measurables, constraints ->
        val width = constraints.maxWidth
        fun left(column: Int) = width * column / fit.columns
        // Rounding up would push the last row out of a grid that can't scroll.
        val height = fit.cellHeight.dp.toPx().toInt()
        val placeables = measurables.mapIndexed { index, cell ->
            val column = index % fit.columns
            cell.measure(Constraints.fixed(left(column + 1) - left(column), height))
        }
        val rows = (placeables.size + fit.columns - 1) / fit.columns
        layout(width, rows * height) {
            placeables.forEachIndexed { index, cell -> cell.placeRelative(left(index % fit.columns), index / fit.columns * height) }
        }
    }

/** Slide or tap to narrow the field to one section; tapping the active section clears it. */
@Composable
fun IndexRail(sections: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    val palette = LocalPalette.current
    val haptics = LocalHapticFeedback.current
    val currentSelection by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    BoxWithConstraints(Modifier.width(RAIL_WIDTH).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
        if (sections.isEmpty()) return@BoxWithConstraints
        // Whole pixels: rounding up would squeeze the last letter.
        val slot = with(LocalDensity.current) { (maxHeight / sections.size).coerceAtMost(RAIL_SLOT).toPx().toInt().toDp() }
        // Where letters would be too small to read, only every nth is written and dots stand in for the rest.
        val step = ceil(MIN_LETTER_SLOT / slot).toInt().coerceAtLeast(1)
        val textSize = with(LocalDensity.current) { (slot * step * 0.7f).coerceAtMost(12.dp).toSp() }
        val activeSize = with(LocalDensity.current) { 12.dp.toSp() }
        Column(
            Modifier.drawBehind {
                // A ruler along the index, with a notch for every section.
                val notch = size.height / sections.size
                repeat(sections.size) { index ->
                    drawRect(palette.line, Offset(0f, (index + 0.5f) * notch), Size(4.dp.toPx(), 1.dp.toPx()))
                }
                drawRect(palette.line, Offset.Zero, Size(1.dp.toPx(), size.height))
            }.pointerInput(sections) {
                fun sectionAt(y: Float) =
                    sections[(y / size.height * sections.size).toInt().coerceIn(sections.indices)]

                fun choose(section: String) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    select(section)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val before = currentSelection
                    val first = sectionAt(down.position.y)
                    var last = first
                    var moved = false
                    choose(first)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        val next = sectionAt(change.position.y)
                        if (next != last) {
                            last = next
                            moved = true
                            choose(next)
                        }
                    }
                    if (!moved && before == first) select(null)
                }
            },
        ) {
            sections.forEachIndexed { index, name ->
                val active = name == selected
                Box(
                    Modifier.fillMaxWidth().height(slot).zIndex(if (active) 1f else 0f)
                        .clearAndSetSemantics {
                            contentDescription = name
                            role = Role.Button
                            this.selected = active
                            onClick { select(if (active) null else name); true }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Slots can be thinner than a letter, so the marker is allowed to cover its neighbours.
                    if (active) {
                        Spacer(
                            Modifier.fillMaxWidth().requiredHeight(slot.coerceAtLeast(MIN_MARKER))
                                .background(palette.accent, TagShape).border(1.dp, palette.onAccent, TagShape),
                        )
                    }
                    Label(
                        if (index % step == 0 || active) name else if (slot >= MIN_DOT_SLOT) "·" else "",
                        Modifier.wrapContentHeight(unbounded = true),
                        size = if (active) activeSize else textSize,
                        color = if (active) palette.onAccent else palette.muted,
                        weight = if (active) FontWeight.Bold else FontWeight.Medium,
                        font = TechFont,
                    )
                }
            }
        }
    }
}
