package io.github.lapcevichme.ambientlight

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameSourceUtilsTest {

    @Test
    fun computeClipBoundsRect_returnsFalseWhenNoBarsDetected() {
        val out = IntArray(4)
        assertFalse(ViewBoundsTracker.computeClipBoundsRect(AmbientCropBounds.None, 1920, 1080, 3f, out))
        assertFalse(
            ViewBoundsTracker.computeClipBoundsRect(
                AmbientCropBounds(top = 0.0005f, bottom = 0.0005f),
                1920,
                1080,
                3f,
                out,
            )
        )
        assertFalse(ViewBoundsTracker.computeClipBoundsRect(AmbientCropBounds(top = 0.1f), 0, 1080, 3f, out))
    }

    @Test
    fun computeClipBoundsRect_appliesDensityInsetAndOnlyClipsActiveAxes() {
        val out = IntArray(4)
        // 10% letterbox on 1000px tall view with density 3.0 -> inset = 3px
        val hasClip = ViewBoundsTracker.computeClipBoundsRect(
            crop = AmbientCropBounds(top = 0.10f, bottom = 0.10f, left = 0f, right = 0f),
            width = 1600,
            height = 1000,
            density = 3.0f,
            outRect = out,
        )

        assertTrue(hasClip)
        assertEquals(0, out[0])       // left untouched
        assertEquals(103, out[1])     // 100 + 3px inset
        assertEquals(1600, out[2])    // right untouched
        assertEquals(897, out[3])     // 900 - 3px inset
    }

    @Test
    fun computeClipBoundsRect_clampsMinimumInsetTo2pxAndNeverInvertsRect() {
        val out = IntArray(4)
        val hasClip = ViewBoundsTracker.computeClipBoundsRect(
            crop = AmbientCropBounds(top = 0.45f, bottom = 0.45f, left = 0.45f, right = 0.45f),
            width = 4,
            height = 4,
            density = 1.0f,
            outRect = out,
        )

        assertTrue(hasClip)
        assertTrue("Expected left < right, got ${out[0]}..${out[2]}", out[0] < out[2])
        assertTrue("Expected top < bottom, got ${out[1]}..${out[3]}", out[1] < out[3])
        assertTrue(out[0] in 0 until 4)
        assertTrue(out[2] in 1..4)
    }

    @Test
    fun shouldThrottleTextureFrame_respectsFpsForceAndJitterTolerance() {
        val lastNs = 1_000_000_000L
        // 30 fps -> interval = 33.33ms, tolerance = min(4.16ms, 3ms) = 3ms -> threshold = 30.33ms

        assertFalse(TextureViewFrameSource.shouldThrottleTextureFrame(lastNs + 1_000_000L, lastNs, 0, force = false))
        assertFalse(TextureViewFrameSource.shouldThrottleTextureFrame(lastNs + 1_000_000L, lastNs, 30, force = true))
        assertFalse(TextureViewFrameSource.shouldThrottleTextureFrame(lastNs, 0L, 30, force = false))

        assertTrue(TextureViewFrameSource.shouldThrottleTextureFrame(lastNs + 20_000_000L, lastNs, 30, force = false))
        assertFalse(TextureViewFrameSource.shouldThrottleTextureFrame(lastNs + 31_000_000L, lastNs, 30, force = false))
    }

    @Test
    fun computeSurfaceFrameHash_isDeterministicAndDetectsPixelChanges() {
        val w = 32
        val h = 32
        val frameA = IntArray(w * h) { 0xFF102030.toInt() }
        val frameB = frameA.copyOf()

        val hashA1 = SurfaceViewFrameSource.computeSurfaceFrameHash(frameA, w, h)
        val hashA2 = SurfaceViewFrameSource.computeSurfaceFrameHash(frameB, w, h)
        assertEquals(hashA1, hashA2)

        frameB[2 * w + 2] = 0xFFE05010.toInt()
        val hashChanged = SurfaceViewFrameSource.computeSurfaceFrameHash(frameB, w, h)
        assertNotEquals(hashA1, hashChanged)
    }

    @Test
    fun computeRelativeVideoRect_accountsForCumulativeAncestorScale() {
        val out = FloatArray(4)
        ViewBoundsTracker.computeRelativeVideoRect(
            videoLocX = 140f,
            videoLocY = 220f,
            videoWidth = 100,
            videoHeight = 50,
            videoScaleX = 3.0f,
            videoScaleY = 3.0f,
            hostLocX = 100f,
            hostLocY = 200f,
            hostScaleX = 2.0f,
            hostScaleY = 2.0f,
            outRect = out,
        )

        assertEquals(20f, out[0], 0.001f)   // (140 - 100) / 2
        assertEquals(10f, out[1], 0.001f)   // (220 - 200) / 2
        assertEquals(170f, out[2], 0.001f)  // 20 + 100 * 3 / 2
        assertEquals(85f, out[3], 0.001f)   // 10 + 50 * 3 / 2
    }

    @Test
    fun isViewVisibleToUser_returnsFalseWhenWindowIsInBackground() {
        assertTrue(
            ViewBoundsTracker.isViewVisibleToUser(
                isAttachedToWindow = true,
                isShown = true,
                windowVisibility = View.VISIBLE,
                lastReportedWindowVisible = true,
            )
        )
        assertFalse(
            ViewBoundsTracker.isViewVisibleToUser(
                isAttachedToWindow = true,
                isShown = true,
                windowVisibility = View.GONE,
                lastReportedWindowVisible = true,
            )
        )
        assertFalse(
            ViewBoundsTracker.isViewVisibleToUser(
                isAttachedToWindow = true,
                isShown = true,
                windowVisibility = View.VISIBLE,
                lastReportedWindowVisible = false,
            )
        )
        assertFalse(
            ViewBoundsTracker.isViewVisibleToUser(
                isAttachedToWindow = false,
                isShown = true,
                windowVisibility = View.VISIBLE,
                lastReportedWindowVisible = true,
            )
        )
    }
}
