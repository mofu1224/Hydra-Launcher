package dev.hydralauncher

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp

val RAIL_WIDTH = 44.dp
private val SLOT = 24.dp
private val MIN_LETTER_SLOT = 12.dp
private val MIN_DOT_SLOT = 8.dp
private val MARKER = 20.dp

/** How far the letters under the finger move out from behind it, and over what distance that fades. */
private val BULGE = 56.dp
private val BULGE_REACH = 52.dp
private const val BULGE_SCALE = 0.9f

/** Larger letters need more room, so they also make way up and down. */
private val BULGE_SPREAD = 30.dp

/**
 * The initials along the edge of the screen. Sliding or tapping picks one through [onSelect], with the height of the
 * finger in this rail; null stands for the pinned apps, which have the first place. Tapping the [selected] one again
 * also goes back to those. [onScreen] says which of [sections] can be seen right now.
 */
@Composable
fun IndexRail(
    sections: List<String>,
    selected: String?,
    home: Boolean,
    onScreen: () -> IntRange?,
    onSelect: (section: String?, finger: Float) -> Unit,
    onSliding: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val haptics = LocalHapticFeedback.current
    val currentSelection by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val slide by rememberUpdatedState(onSliding)
    val outward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    var touching by remember { mutableStateOf(false) }
    var touch by remember { mutableFloatStateOf(0f) }
    val bulge by animateFloatAsState(if (touching) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "bulge")
    BoxWithConstraints(modifier.width(RAIL_WIDTH).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
        if (sections.isEmpty()) return@BoxWithConstraints
        val places = listOf<String?>(null) + sections
        val full = constraints.maxHeight
        val density = LocalDensity.current
        // Whole pixels: rounding up would squeeze the last letter.
        val slotPixels = with(density) { minOf(full / places.size, SLOT.roundToPx()) }
        val slot = with(density) { slotPixels.toDp() }
        // Where letters would be too small to read, only every nth is written and dots stand in for the rest.
        val step = ceil(MIN_LETTER_SLOT / slot).toInt().coerceAtLeast(1)
        val textSize = with(density) { (slot * step * 0.7f).coerceAtMost(12.dp).toSp() }
        val activeSize = with(density) { 12.dp.toSp() }
        val active = if (home) null else selected
        val under by remember(slotPixels) { derivedStateOf { if (touching) (touch / slotPixels).toInt() else -1 } }
        Column(
            Modifier.drawBehind {
                // A ruler along the index with a notch for every section, drawn heavier for what is on screen.
                val edge = if (layoutDirection == LayoutDirection.Rtl) size.width - 5.dp.toPx() else 4.dp.toPx()
                repeat(sections.size) { index ->
                    drawRect(palette.line, Offset(edge, (index + 1.5f) * slotPixels), Size(4.dp.toPx(), 1.dp.toPx()))
                }
                drawRect(palette.line, Offset(edge, slotPixels.toFloat()), Size(1.dp.toPx(), size.height - slotPixels))
                // The letters that move out would cross it.
                if (!touching) onScreen()?.let { range ->
                    drawRect(
                        palette.text,
                        Offset(edge - 1.dp.toPx(), (range.first + 1f) * slotPixels),
                        Size(3.dp.toPx(), (range.last - range.first + 1f) * slotPixels),
                    )
                }
            }.pointerInput(places, slotPixels, full) {
                val offset = full - places.size * slotPixels

                fun placeAt(y: Float) = (y / slotPixels).toInt().coerceIn(places.indices)

                fun choose(place: Int, y: Float) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    select(places[place], offset + y)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val before = currentSelection
                    val first = placeAt(down.position.y)
                    var last = first
                    var moved = false
                    touch = down.position.y
                    touching = true
                    slide(true)
                    try {
                        choose(first, touch)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                            touch = change.position.y.coerceIn(0f, size.height.toFloat())
                            val next = placeAt(touch)
                            if (next != last) {
                                last = next
                                moved = true
                                choose(next, touch)
                            }
                        }
                        if (!moved && before != null && before == places[first]) select(null, 0f)
                    } finally {
                        touching = false
                        slide(false)
                    }
                }
            },
        ) {
            places.forEachIndexed { index, name ->
                val current = if (name == null) home else name == active
                val description = name ?: stringResource(R.string.back_home)
                Box(
                    Modifier.fillMaxWidth().height(slot).zIndex(if (current) 1f else 0f)
                        .clearAndSetSemantics {
                            contentDescription = description
                            role = Role.Button
                            this.selected = current
                            onClick { select(if (current) null else name, 0f); true }
                        }
                        .graphicsLayer {
                            val away = ((index + 0.5f) * slotPixels - touch) / BULGE_REACH.toPx()
                            val amount = bulge * exp(-away * away)
                            translationX = outward * amount * BULGE.toPx()
                            translationY = away * amount * BULGE_SPREAD.toPx()
                            scaleX = 1f + amount * BULGE_SCALE
                            scaleY = scaleX
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (name == null) {
                        Spacer(
                            Modifier.requiredSize(if (current) 11.dp else 9.dp)
                                .background(if (current) palette.accent else palette.page, DiamondShape)
                                .border(1.5.dp, if (current) palette.onAccent else palette.muted, DiamondShape),
                        )
                        return@Box
                    }
                    // Slots can be thinner than a letter, so the marker is allowed to cover its neighbours.
                    if (current) {
                        Spacer(
                            Modifier.requiredSize(MARKER).background(palette.accent, TagShape).border(1.dp, palette.onAccent, TagShape),
                        )
                    }
                    val near = under >= 0 && abs(index - under) <= 2
                    Label(
                        if (index % step == 0 || current || near) name else if (slot >= MIN_DOT_SLOT) "·" else "",
                        Modifier.wrapContentSize(unbounded = true),
                        size = if (current) activeSize else textSize,
                        color = if (current) palette.onAccent else palette.muted,
                        weight = if (current) FontWeight.Bold else FontWeight.Medium,
                        font = TechFont,
                    )
                }
            }
        }
    }
}
