package com.lapcevichme.ambientlight.ambient

import com.lapcevichme.ambientlight.compose.AmbientLightState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class AmbientConfigTest {

    @Test
    fun defaultConfigMatchesAmbientLightStateDefaults() {
        val state = AmbientLightState()
        assertEquals(AmbientConfig.Default, state.toConfig())
    }

    @Test
    fun ambientLightStateRoundTripsCustomConfigAndResetsToDefaults() {
        val custom = AmbientConfig(
            isEnabled = false,
            blur = 65f,
            brightness = 1.4f,
            vibrance = 0.5f,
            contrast = 1.2f,
            spreadLimit = 0.85f,
            edgeSize = 0.25f,
            flickerReduction = 40,
            isOledMode = true,
            detectLetterbox = false,
            detectPillarbox = true,
            cropLetterbox = true,
            fadeStart = 0.25f,
            fadeCurve = 50f,
            directionTop = false,
            directionBottom = true,
            directionLeft = false,
            directionRight = true,
            maxFps = 60,
            directionalBlur = true
        )

        val state = AmbientLightState(custom)
        assertEquals(custom, state.toConfig())

        val updated = custom.copy(isEnabled = true, blur = 12f, isOledMode = false)
        state.applyConfig(updated)
        assertEquals(updated, state.toConfig())

        state.resetToDefaults()
        assertEquals(AmbientConfig.Default, state.toConfig())
    }

    @Test
    fun normalizedReturnsSameInstanceWhenValid() {
        val valid = AmbientConfig.Default
        assertSame(valid, valid.normalized())
    }

    @Test
    fun normalizedSanitizesNonFiniteAndOutOfRangeValues() {
        val broken = AmbientConfig(
            blur = Float.NaN,
            brightness = -2f,
            vibrance = 5f,
            contrast = Float.POSITIVE_INFINITY,
            spreadLimit = Float.NEGATIVE_INFINITY,
            edgeSize = -0.5f,
            flickerReduction = 150,
            fadeStart = 2f,
            fadeCurve = 0f,
            maxFps = 1000
        ).normalized()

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

        assertEquals(0, AmbientConfig(maxFps = -10).normalized().maxFps)
        assertEquals(-1f, AmbientConfig(vibrance = -3f).normalized().vibrance, 0f)
    }
}
