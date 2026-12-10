package com.lapcevichme.ambientlight.ambient

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoCaptureControllerTest {

    @Test
    fun computeClipBoundsRect_returnsFalseWhenNoBarsDetected() {
        val out = IntArray(4)
        assertFalse(VideoCaptureController.computeClipBoundsRect(CropBounds(), 1920, 1080, 3f, out))
        assertFalse(
            VideoCaptureController.computeClipBoundsRect(
                CropBounds(top = 0.0005f, bottom = 0.0005f),
                1920, 1080, 3f, out
            )
        )
        assertFalse(VideoCaptureController.computeClipBoundsRect(CropBounds(top = 0.1f), 0, 1080, 3f, out))
    }

    @Test
    fun computeClipBoundsRect_appliesDensityInsetAndOnlyClipsActiveAxes() {
        val out = IntArray(4)
        // 10% letterbox on 1000px tall view with density 3.0 -> inset = 3px
        val hasClip = VideoCaptureController.computeClipBoundsRect(
            crop = CropBounds(top = 0.10f, bottom = 0.10f, left = 0f, right = 0f),
            width = 1600,
            height = 1000,
            density = 3.0f,
            outRect = out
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
        // Low density (1.0 -> min inset 2px) on a tiny view with aggressive crop
        val hasClip = VideoCaptureController.computeClipBoundsRect(
            crop = CropBounds(top = 0.45f, bottom = 0.45f, left = 0.45f, right = 0.45f),
            width = 4,
            height = 4,
            density = 1.0f,
            outRect = out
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

        // Disabled throttling (maxFps <= 0) or force = true never throttles
        assertFalse(VideoCaptureController.shouldThrottleTextureFrame(lastNs + 1_000_000L, lastNs, 0, force = false))
        assertFalse(VideoCaptureController.shouldThrottleTextureFrame(lastNs + 1_000_000L, lastNs, 30, force = true))
        // First frame (lastFrameTimeNs == 0) never throttles
        assertFalse(VideoCaptureController.shouldThrottleTextureFrame(lastNs, 0L, 30, force = false))

        // 20ms later (< 30.33ms) -> throttled
        assertTrue(VideoCaptureController.shouldThrottleTextureFrame(lastNs + 20_000_000L, lastNs, 30, force = false))
        // 31ms later (>= 30.33ms, within 3ms jitter tolerance) -> accepted
        assertFalse(VideoCaptureController.shouldThrottleTextureFrame(lastNs + 31_000_000L, lastNs, 30, force = false))
    }

    @Test
    fun computeSurfaceFrameHash_isDeterministicAndDetectsPixelChanges() {
        val w = 32
        val h = 32
        val frameA = IntArray(w * h) { 0xFF102030.toInt() }
        val frameB = frameA.copyOf()

        val hashA1 = VideoCaptureController.computeSurfaceFrameHash(frameA, w, h)
        val hashA2 = VideoCaptureController.computeSurfaceFrameHash(frameB, w, h)
        assertEquals(hashA1, hashA2)

        // Mutate a sampled grid pixel (stepX=4, stepY=4 -> first sample at (2, 2))
        frameB[2 * w + 2] = 0xFFE05010.toInt()
        val hashChanged = VideoCaptureController.computeSurfaceFrameHash(frameB, w, h)
        assertNotEquals(hashA1, hashChanged)
    }

    @Test
    fun computeRelativeVideoRect_accountsForCumulativeAncestorScale() {
        val out = FloatArray(4)
        // Ancestor above both host and video scaled by 2x, plus container around video scaled by 1.5x (total 3x)
        VideoCaptureController.computeRelativeVideoRect(
            videoLocX = 140,
            videoLocY = 220,
            videoWidth = 100,
            videoHeight = 50,
            videoScaleX = 3.0f,
            videoScaleY = 3.0f,
            hostLocX = 100,
            hostLocY = 200,
            hostScaleX = 2.0f,
            hostScaleY = 2.0f,
            outRect = out
        )

        assertEquals(20f, out[0], 0.001f)   // (140 - 100) / 2
        assertEquals(10f, out[1], 0.001f)   // (220 - 200) / 2
        assertEquals(170f, out[2], 0.001f)  // 20 + 100 * 3 / 2
        assertEquals(85f, out[3], 0.001f)   // 10 + 50 * 3 / 2
    }

    @Test
    fun isViewVisibleToUser_returnsFalseWhenWindowIsInBackground() {
        assertTrue(
            VideoCaptureController.isViewVisibleToUser(
                isAttachedToWindow = true,
                isShown = true,
                windowVisibility = View.VISIBLE,
                lastReportedWindowVisible = true
            )
        )
        assertFalse(
            VideoCaptureController.isViewVisibleToUser(
                isAttachedToWindow = true,
                isShown = true,
                windowVisibility = View.GONE,
                lastReportedWindowVisible = true
            )
        )
        assertFalse(
            VideoCaptureController.isViewVisibleToUser(
                isAttachedToWindow = true,
                isShown = true,
                windowVisibility = View.VISIBLE,
                lastReportedWindowVisible = false
            )
        )
        assertFalse(
            VideoCaptureController.isViewVisibleToUser(
                isAttachedToWindow = false,
                isShown = true,
                windowVisibility = View.VISIBLE,
                lastReportedWindowVisible = true
            )
        )
    }
}
