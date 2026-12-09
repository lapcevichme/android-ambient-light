package com.lapcevichme.ambientlight.ambient

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DominantColorTrackerTest {

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun red(c: Int): Int = (c ushr 16) and 0xFF
    private fun green(c: Int): Int = (c ushr 8) and 0xFF
    private fun blue(c: Int): Int = c and 0xFF

    @Test
    fun firstUpdate_reportsExactColorImmediately() {
        val tracker = DominantColorTracker()
        val pixels = IntArray(16 * 16) { rgb(200, 100, 50) }

        val reported = tracker.update(pixels, 16, 16, CropBounds())

        assertNotNull(reported)
        assertEquals(200, red(reported!!))
        assertEquals(100, green(reported))
        assertEquals(50, blue(reported))
    }

    @Test
    fun cropExcludesBlackBarsFromAverage() {
        val tracker = DominantColorTracker()
        val w = 16
        val h = 16
        val pixels = IntArray(w * h) { idx ->
            val y = idx / w
            if (y < 4 || y >= 12) rgb(0, 0, 0) else rgb(240, 120, 60)
        }

        val reported = tracker.update(pixels, w, h, CropBounds(top = 0.25f, bottom = 0.25f))

        assertNotNull(reported)
        assertEquals(240, red(reported!!))
        assertEquals(120, green(reported))
        assertEquals(60, blue(reported))
    }

    @Test
    fun smallDriftBelowThreshold_doesNotTriggerReport() {
        val tracker = DominantColorTracker()
        val initial = IntArray(16 * 16) { rgb(100, 100, 100) }
        assertNotNull(tracker.update(initial, 16, 16, CropBounds()))

        // +1 channel change moves smoothed avg by 0.2 -> stays within < 2 levels of reported
        val tinyChange = IntArray(16 * 16) { rgb(101, 100, 100) }
        assertNull(tracker.update(tinyChange, 16, 16, CropBounds()))

        // Large jump drifts immediately beyond >= 2 levels
        val bigChange = IntArray(16 * 16) { rgb(200, 100, 100) }
        val reported = tracker.update(bigChange, 16, 16, CropBounds())
        assertNotNull(reported)
        assertEquals(120, red(reported!!))
    }

    @Test
    fun oledAlpha_suppressesNearBlackAndPreservesBrightColors() {
        val tracker = DominantColorTracker()
        assertEquals(255, tracker.computeOledAlpha(isOledMode = false))

        // Pure black -> alpha 0 in OLED mode
        val black = IntArray(16 * 16) { rgb(5, 5, 5) }
        tracker.update(black, 16, 16, CropBounds(), immediate = true)
        assertEquals(0, tracker.computeOledAlpha(isOledMode = true))

        // Mid-transition (~21/255 ≈ 0.0825, halfway between 0.055 and 0.11) -> partial alpha
        val darkGray = IntArray(16 * 16) { rgb(21, 21, 21) }
        tracker.update(darkGray, 16, 16, CropBounds(), immediate = true)
        val midAlpha = tracker.computeOledAlpha(isOledMode = true)
        assertTrue("Expected partial OLED alpha, got $midAlpha", midAlpha in 50..205)

        // Bright saturated blue -> max channel is high, full alpha 255
        val deepBlue = IntArray(16 * 16) { rgb(0, 0, 120) }
        tracker.update(deepBlue, 16, 16, CropBounds(), immediate = true)
        assertEquals(255, tracker.computeOledAlpha(isOledMode = true))
    }

    @Test
    fun reset_allowsImmediateReReportOnNextFrame() {
        val tracker = DominantColorTracker()
        val redFrame = IntArray(8 * 8) { rgb(220, 20, 20) }
        assertNotNull(tracker.update(redFrame, 8, 8, CropBounds()))
        assertNull(tracker.update(redFrame, 8, 8, CropBounds()))

        tracker.reset()
        val blueFrame = IntArray(8 * 8) { rgb(20, 20, 220) }
        val afterReset = tracker.update(blueFrame, 8, 8, CropBounds())
        assertNotNull(afterReset)
        // Must snap directly to blue rather than smoothing from previous red
        assertEquals(20, red(afterReset!!))
        assertEquals(220, blue(afterReset))
    }
}
