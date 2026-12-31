package dev.hydralauncher

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/** The divider, the gap below it, and 2dp of slack for pixel rounding. */
private const val DIVIDER_SPACE = 1f + HOME_GAP + 2f

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: LauncherViewModel,
    widgets: WidgetController,
    actions: SystemActions,
    dark: Boolean,
    isDefaultHome: Boolean,
) {
    val focus = LocalFocusManager.current
    LaunchedEffect(viewModel.resets) { focus.clearFocus() }

    val openMenu = { app: AppEntry -> viewModel.sheet = Sheet.AppMenu(app.key) }
    // While typing, results get the whole screen; everything else returns afterwards.
    val searching = viewModel.query.isNotEmpty() || WindowInsets.isImeVisible

    val overview: @Composable () -> Unit = {
        StatusHeader(
            dark = dark,
            onThemeChange = { viewModel.setDark(it) },
            onOpenAlarms = actions::openAlarms,
            onOpenCalendar = actions::openCalendar,
            onOpenSettings = { viewModel.sheet = Sheet.Settings },
        )
        if (!searching && !isDefaultHome) {
            OutlinedAction(stringResource(R.string.set_default_home), actions::openHomeSettings)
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
    val favourites: @Composable (TopFit) -> Unit = { fit ->
        WidgetStrip(viewModel.preferences.widgets, fit.widgetHeight.dp, widgets)
        PinnedApps(viewModel.pinned, fit, { actions.launch(it) }, openMenu)
    }
    val apps: @Composable (Modifier) -> Unit = { modifier ->
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (viewModel.loaded && viewModel.field.isEmpty() && searching) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Label(stringResource(R.string.no_apps_found), color = LocalPalette.current.muted)
                }
            } else {
                AppField(
                    apps = viewModel.field,
                    filter = viewModel.section ?: viewModel.query,
                    allowOverview = viewModel.section == null && viewModel.query.isEmpty(),
                    markFirst = viewModel.query.isNotBlank(),
                    onEnlarge = { viewModel.showSection(it.section) },
                    onLaunch = { actions.launch(it) },
                    onMenu = openMenu,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
            if (!searching) IndexRail(viewModel.sections, viewModel.section, viewModel::showSection)
        }
        val query = viewModel.query.trim()
        if (query.isNotEmpty()) {
            OutlinedAction(stringResource(R.string.search_web, query)) { actions.searchWeb(query) }
        }
    }
    val searchBar: @Composable () -> Unit = {
        SearchBar(
            query = viewModel.query,
            section = viewModel.section,
            onQueryChange = viewModel::search,
            onClear = viewModel::reset,
            onSubmit = {
                val best = viewModel.field.firstOrNull()
                when {
                    viewModel.query.isBlank() -> focus.clearFocus()
                    best != null -> actions.launch(best)
                    else -> actions.searchWeb(viewModel.query.trim())
                }
            },
        )
    }

    val window = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.imeAnimationTarget)
    val frame = Modifier.fillMaxSize().background(LocalPalette.current.page)
        .windowInsetsPadding(insets).padding(horizontal = 16.dp, vertical = 8.dp)
    if (window.width > window.height) {
        Row(frame, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(0.42f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                overview()
                BoxWithConstraints(Modifier.weight(1f)) {
                    // The app field has its own column here, so only this content has to fit.
                    val fit = fitAbove(maxHeight.value + HOME_GAP) { height, _ -> height >= 0f }
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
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
                val fit = fitAbove(maxHeight.value - DIVIDER_SPACE) { height, allowOverview ->
                    height > 0f && !fitGrid(count, fieldWidth, height, labelHeight, allowOverview).scrolls
                }
                Column(verticalArrangement = Arrangement.spacedBy(HOME_GAP.dp)) {
                    if (!searching) favourites(fit)
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(LocalPalette.current.line))
                    apps(Modifier.weight(1f))
                }
            }
            searchBar()
        }
    }

    viewModel.sheet?.let { SheetHost(it, viewModel, widgets, actions) }
}

@Composable
private fun PinnedApps(
    apps: List<AppEntry>,
    fit: TopFit,
    onLaunch: (AppEntry) -> Unit,
    onMenu: (AppEntry) -> Unit,
) {
    if (apps.isEmpty()) return
    BoxWithConstraints {
        val iconSize = min(48.dp, maxWidth / PIN_COLUMNS * 0.8f)
        Column {
            apps.chunked(PIN_COLUMNS).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { app ->
                        key(app.key) {
                            AppCell(app, iconSize, fit.pinLabels, onLaunch, onMenu, Modifier.weight(1f).height(fit.pinRow.dp))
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
    Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ids.forEach { id ->
            key(id) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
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

@Composable
private fun OutlinedAction(text: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val palette = LocalPalette.current
    Box(
        Modifier.fillMaxWidth().height(42.dp)
            .background(palette.surface, ControlShape)
            .border(1.dp, palette.line, ControlShape)
            .interactive(press)
            .clickable(press, null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Label(text) }
}

@Composable
private fun SearchBar(
    query: String,
    section: String?,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
) {
    val palette = LocalPalette.current
    val hint = stringResource(R.string.search)
    Row(
        Modifier.fillMaxWidth().height(48.dp)
            .background(palette.surface, ControlShape)
            .border(1.dp, palette.line, ControlShape)
            .padding(start = 14.dp, end = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(R.drawable.ic_search, null)
        Spacer(Modifier.width(10.dp))
        if (section != null) {
            Label(section, Modifier.background(palette.soft, ControlShape).padding(horizontal = 8.dp, vertical = 4.dp))
            Spacer(Modifier.width(8.dp))
        }
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f).semantics { contentDescription = hint },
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
