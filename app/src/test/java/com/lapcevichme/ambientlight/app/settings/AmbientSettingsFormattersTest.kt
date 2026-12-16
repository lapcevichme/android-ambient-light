package com.lapcevichme.ambientlight.app.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AmbientSettingsFormattersTest {

    @Test
    fun formatWholePercent_roundsAndHandlesNonFinite() {
        assertEquals("30%", AmbientSettingsFormatters.formatWholePercent(30.4f))
        assertEquals("31%", AmbientSettingsFormatters.formatWholePercent(30.6f))
        assertEquals("0%", AmbientSettingsFormatters.formatWholePercent(Float.NaN))
        assertEquals("0%", AmbientSettingsFormatters.formatWholePercent(Float.POSITIVE_INFINITY))
    }

    @Test
    fun formatFractionPercent_scalesAndHandlesNonFinite() {
        assertEquals("100%", AmbientSettingsFormatters.formatFractionPercent(1.0f))
        assertEquals("15%", AmbientSettingsFormatters.formatFractionPercent(0.15f))
        assertEquals("-50%", AmbientSettingsFormatters.formatFractionPercent(-0.5f))
        assertEquals("0%", AmbientSettingsFormatters.formatFractionPercent(Float.NaN))
    }

    @Test
    fun formatMultiplier_usesUsDotDecimalAndHandlesNonFinite() {
        assertEquals("0.40x", AmbientSettingsFormatters.formatMultiplier(0.4f))
        assertEquals("2.50x", AmbientSettingsFormatters.formatMultiplier(2.5f))
        assertEquals("0.00x", AmbientSettingsFormatters.formatMultiplier(Float.NaN))
    }

    @Test
    fun formatRoundedInt_roundsAndHandlesNonFinite() {
        assertEquals("35", AmbientSettingsFormatters.formatRoundedInt(34.7f))
        assertEquals("0", AmbientSettingsFormatters.formatRoundedInt(Float.NEGATIVE_INFINITY))
    }
}
