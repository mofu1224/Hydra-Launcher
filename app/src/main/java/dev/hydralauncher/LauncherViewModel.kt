package dev.hydralauncher

import android.app.Application
import android.content.pm.LauncherApps
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/** Panels open over the home screen; nothing in the launcher navigates away from it. */
sealed interface Sheet {
    data class AppMenu(val key: String) : Sheet
    data object Settings : Sheet
    class AddShortcut(val request: LauncherApps.PinItemRequest) : Sheet
    data object WidgetPicker : Sheet
}

class LauncherViewModel(application: Application) : AndroidViewModel(application) {
    private val catalog = AppCatalog(application)
    private val store = PreferenceStore(application)
    private val refresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var loadedLocale = Locale.getDefault()

    val preferences get() = store.current
    private var installed by mutableStateOf<List<AppEntry>?>(null)

    var query by mutableStateOf("")
        private set
    var section by mutableStateOf<String?>(null)
        private set
    var sheet by mutableStateOf<Sheet?>(null)

    /** Counts returns to the plain home screen, so the search box knows when to let go of focus. */
    var resets by mutableIntStateOf(0)
        private set

    val loaded get() = installed != null
    val isFiltering get() = query.isNotEmpty() || section != null || sheet != null

    val visible by derivedStateOf { installed.orEmpty().filterNot { it.key in preferences.hidden } }
    val hidden by derivedStateOf { installed.orEmpty().filter { it.key in preferences.hidden } }
    val pinned by derivedStateOf {
        val byKey = visible.associateBy(AppEntry::key)
        preferences.pinned.orEmpty().mapNotNull(byKey::get)
    }
    val sections by derivedStateOf { visible.map(AppEntry::section).distinct() }

    /** Everything the app field shows when nothing narrows it. */
    val unpinned by derivedStateOf {
        pinned.mapTo(HashSet(), AppEntry::key).let { keys -> visible.filterNot { it.key in keys } }
    }

    /** What the app field shows: search results, one section, or every app that isn't pinned. */
    val field by derivedStateOf {
        val typed = SearchQuery(query)
        val chosen = section
        when {
            !typed.isEmpty -> visible
                .mapNotNull { app -> app.terms.rank(typed)?.let { it to app } }
                .sortedBy { it.first }
                .map { it.second }
            chosen != null -> visible.filter { it.section == chosen }
            else -> unpinned
        }
    }

    init {
        viewModelScope.launch {
            merge(catalog.changes(), refresh).onStart { emit(Unit) }.collect {
                catalog.load { installed = it }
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

    fun search(text: String) {
        query = text
        section = null
    }

    fun showSection(name: String?) {
        section = name
        query = ""
    }

    fun reset() {
        query = ""
        section = null
        sheet = null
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

    fun unpin(key: String) = save { it.copy(pinned = it.pinned.orEmpty() - key) }

    fun movePin(key: String, offset: Int) {
        val keys = pinned.map(AppEntry::key)
        val neighbour = keys.getOrNull(keys.indexOf(key) + offset) ?: return
        save { saved ->
            saved.copy(pinned = saved.pinned.orEmpty().map { if (it == key) neighbour else if (it == neighbour) key else it })
        }
    }

    fun hide(key: String) = save { it.copy(hidden = it.hidden + key) }

    fun unhide(key: String) = save { it.copy(hidden = it.hidden - key) }

    fun setWidgetHeight(height: WidgetHeight) = save { it.copy(widgetHeight = height) }

    fun addWidget(id: Int) = save { it.copy(widgets = it.widgets + id) }

    fun removeWidget(id: Int) = save { it.copy(widgets = it.widgets - id) }

    private fun save(change: (Preferences) -> Preferences): Boolean =
        store.update(change).also { saved -> if (!saved) toast(R.string.error_save) }

    fun toast(@StringRes message: Int) = toast(getApplication<Application>().getString(message))

    private fun toast(message: String) =
        Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
}
