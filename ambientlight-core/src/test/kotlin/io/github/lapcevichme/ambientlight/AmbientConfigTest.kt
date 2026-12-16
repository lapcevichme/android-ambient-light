package io.github.lapcevichme.ambientlight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientConfigTest {

    @Test
    fun defaultConfigPreservesV1Defaults() {
        val d = AmbientConfig.Default
        assertTrue(d.isEnabled)
        assertEquals(30f, d.blur, 0f)
        assertEquals(1.0f, d.brightness, 0f)
        assertEquals(0.0f, d.vibrance, 0f)
        assertEquals(1.0f, d.contrast, 0f)
        assertEquals(0.40f, d.spreadLimit, 0f)
        assertEquals(0.12f, d.edgeSize, 0f)
        assertEquals(0.15f, d.fadeStart, 0f)
        assertEquals(35f, d.fadeCurve, 0f)
        assertEquals(10, d.flickerReduction)
        assertFalse(d.isOledMode)
        assertFalse(d.directionalBlur)
        assertTrue(d.detectLetterbox)
        assertFalse(d.detectPillarbox)
        assertFalse(d.cropLetterbox)
        assertEquals(AmbientDirections.All, d.directions)
        assertEquals(30, d.maxFps)
    }

    @Test
    fun dslBuilderAndCopyRoundTripAllFields() {
        val custom = AmbientConfig {
            isEnabled = false
            blur = 65f
            brightness = 1.4f
            vibrance = 0.5f
            contrast = 1.2f
            spreadLimit = 0.85f
            edgeSize = 0.25f
            flickerReduction = 40
            isOledMode = true
            detectLetterbox = false
            detectPillarbox = true
            cropLetterbox = true
            fadeStart = 0.25f
            fadeCurve = 50f
            directions = AmbientDirections(top = false, right = true, bottom = true, left = false)
            maxFps = 60
            directionalBlur = true
        }

        assertEquals(custom, custom.newBuilder().build())
        assertEquals(custom.hashCode(), custom.newBuilder().build().hashCode())

        val updated = custom.copy {
            isEnabled = true
            blur = 12f
            isOledMode = false
        }
        assertNotEquals(custom, updated)
        assertTrue(updated.isEnabled)
        assertEquals(12f, updated.blur, 0f)
        assertFalse(updated.isOledMode)
        assertEquals(custom.directions, updated.directions)
        assertEquals(custom.maxFps, updated.maxFps)
    }

    @Test
    fun builderSanitizesNonFiniteAndOutOfRangeValues() {
        val broken = AmbientConfig {
            blur = Float.NaN
            brightness = -2f
            vibrance = 5f
            contrast = Float.POSITIVE_INFINITY
            spreadLimit = Float.NEGATIVE_INFINITY
            edgeSize = -0.5f
            flickerReduction = 150
            fadeStart = 2f
            fadeCurve = 0f
            maxFps = 1000
        }

        assertEquals(AmbientConfig.Default.blur, broken.blur, 0f)
        assertEquals(0f, broken.brightness, 0f)
        assertEquals(1f, broken.vibrance, 0f)
        assertEquals(AmbientConfig.Default.contrast, broken.contrast, 0f)
        assertEquals(AmbientConfig.Default.spreadLimit, broken.spreadLimit, 0f)
        assertEquals(0f, broken.edgeSize, 0f)
        assertEquals(100, broken.flickerReduction)
        assertEquals(1f, broken.fadeStart, 0f)
        assertEquals(1f, broken.fadeCurve, 0f)
        assertEquals(AmbientConfig.MAX_FPS_LIMIT, broken.maxFps)

        assertEquals(0, AmbientConfig { maxFps = -10 }.maxFps)
        assertEquals(-1f, AmbientConfig { vibrance = -3f }.vibrance, 0f)
    }

    @Test
    fun presetsAreDistinctAndValid() {
        val presets = listOf(
            AmbientConfig.Default,
            AmbientConfig.Subtle,
            AmbientConfig.Cinema,
            AmbientConfig.Vivid,
            AmbientConfig.BatterySaver,
        )
        assertEquals(presets.size, presets.toSet().size)
        assertTrue(AmbientConfig.Cinema.isOledMode)
        assertTrue(AmbientConfig.BatterySaver.maxFps < AmbientConfig.Default.maxFps)
        assertTrue(AmbientConfig.Vivid.vibrance > 0f)
        assertTrue(AmbientConfig.Subtle.brightness < AmbientConfig.Default.brightness)
    }

    @Test
    fun cropBoundsSanitizesAndReportsEmptyState() {
        assertTrue(AmbientCropBounds.None.isEmpty)
        val sanitized = AmbientCropBounds(
            top = Float.NaN,
            bottom = 1.5f,
            left = -0.3f,
            right = Float.POSITIVE_INFINITY,
        )
        assertEquals(0f, sanitized.top, 0f)
        assertEquals(1f, sanitized.bottom, 0f)
        assertEquals(0f, sanitized.left, 0f)
        assertEquals(0f, sanitized.right, 0f)
        assertFalse(sanitized.isEmpty)
    }

    @Test
    fun directionsPresetsMatchExpectedMasks() {
        assertEquals(AmbientDirections(top = true, right = true, bottom = true, left = true), AmbientDirections.All)
        assertEquals(AmbientDirections(top = true, right = false, bottom = true, left = false), AmbientDirections.Vertical)
        assertEquals(AmbientDirections(top = false, right = true, bottom = false, left = true), AmbientDirections.Horizontal)
    }
}
