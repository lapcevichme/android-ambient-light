package io.github.lapcevichme.ambientlight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterboxDetectorTest {

    private val width = 128
    private val height = 72

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun createFrame(
        barTop: Int = 0,
        barBottom: Int = 0,
        barLeft: Int = 0,
        barRight: Int = 0,
        barColor: Int = argb(0, 0, 0),
        contentColor: Int = argb(180, 120, 80)
    ): IntArray {
        val pixels = IntArray(width * height) { barColor }
        for (y in barTop until (height - barBottom)) {
            val row = y * width
            for (x in barLeft until (width - barRight)) {
                pixels[row + x] = contentColor
            }
        }
        return pixels
    }

    private fun drawRect(
        pixels: IntArray,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        color: Int
    ) {
        for (y in y0.coerceAtLeast(0) until y1.coerceAtMost(height)) {
            val row = y * width
            for (x in x0.coerceAtLeast(0) until x1.coerceAtMost(width)) {
                pixels[row + x] = color
            }
        }
    }

    private fun feedFrames(
        detector: LetterboxDetector,
        pixels: IntArray,
        frames: Int = 40,
        startTimeMs: Long = 0L,
        stepMs: Long = 33L
    ): AmbientCropBounds {
        var bounds = AmbientCropBounds()
        for (i in 0 until frames) {
            bounds = detector.detectPixels(pixels, width, height, startTimeMs + i * stepMs)
        }
        return bounds
    }

    @Test
    fun fullFrameContent_returnsZeroBounds() {
        val detector = LetterboxDetector()
        val frame = createFrame(contentColor = argb(140, 160, 200))
        val bounds = feedFrames(detector, frame)

        assertEquals(0f, bounds.top, 0.001f)
        assertEquals(0f, bounds.bottom, 0.001f)
        assertEquals(0f, bounds.left, 0.001f)
        assertEquals(0f, bounds.right, 0.001f)
    }

    @Test
    fun letterbox239_detectsTopAndBottomBars() {
        val detector = LetterboxDetector()
        // 10px top & bottom on 72px height ≈ 13.9%
        val frame = createFrame(barTop = 10, barBottom = 10)
        val bounds = feedFrames(detector, frame, frames = 50)

        assertEquals(10f / height, bounds.top, 0.025f)
        assertEquals(10f / height, bounds.bottom, 0.025f)
        assertEquals(0f, bounds.left, 0.001f)
        assertEquals(0f, bounds.right, 0.001f)
    }

    @Test
    fun pillarbox43_detectsLeftAndRightBars() {
        val detector = LetterboxDetector()
        // 16px left & right on 128px width = 12.5%
        val frame = createFrame(barLeft = 16, barRight = 16)
        val bounds = feedFrames(detector, frame, frames = 50)

        assertEquals(0f, bounds.top, 0.001f)
        assertEquals(0f, bounds.bottom, 0.001f)
        assertEquals(16f / width, bounds.left, 0.025f)
        assertEquals(16f / width, bounds.right, 0.025f)
    }

    @Test
    fun letterboxWithSubtitlesInBottomBar_stillDetectsBars() {
        val detector = LetterboxDetector()
        val frame = createFrame(barTop = 10, barBottom = 10)
        // Bright white subtitle block in the center of the bottom black bar (hits 1 scanline)
        drawRect(frame, x0 = 54, y0 = height - 7, x1 = 74, y1 = height - 3, color = argb(255, 255, 255))

        val bounds = feedFrames(detector, frame, frames = 50)

        assertEquals(10f / height, bounds.top, 0.025f)
        assertEquals(10f / height, bounds.bottom, 0.025f)
    }

    @Test
    fun letterboxWithCornerLogoInTopBar_stillDetectsBars() {
        val detector = LetterboxDetector()
        val frame = createFrame(barTop = 10, barBottom = 10)
        // Channel watermark in top-right corner
        drawRect(frame, x0 = width - 16, y0 = 2, x1 = width - 4, y1 = 8, color = argb(230, 230, 230))

        val bounds = feedFrames(detector, frame, frames = 50)

        assertEquals(10f / height, bounds.top, 0.025f)
        assertEquals(10f / height, bounds.bottom, 0.025f)
    }

    @Test
    fun darkSceneCut_freezesExistingLetterboxBounds() {
        val detector = LetterboxDetector()
        val letterbox = createFrame(barTop = 10, barBottom = 10)
        val established = feedFrames(detector, letterbox, frames = 50, startTimeMs = 0L)
        assertTrue("Expected established letterbox > 0.10", established.top > 0.10f)

        // Pure black transition frame for ~1 second
        val blackFrame = IntArray(width * height) { argb(0, 0, 0) }
        val duringCut = feedFrames(detector, blackFrame, frames = 30, startTimeMs = 2000L)

        assertEquals(established.top, duringCut.top, 0.01f)
        assertEquals(established.bottom, duringCut.bottom, 0.01f)
    }

    @Test
    fun asymmetricalDarkSkyOnlyOnTop_isNotDetectedAsLetterbox() {
        val detector = LetterboxDetector()
        // Dark night sky on top 12px, bright content all the way to the bottom edge
        val frame = createFrame(barTop = 12, barBottom = 0, contentColor = argb(190, 150, 100))
        val bounds = feedFrames(detector, frame, frames = 50)

        assertEquals(0f, bounds.top, 0.001f)
        assertEquals(0f, bounds.bottom, 0.001f)
    }

    @Test
    fun coloredBars_ignoredByDefaultAndDetectedWhenEnabled() {
        val grayBlueBar = argb(40, 50, 70)
        val frame = createFrame(barTop = 10, barBottom = 10, barColor = grayBlueBar, contentColor = argb(230, 180, 90))

        val defaultDetector = LetterboxDetector(detectColored = false)
        val defaultBounds = feedFrames(defaultDetector, frame, frames = 50)
        assertEquals(0f, defaultBounds.top, 0.001f)

        val coloredDetector = LetterboxDetector(detectColored = true)
        val coloredBounds = feedFrames(coloredDetector, frame, frames = 50)
        assertEquals(10f / height, coloredBounds.top, 0.025f)
        assertEquals(10f / height, coloredBounds.bottom, 0.025f)
    }

    @Test
    fun reset_clearsBoundsAndHistory() {
        val detector = LetterboxDetector()
        val frame = createFrame(barTop = 10, barBottom = 10)
        val before = feedFrames(detector, frame, frames = 50)
        assertTrue(before.top > 0.10f)

        detector.reset()
        val fullFrame = createFrame(contentColor = argb(160, 160, 160))
        val after = detector.detectPixels(fullFrame, width, height, 0L)
        assertEquals(0f, after.top, 0.001f)
        assertEquals(0f, after.bottom, 0.001f)
    }

    @Test
    fun mediumDownsample64x48_samplesAllOuterEdgesWithoutTruncation() {
        val detector = LetterboxDetector()
        val w = 64
        val h = 48
        val barWidth = 8
        val pixels = IntArray(w * h) { argb(0, 0, 0) }
        for (y in 0 until h) {
            val row = y * w
            for (x in barWidth until (w - barWidth)) {
                pixels[row + x] = argb(200, 140, 90)
            }
        }
        var bounds = AmbientCropBounds()
        for (i in 0 until 50) {
            bounds = detector.detectPixels(pixels, w, h, i * 33L)
        }
        assertEquals(barWidth.toFloat() / w, bounds.left, 0.03f)
        assertEquals(barWidth.toFloat() / w, bounds.right, 0.03f)
        assertEquals(0f, bounds.top, 0.001f)
        assertEquals(0f, bounds.bottom, 0.001f)
    }

    @Test
    fun pillarboxThenAsymmetricJumpToRightEdge_clearsCropImmediately() {
        val detector = LetterboxDetector()
        // 1. Symmetric centered yellow column (pillarbox ~35% on both sides)
        val centeredColumn = createFrame(
            barLeft = 44,
            barRight = 44,
            contentColor = argb(245, 240, 90)
        )
        val detected = feedFrames(detector, centeredColumn, frames = 40)
        assertTrue("Expected pillarbox > 0.30, got ${detected.left}", detected.left > 0.30f)
        assertTrue("Expected pillarbox > 0.30, got ${detected.right}", detected.right > 0.30f)

        // 2. Sudden asymmetric shift: black on left, bright yellow reaches the right edge
        val shiftedRight = createFrame(
            barLeft = 80,
            barRight = 0,
            contentColor = argb(245, 240, 90)
        )
        // Advance past any throttle window and feed a single frame
        val afterJump = detector.detectPixels(shiftedRight, width, height, nowMs = 5_000L)
        assertEquals(0f, detector.targetAmbientCropBounds.left, 0.001f)
        assertEquals(0f, detector.targetAmbientCropBounds.right, 0.001f)
        assertEquals(0f, afterJump.left, 0.001f)
        assertEquals(0f, afterJump.right, 0.001f)
    }

    @Test
    fun splitAxisDetectionAndReset_operatesIndependently() {
        val detector = LetterboxDetector()
        val bothBars = createFrame(barTop = 10, barBottom = 10, barLeft = 16, barRight = 16)

        // 1. Only horizontal (letterbox) enabled: vertical bars must stay 0
        var bounds = AmbientCropBounds()
        for (i in 0 until 40) {
            bounds = detector.detectPixels(
                bothBars, width, height, i * 33L,
                detectHorizontal = true,
                detectVertical = false
            )
        }
        assertEquals(10f / height, bounds.top, 0.025f)
        assertEquals(10f / height, bounds.bottom, 0.025f)
        assertEquals(0f, bounds.left, 0.001f)
        assertEquals(0f, bounds.right, 0.001f)

        // 2. Enable vertical (pillarbox) as well: both axes detected
        detector.invalidateThrottle()
        for (i in 0 until 40) {
            bounds = detector.detectPixels(
                bothBars, width, height, 2_000L + i * 33L,
                detectHorizontal = true,
                detectVertical = true
            )
        }
        assertEquals(10f / height, bounds.top, 0.025f)
        assertEquals(16f / width, bounds.left, 0.025f)

        // 3. Reset vertical only: horizontal remains intact
        detector.resetVertical()
        assertEquals(0f, detector.targetAmbientCropBounds.left, 0.001f)
        assertEquals(0f, detector.targetAmbientCropBounds.right, 0.001f)
        assertEquals(10f / height, detector.targetAmbientCropBounds.top, 0.025f)

        // 4. Reset horizontal: both cleared
        detector.resetHorizontal()
        assertEquals(0f, detector.targetAmbientCropBounds.top, 0.001f)
        assertEquals(0f, detector.targetAmbientCropBounds.bottom, 0.001f)
    }

    @Test
    fun enablingPillarboxAfterIdleThrottle_detectsImmediatelyAfterInvalidateThrottle() {
        val detector = LetterboxDetector()
        val letterboxOnly = createFrame(barTop = 10, barBottom = 10)

        // Stabilize letterbox well past idle throttle window (~15 seconds)
        var t = 0L
        for (i in 0 until 60) {
            t = i * 250L
            detector.detectPixels(
                letterboxOnly, width, height, t,
                detectHorizontal = true,
                detectVertical = false
            )
        }
        assertTrue("Expected established letterbox", detector.targetAmbientCropBounds.top > 0.10f)
        assertEquals(0f, detector.targetAmbientCropBounds.left, 0.001f)

        // Enable pillarbox on the very next frame (33ms later, inside idle throttle window)
        val pillarboxFrame = createFrame(barLeft = 16, barRight = 16)

        // Without invalidateThrottle(), the frame is skipped by idle throttling
        detector.detectPixels(
            pillarboxFrame, width, height, t + 33L,
            detectHorizontal = true,
            detectVertical = true
        )
        assertEquals(0f, detector.targetAmbientCropBounds.left, 0.001f)

        // After invalidateThrottle(), the next frame (33ms later) is analyzed immediately
        detector.invalidateThrottle()
        detector.detectPixels(
            pillarboxFrame, width, height, t + 66L,
            detectHorizontal = true,
            detectVertical = true
        )

        assertEquals(16f / width, detector.targetAmbientCropBounds.left, 0.025f)
        assertEquals(16f / width, detector.targetAmbientCropBounds.right, 0.025f)
    }

    @Test
    fun smoothing_easesInWhenBarsGrowAndSnapsWhenBarsShrink() {
        val detector = LetterboxDetector(smoothingSpeed = 0.25f)
        val letterbox = createFrame(barTop = 10, barBottom = 10)

        // 1. First frame with bars: target jumps to full bar, smoothed current eases in gradually
        val first = detector.detectPixels(letterbox, width, height, nowMs = 0L)
        assertTrue("Expected target top > 0.10", detector.targetAmbientCropBounds.top > 0.10f)
        assertTrue("Expected smoothed top > 0", first.top > 0f)
        assertTrue(
            "Expected smoothed top (${first.top}) < target (${detector.targetAmbientCropBounds.top})",
            first.top < detector.targetAmbientCropBounds.top
        )

        // 2. Converge fully
        val settled = feedFrames(detector, letterbox, frames = 50, startTimeMs = 33L)
        assertEquals(detector.targetAmbientCropBounds.top, settled.top, 0.001f)

        // 3. Bars disappear: single frame snaps currentBounds immediately to 0 without lag
        val fullFrame = createFrame(contentColor = argb(200, 180, 120))
        val afterShrink = detector.detectPixels(fullFrame, width, height, nowMs = 5_000L)
        assertEquals(0f, detector.targetAmbientCropBounds.top, 0.001f)
        assertEquals(0f, afterShrink.top, 0.001f)
        assertEquals(0f, afterShrink.bottom, 0.001f)
    }

    @Test
    fun smoothing_isTimeBasedAndMatchesAcross30And60Fps() {
        val detector30 = LetterboxDetector(smoothingSpeed = 0.15f)
        val detector60 = LetterboxDetector(smoothingSpeed = 0.15f)
        val letterbox = createFrame(barTop = 10, barBottom = 10)

        // Initial frame at t = 0 establishes identical target bounds
        detector30.detectPixels(letterbox, width, height, nowMs = 0L)
        detector60.detectPixels(letterbox, width, height, nowMs = 0L)

        // Advance ~333ms: 10 frames @ 30fps vs 20 frames @ 60fps
        var bounds30 = AmbientCropBounds()
        for (i in 1..10) {
            bounds30 = detector30.detectPixels(letterbox, width, height, nowMs = (i * 1000L) / 30L)
        }
        var bounds60 = AmbientCropBounds()
        for (i in 1..20) {
            bounds60 = detector60.detectPixels(letterbox, width, height, nowMs = (i * 1000L) / 60L)
        }

        assertEquals(bounds30.top, bounds60.top, 0.005f)
        assertEquals(bounds30.bottom, bounds60.bottom, 0.005f)
    }
}
