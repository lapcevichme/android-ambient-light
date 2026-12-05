package com.lapcevichme.ambientlight.ambient

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TemporalSmootherTest {

    private val width = 32
    private val height = 18

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun red(c: Int) = (c ushr 16) and 0xFF
    private fun green(c: Int) = (c ushr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF

    private fun solidFrame(color: Int): IntArray = IntArray(width * height) { color }

    @Test
    fun staticFrameHasZeroBrightnessDrift() {
        val colors = listOf(
            argb(12, 18, 24),
            argb(30, 50, 90),
            argb(120, 160, 80),
            argb(230, 210, 190)
        )
        for (color in colors) {
            val smoother = TemporalSmoother(flickerReductionPercent = 50)
            val frame = solidFrame(color)
            var t = 1000L
            repeat(100) {
                smoother.smoothPixelsOnly(frame, width, height, frameTimeMs = t)
                t += 33L
            }
            val out = smoother.lastSmoothedPixels[0]
            assertEquals("Red drifted for $color", red(color), red(out))
            assertEquals("Green drifted for $color", green(color), green(out))
            assertEquals("Blue drifted for $color", blue(color), blue(out))
        }
    }

    @Test
    fun flickerReductionZeroPassesFrameThroughUnchanged() {
        val smoother = TemporalSmoother(flickerReductionPercent = 0)
        val first = solidFrame(argb(20, 40, 60))
        val second = solidFrame(argb(25, 45, 65))

        smoother.smoothPixelsOnly(first, width, height, frameTimeMs = 1000L)
        smoother.smoothPixelsOnly(second, width, height, frameTimeMs = 1033L)

        val out = smoother.lastSmoothedPixels[0]
        assertEquals(25, red(out))
        assertEquals(45, green(out))
        assertEquals(65, blue(out))
    }

    @Test
    fun sceneCutUpdatesImmediatelyWithoutTrailing() {
        val smoother = TemporalSmoother(flickerReductionPercent = 80)
        val dark = solidFrame(argb(15, 15, 15))
        val bright = solidFrame(argb(200, 110, 50))

        smoother.smoothPixelsOnly(dark, width, height, frameTimeMs = 1000L)
        smoother.smoothPixelsOnly(bright, width, height, frameTimeMs = 1033L)

        val out = smoother.lastSmoothedPixels[0]
        assertEquals(200, red(out))
        assertEquals(110, green(out))
        assertEquals(50, blue(out))
    }

    @Test
    fun subtleChangeConvergesMonotonicallyWithoutOvershoot() {
        val smoother = TemporalSmoother(flickerReductionPercent = 70)
        val start = solidFrame(argb(60, 80, 100))
        val target = solidFrame(argb(80, 100, 120))

        smoother.smoothPixelsOnly(start, width, height, frameTimeMs = 1000L)
        var prevR = 60
        var t = 1033L
        repeat(60) {
            smoother.smoothPixelsOnly(target, width, height, frameTimeMs = t)
            val currR = red(smoother.lastSmoothedPixels[0])
            assertTrue("Red moved backwards: $currR < $prevR", currR >= prevR)
            assertTrue("Red overshot target 80: $currR", currR <= 80)
            prevR = currR
            t += 33L
        }
        val finalOut = smoother.lastSmoothedPixels[0]
        assertTrue("Red did not converge close to 80: ${red(finalOut)}", abs(red(finalOut) - 80) <= 1)
        assertTrue("Green did not converge close to 100: ${green(finalOut)}", abs(green(finalOut) - 100) <= 1)
        assertTrue("Blue did not converge close to 120: ${blue(finalOut)}", abs(blue(finalOut) - 120) <= 1)
    }
}
