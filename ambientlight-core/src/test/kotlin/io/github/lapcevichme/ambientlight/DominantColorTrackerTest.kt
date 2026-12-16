package io.github.lapcevichme.ambientlight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

        val reported = tracker.update(pixels, 16, 16, AmbientCropBounds.None)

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

        val reported = tracker.update(pixels, w, h, AmbientCropBounds(top = 0.25f, bottom = 0.25f))

        assertNotNull(reported)
        assertEquals(240, red(reported!!))
        assertEquals(120, green(reported))
        assertEquals(60, blue(reported))
    }

    @Test
    fun smallDriftBelowThreshold_doesNotTriggerReport() {
        val tracker = DominantColorTracker()
        val initial = IntArray(16 * 16) { rgb(100, 100, 100) }
        assertNotNull(tracker.update(initial, 16, 16, AmbientCropBounds.None))

        // +1 channel change moves smoothed avg by 0.2 -> stays within < 2 levels of reported
        val tinyChange = IntArray(16 * 16) { rgb(101, 100, 100) }
        assertNull(tracker.update(tinyChange, 16, 16, AmbientCropBounds.None))

        // Large jump drifts immediately beyond >= 2 levels
        val bigChange = IntArray(16 * 16) { rgb(200, 100, 100) }
        val reported = tracker.update(bigChange, 16, 16, AmbientCropBounds.None)
        assertNotNull(reported)
        assertEquals(120, red(reported!!))
    }

    @Test
    fun reset_allowsImmediateReReportOnNextFrame() {
        val tracker = DominantColorTracker()
        val redFrame = IntArray(8 * 8) { rgb(220, 20, 20) }
        assertNotNull(tracker.update(redFrame, 8, 8, AmbientCropBounds.None))
        assertNull(tracker.update(redFrame, 8, 8, AmbientCropBounds.None))

        tracker.reset()
        val blueFrame = IntArray(8 * 8) { rgb(20, 20, 220) }
        val afterReset = tracker.update(blueFrame, 8, 8, AmbientCropBounds.None)
        assertNotNull(afterReset)
        // Must snap directly to blue rather than smoothing from previous red
        assertEquals(20, red(afterReset!!))
        assertEquals(220, blue(afterReset))
    }

    @Test
    fun smoothing_isTimeBasedAndMatchesAcross30And60Fps() {
        val tracker30 = DominantColorTracker()
        val tracker60 = DominantColorTracker()
        val dark = IntArray(8 * 8) { rgb(0, 0, 0) }
        val bright = IntArray(8 * 8) { rgb(255, 255, 255) }

        tracker30.update(dark, 8, 8, AmbientCropBounds.None, frameTimeMs = 0L)
        tracker60.update(dark, 8, 8, AmbientCropBounds.None, frameTimeMs = 0L)

        // Advance both trackers by ~333ms: 10 frames @ 30fps vs 20 frames @ 60fps
        for (i in 1..10) {
            tracker30.update(bright, 8, 8, AmbientCropBounds.None, frameTimeMs = (i * 1000L) / 30L)
        }
        for (i in 1..20) {
            tracker60.update(bright, 8, 8, AmbientCropBounds.None, frameTimeMs = (i * 1000L) / 60L)
        }

        assertEquals(tracker30.lastAvgR, tracker60.lastAvgR, 1.5f)
        assertEquals(tracker30.lastAvgG, tracker60.lastAvgG, 1.5f)
        assertEquals(tracker30.lastAvgB, tracker60.lastAvgB, 1.5f)
    }
}
