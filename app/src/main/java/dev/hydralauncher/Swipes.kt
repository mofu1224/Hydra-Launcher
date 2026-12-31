package dev.hydralauncher

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private val SWIPE_DISTANCE = 56.dp

/**
 * Reacts once to a mostly vertical swipe that starts anywhere. Whatever is under the finger goes first:
 * a scrolling widget, the index or a dragged pin keeps its own gesture, and a tap is still a tap.
 */
@Composable
fun Modifier.verticalSwipes(onUp: () -> Unit, onDown: () -> Unit): Modifier {
    val up by rememberUpdatedState(onUp)
    val down by rememberUpdatedState(onDown)
    return pointerInput(Unit) {
        awaitEachGesture {
            val start = awaitFirstDown(requireUnconsumed = false)
            val drag = awaitVerticalTouchSlopOrCancellation(start.id) { change, _ ->
                val moved = change.position - start.position
                if (abs(moved.y) > abs(moved.x)) change.consume()
            } ?: return@awaitEachGesture
            var done = false
            verticalDrag(drag.id) { change ->
                change.consume()
                val moved = change.position.y - start.position.y
                if (!done && abs(moved) > SWIPE_DISTANCE.toPx()) {
                    done = true
                    if (moved < 0) up() else down()
                }
            }
        }
    }
}
