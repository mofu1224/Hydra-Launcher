package dev.hydralauncher

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SettingsFileTest {
    private val full = Preferences(
        dark = true,
        pinned = listOf("b/B#0", "a/A#0"),
        hidden = setOf("c/C#0"),
        names = mapOf("a/A#0" to "名前 \"1\""),
        widgets = listOf(7),
        widgetHeight = WidgetHeight.LARGE,
        icons = IconStyle.Pack("a.pack"),
    )

    @Test
    fun everythingButWidgetsComesBack() {
        assertEquals(full.copy(widgets = listOf(3)), Preferences(widgets = listOf(3)).withFile(full.toFile()))
        assertEquals(Preferences(pinned = emptyList()), full.copy(widgets = emptyList()).withFile(Preferences().toFile()))
    }

    @Test
    fun otherFilesAreRefused() {
        for (text in listOf("", "hello", "[]", "{}", """{"format":"other","version":1}""")) assertNull(full.withFile(text))
        assertNull("From a later version", full.withFile(full.toFile().replace("\"version\": 1", "\"version\": 2")))
        assertNull(readSettingsText(ByteArrayInputStream(ByteArray(2_000_000))))
        assertEquals("名前", readSettingsText(ByteArrayInputStream("名前".toByteArray())))
    }

    @Test
    fun oddContentsCannotBreakTheStore() {
        val pins = (1..30).joinToString { "\"p$it\"" }
        val read = full.withFile(
            """{"format":"hydra-launcher-settings","version":1,"pinned":["x\ny","p1",$pins],"hidden":["a\tb","","h"],
            "names":{"k\nk":"bad","blank":"  ","ok":"two\nlines"},"icons":"pack:a\nb","widgetHeight":"HUGE","theme":5}""",
        )!!
        assertEquals((1..MAX_PINNED).map { "p$it" }, read.pinned)
        assertEquals(setOf("h"), read.hidden)
        assertEquals(mapOf("ok" to "two lines"), read.names)
        assertEquals(IconStyle.Original, read.icons)
        assertEquals(full.widgetHeight, read.widgetHeight)
        assertNull(read.dark)
    }
}
