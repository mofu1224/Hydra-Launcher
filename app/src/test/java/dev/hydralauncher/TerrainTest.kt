package dev.hydralauncher

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerrainTest {
    @Test
    fun aHillGetsAClosedRingAtTheRightHeight() {
        val ring = contour(20, 20, 6f) { x, y -> hypot(x - 10f, y - 10f) }
        assertTrue(ring.isNotEmpty())
        ring.forEach { assertEquals(6f, hypot(it.x1 - 10f, it.y1 - 10f), 0.1f) }
        // In a closed line, every point is where two segments meet.
        val ends = ring.flatMap { listOf(it.x1 to it.y1, it.x2 to it.y2) }
            .groupingBy { (x, y) -> Math.round(x * 100) to Math.round(y * 100) }.eachCount()
        assertTrue(ends.values.all { it % 2 == 0 })
    }

    @Test
    fun flatGroundHasNoLines() = assertEquals(emptyList<Segment>(), contour(8, 8, 1f) { _, _ -> 0f })

    @Test
    fun theGroundCoversTheDrawnLevels() {
        val heights = (0..120).flatMap { y -> (0..60).map { x -> groundHeight(x.toFloat(), y.toFloat()) } }
        assertTrue(heights.min() < -0.6f && heights.max() > 0.6f)
        assertTrue(heights.all { it in -1f..1f })
    }
}
