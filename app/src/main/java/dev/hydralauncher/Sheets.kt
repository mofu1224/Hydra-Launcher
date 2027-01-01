package dev.hydralauncher

import android.appwidget.AppWidgetProviderInfo
import android.content.pm.LauncherApps
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val SHEET_EDGE = 18.dp

@Composable
fun SheetHost(
    sheet: Sheet,
    viewModel: LauncherViewModel,
    widgets: WidgetController,
    actions: SystemActions,
    settingsFile: SettingsFile,
) {
    val close = { viewModel.sheet = null }
    when (sheet) {
        is Sheet.AppMenu -> {
            val app = viewModel.app(sheet.key)
            if (app == null) LaunchedEffect(sheet) { close() } else AppMenu(app, viewModel, actions, close)
        }
        Sheet.Settings -> SettingsSheet(viewModel, widgets, actions, settingsFile, close)
        Sheet.WidgetPicker -> WidgetPicker(viewModel, widgets, close)
        Sheet.IconPicker -> IconPicker(viewModel, close)
        is Sheet.AddItem -> AddItem(sheet.request, viewModel, widgets, actions, close)
        is Sheet.Rename -> {
            val app = viewModel.app(sheet.key)
            if (app == null) LaunchedEffect(sheet) { close() } else RenameSheet(app, viewModel, close)
        }
    }
}

@Composable
private fun AddItem(
    request: LauncherApps.PinItemRequest,
    viewModel: LauncherViewModel,
    widgets: WidgetController,
    actions: SystemActions,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val widget = remember(request) { request.getAppWidgetProviderInfo(context) }
    if (widget != null) {
        val icon = viewModel.visible.firstOrNull { it.component.packageName == widget.provider.packageName }?.icon
        SheetFrame(widgets.name(widget), close, icon) {
            if (viewModel.preferences.widgets.size < MAX_WIDGETS) {
                item { SheetRow(stringResource(R.string.add_widget)) { close(); widgets.add(widget, request) } }
            } else {
                item {
                    Label(
                        stringResource(R.string.widgets_full, MAX_WIDGETS),
                        Modifier.padding(SHEET_EDGE),
                        color = LocalPalette.current.muted,
                        maxLines = 3,
                    )
                }
            }
            item { SheetRow(stringResource(R.string.cancel), onClick = close) }
        }
        return
    }
    val shortcut = request.shortcutInfo ?: return
    val name = (shortcut.shortLabel ?: shortcut.longLabel ?: shortcut.id).toString()
    SheetFrame(name, close, remember(request) { actions.shortcutIcon(shortcut) }) {
        item {
            SheetRow(stringResource(R.string.add_shortcut)) {
                close()
                actions.accept(request)
                viewModel.reload()
            }
        }
        item { SheetRow(stringResource(R.string.cancel), onClick = close) }
    }
}

@Composable
private fun RenameSheet(app: AppEntry, viewModel: LauncherViewModel, close: () -> Unit) {
    val palette = LocalPalette.current
    val title = stringResource(R.string.rename)
    val focus = remember { FocusRequester() }
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(app.label, TextRange(0, app.label.length)))
    }
    val save = { close(); viewModel.rename(app.key, name.text) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    SheetFrame(title, close, app.icon) {
        item {
            BasicTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.padding(SHEET_EDGE).fillMaxWidth().focusRequester(focus)
                    .semantics { contentDescription = title },
                singleLine = true,
                textStyle = TextStyle(color = palette.text, fontSize = 16.sp),
                cursorBrush = SolidColor(palette.text),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                decorationBox = { field ->
                    Box(
                        Modifier.height(48.dp).background(palette.page, ControlShape)
                            .border(1.dp, palette.muted, ControlShape).padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) { field() }
                },
            )
        }
        item { SheetRow(stringResource(R.string.save), onClick = save) }
        if (viewModel.isRenamed(app.key)) {
            item { SheetRow(stringResource(R.string.original_name)) { close(); viewModel.rename(app.key, "") } }
        }
    }
}

@Composable
private fun AppMenu(app: AppEntry, viewModel: LauncherViewModel, actions: SystemActions, close: () -> Unit) {
    val shortcuts by produceState(emptyList<AppShortcut>(), app.key) {
        value = if (app.shortcut != null) emptyList() else withContext(Dispatchers.IO) { actions.shortcuts(app) }
    }
    val pins = viewModel.pinned.map(AppEntry::key)
    val position = pins.indexOf(app.key)
    SheetFrame(app.label, close, app.icon) {
        items(shortcuts, key = { it.info.id }) { shortcut ->
            SheetRow(shortcut.label, icon = shortcut.icon) { close(); actions.launch(shortcut) }
        }
        if (shortcuts.isNotEmpty()) item { Divider() }
        if (position >= 0) {
            item { SheetRow(stringResource(R.string.unpin)) { close(); viewModel.unpin(app.key) } }
            // Moving keeps the menu open so an app can go several places at once.
            if (position > 0) {
                item { SheetRow(stringResource(R.string.move_earlier)) { viewModel.movePin(app.key, -1) } }
            }
            if (position < pins.lastIndex) {
                item { SheetRow(stringResource(R.string.move_later)) { viewModel.movePin(app.key, 1) } }
            }
        } else {
            item { SheetRow(stringResource(R.string.pin)) { close(); viewModel.pin(app.key) } }
        }
        item { SheetRow(stringResource(R.string.rename)) { viewModel.sheet = Sheet.Rename(app.key) } }
        item { SheetRow(stringResource(R.string.hide)) { close(); viewModel.hide(app.key) } }
        item { SheetRow(stringResource(R.string.app_info)) { close(); actions.showAppInfo(app) } }
        if (app.shortcut != null) {
            item { SheetRow(stringResource(R.string.remove_shortcut)) { close(); viewModel.removeShortcut(app) } }
        } else {
            item { SheetRow(stringResource(R.string.uninstall)) { close(); actions.uninstall(app) } }
        }
    }
}

@Composable
private fun SettingsSheet(
    viewModel: LauncherViewModel,
    widgets: WidgetController,
    actions: SystemActions,
    settingsFile: SettingsFile,
    close: () -> Unit,
) {
    val preferences = viewModel.preferences
    val hidden = viewModel.hidden
    val context = LocalContext.current
    val dotsAllowed = remember { NotificationDots.isAllowed(context) }
    SheetFrame(stringResource(R.string.settings), close) {
        item {
            Choice(
                title = stringResource(R.string.theme),
                options = listOf(
                    null to R.string.theme_system,
                    false to R.string.state_light,
                    true to R.string.state_dark,
                ),
                selected = preferences.dark,
                onSelect = { viewModel.setDark(it) },
            )
        }
        item {
            val current = when (val style = preferences.icons) {
                IconStyle.Original -> stringResource(R.string.icons_original)
                IconStyle.Monochrome -> stringResource(R.string.icons_monochrome)
                is IconStyle.Pack -> remember(style) { IconPack.label(context, style.packageName) }
                    ?: stringResource(R.string.icons_original)
            }
            SheetRow(stringResource(R.string.icons), detail = current) { viewModel.sheet = Sheet.IconPicker }
        }
        item {
            val state = stringResource(if (dotsAllowed) R.string.dots_on else R.string.dots_off)
            SheetRow(stringResource(R.string.notification_dots), detail = state) { close(); actions.openNotificationAccess() }
        }
        item { SheetRow(stringResource(R.string.set_default_home)) { close(); actions.openHomeSettings() } }
        item { SectionTitle(stringResource(R.string.widgets), stringResource(R.string.widget_limit, MAX_WIDGETS)) }
        items(preferences.widgets) { id ->
            val name = remember(id) { widgets.info(id)?.let(widgets::name) }
                ?: stringResource(R.string.unavailable_widget)
            SheetRow(name, detail = stringResource(R.string.remove)) { widgets.remove(id) }
        }
        if (preferences.widgets.size < MAX_WIDGETS) {
            item { SheetRow(stringResource(R.string.add_widget)) { viewModel.sheet = Sheet.WidgetPicker } }
        }
        if (preferences.widgets.isNotEmpty()) {
            item {
                Choice(
                    title = stringResource(R.string.widget_height),
                    options = listOf(
                        WidgetHeight.SMALL to R.string.height_small,
                        WidgetHeight.MEDIUM to R.string.height_medium,
                        WidgetHeight.LARGE to R.string.height_large,
                    ),
                    selected = preferences.widgetHeight,
                    onSelect = { viewModel.setWidgetHeight(it) },
                )
            }
        }
        item { SectionTitle(stringResource(R.string.hidden_apps)) }
        if (hidden.isEmpty()) {
            item {
                Label(
                    stringResource(R.string.no_hidden_apps),
                    Modifier.padding(horizontal = SHEET_EDGE, vertical = 8.dp),
                    color = LocalPalette.current.muted,
                    maxLines = 3,
                )
            }
        }
        items(hidden, key = AppEntry::key) { app ->
            SheetRow(app.label, icon = app.icon, detail = stringResource(R.string.show_again)) { viewModel.unhide(app.key) }
        }
        item { SectionTitle(stringResource(R.string.settings_file), stringResource(R.string.settings_file_detail)) }
        item { SheetRow(stringResource(R.string.save_settings)) { close(); settingsFile.save() } }
        item { SheetRow(stringResource(R.string.load_settings)) { close(); settingsFile.load() } }
    }
}

@Composable
private fun IconPicker(viewModel: LauncherViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val packs by produceState<List<IconPack.Info>?>(null) {
        value = withContext(Dispatchers.IO) { IconPack.installed(context) }
    }
    val current = viewModel.preferences.icons
    @Composable
    fun Option(style: IconStyle, name: String) {
        val selected = style == current
        SheetRow(name, detail = if (selected) stringResource(R.string.in_use) else null) {
            close()
            viewModel.setIcons(style)
        }
    }
    SheetFrame(stringResource(R.string.icons), close) {
        item { Option(IconStyle.Original, stringResource(R.string.icons_original)) }
        item { Option(IconStyle.Monochrome, stringResource(R.string.icons_monochrome)) }
        items(packs.orEmpty(), key = { it.packageName }) { Option(IconStyle.Pack(it.packageName), it.label) }
        if (packs?.isEmpty() == true) {
            item {
                Label(
                    stringResource(R.string.no_icon_packs),
                    Modifier.padding(SHEET_EDGE),
                    color = LocalPalette.current.muted,
                    maxLines = 3,
                )
            }
        }
    }
}

private class WidgetChoice(val info: AppWidgetProviderInfo, val name: String, val app: String)

@Composable
private fun WidgetPicker(viewModel: LauncherViewModel, widgets: WidgetController, close: () -> Unit) {
    val choices by produceState(emptyList<WidgetChoice>()) {
        value = withContext(Dispatchers.IO) {
            widgets.providers().map { WidgetChoice(it, widgets.name(it), widgets.appName(it)) }
        }
    }
    val icons = viewModel.visible.filter { it.shortcut == null }.associate { it.component.packageName to it.icon }
    SheetFrame(stringResource(R.string.add_widget), close) {
        items(choices) { choice ->
            SheetRow(
                text = choice.name,
                icon = icons[choice.info.provider.packageName],
                detail = choice.app.takeIf { it != choice.name },
            ) {
                close()
                widgets.add(choice.info)
            }
        }
    }
}

/** The options share the width under their title, where long words and large text have room. */
@Composable
private fun <T> Choice(title: String, options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = SHEET_EDGE, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Label(title, size = 16.sp)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (option, name) ->
                val press = remember { MutableInteractionSource() }
                val active = option == selected
                Box(
                    Modifier.weight(1f).heightIn(min = 44.dp).fillMaxHeight()
                        .background(if (active) palette.accent else palette.page, ControlShape)
                        .border(1.dp, if (active) palette.onAccent else palette.line, ControlShape)
                        .interactive(press)
                        .selectable(active, press, null, role = Role.RadioButton) { onSelect(option) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Label(
                        stringResource(name),
                        size = 14.sp,
                        color = if (active) palette.onAccent else palette.text,
                        weight = if (active) FontWeight.Bold else FontWeight.Normal,
                        align = TextAlign.Center,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetFrame(title: String, onClose: () -> Unit, icon: AppIcon? = null, content: LazyListScope.() -> Unit) {
    val palette = LocalPalette.current
    val close by rememberUpdatedState(onClose)
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { close() } }
                .safeDrawingPadding()
                .padding(16.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                shown,
                enter = fadeIn(tween(140)) + slideInVertically(tween(180, easing = LinearOutSlowInEasing)) { it / 8 },
            ) {
                Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures { } }
                        .background(palette.surface, SheetShape)
                        .border(1.dp, palette.line, SheetShape),
                ) {
                    SheetTitle(title, icon, onClose)
                    Divider()
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 640.dp),
                        contentPadding = PaddingValues(vertical = 6.dp),
                        content = content,
                    )
                }
            }
        }
    }
}

/** Set like the clock: a yellow bar and large letters. */
@Composable
private fun SheetTitle(title: String, icon: AppIcon?, onClose: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = SHEET_EDGE, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(width = 6.dp, height = 28.dp).background(palette.accent).border(1.dp, palette.onAccent))
        if (icon != null) AppImage(icon, Modifier.size(36.dp))
        Label(title, Modifier.weight(1f).semantics { heading() }, size = 20.sp, weight = FontWeight.Bold)
        IconButton(R.drawable.ic_close, stringResource(R.string.close), onClose)
    }
}

@Composable
private fun Divider() = Spacer(Modifier.fillMaxWidth().height(1.dp).background(LocalPalette.current.line))

@Composable
private fun SectionTitle(text: String, detail: String? = null) = Column(
    Modifier.padding(start = SHEET_EDGE - 6.dp, end = SHEET_EDGE - 6.dp, top = 20.dp, bottom = 4.dp),
) {
    Heading(text, count = null, Modifier.semantics(mergeDescendants = true) { heading() })
    if (detail != null) Label(detail, Modifier.padding(horizontal = 6.dp, vertical = 4.dp), size = 13.sp, color = LocalPalette.current.muted, maxLines = 2)
}

@Composable
private fun SheetRow(text: String, icon: AppIcon? = null, detail: String? = null, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = LIST_ROW.dp)
            .interactive(press)
            .clickable(press, null, role = Role.Button, onClick = onClick)
            .padding(horizontal = SHEET_EDGE, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) AppImage(icon, Modifier.size(32.dp))
        Label(text, Modifier.weight(1f), size = 16.sp, maxLines = 2)
        if (detail != null) Label(detail, Modifier.widthIn(max = 140.dp), size = 13.sp, color = LocalPalette.current.muted)
    }
}
