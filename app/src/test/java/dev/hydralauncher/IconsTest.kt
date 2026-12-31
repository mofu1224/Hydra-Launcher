package dev.hydralauncher

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ApplicationProvider
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParserFactory

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30])
class IconsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun AppIcon.pixel(x: Int, y: Int) = image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false).getPixel(x, y)

    /** A square symbol in the middle of an otherwise red icon. */
    private fun adaptive(symbol: Boolean) = AdaptiveIconDrawable(
        ColorDrawable(Color.RED), null, if (symbol) InsetDrawable(ColorDrawable(Color.BLUE), 0.4f) else null,
    )

    @Test
    fun appFilterEntriesMapAppsToDrawables() {
        val names = readAppFilter(
            XmlPullParserFactory.newInstance().newPullParser().apply {
                setInput(
                    StringReader(
                        """
                        <?xml version="1.0" encoding="utf-8"?>
                        <resources>
                            <iconback img1="back"/>
                            <item component="ComponentInfo{a.mail/a.mail.Main}" drawable="mail"/>
                            <item component="ComponentInfo{a.mail/a.mail.Main}" drawable="mail_again"/>
                            <item component="ComponentInfo{a.maps/.Main}" drawable="maps"/>
                            <item component=":BROWSER" drawable="browser"/>
                            <item component="ComponentInfo{broken" drawable="broken"/>
                            <item component="ComponentInfo{a.none/a.none.Main}"/>
                        </resources>
                        """.trimIndent(),
                    ),
                )
            },
        )
        assertEquals(mapOf(ComponentName("a.mail", "a.mail.Main") to "mail", ComponentName("a.maps", "a.maps.Main") to "maps"), names)
    }

    @Test
    fun missingAndUnsuitablePackagesAreNotPacks() {
        assertNull(IconPack.open(app, "not.installed"))
        assertNull(IconPack.open(app, app.packageName))
        assertNull(IconPack.label(app, "not.installed"))
    }

    @Test
    fun stylesSurviveStorage() {
        for (style in listOf(IconStyle.Original, IconStyle.Monochrome, IconStyle.Pack("a.pack"))) {
            assertEquals(style, IconStyle.of(style.id))
            PreferenceStore(app).update { it.copy(icons = style) }
            assertEquals(style, PreferenceStore(app).current.icons)
        }
        assertEquals(IconStyle.Original, IconStyle.of(null))
        assertEquals(IconStyle.Original, IconStyle.of("from a newer version"))
    }

    @Test
    fun grayIconsHaveNoColor() {
        val pixel = grayIcon(ColorDrawable(Color.RED), 48).pixel(24, 24)
        assertEquals(255, Color.alpha(pixel))
        assertEquals(Color.red(pixel), Color.blue(pixel))
        assertEquals(Color.red(pixel), Color.green(pixel))
    }

    @Test
    @Config(sdk = [34])
    fun everySingleColorIconHasTheSameCutCorner() {
        for (icon in listOf(grayIcon(adaptive(symbol = false), 100), grayIcon(ColorDrawable(Color.RED), 100))) {
            assertTrue(Color.alpha(icon.pixel(2, 2)) > 0)
            assertTrue(Color.alpha(icon.pixel(97, 2)) > 0)
            assertEquals(0, Color.alpha(icon.pixel(97, 97)))
        }
    }

    @Test
    @Config(sdk = [34])
    fun symbolsStandOutFromTheirPlate() {
        val icon = symbolIcon(adaptive(symbol = true), 100)!!
        assertTrue(icon.tinted)
        assertEquals(255, Color.alpha(icon.pixel(50, 50)))
        assertTrue(Color.alpha(icon.pixel(15, 50)) in 1..60)
        assertEquals(0, Color.alpha(icon.pixel(98, 98)))
        assertNull(symbolIcon(adaptive(symbol = false), 100))
        assertNull(symbolIcon(ColorDrawable(Color.RED), 100))
    }
}