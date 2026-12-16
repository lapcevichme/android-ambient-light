package io.github.lapcevichme.ambientlight

import kotlin.math.abs
import kotlin.math.pow

/**
 * Tracks a temporally smoothed dominant/average RGB color of the active (cropped) video area
 * for UI elevation shadow tints.
 *
 * Uses pure ARGB integer bit-packing (no `android.graphics.Color` dependency) so it runs in
 * plain JVM unit tests as well as on Android.
 */
internal class DominantColorTracker {

    // Smoothed average color kept as floats: integer steps of 0.2 * diff stall up to 4 levels short
    var lastAvgR: Float = 40f
        private set
    var lastAvgG: Float = 40f
        private set
    var lastAvgB: Float = 40f
        private set
    private var hasComputedAverage: Boolean = false
    private var reportedColor: Int = TRANSPARENT
    private var lastFrameTimeMs: Long = NO_TIMESTAMP

    /**
     * Updates the smoothed average color from [pixels] within [crop].
     *
     * @param frameTimeMs Monotonic frame timestamp in milliseconds (`uptimeMillis`). When provided,
     *        smoothing is scaled relative to [REFERENCE_FPS] so 24/30/60 fps streams settle at the
     *        same wall-clock speed. Passing [NO_TIMESTAMP] applies one reference-frame step.
     * @return the newly reported opaque ARGB color if it drifted by at least 2 channel levels
     *         from the previous report (or is the first report), or `null` if unchanged / skipped.
     */
    fun update(
        pixels: IntArray,
        width: Int,
        height: Int,
        crop: AmbientCropBounds,
        immediate: Boolean = false,
        frameTimeMs: Long = NO_TIMESTAMP,
    ): Int? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null

        // Only the visible content: black bars would darken the average (and over-suppress OLED glow)
        val x0 = (crop.left * width).toInt().coerceIn(0, width - 1)
        val x1 = ((1f - crop.right) * width).toInt().coerceIn(x0 + 1, width)
        val y0 = (crop.top * height).toInt().coerceIn(0, height - 1)
        val y1 = ((1f - crop.bottom) * height).toInt().coerceIn(y0 + 1, height)

        val step = if (x1 - x0 >= 4 && y1 - y0 >= 4) 2 else 1
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var sampledCount = 0
        var y = y0
        while (y < y1) {
            val row = y * width
            var x = x0
            while (x < x1) {
                val pixel = pixels[row + x]
                sumR += (pixel ushr 16) and 0xFF
                sumG += (pixel ushr 8) and 0xFF
                sumB += pixel and 0xFF
                sampledCount++
                x += step
            }
            y += step
        }
        val total = sampledCount.coerceAtLeast(1).toFloat()

        if (immediate || !hasComputedAverage) {
            lastAvgR = sumR / total
            lastAvgG = sumG / total
            lastAvgB = sumB / total
            hasComputedAverage = true
        } else {
            val effectiveFactor = computeEffectiveSmoothFactor(frameTimeMs)
            lastAvgR += (sumR / total - lastAvgR) * effectiveFactor
            lastAvgG += (sumG / total - lastAvgG) * effectiveFactor
            lastAvgB += (sumB / total - lastAvgB) * effectiveFactor
        }
        if (frameTimeMs >= 0L) {
            lastFrameTimeMs = frameTimeMs
        }

        val r = (lastAvgR + 0.5f).toInt().coerceIn(0, 255)
        val g = (lastAvgG + 0.5f).toInt().coerceIn(0, 255)
        val b = (lastAvgB + 0.5f).toInt().coerceIn(0, 255)
        val color = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

        // Report once the color drifted noticeably from the last reported one (not per smoothing step)
        val prevR = (reportedColor ushr 16) and 0xFF
        val prevG = (reportedColor ushr 8) and 0xFF
        val prevB = reportedColor and 0xFF
        val hasChanged = reportedColor == TRANSPARENT ||
            abs(r - prevR) >= REPORT_DRIFT_THRESHOLD ||
            abs(g - prevG) >= REPORT_DRIFT_THRESHOLD ||
            abs(b - prevB) >= REPORT_DRIFT_THRESHOLD
        return if (hasChanged) {
            reportedColor = color
            color
        } else {
            null
        }
    }

    private fun computeEffectiveSmoothFactor(frameTimeMs: Long): Float {
        if (frameTimeMs < 0L || lastFrameTimeMs < 0L || frameTimeMs <= lastFrameTimeMs) {
            return SMOOTH_FACTOR
        }
        val frameIntervalMs = (frameTimeMs - lastFrameTimeMs).coerceIn(MIN_FRAME_INTERVAL_MS, MAX_FRAME_INTERVAL_MS)
        val frameScale = frameIntervalMs * REFERENCE_FPS / 1000f
        return (1f - (1f - SMOOTH_FACTOR).pow(frameScale)).coerceIn(0f, 1f)
    }

    fun reset() {
        hasComputedAverage = false
        reportedColor = TRANSPARENT
        lastFrameTimeMs = NO_TIMESTAMP
    }

    private companion object {
        const val TRANSPARENT = 0
        const val NO_TIMESTAMP = -1L
        const val SMOOTH_FACTOR = 0.2f
        const val REFERENCE_FPS = 30f
        const val MIN_FRAME_INTERVAL_MS = 4L
        const val MAX_FRAME_INTERVAL_MS = 250L
        const val REPORT_DRIFT_THRESHOLD = 2
    }
}
