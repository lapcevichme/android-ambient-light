package io.github.lapcevichme.ambientlight

import android.graphics.Bitmap
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

/**
 * Temporal frame blending with cubic luminance difference response curve.
 * Ported from Wessel Kroos' canvas-webgl.js flicker reduction algorithm, with two additions:
 *
 * 1. Scene cut bypass: Kroos' curve gives large changes slightly LESS weight, so a hard cut would
 *    trail behind for several frames. When the whole frame changes a lot, the new frame is taken as is.
 * 2. Time-based weight: the per-frame blend is defined at [REFERENCE_FPS] and rescaled by the real
 *    frame interval, so 24 and 60 fps videos settle in the same time.
 *
 * All buffers are reused between frames (no per-frame allocations).
 */
internal class TemporalSmoother(
    var flickerReductionPercent: Int = 10,
) {
    private var previousPixels = IntArray(0)
    private var currentPixels = IntArray(0)
    // Ping-pong pair of Bitmaps so RenderThread can safely sample the previous frame while worker writes the next
    private val smoothedBuffers = arrayOfNulls<Bitmap>(2)
    private var bufferIndex = 0
    private var hasPrevious = false
    private var lastFrameTimeMs = 0L

    // 256-entry fixed-point LUT (0..256) for previousWeight(diff) to avoid per-pixel Math.pow() and float math
    private val prevWeightLut = IntArray(256)
    private var lastLutFlickerPercent = -1
    private var lastLutFrameScale = -1f

    /** Latest smoothed ARGB_8888 pixels (valid when [lastWidth] > 0 && [lastHeight] > 0). */
    val lastSmoothedPixels: IntArray get() = previousPixels
    var lastWidth: Int = 0
        private set
    var lastHeight: Int = 0
        private set

    fun smooth(input: Bitmap, frameTimeMs: Long = SystemClock.uptimeMillis()): Bitmap {
        val width = input.width
        val height = input.height
        val pixelCount = width * height
        if (currentPixels.size != pixelCount) {
            currentPixels = IntArray(pixelCount)
        }
        input.getPixels(currentPixels, 0, width, 0, 0, width, height)
        return smoothPixels(currentPixels, width, height, frameTimeMs)
    }

    fun smoothPixels(
        inputPixels: IntArray,
        width: Int,
        height: Int,
        frameTimeMs: Long = SystemClock.uptimeMillis(),
    ): Bitmap {
        val pixelCount = width * height
        require(width > 0 && height > 0 && inputPixels.size >= pixelCount) {
            "Invalid frame dimensions (${width}x$height) for pixel buffer of size ${inputPixels.size}"
        }

        val sourcePixels = if (flickerReductionPercent <= 0) {
            // Bypass previousPixels copy when temporal smoothing is disabled
            hasPrevious = false
            lastFrameTimeMs = frameTimeMs
            lastWidth = 0
            lastHeight = 0
            inputPixels
        } else {
            smoothPixelsOnly(inputPixels, width, height, frameTimeMs)
            previousPixels
        }

        val firstBuffer = smoothedBuffers[0]
        if (firstBuffer == null || firstBuffer.width != width || firstBuffer.height != height) {
            smoothedBuffers[0] = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            smoothedBuffers[1] = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bufferIndex = 0
        }
        val currentSmoothed = smoothedBuffers[bufferIndex]!!
        bufferIndex = bufferIndex xor 1

        currentSmoothed.setPixels(sourcePixels, 0, width, 0, 0, width, height)
        return currentSmoothed
    }

    /**
     * Smooths [inputPixels] into [lastSmoothedPixels] without allocating or updating a [Bitmap].
     * Used on the CPU fallback path where only the ARGB pixel array is needed.
     */
    fun smoothPixelsOnly(
        inputPixels: IntArray,
        width: Int,
        height: Int,
        frameTimeMs: Long = SystemClock.uptimeMillis(),
    ) {
        if (width <= 0 || height <= 0) return
        val pixelCount = width * height
        if (inputPixels.size < pixelCount) return

        if (previousPixels.size != pixelCount) {
            previousPixels = IntArray(pixelCount)
            hasPrevious = false
        } else if (lastWidth != width || lastHeight != height) {
            hasPrevious = false
        }
        lastWidth = width
        lastHeight = height

        val prev = previousPixels

        val frameIntervalMs = (frameTimeMs - lastFrameTimeMs).coerceIn(MIN_FRAME_INTERVAL_MS, MAX_FRAME_INTERVAL_MS)
        lastFrameTimeMs = frameTimeMs

        if (!hasPrevious || flickerReductionPercent <= 0 || isSceneCut(inputPixels, prev, pixelCount)) {
            System.arraycopy(inputPixels, 0, prev, 0, pixelCount)
            hasPrevious = true
            return
        }

        val frameScale = frameIntervalMs * REFERENCE_FPS / 1000f
        updateWeightLut(flickerReductionPercent, frameScale)
        val lut = prevWeightLut

        for (i in 0 until pixelCount) {
            val c = inputPixels[i]
            val p = prev[i]

            val currR = c shr 16 and 0xFF
            val currG = c shr 8 and 0xFF
            val currB = c and 0xFF

            val pastR = p shr 16 and 0xFF
            val pastG = p shr 8 and 0xFF
            val pastB = p and 0xFF

            // Rec. 709 luminance difference in [0..255]
            val diffIdx = abs(
                (currR * 213 + currG * 715 + currB * 72) -
                    (pastR * 213 + pastG * 715 + pastB * 72)
            ) / 1000
            val previousWeight = lut[if (diffIdx > 255) 255 else diffIdx]
            val currentWeight = 256 - previousWeight

            // Fixed-point rounding (+128 before >> 8): stays within [0..255] with no float conversions
            val outR = (currR * currentWeight + pastR * previousWeight + 128) ushr 8
            val outG = (currG * currentWeight + pastG * previousWeight + 128) ushr 8
            val outB = (currB * currentWeight + pastB * previousWeight + 128) ushr 8

            prev[i] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
        }
    }

    private fun updateWeightLut(flickerPercent: Int, frameScale: Float) {
        // 0.04f absorbs +/-1 ms uptimeMillis() jitter (0.03f per ms at 30fps ref) on steady 60/24fps streams
        if (flickerPercent == lastLutFlickerPercent && abs(frameScale - lastLutFrameScale) < 0.04f) {
            return
        }
        lastLutFlickerPercent = flickerPercent
        lastLutFrameScale = frameScale
        // Kroos' flicker reduction multiplier: (118 - flickerReduction) / 118
        val flickerMultiplier = ((118 - flickerPercent).coerceIn(1, 118)).toFloat() / 118f
        for (i in 0..255) {
            val diff = i / 255f
            // Cubic response curve from canvas-webgl.js:
            // percentage = min(1., (1. - (difference^3)) * flickerReductionDifference)
            val percentage = min(1f, (1f - diff * diff * diff) * flickerMultiplier)
            // Same settling time at any frame rate: keep (1 - percentage) per reference frame
            prevWeightLut[i] = ((1f - percentage).pow(frameScale) * 256f + 0.5f).toInt().coerceIn(0, 256)
        }
    }

    private fun isSceneCut(curr: IntArray, prev: IntArray, pixelCount: Int): Boolean {
        var sum = 0L
        var sampled = 0
        var i = 0
        while (i < pixelCount) {
            val c = curr[i]
            val p = prev[i]
            val cLum = (c shr 16 and 0xFF) * 213 + (c shr 8 and 0xFF) * 715 + (c and 0xFF) * 72
            val pLum = (p shr 16 and 0xFF) * 213 + (p shr 8 and 0xFF) * 715 + (p and 0xFF) * 72
            sum += abs(cLum - pLum)
            sampled++
            i += SCENE_CUT_SAMPLE_STEP
        }
        if (sampled == 0) return false
        // Threshold in [0..255000] scale (0.15 * 255 * 1000 = 38250)
        return sum > sampled * SCENE_CUT_THRESHOLD_SCALED
    }

    fun reset() {
        hasPrevious = false
        lastWidth = 0
        lastHeight = 0
    }

    fun releaseBuffers() {
        smoothedBuffers[0] = null
        smoothedBuffers[1] = null
        bufferIndex = 0
        previousPixels = IntArray(0)
        currentPixels = IntArray(0)
        hasPrevious = false
        lastWidth = 0
        lastHeight = 0
    }

    private companion object {
        const val REFERENCE_FPS = 30f
        const val MIN_FRAME_INTERVAL_MS = 4L
        const val MAX_FRAME_INTERVAL_MS = 250L
        const val SCENE_CUT_SAMPLE_STEP = 5
        /** Mean absolute luminance change of the whole frame (0.15 * 255 * 1000) that counts as a scene cut. */
        const val SCENE_CUT_THRESHOLD_SCALED = 38_250L
    }
}
