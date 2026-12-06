package com.lapcevichme.ambientlight.ambient

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.PixelCopy
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * On-device GPU rendering tests for [AmbientBackdropView] on a pure black background.
 *
 * Uses [PixelCopy] to verify actual pixels produced by the AGSL [AmbientShader] and
 * [android.graphics.RenderEffect] against the input [Bitmap] and Wessel Kroos' falloff math.
 */
@RunWith(AndroidJUnit4::class)
class AmbientBackdropViewRenderTest {

    private lateinit var activity: AmbientTestHostActivity
    private lateinit var copyThread: HandlerThread
    private lateinit var copyHandler: Handler

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Before
    fun setUp() {
        copyThread = HandlerThread("PixelCopyTest").apply { start() }
        copyHandler = Handler(copyThread.looper)

        val intent = Intent(instrumentation.targetContext, AmbientTestHostActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        activity = instrumentation.startActivitySync(intent) as AmbientTestHostActivity
        waitForLayout()
    }

    @After
    fun tearDown() {
        if (::activity.isInitialized) {
            activity.finish()
        }
        if (::copyThread.isInitialized) {
            copyThread.quitSafely()
        }
    }

    @Test
    fun solidFrameMatchesInputColorAtBorderWithoutBlur() {
        val testColors = listOf(
            Color.rgb(30, 50, 90),
            Color.rgb(120, 160, 80)
        )
        for (inputColor in testColors) {
            val rect = configureCenteredVideo(
                blur = 0f,
                brightness = 1.0f,
                contrast = 1.0f,
                vibrance = 0.0f,
                spreadLimit = 0.50f,
                fadeStart = 0.15f,
                fadeCurve = 35f,
                detectLetterbox = false
            )
            feedSolidFrame(inputColor)
            val shot = captureBackdrop()

            val cx = ((rect.left + rect.right) / 2f).roundToInt()
            val cy = ((rect.top + rect.bottom) / 2f).roundToInt()
            val videoHalfW = (rect.right - rect.left) / 2f
            val maxDistPx = 0.50f * 2.2f * videoHalfW
            // Sample strictly inside the 100% falloff plateau (dist < fadeStart * maxDistPx)
            val offset = (maxDistPx * 0.06f).roundToInt().coerceAtLeast(4)

            val samples = listOf(
                "top" to shot.getPixel(cx, (rect.top - offset).roundToInt()),
                "bottom" to shot.getPixel(cx, (rect.bottom + offset).roundToInt()),
                "left" to shot.getPixel((rect.left - offset).roundToInt(), cy),
                "right" to shot.getPixel((rect.right + offset).roundToInt(), cy)
            )
            for ((side, pixel) in samples) {
                assertColorClose(
                    label = "border $side for ${formatRgb(inputColor)}",
                    expected = inputColor,
                    actual = pixel,
                    tolerance = 3
                )
            }
            shot.recycle()
        }
    }

    @Test
    fun blurDoesNotBrightenRaysBeyondInputColor() {
        val inputColor = Color.rgb(40, 70, 110)
        val rect = configureCenteredVideo(
            blur = 30f,
            brightness = 1.0f,
            contrast = 1.0f,
            vibrance = 0.0f,
            spreadLimit = 0.50f,
            fadeStart = 0.15f,
            fadeCurve = 35f,
            detectLetterbox = false
        )
        feedSolidFrame(inputColor)
        val shot = captureBackdrop()

        val cx = ((rect.left + rect.right) / 2f).roundToInt()
        val sampleOffsets = listOf(4, 12, 24, 48)
        for (offset in sampleOffsets) {
            val topY = (rect.top - offset).roundToInt().coerceAtLeast(0)
            val botY = (rect.bottom + offset).roundToInt().coerceAtMost(shot.height - 1)
            for (pixel in listOf(shot.getPixel(cx, topY), shot.getPixel(cx, botY))) {
                assertTrue(
                    "Blurred ray brighter than input at offset=$offset: actual=${formatRgb(pixel)} vs input=${formatRgb(inputColor)}",
                    Color.red(pixel) <= Color.red(inputColor) + 3 &&
                        Color.green(pixel) <= Color.green(inputColor) + 3 &&
                        Color.blue(pixel) <= Color.blue(inputColor) + 3
                )
            }
        }
        shot.recycle()
    }

    @Test
    fun falloffMatchesKroosCurve() {
        val inputColor = Color.rgb(180, 120, 60)
        val spreadLimit = 0.50f
        val fadeStart = 0.15f
        val fadeCurve = 35f
        val rect = configureCenteredVideo(
            blur = 0f,
            brightness = 1.0f,
            contrast = 1.0f,
            vibrance = 0.0f,
            spreadLimit = spreadLimit,
            fadeStart = fadeStart,
            fadeCurve = fadeCurve,
            detectLetterbox = false
        )
        feedSolidFrame(inputColor)
        val shot = captureBackdrop()

        val cx = ((rect.left + rect.right) / 2f).roundToInt()
        val videoHalfW = (rect.right - rect.left) / 2f
        val maxDistPx = spreadLimit * 2.2f * videoHalfW

        // 1. Inside fadeStart plateau (dist = 0.07) -> falloff = 1.0
        val nearY = (rect.bottom + maxDistPx * 0.07f).roundToInt()
        assertColorClose("near plateau", inputColor, shot.getPixel(cx, nearY), tolerance = 3)

        // 2. Mid-falloff (dist = 0.50) -> Kroos formula: 1 - pow((dist - fadeStart) / (1 - fadeStart), 16 / (fadeCurve * 0.64))
        val distMid = 0.50f
        val easing = 16f / (fadeCurve * 0.64f)
        val progress = (distMid - fadeStart) / (1f - fadeStart)
        val expectedFalloff = 1f - progress.toDouble().pow(easing.toDouble()).toFloat()
        val expectedMid = Color.rgb(
            (Color.red(inputColor) * expectedFalloff).roundToInt(),
            (Color.green(inputColor) * expectedFalloff).roundToInt(),
            (Color.blue(inputColor) * expectedFalloff).roundToInt()
        )
        val midY = (rect.bottom + maxDistPx * distMid).roundToInt()
        assertColorClose("mid falloff (dist=0.50)", expectedMid, shot.getPixel(cx, midY), tolerance = 6)

        // 3. Beyond maxDistPx -> pure black (0, 0, 0)
        val farY = (rect.bottom + maxDistPx * 1.15f).roundToInt().coerceAtMost(shot.height - 2)
        if (farY > rect.bottom + maxDistPx + 4f) {
            assertColorClose("beyond maxDistPx", Color.BLACK, shot.getPixel(cx, farY), tolerance = 1)
        }
        shot.recycle()
    }

    @Test
    fun brightnessScalesLinearlyWithoutSquaring() {
        val inputColor = Color.rgb(160, 100, 60)
        val rect = configureCenteredVideo(
            blur = 0f,
            brightness = 0.5f,
            contrast = 1.0f,
            vibrance = 0.0f,
            spreadLimit = 0.50f,
            fadeStart = 0.15f,
            fadeCurve = 35f,
            detectLetterbox = false
        )
        feedSolidFrame(inputColor)
        val shot = captureBackdrop()

        val cx = ((rect.left + rect.right) / 2f).roundToInt()
        val videoHalfW = (rect.right - rect.left) / 2f
        val offset = (0.50f * 2.2f * videoHalfW * 0.06f).roundToInt().coerceAtLeast(4)
        val actual = shot.getPixel(cx, (rect.bottom + offset).roundToInt())

        // Linear 0.5 scaling -> (80, 50, 30), NOT squared 0.25 -> (40, 25, 15)
        assertColorClose("brightness 0.5 linear", Color.rgb(80, 50, 30), actual, tolerance = 4)
        shot.recycle()
    }

    @Test
    fun disabledDirectionsRenderPureBlack() {
        val inputColor = Color.rgb(100, 140, 200)
        val rect = configureCenteredVideo(
            blur = 0f,
            brightness = 1.0f,
            contrast = 1.0f,
            vibrance = 0.0f,
            spreadLimit = 0.50f,
            fadeStart = 0.15f,
            fadeCurve = 35f,
            detectLetterbox = false,
            dirTop = false,
            dirLeft = false,
            dirBottom = true,
            dirRight = true
        )
        feedSolidFrame(inputColor)
        val shot = captureBackdrop()

        val cx = ((rect.left + rect.right) / 2f).roundToInt()
        val cy = ((rect.top + rect.bottom) / 2f).roundToInt()
        val videoHalfW = (rect.right - rect.left) / 2f
        val offset = (0.50f * 2.2f * videoHalfW * 0.06f).roundToInt().coerceAtLeast(4)

        assertColorClose("disabled top", Color.BLACK, shot.getPixel(cx, (rect.top - offset).roundToInt()), tolerance = 1)
        assertColorClose("disabled left", Color.BLACK, shot.getPixel((rect.left - offset).roundToInt(), cy), tolerance = 1)
        assertColorClose("enabled bottom", inputColor, shot.getPixel(cx, (rect.bottom + offset).roundToInt()), tolerance = 3)
        assertColorClose("enabled right", inputColor, shot.getPixel((rect.right + offset).roundToInt(), cy), tolerance = 3)
        shot.recycle()
    }

    @Test
    fun letterboxCropProjectsContentColorInsteadOfBlackBars() {
        val contentColor = Color.rgb(40, 180, 120)
        val rect = configureCenteredVideo(
            blur = 0f,
            brightness = 1.0f,
            contrast = 1.0f,
            vibrance = 0.0f,
            spreadLimit = 0.50f,
            fadeStart = 0.25f,
            fadeCurve = 35f,
            detectLetterbox = true
        )

        // Build a 128x72 frame with 25% black letterbox bars top and bottom
        val frame = createBitmap(128, 72)
        val pixels = IntArray(128 * 72) { Color.BLACK }
        for (y in 18 until 54) {
            val row = y * 128
            for (x in 0 until 128) {
                pixels[row + x] = contentColor
            }
        }
        frame.setPixels(pixels, 0, 128, 0, 0, 128, 72)

        // Feed enough frames during warmup for LetterboxDetector certainty to lock in
        instrumentation.runOnMainSync {
            repeat(20) {
                activity.backdropView.processFrame(frame)
            }
        }
        waitForNextFrames()
        val shot = captureBackdrop()
        frame.recycle()

        val cx = ((rect.left + rect.right) / 2f).roundToInt()
        val topRay = shot.getPixel(cx, (rect.top - 8f).roundToInt())
        val bottomRay = shot.getPixel(cx, (rect.bottom + 8f).roundToInt())

        // Both top and bottom rays must project the green content color, not black bars
        assertTrue("Top ray too dark (letterbox not cropped): ${formatRgb(topRay)}", Color.green(topRay) > 100)
        assertTrue("Bottom ray too dark (letterbox not cropped): ${formatRgb(bottomRay)}", Color.green(bottomRay) > 100)
        shot.recycle()
    }

    @Test
    fun pillarboxCropProjectsContentColorInsteadOfBlackBars() {
        val contentColor = Color.rgb(180, 60, 140)
        val rect = configureCenteredVideo(
            blur = 0f,
            brightness = 1.0f,
            contrast = 1.0f,
            vibrance = 0.0f,
            spreadLimit = 0.50f,
            fadeStart = 0.25f,
            fadeCurve = 35f,
            detectLetterbox = true
        )

        // Build a 128x72 frame with 25% black pillarbox bars left and right
        val frame = createBitmap(128, 72)
        val pixels = IntArray(128 * 72) { Color.BLACK }
        for (y in 0 until 72) {
            val row = y * 128
            for (x in 32 until 96) {
                pixels[row + x] = contentColor
            }
        }
        frame.setPixels(pixels, 0, 128, 0, 0, 128, 72)

        instrumentation.runOnMainSync {
            repeat(20) {
                activity.backdropView.processFrame(frame)
            }
        }
        waitForNextFrames()
        val shot = captureBackdrop()
        frame.recycle()

        val cy = ((rect.top + rect.bottom) / 2f).roundToInt()
        val leftRay = shot.getPixel((rect.left - 8f).roundToInt(), cy)
        val rightRay = shot.getPixel((rect.right + 8f).roundToInt(), cy)

        assertTrue("Left ray too dark (pillarbox not cropped): ${formatRgb(leftRay)}", Color.red(leftRay) > 100)
        assertTrue("Right ray too dark (pillarbox not cropped): ${formatRgb(rightRay)}", Color.red(rightRay) > 100)
        shot.recycle()
    }

    @Test
    fun vibranceAndContrastBehaveSmoothlyAtBounds() {
        val baseColor = Color.rgb(160, 100, 100)

        // 1. High vibrance (+1.0): saturation increases (R stays strong, G/B drop), no NaN/white blowup
        val rectPos = configureCenteredVideo(
            blur = 0f, brightness = 1.0f, contrast = 1.0f, vibrance = 1.0f,
            spreadLimit = 0.50f, fadeStart = 0.20f, fadeCurve = 35f, detectLetterbox = false
        )
        feedSolidFrame(baseColor)
        val shotPos = captureBackdrop()
        val cx = ((rectPos.left + rectPos.right) / 2f).roundToInt()
        val posRay = shotPos.getPixel(cx, (rectPos.bottom + 10f).roundToInt())
        shotPos.recycle()

        assertTrue("Positive vibrance should keep red dominant: ${formatRgb(posRay)}", Color.red(posRay) >= 150)
        assertTrue(
            "Positive vibrance should increase R-G separation (> 60): ${formatRgb(posRay)}",
            Color.red(posRay) - Color.green(posRay) > 65
        )

        // 2. Negative vibrance (-1.0): desaturates toward neutral gray, no NaN
        configureCenteredVideo(
            blur = 0f, brightness = 1.0f, contrast = 1.0f, vibrance = -1.0f,
            spreadLimit = 0.50f, fadeStart = 0.20f, fadeCurve = 35f, detectLetterbox = false
        )
        feedSolidFrame(baseColor)
        val shotNeg = captureBackdrop()
        val negRay = shotNeg.getPixel(cx, (rectPos.bottom + 10f).roundToInt())
        shotNeg.recycle()

        assertTrue(
            "Negative vibrance should reduce R-G separation (< 25): ${formatRgb(negRay)}",
            abs(Color.red(negRay) - Color.green(negRay)) < 25
        )

        // 3. Contrast 1.5 around midpoint 128: 160 -> ~176, 100 -> ~86
        configureCenteredVideo(
            blur = 0f, brightness = 1.0f, contrast = 1.5f, vibrance = 0.0f,
            spreadLimit = 0.50f, fadeStart = 0.20f, fadeCurve = 35f, detectLetterbox = false
        )
        feedSolidFrame(baseColor)
        val shotContrast = captureBackdrop()
        val contrastRay = shotContrast.getPixel(cx, (rectPos.bottom + 10f).roundToInt())
        shotContrast.recycle()

        assertColorClose("contrast 1.5", Color.rgb(176, 86, 86), contrastRay, tolerance = 5)
    }

    @Test
    fun oledModeSuppressesNearBlackWithoutAffectingNormalFrames() {
        val rect = configureCenteredVideo(
            blur = 0f, brightness = 1.0f, contrast = 1.0f, vibrance = 0.0f,
            spreadLimit = 0.50f, fadeStart = 0.20f, fadeCurve = 35f, detectLetterbox = false
        )
        instrumentation.runOnMainSync {
            activity.backdropView.isOledMode = true
        }
        val cx = ((rect.left + rect.right) / 2f).roundToInt()

        // Near-black frame (V <= 0.055) should drop to pure black
        feedSolidFrame(Color.rgb(4, 4, 4))
        val darkShot = captureBackdrop()
        val darkRay = darkShot.getPixel(cx, (rect.bottom + 10f).roundToInt())
        darkShot.recycle()
        assertTrue("OLED mode should attenuate near-black frame: ${formatRgb(darkRay)}", Color.red(darkRay) <= 2)

        // Lifted near-black frame (e.g. SurfaceView PixelCopy ~12/255, V ~ 0.047 < 0.055) -> pure 0
        feedSolidFrame(Color.rgb(12, 12, 12))
        val liftedDarkShot = captureBackdrop()
        val liftedDarkRay = liftedDarkShot.getPixel(cx, (rect.bottom + 10f).roundToInt())
        liftedDarkShot.recycle()
        assertColorClose("OLED mode lifted near-black frame", Color.BLACK, liftedDarkRay, tolerance = 1)

        // Deep saturated blue (low Rec.709 lum ~ 0.051, but high V ~ 0.71) should remain untouched
        val deepBlue = Color.rgb(0, 0, 180)
        feedSolidFrame(deepBlue)
        val blueShot = captureBackdrop()
        val blueRay = blueShot.getPixel(cx, (rect.bottom + 10f).roundToInt())
        blueShot.recycle()
        assertColorClose("OLED mode deep blue frame", deepBlue, blueRay, tolerance = 3)

        // Normal bright frame should remain untouched
        val normalColor = Color.rgb(100, 140, 180)
        feedSolidFrame(normalColor)
        val brightShot = captureBackdrop()
        val brightRay = brightShot.getPixel(cx, (rect.bottom + 10f).roundToInt())
        brightShot.recycle()
        assertColorClose("OLED mode normal frame", normalColor, brightRay, tolerance = 3)
    }

    @Test
    fun resetAndDisableClearRenderedGlowToBlack() {
        val rect = configureCenteredVideo(
            blur = 0f, brightness = 1.0f, contrast = 1.0f, vibrance = 0.0f,
            spreadLimit = 0.50f, fadeStart = 0.20f, fadeCurve = 35f, detectLetterbox = false
        )
        val cx = ((rect.left + rect.right) / 2f).roundToInt()
        feedSolidFrame(Color.rgb(120, 160, 200))

        // Disable ambient light -> must render pure black
        instrumentation.runOnMainSync {
            activity.backdropView.isAmbientEnabled = false
        }
        waitForNextFrames()
        val disabledShot = captureBackdrop()
        assertColorClose("disabled ambient", Color.BLACK, disabledShot.getPixel(cx, (rect.bottom + 10f).roundToInt()), tolerance = 1)
        disabledShot.recycle()

        // Re-enable, feed frame, then reset() -> must clear to pure black
        instrumentation.runOnMainSync {
            activity.backdropView.isAmbientEnabled = true
        }
        feedSolidFrame(Color.rgb(120, 160, 200))
        instrumentation.runOnMainSync {
            activity.backdropView.reset()
        }
        waitForNextFrames()
        val resetShot = captureBackdrop()
        assertColorClose("reset ambient", Color.BLACK, resetShot.getPixel(cx, (rect.bottom + 10f).roundToInt()), tolerance = 1)
        resetShot.recycle()
    }

    @Test
    fun cpuFallbackRendersAccurateColorBrightnessAndDirections() {
        val inputColor = Color.rgb(120, 160, 80)
        val rect = configureCenteredVideo(
            blur = 0f, brightness = 1.0f, contrast = 1.0f, vibrance = 0.0f,
            spreadLimit = 0.50f, fadeStart = 0.25f, fadeCurve = 35f, detectLetterbox = false,
            dirTop = false, dirBottom = true, dirLeft = true, dirRight = true
        )
        instrumentation.runOnMainSync {
            activity.backdropView.disableShaderForTesting()
        }
        feedSolidFrame(inputColor)
        val shot = captureBackdrop()

        val cx = ((rect.left + rect.right) / 2f).roundToInt()
        val bottomRay = shot.getPixel(cx, (rect.bottom + 14f).roundToInt())
        val topRay = shot.getPixel(cx, (rect.top - 14f).roundToInt())
        shot.recycle()

        // Fallback uses a 32x32 grid with 2 box-blur passes, so allow slightly wider tolerance
        assertColorClose("fallback enabled bottom", inputColor, bottomRay, tolerance = 10)
        assertColorClose("fallback disabled top", Color.BLACK, topRay, tolerance = 4)

        // Linear brightness 0.5 on fallback (must scale to ~50%, not b^2 = 25%)
        instrumentation.runOnMainSync {
            activity.backdropView.brightness = 0.5f
        }
        waitForNextFrames()
        val dimShot = captureBackdrop()
        val dimRay = dimShot.getPixel(cx, (rect.bottom + 14f).roundToInt())
        dimShot.recycle()
        assertColorClose("fallback brightness 0.5", Color.rgb(60, 80, 40), dimRay, tolerance = 10)

        // OLED mode suppression on fallback for near-black frame (feed multiple frames so
        // computeAverageColor's 0.2f exponential average settles below the 0.05 luminance threshold)
        instrumentation.runOnMainSync {
            activity.backdropView.brightness = 1.0f
            activity.backdropView.isOledMode = true
        }
        val darkBitmap = createBitmap(128, 72)
        darkBitmap.eraseColor(Color.rgb(3, 3, 3))
        instrumentation.runOnMainSync {
            repeat(25) {
                activity.backdropView.processFrame(darkBitmap)
            }
        }
        darkBitmap.recycle()
        waitForNextFrames()
        val oledShot = captureBackdrop()
        val oledRay = oledShot.getPixel(cx, (rect.bottom + 14f).roundToInt())
        oledShot.recycle()
        assertTrue("Fallback OLED should attenuate near-black: ${formatRgb(oledRay)}", Color.red(oledRay) <= 1)
    }

    private data class VideoRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

    private fun configureCenteredVideo(
        blur: Float,
        brightness: Float,
        contrast: Float,
        vibrance: Float,
        spreadLimit: Float,
        fadeStart: Float,
        fadeCurve: Float,
        detectLetterbox: Boolean,
        dirTop: Boolean = true,
        dirBottom: Boolean = true,
        dirLeft: Boolean = true,
        dirRight: Boolean = true
    ): VideoRect {
        lateinit var rect: VideoRect
        instrumentation.runOnMainSync {
            val view = activity.backdropView
            view.reset()
            view.isAmbientEnabled = true
            view.blur = blur
            view.brightness = brightness
            view.contrast = contrast
            view.vibrance = vibrance
            view.spreadLimit = spreadLimit
            view.fadeStart = fadeStart
            view.fadeCurve = fadeCurve
            view.flickerReduction = 0
            view.isOledMode = false
            view.isLetterboxDetectionEnabled = detectLetterbox
            view.directionTop = dirTop
            view.directionBottom = dirBottom
            view.directionLeft = dirLeft
            view.directionRight = dirRight

            // Place a 16:9 video centered inside the backdrop with generous margin on all 4 sides
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            val videoW = w * 0.44f
            val videoH = videoW * 9f / 16f
            val left = (w - videoW) / 2f
            val top = (h - videoH) / 2f
            rect = VideoRect(left, top, left + videoW, top + videoH)
            view.updateVideoPosition(rect.left, rect.top, rect.right, rect.bottom)
        }
        return rect
    }

    private fun feedSolidFrame(color: Int) {
        val bitmap = createBitmap(128, 72)
        bitmap.eraseColor(color)
        instrumentation.runOnMainSync {
            activity.backdropView.processFrame(bitmap)
        }
        bitmap.recycle()
        waitForNextFrames()
    }

    private fun waitForLayout() {
        val latch = CountDownLatch(1)
        instrumentation.runOnMainSync {
            val view = activity.backdropView
            if (view.width > 0 && view.height > 0) {
                latch.countDown()
            } else {
                view.viewTreeObserver.addOnGlobalLayoutListener {
                    if (view.width > 0 && view.height > 0) {
                        latch.countDown()
                    }
                }
            }
        }
        assertTrue("Backdrop view did not lay out in time", latch.await(5, TimeUnit.SECONDS))
        waitForNextFrames()
    }

    private fun waitForNextFrames(count: Int = 3) {
        repeat(count) {
            val latch = CountDownLatch(1)
            instrumentation.runOnMainSync {
                Choreographer.getInstance().postFrameCallback { latch.countDown() }
            }
            assertTrue("Frame callback timed out", latch.await(3, TimeUnit.SECONDS))
        }
    }

    private fun captureBackdrop(): Bitmap {
        var width = 0
        var height = 0
        val loc = IntArray(2)
        instrumentation.runOnMainSync {
            val view = activity.backdropView
            width = view.width
            height = view.height
            view.getLocationInWindow(loc)
        }
        val dst = createBitmap(width, height)
        val srcRect = Rect(loc[0], loc[1], loc[0] + width, loc[1] + height)
        val latch = CountDownLatch(1)
        var copyResult = -1
        PixelCopy.request(
            activity.window,
            srcRect,
            dst,
            { result ->
                copyResult = result
                latch.countDown()
            },
            copyHandler
        )
        assertTrue("PixelCopy timed out", latch.await(5, TimeUnit.SECONDS))
        assertEquals("PixelCopy failed with code $copyResult", PixelCopy.SUCCESS, copyResult)
        return dst
    }

    private fun assertColorClose(label: String, expected: Int, actual: Int, tolerance: Int) {
        val dr = abs(Color.red(expected) - Color.red(actual))
        val dg = abs(Color.green(expected) - Color.green(actual))
        val db = abs(Color.blue(expected) - Color.blue(actual))
        assertTrue(
            "$label: expected ${formatRgb(expected)} (±$tolerance), got ${formatRgb(actual)}",
            dr <= tolerance && dg <= tolerance && db <= tolerance
        )
    }

    private fun formatRgb(c: Int): String =
        "RGB(${Color.red(c)}, ${Color.green(c)}, ${Color.blue(c)})"
}
