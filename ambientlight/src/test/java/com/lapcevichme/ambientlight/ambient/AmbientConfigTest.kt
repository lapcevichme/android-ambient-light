package com.lapcevichme.ambientlight.ambient

import com.lapcevichme.ambientlight.compose.AmbientLightState
import org.junit.Assert.assertEquals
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
}
