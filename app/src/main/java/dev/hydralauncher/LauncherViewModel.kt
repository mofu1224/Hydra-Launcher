package dev.hydralauncher

import android.app.Application
import android.content.pm.LauncherApps
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Panels open over the home screen; nothing in the launcher navigates away from it. */
sealed interface Sheet {
    data class AppMenu(val key: String) : Sheet
    data object Settings : Sheet
    data class Rename(val key: String) : Sheet
    class AddItem(val request: LauncherApps.PinItemRequest) : Sheet
    data object WidgetPicker : Sheet
    data object IconPicker : Sheet
}

/** A change just made, and how to take it back. */
class Undo(val text: String, val restore: () -> Unit)

private const val MAX_FREQUENT = 10
private const val NEW_MILLIS = 3 * 24 * 60 * 60 * 1000L

/**
 * Whether an app installed at [installed] still counts as new. What was there before Hydra ([since]) doesn't:
 * on a phone that was just set up, that would be everything.
 */
fun isNew(installed: Long, since: Long, now: Long) = installed > since && now - installed in 0..NEW_MILLIS

fun cleanName(name: String) = name.replace(Regex("\\s+"), " ").trim()

class LauncherViewModel(application: Application) : AndroidViewModel(application) {
    private val catalog = AppCatalog(application)
    private val store = PreferenceStore(application)
    private val refresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var loadedLocale = Locale.getDefault()

    val preferences get() = store.current
    private var found by mutableStateOf<List<AppEntry>?>(null)
    private val installed by derivedStateOf {
        val names = preferences.names
        if (names.isEmpty()) found else found?.map { app -> names[app.key]?.let(app::named) ?: app }?.sortedWith(appOrder())
    }

    /** Taken on the way home and when a search starts, so apps don't shuffle under the finger that opens one. */
    private var usage by mutableStateOf(store.usage)

    var query by mutableStateOf("")
        private set

    /** Whether the full list is open instead of the pinned apps. */
    var listing by mutableStateOf(false)
        private set

    /** The part of the list picked on the index; null once the user scrolls on from there. */
    var section by mutableStateOf<String?>(null)
        private set
    var sheet by mutableStateOf<Sheet?>(null)

    var undo by mutableStateOf<Undo?>(null)
        private set

    /** Counts returns to the plain home screen, so the search box knows when to let go of focus. */
    var resets by mutableIntStateOf(0)
        private set

    val loaded get() = installed != null
    val isFiltering get() = query.isNotEmpty() || listing || sheet != null

    val visible by derivedStateOf { installed.orEmpty().filterNot { it.key in preferences.hidden } }
    val hidden by derivedStateOf { installed.orEmpty().filter { it.key in preferences.hidden } }
    val pinned by derivedStateOf {
        val byKey = visible.associateBy(AppEntry::key)
        preferences.pinned.orEmpty().mapNotNull(byKey::get)
    }
    val sections by derivedStateOf { visible.map(AppEntry::section).distinct() }

    /** The apps that match what was typed, best first. */
    val results by derivedStateOf {
        val typed = SearchQuery(query)
        if (typed.isEmpty) return@derivedStateOf emptyList()
        visible
            .mapNotNull { app -> app.terms.rank(typed)?.let { it to app } }
            .sortedWith(compareBy({ it.first }, { -(usage[it.second.key] ?: 0f) }))
            .map { it.second }
    }

    /** The result, if a sum was typed into the search box. */
    val sum by derivedStateOf { calculate(query) }

    /** What to offer before anything is typed: the apps opened most, pinned or not. */
    val frequent by derivedStateOf {
        visible.filter { it.key in usage }.sortedByDescending { usage[it.key] }.take(MAX_FREQUENT)
    }

    private val since = application.packageManager.getPackageInfo(application.packageName, 0).firstInstallTime

    /** Keys of apps installed lately and not opened from here yet. */
    val fresh by derivedStateOf {
        val now = System.currentTimeMillis()
        visible.filter { it.key !in usage && isNew(it.installed, since, now) }.mapTo(HashSet(), AppEntry::key)
    }

    init {
        viewModelScope.launch {
            merge(catalog.changes(), refresh).onStart { emit(Unit) }.collect {
                catalog.load(preferences.icons) { found = it }
                if (preferences.pinned == null) {
                    save { it.copy(pinned = catalog.suggestedPins(installed.orEmpty())) }
                }
                if (section !in sections) section = null
            }
        }
    }

    fun app(key: String) = installed?.firstOrNull { it.key == key }

    /** App names depend on the language, which can change while the process stays alive. */
    fun onLocale(locale: Locale) {
        if (locale == loadedLocale) return
        loadedLocale = locale
        reload()
    }

    fun reload() {
        refresh.tryEmit(Unit)
    }

    fun removeShortcut(app: AppEntry) {
        if (app.shortcut?.let(catalog::removeShortcut) == true) reload() else toast(R.string.error_shortcut)
    }

    fun recordLaunch(app: AppEntry) = store.recordLaunch(app.key)

    fun search(text: String) {
        if (query.isEmpty()) usage = store.usage
        undo = null
        query = text
        closeList()
    }

    /** Opens the full list, at [name] if given. */
    fun openList(name: String? = null) {
        listing = true
        section = name
        query = ""
        undo = null
    }

    fun leaveSection() {
        section = null
    }

    private fun closeList() {
        listing = false
        section = null
    }

    fun reset() {
        query = ""
        closeList()
        sheet = null
        undo = null
        usage = store.usage
        resets++
    }

    fun setDark(dark: Boolean?) = save { it.copy(dark = dark) }

    fun pin(key: String) {
        if (pinned.size >= MAX_PINNED) {
            toast(getApplication<Application>().getString(R.string.pin_limit, MAX_PINNED))
        } else {
            save { it.copy(pinned = it.pinned.orEmpty() - key + key) }
        }
    }

    fun unpin(key: String) {
        val place = preferences.pinned.orEmpty().indexOf(key)
        if (place < 0) return
        offerUndo(R.string.unpinned, key, change = { it.copy(pinned = it.pinned.orEmpty() - key) }) {
            val others = it.pinned.orEmpty() - key
            it.copy(pinned = others.take(place) + key + others.drop(place))
        }
    }

    fun movePin(key: String, offset: Int) {
        val keys = pinned.map(AppEntry::key)
        val neighbour = keys.getOrNull(keys.indexOf(key) + offset) ?: return
        orderPins(keys.map { if (it == key) neighbour else if (it == neighbour) key else it })
    }

    /** Pins that are missing right now, say from a paused profile, keep their place. */
    fun orderPins(keys: List<String>) {
        val next = keys.iterator()
        save { saved -> saved.copy(pinned = saved.pinned.orEmpty().map { if (it in keys) next.next() else it }) }
    }

    fun isRenamed(key: String) = key in preferences.names

    /** A blank name, or the one the app came with, removes the custom name. */
    fun rename(key: String, name: String) {
        val clean = cleanName(name)
        val original = found?.firstOrNull { it.key == key }?.label
        save { it.copy(names = if (clean.isEmpty() || clean == original) it.names - key else it.names + (key to clean)) }
        if (section !in sections) section = null
    }

    fun hide(key: String) =
        offerUndo(R.string.app_hidden, key, change = { it.copy(hidden = it.hidden + key) }) { it.copy(hidden = it.hidden - key) }

    private fun offerUndo(@StringRes text: Int, key: String, change: (Preferences) -> Preferences, back: (Preferences) -> Preferences) {
        val name = app(key)?.label ?: return
        if (save(change)) undo = Undo(getApplication<Application>().getString(text, name)) { save(back) }
    }

    fun dismissUndo() {
        undo = null
    }

    fun unhide(key: String) = save { it.copy(hidden = it.hidden - key) }

    fun setIcons(style: IconStyle) {
        if (save { it.copy(icons = style) }) reload()
    }

    fun setWidgetHeight(height: WidgetHeight) = save { it.copy(widgetHeight = height) }

    fun addWidget(id: Int) = save { it.copy(widgets = it.widgets + id) }

    fun removeWidget(id: Int) = save { it.copy(widgets = it.widgets - id) }

    fun saveSettings(target: Uri) {
        val text = preferences.toFile()
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                attempt {
                    // "wt" also cuts off what is left of a longer file being replaced.
                    resolver.openOutputStream(target, "wt")?.use { it.write(text.toByteArray()) }
                }
            }
            toast(if (saved == null) R.string.error_settings_save else R.string.settings_saved)
        }
    }

    fun loadSettings(source: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                attempt { resolver.openInputStream(source)?.use(::readSettingsText) }
            }
            val loaded = text?.let(preferences::withFile)
            if (loaded == null) {
                toast(R.string.error_settings_load)
            } else if (save { loaded }) {
                reload()
                toast(R.string.settings_loaded)
            }
        }
    }

    private val resolver get() = getApplication<Application>().contentResolver

    /** File providers are other apps, and can fail in any of these ways. */
    private fun <T> attempt(action: () -> T?): T? = try {
        action()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    private fun save(change: (Preferences) -> Preferences): Boolean =
        store.update(change).also { saved -> if (!saved) toast(R.string.error_save) }

    fun toast(@StringRes message: Int) = toast(getApplication<Application>().getString(message))

    private fun toast(message: String) =
        Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
}
