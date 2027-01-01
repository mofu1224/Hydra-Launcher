package dev.hydralauncher

import android.graphics.Rect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import kotlin.math.abs

private val MAX_ICON = 44.dp
private val SWIPE_DISTANCE = 48.dp

/** Where something was last drawn. Not observable: it is only read when an app opens. */
private class Spot {
    var coordinates: LayoutCoordinates? = null

    fun place(): Rect? = coordinates?.takeIf { it.isAttached }?.boundsInWindow()?.takeUnless { it.isEmpty }?.roundToIntRect()
        ?.let { Rect(it.left, it.top, it.right, it.bottom) }
}

/**
 * An app, the same everywhere: its icon, its name, and after that whatever deserves a look.
 * A long press or a sideways swipe opens its menu.
 */
@Composable
fun AppRow(
    app: AppEntry,
    height: Dp,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
    /** Set where lines share the width, which leaves room for little but the name. */
    narrow: Boolean = false,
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
    val iconSize = min(MAX_ICON, height * 0.76f)
    Row(
        modifier.fillMaxWidth().height(height)
            .then(if (first) firstMark else Modifier)
            // A dragged app floats over its neighbours, where the pressed tint would cover them.
            .then(if (lifted) Modifier else Modifier.interactive(press))
            .sidewaysSwipe { onMenu(app) }
            .combinedClickable(
                interactionSource = press,
                indication = null,
                role = Role.Button,
                onClickLabel = stringResource(R.string.open),
                onLongClickLabel = stringResource(R.string.app_options),
                onLongClick = { onMenu(app) },
                onClick = { onLaunch(app, icon.place()) },
            )
            .semantics { if (states.isNotEmpty()) stateDescription = states.joinToString() }
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(if (narrow) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(iconSize).onPlaced { icon.coordinates = it }) {
            if (app.icon == null) {
                Spacer(Modifier.fillMaxSize().background(palette.soft, BarShape))
            } else {
                AppImage(app.icon, Modifier.fillMaxSize())
            }
            if (notified) {
                Spacer(
                    Modifier.align(Alignment.TopEnd).size(14.dp)
                        .background(palette.accent, DiamondShape).border(1.5.dp, palette.onAccent, DiamondShape),
                )
            }
        }
        Label(
            app.label,
            Modifier.weight(1f, fill = false),
            // Large text grows with the setting, but not out of its line.
            size = with(LocalDensity.current) { (if (narrow) 16.sp else 20.sp).toDp().coerceAtMost(height * 0.6f).toSp() },
            weight = FontWeight.Medium,
        )
        if (fresh) {
            Label(
                "NEW",
                Modifier.background(palette.accent, TagShape).border(1.dp, palette.onAccent, TagShape)
                    .padding(horizontal = 5.dp, vertical = 1.dp).clearAndSetSemantics { },
                size = 11.sp,
                color = palette.onAccent,
                weight = FontWeight.Bold,
                font = TechFont,
            )
        }
        if (notified && !narrow) {
            Label(stringResource(R.string.has_notification), Modifier.clearAndSetSemantics { }, size = 12.sp, color = palette.muted)
        }
    }
}

/** Calls [onSwipe] once for a mostly horizontal swipe either way. The content follows the finger a little. */
@Composable
private fun Modifier.sidewaysSwipe(onSwipe: () -> Unit): Modifier {
    val swiped by rememberUpdatedState(onSwipe)
    val haptics = LocalHapticFeedback.current
    var held by remember { mutableStateOf(false) }
    var pull by remember { mutableFloatStateOf(0f) }
    val shift by animateFloatAsState(if (held) pull else 0f, if (held) snap() else spring(), label = "swipe")
    return pointerInput(Unit) {
        awaitEachGesture {
            val start = awaitFirstDown(requireUnconsumed = false)
            val drag = awaitHorizontalTouchSlopOrCancellation(start.id) { change, _ ->
                val moved = change.position - start.position
                if (abs(moved.x) > abs(moved.y)) change.consume()
            } ?: return@awaitEachGesture
            val distance = SWIPE_DISTANCE.toPx()
            pull = 0f
            held = true
            try {
                horizontalDrag(drag.id) { change ->
                    change.consume()
                    if (!held) return@horizontalDrag
                    val moved = change.position.x - start.position.x
                    pull = moved * 0.5f
                    if (abs(moved) > distance) {
                        held = false
                        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        swiped()
                    }
                }
            } finally {
                held = false
            }
        }
    }.graphicsLayer { translationX = shift }
}
