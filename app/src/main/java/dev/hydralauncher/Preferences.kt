package dev.hydralauncher

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

const val MAX_PINNED = 10
const val MAX_WIDGETS = 2

enum class WidgetHeight(val dp: Int) { SMALL(88), MEDIUM(136), LARGE(200) }

/** [dark] is null until the user picks a theme; the system setting applies until then. */
data class Preferences(
    val dark: Boolean? = null,
    val pinned: List<String>? = null,
    val hidden: Set<String> = emptySet(),
    /** Names the user gave to apps, by key. */
    val names: Map<String, String> = emptyMap(),
    val widgets: List<Int> = emptyList(),
    val widgetHeight: WidgetHeight = WidgetHeight.MEDIUM,
    val icons: IconStyle = IconStyle.Original,
)

/** Usage after opening [key] once more. */
fun fadeUsage(usage: Map<String, Float>, key: String): Map<String, Float> =
    (usage.mapValues { it.value * 0.97f } + (key to (usage[key] ?: 0f) * 0.97f + 1f)).filterValues { it > 0.05f }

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
            .putString("names", next.names.toLines())
            .putString("widgets", next.widgets.joinToString("\n"))
            .putString("widgetHeight", next.widgetHeight.name)
            .putString("icons", next.icons.id)
        if (next.dark == null) editor.remove("dark") else editor.putBoolean("dark", next.dark)
        if (!editor.commit()) return false
        current = next
        return true
    }

    private val usageFile = context.getSharedPreferences("usage", Context.MODE_PRIVATE)

    /** How much each app has been opened. Older launches fade, so this follows habits and stays short. */
    var usage: Map<String, Float> = usageFile.getString("scores", null).orEmpty().split("\n").toPairs()
        .mapNotNull { (key, score) -> score.toFloatOrNull()?.let { key to it } }.toMap()
        private set

    fun recordLaunch(key: String) {
        usage = fadeUsage(usage, key)
        usageFile.edit { putString("scores", usage.mapValues { it.value.toString() }.toLines()) }
    }

    private fun lines(name: String) = file.getString(name, null)?.split("\n")?.filter(String::isNotEmpty)

    private fun Map<String, String>.toLines() = entries.joinToString("\n") { "${it.key}\t${it.value}" }

    private fun List<String>.toPairs() = filter { '\t' in it }.map { it.substringBefore('\t') to it.substringAfter('\t') }

    private fun read() = Preferences(
        dark = if (file.contains("dark")) file.getBoolean("dark", false) else null,
        pinned = lines("pinned"),
        hidden = lines("hidden").orEmpty().toSet(),
        names = lines("names").orEmpty().toPairs().toMap(),
        widgets = lines("widgets").orEmpty().mapNotNull(String::toIntOrNull),
        widgetHeight = WidgetHeight.entries.firstOrNull { it.name == file.getString("widgetHeight", null) }
            ?: WidgetHeight.MEDIUM,
        icons = IconStyle.of(file.getString("icons", null)),
    )
}
