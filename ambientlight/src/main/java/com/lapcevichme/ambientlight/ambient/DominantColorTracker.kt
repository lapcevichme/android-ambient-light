package com.lapcevichme.ambientlight.ambient

import kotlin.math.abs

/**
 * Tracks a temporally smoothed dominant/average RGB color of the active (cropped) video area
 * for UI elevation shadow tints and fallback OLED alpha suppression.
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

    /**
     * Updates the smoothed average color from [pixels] within [crop].
     *
     * @return the newly reported opaque ARGB color if it drifted by at least 2 channel levels
     *         from the previous report (or is the first report), or `null` if unchanged / skipped.
     */
    fun update(
        pixels: IntArray,
        width: Int,
        height: Int,
        crop: CropBounds,
        immediate: Boolean = false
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
            lastAvgR += (sumR / total - lastAvgR) * SMOOTH_FACTOR
            lastAvgG += (sumG / total - lastAvgG) * SMOOTH_FACTOR
            lastAvgB += (sumB / total - lastAvgB) * SMOOTH_FACTOR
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

    /**
     * Computes the fallback OLED paint alpha (`0..255`) from the current smoothed average color.
     */
    fun computeOledAlpha(isOledMode: Boolean): Int {
        if (!isOledMode) return 255
        val v = maxOf(lastAvgR, maxOf(lastAvgG, lastAvgB)) / 255f
        val t = ((v - OLED_BLACK_LOW) / (OLED_BLACK_HIGH - OLED_BLACK_LOW)).coerceIn(0f, 1f)
        val factor = t * t * (3f - 2f * t)
        return (255f * factor + 0.5f).toInt().coerceIn(0, 255)
    }

    fun reset() {
        hasComputedAverage = false
        reportedColor = TRANSPARENT
    }

    private companion object {
        const val TRANSPARENT = 0
        const val SMOOTH_FACTOR = 0.2f
        const val REPORT_DRIFT_THRESHOLD = 2
        const val OLED_BLACK_LOW = 0.055f
        const val OLED_BLACK_HIGH = 0.11f
    }
}
