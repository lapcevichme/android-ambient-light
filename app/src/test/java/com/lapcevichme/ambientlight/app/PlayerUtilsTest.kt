package com.lapcevichme.ambientlight.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerUtilsTest {

    @Test
    fun formatTimeMs_formatsMinutesSecondsAndHours() {
        assertEquals("0:00", formatTimeMs(0L))
        assertEquals("0:00", formatTimeMs(-5_000L))
        assertEquals("0:05", formatTimeMs(5_000L))
        assertEquals("1:05", formatTimeMs(65_000L))
        assertEquals("1:02:03", formatTimeMs(3_723_000L))
    }

    @Test
    fun isNumericOrCameraId_detectsCameraIdsAndAllowsRealTitles() {
        assertTrue(isNumericOrCameraId("123456"))
        assertTrue(isNumericOrCameraId("2026-12-10_00-15-00"))
        assertTrue(isNumericOrCameraId("VID_20261210_120000"))
        assertTrue(isNumericOrCameraId("IMG_0042"))
        assertTrue(isNumericOrCameraId("PXL_20261210"))
        assertTrue(isNumericOrCameraId("VID12345"))

        assertFalse(isNumericOrCameraId("Neon Lights 4K"))
        assertFalse(isNumericOrCameraId("Video Demo"))
    }
}
