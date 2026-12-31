package dev.hydralauncher

import android.graphics.Rect
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay

private const val FIELD_TITLE = 16f
private const val UNDO_MILLIS = 6_000L

/** Room for a narrowed-down section, even when there are only a few apps. */
private const val MIN_FIELD = 200f
private val SHORT_WINDOW = 440.dp

/** The title, the gap below it, and 2dp of slack for pixel rounding. */
private const val TITLE_SPACE = FIELD_TITLE + HOME_GAP + 2f

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: LauncherViewModel,
    widgets: WidgetController,
    actions: SystemActions,
    settingsFile: SettingsFile,
    dark: Boolean,
    isDefaultHome: Boolean,
) {
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(viewModel.resets) { focus.clearFocus() }

    val launch = { app: AppEntry, from: Rect? -> if (actions.launch(app, from)) viewModel.recordLaunch(app) }
    val openMenu = { app: AppEntry -> viewModel.sheet = Sheet.AppMenu(app.key) }
    // While typing, results get the whole screen; everything else returns afterwards.
    val searching = viewModel.query.isNotEmpty() || WindowInsets.isImeVisible

    val window = LocalWindowInfo.current.containerSize
    val landscape = window.width > window.height
    val overview: @Composable () -> Unit = {
        StatusHeader(
            dark = dark,
            compact = landscape && window.height < with(LocalDensity.current) { SHORT_WINDOW.toPx() },
            onThemeChange = { viewModel.setDark(it) },
            onOpenAlarms = actions::openAlarms,
            onOpenCalendar = actions::openCalendar,
            onOpenBattery = actions::openBattery,
            onOpenSettings = { viewModel.sheet = Sheet.Settings },
        )
        if (!searching && !isDefaultHome) {
            SlabAction(stringResource(R.string.set_default_home), actions::openHomeSettings)
        }
    }
    val fitAbove: (Float, (Float, Boolean) -> Boolean) -> TopFit = { available, fits ->
        val preferences = viewModel.preferences
        fitTop(
            available = available,
            pinned = viewModel.pinned.size,
            widgetHeight = preferences.widgetHeight.dp.toFloat().takeIf { preferences.widgets.isNotEmpty() },
            minWidgetHeight = WidgetHeight.SMALL.dp.toFloat(),
            fits = fits,
        )
    }
    val dock = LocalPalette.current.dock
    val favourites: @Composable (TopFit) -> Unit = { fit ->
        WidgetStrip(viewModel.preferences.widgets, fit.widgetHeight.dp, widgets)
        OnDock {
            PinnedApps(
                apps = viewModel.pinned,
                fit = fit,
                onLaunch = launch,
                onMenu = openMenu,
                onDrag = { viewModel.sheet = null },
                onOrder = viewModel::orderPins,
                modifier = Modifier.background(dock, BarShape),
            )
        }
    }
    val apps: @Composable (Modifier) -> Unit = { modifier ->
        val frequent = viewModel.frequent.takeIf {
            it.isNotEmpty() && searching && viewModel.query.isEmpty() && viewModel.section == null
        }
        val field = frequent ?: viewModel.field
        FieldTitle(
            title = when {
                frequent != null -> stringResource(R.string.frequent_apps)
                viewModel.query.isNotBlank() -> stringResource(R.string.search_results)
                else -> viewModel.section ?: stringResource(R.string.apps)
            },
            count = field.size,
        )
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (viewModel.loaded && field.isEmpty() && searching) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (viewModel.sum == null) Label(stringResource(R.string.no_apps_found), color = LocalPalette.current.muted)
                }
            } else {
                AppField(
                    apps = field,
                    fresh = viewModel.fresh,
                    filter = viewModel.section ?: viewModel.query,
                    allowOverview = frequent == null && viewModel.section == null && viewModel.query.isEmpty(),
                    markFirst = viewModel.query.isNotBlank(),
                    watermark = viewModel.section,
                    onEnlarge = { viewModel.showSection(it.section) },
                    onLaunch = launch,
                    onMenu = openMenu,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
            if (!searching) IndexRail(viewModel.sections, viewModel.section, viewModel::showSection)
        }
        val query = viewModel.query.trim()
        viewModel.sum?.let { SumResult(it) { actions.copy(it) } }
        if (query.isNotEmpty()) {
            SlabAction(stringResource(R.string.search_web, query)) { actions.searchWeb(query) }
        }
    }
    val searchBar: @Composable () -> Unit = {
        Box {
            SearchBar(
                focus = searchFocus,
                query = viewModel.query,
                section = viewModel.section,
                onQueryChange = viewModel::search,
                onClear = viewModel::reset,
                onSubmit = {
                    val best = viewModel.field.firstOrNull()
                    when {
                        viewModel.query.isBlank() -> focus.clearFocus()
                        best != null -> launch(best, null)
                        viewModel.sum != null -> viewModel.sum?.let(actions::copy)
                        else -> actions.searchWeb(viewModel.query.trim())
                    }
                },
            )
            viewModel.undo?.let { UndoBar(it, viewModel::dismissUndo, Modifier.matchParentSize()) }
        }
    }

    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.imeAnimationTarget)
    val frame = Modifier.fillMaxSize()
        .verticalSwipes(
            onUp = {
                viewModel.dismissUndo()
                searchFocus.requestFocus()
                // The search box can still have focus from before, with the keyboard closed.
                keyboard?.show()
            },
            onDown = { if (searching || viewModel.isFiltering) viewModel.reset() else actions.openNotifications() },
        )
        .windowInsetsPadding(insets).padding(horizontal = 16.dp, vertical = 8.dp)
    Terrain(Modifier.fillMaxSize().background(LocalPalette.current.page))
    if (landscape) {
        Row(frame, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(0.42f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                overview()
                BoxWithConstraints(Modifier.weight(1f)) {
                    // The app field has its own column here, so only this content has to fit.
                    val fit = fitAbove(maxHeight.value + HOME_GAP) { height, _ -> height >= 0f }
                    val scroll = rememberScrollState()
                    Column(
                        Modifier.verticalScroll(scroll, enabled = scroll.maxValue > 0),
                        verticalArrangement = Arrangement.spacedBy(HOME_GAP.dp),
                    ) { if (!searching) favourites(fit) }
                }
                searchBar()
            }
            Column(Modifier.weight(0.58f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                apps(Modifier.weight(1f))
            }
        }
    } else {
        Column(frame, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            overview()
            BoxWithConstraints(Modifier.weight(1f)) {
                val labelHeight = with(LocalDensity.current) { LABEL_LINE.toDp() }.value
                val fieldWidth = (maxWidth - RAIL_WIDTH).value - HOME_GAP
                // Sized for the unfiltered field, so nothing moves under a finger on the index.
                val count = viewModel.unpinned.size
                val fit = fitAbove(maxHeight.value - TITLE_SPACE) { height, allowOverview ->
                    height > 0f && !fitGrid(count, fieldWidth, height, labelHeight, allowOverview).scrolls
                }
                // With few apps the spare room goes to the top, which keeps everything within thumb reach.
                val room = maxHeight.value - TITLE_SPACE - fit.height(viewModel.pinned.size, viewModel.preferences.widgets.isNotEmpty())
                val grid = fitGrid(count, fieldWidth, room, labelHeight, allowOverview = true)
                val rail = viewModel.sections.size * RAIL_SLOT.value
                val field = maxOf(grid.height(count) + 1f, rail, MIN_FIELD)
                val roomy = !searching && !grid.scrolls && field < room
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(HOME_GAP.dp, Alignment.Bottom),
                ) {
                    if (!searching) favourites(fit)
                    apps(if (roomy) Modifier.height(field.dp) else Modifier.weight(1f))
                }
            }
            searchBar()
        }
    }

    viewModel.sheet?.let { SheetHost(it, viewModel, widgets, actions, settingsFile) }
}

private data class PinDrag(val key: String, val position: Offset)

private fun slotAt(position: Offset, slot: Size): Int {
    val column = (position.x / slot.width).toInt().coerceIn(0, PIN_COLUMNS - 1)
    return (position.y / slot.height).toInt().coerceAtLeast(0) * PIN_COLUMNS + column
}

private fun List<AppEntry>.withMoved(key: String, slot: Int): List<AppEntry> {
    val moved = firstOrNull { it.key == key } ?: return this
    return (this - moved).toMutableList().apply { add(slot.coerceAtMost(size), moved) }
}

@Composable
private fun PinnedApps(
    apps: List<AppEntry>,
    fit: TopFit,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry) -> Unit,
    onDrag: () -> Unit,
    onOrder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (apps.isEmpty()) return
    var drag by remember { mutableStateOf<PinDrag?>(null) }
    val current by rememberUpdatedState(apps)
    val startDrag by rememberUpdatedState(onDrag)
    val saveOrder by rememberUpdatedState(onOrder)
    BoxWithConstraints(modifier) {
        val iconSize = min(48.dp, maxWidth / PIN_COLUMNS * 0.8f)
        val slot = Size(constraints.maxWidth / PIN_COLUMNS.toFloat(), with(LocalDensity.current) { fit.pinRow.dp.toPx() })
        val shown = drag?.let { apps.withMoved(it.key, slotAt(it.position, slot)) } ?: apps
        Column(
            Modifier.pointerInput(slot) {
                awaitEachGesture {
                    // Watching from the outside: the pressed app opens its menu as usual, and moving on turns that into a drag.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val app = current.getOrNull(slotAt(down.position, slot)) ?: return@awaitEachGesture
                    suspend fun AwaitPointerEventScope.next() =
                        awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }?.takeIf { it.pressed }

                    fun PointerInputChange.isAway() = (position - down.position).getDistance() > viewConfiguration.touchSlop
                    val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) if (next()?.isAway() != false) break
                    }
                    if (endedEarly != null) return@awaitEachGesture
                    try {
                        while (true) {
                            val change = next() ?: break
                            if (drag == null && !change.isAway()) continue
                            if (drag == null) startDrag()
                            change.consume()
                            drag = PinDrag(app.key, change.position)
                        }
                        drag?.let { end -> saveOrder(current.withMoved(end.key, slotAt(end.position, slot)).map(AppEntry::key)) }
                    } finally {
                        drag = null
                    }
                }
            },
        ) {
            shown.chunked(PIN_COLUMNS).forEachIndexed { rowIndex, row ->
                Row(Modifier.fillMaxWidth().zIndex(if (row.any { it.key == drag?.key }) 1f else 0f)) {
                    row.forEachIndexed { column, app ->
                        key(app.key) {
                            val held = drag?.takeIf { it.key == app.key }
                            val lift = if (held == null) Modifier else Modifier.zIndex(1f).graphicsLayer {
                                translationX = held.position.x - (column + 0.5f) * slot.width
                                translationY = held.position.y - (rowIndex + 0.5f) * slot.height
                                scaleX = 1.12f
                                scaleY = 1.12f
                            }
                            AppCell(
                                app = app,
                                iconSize = iconSize,
                                showLabel = fit.pinLabels,
                                onLaunch = onLaunch,
                                onMenu = onMenu,
                                modifier = Modifier.weight(1f).height(fit.pinRow.dp).then(lift),
                                lifted = held != null,
                            )
                        }
                    }
                    repeat(PIN_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun WidgetStrip(ids: List<Int>, height: Dp, widgets: WidgetController) {
    if (ids.isEmpty()) return
    val frame = LocalPalette.current.muted
    Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ids.forEach { id ->
            key(id) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().brackets(frame), contentAlignment = Alignment.Center) {
                    if (remember { widgets.info(id) } == null) {
                        Label(
                            stringResource(R.string.unavailable_widget),
                            color = LocalPalette.current.muted,
                            align = TextAlign.Center,
                            maxLines = 2,
                        )
                    } else {
                        val widthDp = maxWidth.value.toInt()
                        val heightDp = maxHeight.value.toInt()
                        AndroidView(
                            factory = { widgets.createView(id) },
                            modifier = Modifier.fillMaxSize(),
                            update = {
                                @Suppress("DEPRECATION") // The replacement needs Android 12.
                                it.updateAppWidgetSize(Bundle(), widthDp, heightDp, widthDp, heightDp)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** What the app field shows and how much of it there is. It replaces a plain divider, so it stays thin. */
@Composable
private fun FieldTitle(title: String, count: Int) {
    val palette = LocalPalette.current
    val size = with(LocalDensity.current) { 11.sp.toDp().coerceAtMost(12.dp).toSp() }
    Row(
        Modifier.fillMaxWidth().height(FIELD_TITLE.dp).semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TitleMark(size)
        Label(title, size = size, weight = FontWeight.Bold, font = TechFont)
        Spacer(Modifier.weight(1f).height(1.dp).background(palette.line))
        Spacer(Modifier.size(width = 28.dp, height = 6.dp).hatch(palette.muted))
        Label("$count", size = size, weight = FontWeight.Bold, font = TechFont)
    }
}

/** A main action: a dark slab that ends in a yellow arrow. */
@Composable
private fun SlabAction(text: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val palette = LocalPalette.current
    OnDock {
        Row(
            Modifier.fillMaxWidth().height(42.dp).background(palette.dock, BarShape).clip(BarShape).interactive(press)
                .clickable(press, null, role = Role.Button, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(text, Modifier.weight(1f).padding(horizontal = 14.dp), size = 14.sp, weight = FontWeight.Medium)
            Box(Modifier.width(48.dp).fillMaxHeight().background(palette.accent), contentAlignment = Alignment.Center) {
                LineIcon(R.drawable.ic_arrow, null, color = palette.onAccent)
            }
        }
    }
}

/** The answer to a sum typed into the search box, large enough to read at a glance. Tapping copies it. */
@Composable
private fun SumResult(result: String, onCopy: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val palette = LocalPalette.current
    val size = with(LocalDensity.current) { (if (result.length > 12) 24.sp else 34.sp).toDp().coerceAtMost(40.dp).toSp() }
    Row(
        Modifier.fillMaxWidth().height(64.dp).background(palette.surface, BarShape).border(1.dp, palette.line, BarShape)
            .clip(BarShape).interactive(press).clickable(press, null, role = Role.Button, onClick = onCopy)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label("=", size = size, weight = FontWeight.Bold, font = TechFont, color = palette.muted)
        Label(result, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, size = size, weight = FontWeight.Bold, font = TechFont)
        Label(stringResource(R.string.copy), size = 12.sp, color = palette.muted)
    }
}

/** Covers the search box for a moment: nothing moves, and no app is hidden behind it. */
@Composable
private fun UndoBar(undo: Undo, onDone: () -> Unit, modifier: Modifier) {
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(undo) {
        delay(accessibility?.calculateRecommendedTimeoutMillis(UNDO_MILLIS, containsControls = true) ?: UNDO_MILLIS)
        onDone()
    }
    val press = remember { MutableInteractionSource() }
    val palette = LocalPalette.current
    OnDock {
        Row(
            modifier.background(palette.dock, BarShape).clip(BarShape).pointerInput(Unit) { },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(
                undo.text,
                Modifier.weight(1f).padding(horizontal = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                size = 14.sp,
                maxLines = 2,
            )
            Box(
                Modifier.fillMaxHeight().background(palette.accent).interactive(press)
                    .clickable(press, null, role = Role.Button) { onDone(); undo.restore() }.padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { Label(stringResource(R.string.undo), size = 14.sp, weight = FontWeight.Bold, color = palette.onAccent) }
        }
    }
}

@Composable
private fun SearchBar(
    focus: FocusRequester,
    query: String,
    section: String?,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
) {
    val palette = LocalPalette.current
    val hint = stringResource(R.string.search)
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(48.dp)
            .background(palette.surface, BarShape)
            .border(1.dp, if (focused) palette.text else palette.line, BarShape)
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(48.dp).fillMaxHeight().background(palette.accent).border(1.dp, palette.onAccent),
            contentAlignment = Alignment.Center,
        ) { LineIcon(R.drawable.ic_search, null, color = palette.onAccent) }
        Spacer(Modifier.width(12.dp))
        if (section != null) {
            Label(
                section,
                Modifier.background(palette.accent, TagShape).border(1.dp, palette.onAccent, TagShape)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                color = palette.onAccent,
                weight = FontWeight.Bold,
                font = TechFont,
            )
            Spacer(Modifier.width(8.dp))
        }
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = hint },
            singleLine = true,
            textStyle = TextStyle(color = palette.text, fontSize = 15.sp),
            cursorBrush = SolidColor(palette.text),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            decorationBox = { field ->
                Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Label(hint, size = 15.sp, color = palette.muted)
                    field()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(R.drawable.ic_close, stringResource(R.string.clear_search), onClear)
        } else if (section != null) {
            IconButton(R.drawable.ic_close, stringResource(R.string.clear_section), onClear)
        }
    }
}
