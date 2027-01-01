package dev.hydralauncher

import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFitTest {
    private fun fit(available: Float, pinned: Int, widget: Float? = null, width: Float = 351f) =
        fitHome(available, width, pinned, widget, 88f)

    private fun HomeFit.total(pinned: Int, hasWidget: Boolean) = height(pinned) + if (hasWidget) widgetHeight + HOME_GAP else 0f

    @Test
    fun aRoomyPhoneChangesNothing() = assertEquals(HomeFit(1, 60f, 136f), fit(600f, 5, 136f))

    @Test
    fun linesMoveCloserBeforeTheySplitIntoColumns() {
        val closer = fit(480f, 10)
        assertEquals(1, closer.columns)
        assertEquals(48f, closer.rowHeight)
        val split = fit(400f, 10)
        assertEquals(2, split.columns)
        assertEquals(60f, split.rowHeight)
    }

    /** 360x640dp with ten pins and tall widgets. */
    @Test
    fun widgetsOnlyShrinkWhenColumnsAreNotEnough() {
        assertEquals(200f, fit(430f, 10, 200f, 300f).widgetHeight)
        val tight = fit(380f, 10, 200f, 300f)
        assertEquals(2, tight.columns)
        assertTrue(tight.widgetHeight in 88f..199f)
        assertFalse(tight.scrolls)
    }

    @Test
    fun scrollingIsTheLastResort() {
        val fit = fit(200f, 10, 200f)
        assertTrue(fit.scrolls)
        assertEquals(88f, fit.widgetHeight)
        assertTrue(fit.rowHeight >= 44f)
    }

    @Test
    fun namesNeverShareAWidthTooSmallForThem() {
        val fit = fit(200f, 10, width = 200f)
        assertEquals(1, fit.columns)
        assertTrue(fit.scrolls)
    }

    @Test
    fun aWideScreenUsesItsWidth() {
        assertEquals(2, fit(900f, 10, width = 700f).columns)
        assertEquals(1, fit(900f, 3, width = 700f).columns)
    }

    @Test
    fun whatDoesNotScrollAlwaysFitsAndCanBeHit() {
        for (width in listOf(250f, 351f, 700f)) for (widget in listOf(null, 88f, 136f, 200f)) for (height in 0..900 step 7) for (pinned in 0..MAX_PINNED) {
            val fit = fit(height.toFloat(), pinned, widget, width)
            if (fit.scrolls) continue
            assertTrue("$pinned in $height", fit.total(pinned, widget != null) <= height + 0.01f)
            assertTrue(fit.rowHeight >= 44f)
            assertTrue(ceil(pinned / fit.columns.toFloat()) * fit.columns >= pinned)
        }
    }

    @Test
    fun aSectionStartsBesideTheFingerButStaysOnScreen() {
        // Heading 36, lines 52: the middle of the first app is 62 below the start.
        assertEquals(238f, besideFinger(300f, 36f, 52f, 140f, 700f))
        assertEquals("Near the bottom it moves up until all of it shows", 560f, besideFinger(690f, 36f, 52f, 140f, 700f))
        assertEquals("Near the top it stays below the edge", 0f, besideFinger(10f, 36f, 52f, 140f, 700f))
        assertEquals("Longer than the screen, it starts at the top", 0f, besideFinger(500f, 36f, 52f, 900f, 700f))
    }
}
