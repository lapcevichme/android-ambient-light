package io.github.lapcevichme.ambientlight.compose

import io.github.lapcevichme.ambientlight.AmbientConfig
import io.github.lapcevichme.ambientlight.AmbientCropBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientLightStateTest {

    @Test
    fun configUpdatesSyncToEngineAndResetToDefaults() {
        val state = AmbientLightState(AmbientConfig.Cinema)
        assertEquals(AmbientConfig.Cinema, state.config)
        assertEquals(AmbientConfig.Cinema, state.engine.config)

        state.updateConfig {
            brightness = 1.25f
            vibrance = 0.35f
        }
        assertEquals(1.25f, state.config.brightness, 0f)
        assertEquals(0.35f, state.config.vibrance, 0f)
        assertEquals(state.config, state.engine.config)

        state.resetToDefaults()
        assertEquals(AmbientConfig.Default, state.config)
        assertEquals(AmbientConfig.Default, state.engine.config)

        state.release()
    }

    @Test
    fun originProviderReportsOriginOnceBackdropPositioned() {
        val state = AmbientLightState()
        val out = FloatArray(4)

        assertFalse(state.originProvider.getOrigin(out))

        state.updateBackdropWindowOrigin(24f, 120f)
        assertTrue(state.originProvider.getOrigin(out))
        assertEquals(24f, out[0], 0f)
        assertEquals(120f, out[1], 0f)
        assertEquals(1f, out[2], 0f)
        assertEquals(1f, out[3], 0f)

        state.release()
    }

    @Test
    fun resetClearsDominantColorAndDetectedCrop() {
        val state = AmbientLightState()
        state.reset()
        assertNull(state.dominantColor)
        assertEquals(AmbientCropBounds.None, state.detectedCrop)
        state.release()
    }
}
