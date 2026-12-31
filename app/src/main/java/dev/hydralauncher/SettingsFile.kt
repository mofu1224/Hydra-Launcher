package dev.hydralauncher

import android.content.ActivityNotFoundException
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val FORMAT = "hydra-launcher-settings"
private const val VERSION = 1
private const val MAX_ENTRIES = 5_000
private const val MAX_BYTES = 1 shl 20

/** Everything but the widgets, whose ids only mean something on this device. */
fun Preferences.toFile(): String = JSONObject()
    .put("format", FORMAT)
    .put("version", VERSION)
    .put("theme", when (dark) { null -> "system"; true -> "dark"; false -> "light" })
    .put("icons", icons.id)
    .put("widgetHeight", widgetHeight.name)
    .put("pinned", JSONArray(pinned.orEmpty()))
    .put("hidden", JSONArray(hidden))
    .put("names", JSONObject(names))
    .toString(2)

/** These preferences with the contents of a settings file, or null if [text] isn't one this version can read. */
fun Preferences.withFile(text: String): Preferences? {
    val file = try {
        JSONObject(text)
    } catch (_: JSONException) {
        return null
    }
    if (file.optString("format") != FORMAT || file.optInt("version") !in 1..VERSION) return null
    val names = file.optJSONObject("names") ?: JSONObject()
    return copy(
        dark = when (file.optString("theme")) { "dark" -> true; "light" -> false; else -> null },
        icons = IconStyle.of(file.optString("icons").takeIf(::isStorable)),
        widgetHeight = WidgetHeight.entries.firstOrNull { it.name == file.optString("widgetHeight") } ?: widgetHeight,
        pinned = file.keys("pinned").distinct().take(MAX_PINNED),
        hidden = file.keys("hidden").toSet(),
        names = names.keys().asSequence().take(MAX_ENTRIES).filter(::isStorable)
            .associateWith { cleanName(names.optString(it)) }.filterValues(String::isNotEmpty),
    )
}

/** The preferences are stored as lines of tab-separated fields; no real app key contains either. */
private fun isStorable(key: String) = key.isNotEmpty() && key.none(Char::isISOControl)

private fun JSONObject.keys(name: String): List<String> {
    val array = optJSONArray(name) ?: return emptyList()
    return (0 until minOf(array.length(), MAX_ENTRIES)).map { array.optString(it) }.filter(::isStorable)
}

/** The text of a settings file, or null if it is far too long to be one. */
fun readSettingsText(input: InputStream): String? {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(8_192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return result.toString("UTF-8")
        result.write(buffer, 0, count)
        if (result.size() > MAX_BYTES) return null
    }
}

/** Lets the user pick where settings are saved to or loaded from. */
class SettingsFile(activity: ComponentActivity, private val viewModel: LauncherViewModel) {
    private val create = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) viewModel.saveSettings(it)
    }

    private val open = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) viewModel.loadSettings(it)
    }

    fun save() = create.start("hydra-settings.json")

    /** Some file providers don't recognize JSON, so the contents decide instead of the type. */
    fun load() = open.start(arrayOf("*/*"))

    private fun <T> ActivityResultLauncher<T>.start(input: T) = try {
        launch(input)
    } catch (_: ActivityNotFoundException) {
        viewModel.toast(R.string.error_no_handler)
    }
}
