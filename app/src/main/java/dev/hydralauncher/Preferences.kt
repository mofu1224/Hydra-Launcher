package dev.hydralauncher

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

const val MAX_PINNED = 10
const val MAX_WIDGETS = 2

enum class WidgetHeight(val dp: Int) { SMALL(88), MEDIUM(136), LARGE(200) }

/** [dark] is null until the user picks a theme; the system setting applies until then. */
data class Preferences(
    val dark: Boolean? = null,
    val pinned: List<String>? = null,
    val hidden: Set<String> = emptySet(),
    val widgets: List<Int> = emptyList(),
    val widgetHeight: WidgetHeight = WidgetHeight.MEDIUM,
)

class PreferenceStore(context: Context) {
    private val file = context.getSharedPreferences("home", Context.MODE_PRIVATE)

    var current by mutableStateOf(read())
        private set

    /** Returns false, leaving [current] untouched, if the change could not be written. */
    @SuppressLint("ApplySharedPref", "UseKtx")
    fun update(change: (Preferences) -> Preferences): Boolean {
        val next = change(current)
        if (next == current) return true
        val editor = file.edit()
            .putString("pinned", next.pinned?.joinToString("\n"))
            .putString("hidden", next.hidden.joinToString("\n"))
            .putString("widgets", next.widgets.joinToString("\n"))
            .putString("widgetHeight", next.widgetHeight.name)
        if (next.dark == null) editor.remove("dark") else editor.putBoolean("dark", next.dark)
        if (!editor.commit()) return false
        current = next
        return true
    }

    private fun lines(name: String) = file.getString(name, null)?.split("\n")?.filter(String::isNotEmpty)

    private fun read() = Preferences(
        dark = if (file.contains("dark")) file.getBoolean("dark", false) else null,
        pinned = lines("pinned"),
        hidden = lines("hidden").orEmpty().toSet(),
        widgets = lines("widgets").orEmpty().mapNotNull(String::toIntOrNull),
        widgetHeight = WidgetHeight.entries.firstOrNull { it.name == file.getString("widgetHeight", null) }
            ?: WidgetHeight.MEDIUM,
    )
}
