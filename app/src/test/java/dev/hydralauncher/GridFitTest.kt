package dev.hydralauncher

import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GridFitTest {
    private fun fit(count: Int, height: Float = 560f) = fitGrid(count, 356f, height, 16f)

    @Test
    fun fewAppsKeepLabels() {
        val fit = fit(12)
        assertTrue(fit.showLabels)
        assertFalse(fit.scrolls)
    }

    @Test
    fun spreadRowsFillTheSpaceButStayTogether() {
        val fit = fit(29)
        val rows = ceil(29f / fit.columns)
        val slightlyTaller = fit.height(29) + 60f
        assertEquals(slightlyTaller, fit.spread(29, slightlyTaller).cellHeight * rows, 0.1f)
        assertEquals(fit.cellHeight * 1.3f, fit.spread(29, 5_000f).cellHeight, 0.1f)
        assertEquals(fit.cellHeight, fit.spread(29, 10f).cellHeight, 0.1f)
    }

    @Test
    fun manyAppsDropLabelsBeforeScrolling() {
        val fit = fit(90)
        assertFalse(fit.showLabels)
        assertFalse(fit.scrolls)
    }

    @Test
    fun aFullPhoneStillFitsOneScreen() {
        val fit = fitGrid(150, 343f, 620f, 16f)
        assertFalse(fit.scrolls)
        assertTrue(fit.cellHeight >= 36f && 343f / fit.columns >= 36f)
    }

    @Test
    fun scrollsOnlyWhenIconsWouldBeTooSmall() {
        val fit = fit(400)
        assertTrue(fit.scrolls)
        assertTrue(356f / fit.columns >= 48f)
    }

    @Test
    fun nonScrollingGridsAlwaysFit() {
        for (height in listOf(120f, 300f, 560f, 800f)) {
            for (count in 1..250) {
                val fit = fit(count, height)
                if (!fit.scrolls) {
                    assertTrue("$count apps in $height", ceil(count / fit.columns.toFloat()) * fit.cellHeight <= height + 0.01f)
                }
            }
        }
    }

    @Test
    fun overviewReplacesScrollingWhenAllowed() {
        assertTrue(fitGrid(200, 356f, 420f, 16f).scrolls)
        val fit = fitGrid(200, 356f, 420f, 16f, allowOverview = true)
        assertFalse(fit.scrolls)
        assertTrue(fit.overview)
        assertTrue(ceil(200 / fit.columns.toFloat()) * fit.cellHeight <= 420.01f)
        assertTrue(fit.cellHeight >= 24f && 356f / fit.columns >= 24f)
    }

    @Test
    fun touchableIconsArePreferredToAnOverview() {
        assertFalse(fitGrid(90, 356f, 560f, 16f, allowOverview = true).overview)
    }

    private fun top(available: Float, apps: Int, width: Float, pinned: Int, widget: Float?): Pair<TopFit, GridFit> {
        fun grid(height: Float, overview: Boolean) = fitGrid(apps, width, height, 16f, overview)
        val top = fitTop(available, pinned, widget, 88f) { h, overview -> h > 0f && !grid(h, overview).scrolls }
        val pins = if (pinned > 0) ceil(pinned / 5f) * top.pinRow + 8f else 0f
        val rest = available - pins - if (widget != null) top.widgetHeight + 8f else 0f
        return top to grid(rest, true)
    }

    @Test
    fun aRoomyPhoneChangesNothing() {
        val (top, grid) = top(680f, 60, 343f, 5, 136f)
        assertEquals(TopFit(true, 136f), top)
        assertFalse(grid.scrolls || grid.overview)
    }

    /** 360x640dp with ten pins and tall widgets: about 410dp for pins, widgets and apps. */
    @Test
    fun aSmallPhoneFullOfPinsAndWidgetsStillFitsOneScreen() {
        val before = 410f - 2 * 80f - 8f - 200f - 8f
        assertTrue(fitGrid(80, 292f, before, 16f).scrolls)
        val (top, grid) = top(410f, 80, 292f, 10, 200f)
        assertFalse(top.pinLabels)
        assertTrue(top.widgetHeight in 88f..199f)
        assertFalse(grid.scrolls)
    }

    @Test
    fun widgetsKeepTheirHeightWhileAnOverviewFits() {
        val (top, grid) = top(600f, 110, 343f, 10, 200f)
        assertEquals(200f, top.widgetHeight)
        assertTrue(grid.overview)
        assertFalse(grid.scrolls)
    }

    @Test
    fun handlesEmptyAndTinyAreas() {
        assertFalse(fit(0).scrolls)
        assertEquals(1, fitGrid(5, 10f, 10f, 16f).columns)
    }
}
