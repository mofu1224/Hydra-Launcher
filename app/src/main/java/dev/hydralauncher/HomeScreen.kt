package dev.hydralauncher

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

private const val UNDO_MILLIS = 6_000L
private const val BAR_HEIGHT = 52f
private const val EDGE = 16f
private const val FADE_MILLIS = 120
private val SHORT_WINDOW = 440.dp

/** In landscape the clock, widgets and search box are on one side and the apps on the other. */
private const val LEFT_SHARE = 0.42f
private val PANE_GAP = 24.dp

/** What the screen shows above the search box. */
private enum class Mode { HOME, LIST, SEARCH }

/**
 * The pinned apps by name, close to the thumb. The index at the edge brings up every app in their place,
 * and typing brings up what matches. The home part stays as it is underneath, so nothing has to settle on the way back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: LauncherViewModel,
    widgets: WidgetController,
    actions: SystemActions,
    settingsFile: SettingsFile,
    isDefaultHome: Boolean,
) {
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(viewModel.resets) { focus.clearFocus() }

    val launch = { app: AppEntry, from: Rect? -> if (actions.launch(app, from)) viewModel.recordLaunch(app) }
    val openMenu = { app: AppEntry -> viewModel.sheet = Sheet.AppMenu(app.key) }
    val mode = when {
        viewModel.query.isNotEmpty() || WindowInsets.isImeVisible -> Mode.SEARCH
        viewModel.listing -> Mode.LIST
        else -> Mode.HOME
    }

    val window = LocalWindowInfo.current.containerSize
    val landscape = window.width > window.height
    val compact = landscape && window.height < with(LocalDensity.current) { SHORT_WINDOW.toPx() }
    val preferences = viewModel.preferences

    val overview: @Composable () -> Unit = {
        StatusHeader(
            compact = compact,
            onOpenAlarms = actions::openAlarms,
            onOpenCalendar = actions::openCalendar,
            onOpenBattery = actions::openBattery,
            modifier = Modifier.padding(start = 6.dp),
        )
        if (!isDefaultHome) SlabAction(stringResource(R.string.set_default_home), onClick = actions::openHomeSettings)
    }
    val pinned: @Composable (HomeFit) -> Unit = { fit ->
        if (viewModel.loaded && viewModel.pinned.isEmpty()) {
            Label(stringResource(R.string.no_pins), Modifier.padding(6.dp), size = 15.sp, color = LocalPalette.current.muted, maxLines = 4)
        }
        PinnedApps(
            apps = viewModel.pinned,
            fit = fit,
            fresh = viewModel.fresh,
            onLaunch = launch,
            onMenu = openMenu,
            onDrag = { viewModel.sheet = null },
            onOrder = viewModel::orderPins,
        )
    }

    val entries = remember(viewModel.visible) { listEntries(viewModel.visible) }
    val listState = remember { LazyGridState() }
    var finger by remember { mutableFloatStateOf(0f) }
    var sliding by remember { mutableStateOf(false) }
    val list: @Composable BoxScope.() -> Unit = {
        FadingIn(mode == Mode.LIST) {
            AppList(
                entries = entries,
                state = listState,
                section = viewModel.section,
                finger = { finger },
                sliding = sliding,
                fresh = viewModel.fresh,
                onBrowse = viewModel::leaveSection,
                onClose = viewModel::reset,
                onLaunch = launch,
                onMenu = openMenu,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
    val rail: @Composable () -> Unit = {
        if (mode == Mode.SEARCH) {
            Spacer(Modifier.width(RAIL_WIDTH))
        } else {
            IndexRail(
                sections = viewModel.sections,
                selected = viewModel.section,
                home = mode == Mode.HOME,
                onScreen = { if (viewModel.listing) listState.sectionsOnScreen(entries, viewModel.sections) else null },
                onSelect = { section, y ->
                    finger = y
                    if (section != null) viewModel.openList(section) else viewModel.reset()
                },
                onSliding = { sliding = it },
            )
        }
    }

    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val body = Modifier.fillMaxSize().windowInsetsPadding(bars).padding(start = EDGE.dp, top = HOME_GAP.dp)
    val overBar = Modifier.padding(bottom = (BAR_HEIGHT + 2 * HOME_GAP).dp)
    Terrain(Modifier.fillMaxSize().background(LocalPalette.current.page))
    Box(
        Modifier.fillMaxSize().verticalSwipes(
            onUp = {
                viewModel.dismissUndo()
                searchFocus.requestFocus()
                // The search box can still have focus from before, with the keyboard closed.
                keyboard?.show()
            },
            onDown = { if (mode != Mode.HOME || viewModel.isFiltering) viewModel.reset() else actions.openNotifications() },
        ),
    ) {
        if (landscape) {
            Row(body, horizontalArrangement = Arrangement.spacedBy(PANE_GAP)) {
                Column(
                    overBar.weight(LEFT_SHARE).fillMaxHeight().shownIf(mode != Mode.SEARCH),
                    verticalArrangement = Arrangement.spacedBy(HOME_GAP.dp),
                ) {
                    overview()
                    BoxWithConstraints(Modifier.weight(1f)) {
                        // The apps have their own side here, so only the widgets have to fit.
                        val fit = fitHome(maxHeight.value + HOME_GAP, maxWidth.value, 0, preferences.shownWidgetHeight, WidgetHeight.SMALL.dp.toFloat())
                        Column(if (fit.scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
                            WidgetStrip(preferences.widgets, fit.widgetHeight.dp, widgets, mode != Mode.SEARCH)
                        }
                    }
                }
                Row(Modifier.weight(1f - LEFT_SHARE).padding(bottom = HOME_GAP.dp)) {
                    Box(Modifier.weight(1f)) {
                        BottomColumn(Modifier.shownIf(mode == Mode.HOME)) {
                            BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                                val fit = fitHome(maxHeight.value, maxWidth.value, viewModel.pinned.size, null, 0f)
                                Column(if (fit.scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier) { pinned(fit) }
                            }
                            AllApps(viewModel.visible.size) { viewModel.openList() }
                        }
                        list()
                    }
                    rail()
                }
            }
        } else {
            Row(body.then(overBar)) {
                Box(Modifier.weight(1f)) {
                    BottomColumn(Modifier.shownIf(mode == Mode.HOME)) {
                        overview()
                        BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                            val fit = fitHome(
                                available = maxHeight.value - HOME_GAP,
                                width = maxWidth.value,
                                pinned = viewModel.pinned.size,
                                widgetHeight = preferences.shownWidgetHeight,
                                minWidgetHeight = WidgetHeight.SMALL.dp.toFloat(),
                            )
                            Column(
                                if (fit.scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier,
                                verticalArrangement = Arrangement.spacedBy(HOME_GAP.dp),
                            ) {
                                WidgetStrip(preferences.widgets, fit.widgetHeight.dp, widgets, mode == Mode.HOME)
                                Column(Modifier.padding(top = HOME_GAP.dp)) { pinned(fit) }
                            }
                        }
                        AllApps(viewModel.visible.size) { viewModel.openList() }
                    }
                    list()
                }
                rail()
            }
        }

        // Only these move out of the way of the keyboard.
        val aboveKeyboard = Modifier.fillMaxSize().windowInsetsPadding(bars.union(WindowInsets.imeAnimationTarget))
            .padding(horizontal = EDGE.dp, vertical = HOME_GAP.dp)
        // Gone at once: what it shows changes as soon as the search is over.
        FadingIn(mode == Mode.SEARCH, ExitTransition.None) {
            Row(aboveKeyboard, horizontalArrangement = Arrangement.spacedBy(PANE_GAP)) {
                if (landscape) Spacer(Modifier.weight(LEFT_SHARE))
                BottomColumn(
                    Modifier.weight(if (landscape) 1f - LEFT_SHARE else 1f)
                        .padding(bottom = if (landscape) 0.dp else (BAR_HEIGHT + HOME_GAP).dp),
                ) { SearchPanel(viewModel, actions, launch, openMenu) }
            }
        }
        Row(aboveKeyboard, Arrangement.spacedBy(PANE_GAP), Alignment.Bottom) {
            Box(Modifier.weight(if (landscape) LEFT_SHARE else 1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(HOME_GAP.dp)) {
                    SearchBar(
                        focus = searchFocus,
                        query = viewModel.query,
                        onQueryChange = viewModel::search,
                        onSubmit = {
                            val best = viewModel.results.firstOrNull()
                            when {
                                viewModel.query.isBlank() -> focus.clearFocus()
                                best != null -> launch(best, null)
                                viewModel.sum != null -> viewModel.sum?.let(actions::copy)
                                else -> actions.searchWeb(viewModel.query.trim())
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    when {
                        mode == Mode.HOME -> BarButton(R.drawable.ic_tune, R.string.settings) { viewModel.sheet = Sheet.Settings }
                        viewModel.query.isNotEmpty() -> BarButton(R.drawable.ic_close, R.string.clear_search, viewModel::reset)
                        else -> BarButton(R.drawable.ic_close, R.string.back_home, viewModel::reset)
                    }
                }
                viewModel.undo?.let { UndoBar(it, viewModel::dismissUndo, Modifier.matchParentSize()) }
            }
            if (landscape) Spacer(Modifier.weight(1f - LEFT_SHARE))
        }
    }

    viewModel.sheet?.let { SheetHost(it, viewModel, widgets, actions, settingsFile) }
}

private val Preferences.shownWidgetHeight get() = widgetHeight.dp.toFloat().takeIf { widgets.isNotEmpty() }

/** Gathers its content at the bottom; spare room goes to the top, out of the thumb's way. */
@Composable
private fun BottomColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxSize(), Arrangement.spacedBy(HOME_GAP.dp, Alignment.Bottom), content = content)

@Composable
private fun FadingIn(visible: Boolean, exit: ExitTransition = fadeOut(tween(FADE_MILLIS / 2)), content: @Composable () -> Unit) =
    AnimatedVisibility(visible, enter = fadeIn(tween(FADE_MILLIS)), exit = exit) { content() }

/** Keeps something at its size but out of sight, out of reach and silent, which spares widgets from being set up again. */
@Composable
private fun Modifier.shownIf(shown: Boolean): Modifier {
    val opacity by animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) FADE_MILLIS else FADE_MILLIS / 2), label = "shown")
    return this
        .then(if (shown) Modifier else Modifier.clearAndSetSemantics { })
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { if (shown || opacity > 0f) placeable.place(0, 0) }
        }
        .graphicsLayer { alpha = opacity }
}

/** The way into the full list for those who don't know the index, or can't slide along it. */
@Composable
private fun AllApps(count: Int, onOpen: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().height(40.dp).interactive(press).clickable(press, null, role = Role.Button, onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
    ) { Heading(stringResource(R.string.all_apps), count) }
}

/** What matches the search, or the apps opened most while nothing is typed. The closest match is nearest to the thumb. */
@Composable
private fun ColumnScope.SearchPanel(
    viewModel: LauncherViewModel,
    actions: SystemActions,
    onLaunch: (AppEntry, Rect?) -> Unit,
    onMenu: (AppEntry) -> Unit,
) {
    val query = viewModel.query.trim()
    val apps = if (query.isEmpty()) viewModel.frequent else viewModel.results
    if (query.isNotEmpty()) {
        SlabAction(stringResource(R.string.search_web, query), quiet = apps.isNotEmpty() || viewModel.sum != null) { actions.searchWeb(query) }
    }
    if (apps.isNotEmpty()) {
        Heading(
            stringResource(if (query.isEmpty()) R.string.frequent_apps else R.string.search_results),
            apps.size,
            Modifier.semantics(mergeDescendants = true) { heading() },
        )
        ResultList(
            apps = apps,
            query = query,
            fresh = viewModel.fresh,
            markFirst = query.isNotEmpty(),
            onClose = viewModel::reset,
            onLaunch = onLaunch,
            onMenu = onMenu,
            modifier = Modifier.weight(1f, fill = false),
        )
    } else if (viewModel.loaded && query.isNotEmpty() && viewModel.sum == null) {
        Label(
            stringResource(R.string.no_apps_found),
            Modifier.fillMaxWidth().padding(16.dp),
            size = 15.sp,
            color = LocalPalette.current.muted,
            align = TextAlign.Center,
            maxLines = 2,
        )
    }
    viewModel.sum?.let { SumResult(it) { actions.copy(it) } }
}

@Composable
private fun WidgetStrip(ids: List<Int>, height: Dp, widgets: WidgetController, shown: Boolean) {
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
                                // Compose stops drawing it behind the list, but only this hides it from screen readers.
                                it.visibility = if (shown) View.VISIBLE else View.INVISIBLE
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

/** An action of its own: a dark slab that ends in a yellow arrow, or a plain one where something else matters more. */
@Composable
private fun SlabAction(text: String, quiet: Boolean = false, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val page = LocalPalette.current
    val slab: @Composable () -> Unit = {
        val palette = LocalPalette.current
        val fill = if (quiet) Modifier.background(page.surface, BarShape).border(1.dp, page.line, BarShape) else Modifier.background(page.dock, BarShape)
        Row(
            Modifier.fillMaxWidth().height(44.dp).then(fill).clip(BarShape).interactive(press)
                .clickable(press, null, role = Role.Button, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(text, Modifier.weight(1f).padding(horizontal = 14.dp), size = 15.sp, weight = FontWeight.Medium)
            Box(
                Modifier.width(BAR_HEIGHT.dp).fillMaxHeight().then(if (quiet) Modifier else Modifier.background(palette.accent)),
                contentAlignment = Alignment.Center,
            ) { LineIcon(R.drawable.ic_arrow, null, color = if (quiet) palette.muted else palette.onAccent) }
        }
    }
    if (quiet) slab() else OnDock(slab)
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
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val hint = stringResource(R.string.search)
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.height(BAR_HEIGHT.dp)
            .background(palette.surface, ControlShape)
            .border(1.dp, if (focused) palette.text else palette.line, ControlShape)
            .padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(BAR_HEIGHT.dp).fillMaxHeight().background(palette.accent, ControlShape).border(1.dp, palette.onAccent, ControlShape),
            contentAlignment = Alignment.Center,
        ) { LineIcon(R.drawable.ic_search, null, color = palette.onAccent) }
        Spacer(Modifier.width(12.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = hint },
            singleLine = true,
            textStyle = TextStyle(color = palette.text, fontSize = 16.sp),
            cursorBrush = SolidColor(palette.text),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            decorationBox = { field ->
                Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Label(hint, size = 16.sp, color = palette.muted)
                    field()
                }
            },
        )
    }
}

/** The one button next to the search box: settings at home, the way back everywhere else. */
@Composable
private fun BarButton(@DrawableRes icon: Int, @StringRes description: Int, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val palette = LocalPalette.current
    Box(
        Modifier.size(BAR_HEIGHT.dp).background(palette.surface, BarShape).border(1.dp, palette.line, BarShape)
            .clip(BarShape).interactive(press).clickable(press, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LineIcon(icon, stringResource(description)) }
}
