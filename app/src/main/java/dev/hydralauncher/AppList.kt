package dev.hydralauncher

import android.graphics.Rect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

private val HEADING = 36.dp
private val PULL_DISTANCE = 72.dp
private const val MIN_LIST_COLUMN = 320f

/** Blank space past either end, so that the first and last sections can come to the finger too. */
private const val ROOM_ABOVE = 0.6f
private const val ROOM_BELOW = 0.3f
private const val DIMMED = 0.25f

/** A line of the full list: the heading of [section] if [app] is null. */
data class ListEntry(val section: String, val app: AppEntry?)

fun listEntries(apps: List<AppEntry>): List<ListEntry> = apps.groupBy(AppEntry::section)
    .flatMap { (section, members) -> listOf(ListEntry(section, null)) + members.map { ListEntry(section, it) } }

/** The sections [LazyGridState] has on screen, as positions in [sections]. */
fun LazyGridState.sectionsOnScreen(entries: List<ListEntry>, sections: List<String>): IntRange? {
    val visible = layoutInfo.visibleItemsInfo
    val first = entries.getOrNull(visible.firstOrNull()?.index ?: return null) ?: return null
    val last = entries.getOrNull(visible.last().index) ?: return null
    return sections.indexOf(first.section)..sections.indexOf(last.section)
}

/**
 * Every app by name. When [section] changes, its apps come to [finger], the height of the finger on the index.
 * While [sliding], the other sections step back. [onBrowse] tells that the user scrolls by hand from here on.
 */
@Composable
fun AppList(
    entries: List<ListEntry>,
    state: LazyGridState,
    section: String?,
    finger: () -> Float,
    sliding: Boolean,
    fresh: Set<String>,
    onBrowse: () -> Unit,
    onClose: () -> Unit,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier) {
    val columns = (maxWidth.value / MIN_LIST_COLUMN).toInt().coerceIn(1, 3)
    val above = maxHeight * ROOM_ABOVE
    val density = LocalDensity.current
    val viewport = constraints.maxHeight.toFloat()
    LaunchedEffect(Unit) { if (section == null) state.scrollToItem(0, with(density) { above.roundToPx() }) }
    LaunchedEffect(section) {
        val start = entries.indexOfFirst { it.section == section }
        if (start < 0) return@LaunchedEffect
        with(density) {
            val rows = ceil((entries.count { it.section == section } - 1) / columns.toFloat())
            val heading = HEADING.toPx()
            val row = LIST_ROW.dp.toPx()
            val top = besideFinger(finger(), heading, row, heading + rows * row, viewport)
            state.scrollToItem(start, above.roundToPx() - top.toInt())
        }
    }
    val dragged by state.interactionSource.collectIsDraggedAsState()
    val browse by rememberUpdatedState(onBrowse)
    LaunchedEffect(dragged) { if (dragged) browse() }
    val others by animateFloatAsState(if (sliding && section != null) DIMMED else 1f, label = "others")
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        Modifier.fillMaxSize().pullToClose(onClose),
        state,
        PaddingValues(top = above, bottom = maxHeight * ROOM_BELOW),
    ) {
        items(
            entries,
            key = { it.app?.key ?: it.section },
            span = { GridItemSpan(if (it.app == null) maxLineSpan else 1) },
            contentType = { it.app == null },
        ) { (name, app) ->
            val dim = Modifier.graphicsLayer { alpha = if (name == section) 1f else others }
            if (app == null) {
                Heading(
                    title = name,
                    count = entries.count { it.section == name } - 1,
                    modifier = dim.height(HEADING).semantics(mergeDescendants = true) { heading() },
                    active = name == section,
                )
            } else {
                AppRow(app, LIST_ROW.dp, onLaunch, onMenu, dim, fresh = app.key in fresh)
            }
        }
    }
}

/** The best match is at the bottom, next to the search box and the thumb. [markFirst] points it out. */
@Composable
fun ResultList(
    apps: List<AppEntry>,
    query: String,
    fresh: Set<String>,
    markFirst: Boolean,
    onClose: () -> Unit,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) = BoxWithConstraints(modifier) {
    // What is offered before typing should be there at a glance, without scrolling.
    val crowded = query.isEmpty() && apps.size * LIST_ROW > maxHeight.value && maxWidth.value >= MIN_LIST_COLUMN - 40
    val columns = if (crowded) 2 else 1
    val state = remember(query) { LazyGridState() }
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        Modifier.fillMaxWidth().pullToClose(onClose),
        state,
        reverseLayout = true,
        // A list that fits leaves swipes to the home screen.
        userScrollEnabled = state.canScrollForward || state.canScrollBackward,
    ) {
        items(apps, key = AppEntry::key) { app ->
            AppRow(
                app,
                LIST_ROW.dp,
                onLaunch,
                onMenu,
                narrow = columns > 1,
                first = markFirst && app === apps.first(),
                fresh = app.key in fresh,
            )
        }
    }
}

/** Dragging down past the top of a list goes back, like swiping down elsewhere. */
@Composable
private fun Modifier.pullToClose(onClose: () -> Unit): Modifier {
    val close by rememberUpdatedState(onClose)
    val distance = with(LocalDensity.current) { PULL_DISTANCE.toPx() }
    var pulled by remember { mutableFloatStateOf(0f) }
    val connection = remember(distance) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                pulled = if (available.y > 0f) pulled + available.y else 0f
                if (pulled > distance) {
                    pulled = 0f
                    close()
                }
                return Offset.Zero
            }
        }
    }
    return nestedScroll(connection)
}

/** A thin title with a ruled line and, at its end, how much there is below it. [active] marks the chosen one. */
@Composable
fun Heading(title: String, count: Int?, modifier: Modifier = Modifier, active: Boolean = false) {
    val palette = LocalPalette.current
    val text = with(LocalDensity.current) { 13.sp.toDp().coerceAtMost(18.dp).toSp() }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (active) {
            Box(
                Modifier.background(palette.accent, TagShape).border(1.dp, palette.onAccent, TagShape).padding(horizontal = 8.dp),
            ) { Label(title, size = text, color = palette.onAccent, weight = FontWeight.Bold, font = TechFont) }
        } else {
            TitleMark(text)
            Label(title, size = text, weight = FontWeight.Bold, font = TechFont)
        }
        Spacer(Modifier.weight(1f).height(1.dp).background(palette.line))
        if (count != null) {
            Spacer(Modifier.size(width = 28.dp, height = 6.dp).hatch(palette.muted))
            Label("$count", size = text, color = palette.muted, weight = FontWeight.Bold, font = TechFont)
        }
    }
}
