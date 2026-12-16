package io.github.lapcevichme.ambientlight

import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AmbientConfigParcelableTest {

    @Test
    fun parcelRoundTripPreservesAllFields() {
        val original = AmbientConfig {
            isEnabled = false
            blur = 42.5f
            brightness = 1.35f
            vibrance = -0.45f
            contrast = 1.25f
            spreadLimit = 0.72f
            edgeSize = 0.22f
            fadeStart = 0.30f
            fadeCurve = 48f
            flickerReduction = 55
            isOledMode = true
            directionalBlur = true
            detectLetterbox = false
            detectPillarbox = true
            cropLetterbox = true
            directions = AmbientDirections(top = false, right = true, bottom = true, left = false)
            maxFps = 60
        }

        val parcel = Parcel.obtain()
        try {
            original.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val restored = AmbientConfig.CREATOR.createFromParcel(parcel)
            assertEquals(original, restored)
            assertEquals(original.hashCode(), restored.hashCode())
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun parcelRoundTripPreservesAllPresets() {
        val presets = listOf(
            AmbientConfig.Default,
            AmbientConfig.Subtle,
            AmbientConfig.Cinema,
            AmbientConfig.Vivid,
            AmbientConfig.BatterySaver,
        )
        for (preset in presets) {
            val parcel = Parcel.obtain()
            try {
                preset.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                val restored = AmbientConfig.CREATOR.createFromParcel(parcel)
                assertEquals(preset, restored)
            } finally {
                parcel.recycle()
            }
        }
    }
}
