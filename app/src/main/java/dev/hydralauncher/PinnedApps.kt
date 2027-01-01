package dev.hydralauncher

import android.graphics.Rect
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

private val NARROW = 240.dp

private data class PinDrag(val key: String, val position: Offset)

private fun slotAt(position: Offset, slot: Size, columns: Int): Int {
    val column = (position.x / slot.width).toInt().coerceIn(0, columns - 1)
    return (position.y / slot.height).toInt().coerceAtLeast(0) * columns + column
}

private fun List<AppEntry>.withMoved(key: String, slot: Int): List<AppEntry> {
    val moved = firstOrNull { it.key == key } ?: return this
    return (this - moved).toMutableList().apply { add(slot.coerceAtMost(size), moved) }
}

/** The apps the user chose, by name, one below the other. Holding one and moving it changes the order. */
@Composable
fun PinnedApps(
    apps: List<AppEntry>,
    fit: HomeFit,
    fresh: Set<String>,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry) -> Unit,
    onDrag: () -> Unit,
    onOrder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (apps.isEmpty()) return
    val haptics = LocalHapticFeedback.current
    var drag by remember { mutableStateOf<PinDrag?>(null) }
    val current by rememberUpdatedState(apps)
    val startDrag by rememberUpdatedState(onDrag)
    val saveOrder by rememberUpdatedState(onOrder)
    val columns = fit.columns
    BoxWithConstraints(modifier) {
        val slot = Size(constraints.maxWidth / columns.toFloat(), with(LocalDensity.current) { fit.rowHeight.dp.toPx() })
        val narrow = maxWidth / columns < NARROW
        val shown = drag?.let { apps.withMoved(it.key, slotAt(it.position, slot, columns)) } ?: apps
        Column(
            Modifier.pointerInput(slot, columns) {
                awaitEachGesture {
                    // Watching from the outside: the pressed app opens its menu as usual, and moving on turns that into a drag.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val app = current.getOrNull(slotAt(down.position, slot, columns)) ?: return@awaitEachGesture
                    suspend fun AwaitPointerEventScope.next() =
                        awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }?.takeIf { it.pressed }

                    fun PointerInputChange.isAway() = (position - down.position).getDistance() > viewConfiguration.touchSlop
                    val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) if (next()?.isAway() != false) break
                    }
                    if (endedEarly != null) return@awaitEachGesture
                    try {
                        var place = current.indexOf(app)
                        while (true) {
                            val change = next() ?: break
                            if (drag == null && !change.isAway()) continue
                            if (drag == null) startDrag()
                            change.consume()
                            drag = PinDrag(app.key, change.position)
                            val now = slotAt(change.position, slot, columns).coerceIn(current.indices)
                            if (now != place) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            place = now
                        }
                        drag?.let { end -> saveOrder(current.withMoved(end.key, slotAt(end.position, slot, columns)).map(AppEntry::key)) }
                    } finally {
                        drag = null
                    }
                }
            },
        ) {
            shown.chunked(columns).forEachIndexed { rowIndex, row ->
                Row(Modifier.zIndex(if (row.any { it.key == drag?.key }) 1f else 0f)) {
                    row.forEachIndexed { column, app ->
                        key(app.key) {
                            val held = drag?.takeIf { it.key == app.key }
                            val lift = if (held == null) Modifier else Modifier.zIndex(1f).graphicsLayer {
                                // In a single column there is only up and down.
                                translationX = if (columns == 1) 0f else held.position.x - (column + 0.5f) * slot.width
                                translationY = held.position.y - (rowIndex + 0.5f) * slot.height
                                scaleX = 1.06f
                                scaleY = 1.06f
                            }
                            AppRow(
                                app = app,
                                height = fit.rowHeight.dp,
                                onLaunch = onLaunch,
                                onMenu = onMenu,
                                modifier = Modifier.weight(1f).then(lift),
                                narrow = narrow,
                                fresh = app.key in fresh,
                                lifted = held != null,
                            )
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
