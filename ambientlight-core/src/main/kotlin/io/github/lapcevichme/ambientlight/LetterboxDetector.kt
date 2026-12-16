package io.github.lapcevichme.ambientlight

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Detects horizontal (letterbox) and vertical (pillarbox) bars along video frame borders.
 *
 * Full port of Wessel Kroos' `bar-detection.js` algorithm adapted for mobile downsampled frames
 * (e.g., 128x72) with proportional window scaling and adaptive throttling:
 *
 * 1. Edge Reference Color (`getAverageColor`): Samples 4 outer lines and iteratively discards
 *    outliers to find the true bar color (resistant to corner logos/subtitles).
 * 2. Multi-Scanline Edge Search (`detectEdges`): Scans 5 rotating scanlines from both sides
 *    using local line averaging and a two-stage step (coarse -> 1px).
 * 3. 2D Edge Certainty (`getCertainty`): Validates a 2D neighborhood around each candidate edge
 *    (uniform bar outside, distinct content inside) to reject vignettes, dark skies, and noise.
 * 4. Anomaly & Symmetry Filtering (`getExceedsDeviationLimit`): Iteratively drops outlier
 *    scanlines (up to `allowedAnomaliesPercentage`, tolerating subtitles/watermarks) and verifies
 *    straightness + top/bottom (or left/right) symmetry.
 * 5. Occurrence-Grouped History (`averagePercentage`): Prevents flickering on transient frames
 *    and freezes bounds on fully dark scenes/cuts.
 * 6. Adaptive Throttling + Smooth Reframing: Runs at 0ms throttle during format changes and backs
 *    off to 300-600ms once stable, while smoothly interpolating `currentBounds` every frame.
 */
internal class LetterboxDetector(
    private val historySize: Int = 12,
    private val smoothingSpeed: Float = 0.15f,
    private val detectColored: Boolean = false,
    private val offsetPercentage: Float = 0f,
    private val allowedAnomaliesPercentage: Float = 20f,
    private val allowedUnevenBarsPercentage: Float = 20f
) {
    private data class EdgePoint(
        val xIndex: Int,
        val yIndex: Int,
        val certainty: Float,
        val isTop: Boolean,
        var deviates: Boolean = false
    )

    private data class DeviationLimits(
        val hue: Int,
        val brightness: Int,
        val sum: Int,
        val score: Float
    )

    private data class AxisDetectionResult(
        val percentage: Float?,
        val certainty: Float,
        val colorR: Int,
        val colorG: Int,
        val colorB: Int,
        val fullEdgeContent: Boolean = false
    )

    private data class HistoryEntry(
        val percentage: Float,
        val certainty: Float,
        val colorR: Int,
        val colorG: Int,
        val colorB: Int,
        var occurrences: Int = 0
    )

    private data class AxisState(
        var currentPercentage: Float? = null,
        var hasColor: Boolean = false,
        var colorR: Int = 0,
        var colorG: Int = 0,
        var colorB: Int = 0,
        val history: MutableList<HistoryEntry> = ArrayList()
    ) {
        fun reset() {
            currentPercentage = null
            hasColor = false
            colorR = 0
            colorG = 0
            colorB = 0
            history.clear()
        }
    }

    private var currentBounds = AmbientCropBounds()
    private var targetBounds = AmbientCropBounds()

    /** True once smooth reframing has fully converged to [targetBounds]. */
    val isSettled: Boolean get() = currentBounds == targetBounds

    /** Latest smoothed crop bounds. */
    val currentAmbientCropBounds: AmbientCropBounds get() = currentBounds

    /** Latest unsmoothed target crop bounds (used for instant player view clipping). */
    val targetAmbientCropBounds: AmbientCropBounds get() = targetBounds

    private val horizontalState = AxisState()
    private val verticalState = AxisState()

    // Reusable scratch buffers (zero allocations in pixel-level hot loops)
    private val scanlinesX = IntArray(SCANLINES_AMOUNT)
    private var sampleR = IntArray(MAX_COLOR_SAMPLES)
    private var sampleG = IntArray(MAX_COLOR_SAMPLES)
    private var sampleB = IntArray(MAX_COLOR_SAMPLES)
    private var sampleIndexes = IntArray(MAX_COLOR_SAMPLES)
    private var sampleDiffs = IntArray(MAX_COLOR_SAMPLES)
    private val avgColorOut = IntArray(3)
    private val lineColorOut = IntArray(3)
    private val linesPrimaryBuf = IntArray(4)
    private val topEdgesBuf = ArrayList<EdgePoint>(SCANLINES_AMOUNT * 2)
    private val bottomEdgesBuf = ArrayList<EdgePoint>(SCANLINES_AMOUNT * 2)
    private val allEdgesBuf = ArrayList<EdgePoint>(SCANLINES_AMOUNT * 4)
    private var validYScratch = IntArray(SCANLINES_AMOUNT * 4)
    private var distinctScanlinesScratch = IntArray(SCANLINES_AMOUNT * 4)
    private val combinedHistoryBuf = ArrayList<HistoryEntry>(historySize + 1)
    private var lastPercentageCertainty = 0f

    // Rotating scanline offset across frames (prevents getting stuck on a static logo)
    private var xOffsetIndex = 0

    // Adaptive throttling & time-based smoothing state
    private var lastDetectionTimeMs = -1L
    private var lastChangeTimeMs = -1L
    private var lastSmoothTimeMs = -1L
    private var currentThrottleMs = 0L

    private fun shouldAnalyze(nowMs: Long): Boolean =
        lastDetectionTimeMs < 0L ||
            nowMs < lastDetectionTimeMs ||
            (nowMs - lastDetectionTimeMs) >= currentThrottleMs

    private fun computeEffectiveSmoothingSpeed(nowMs: Long): Float {
        val baseSpeed = smoothingSpeed.coerceIn(0f, 1f)
        if (lastSmoothTimeMs < 0L || nowMs <= lastSmoothTimeMs) {
            return baseSpeed
        }
        val frameIntervalMs = (nowMs - lastSmoothTimeMs).coerceIn(MIN_SMOOTH_INTERVAL_MS, MAX_SMOOTH_INTERVAL_MS)
        val frameScale = frameIntervalMs * REFERENCE_FPS / 1000f
        return (1f - (1f - baseSpeed).pow(frameScale)).coerceIn(0f, 1f)
    }

    private fun smoothBounds(nowMs: Long): AmbientCropBounds {
        val effectiveSpeed = computeEffectiveSmoothingSpeed(nowMs)
        lastSmoothTimeMs = nowMs
        if (currentBounds == targetBounds) return currentBounds
        val topDiff = abs(currentBounds.top - targetBounds.top)
        val bottomDiff = abs(currentBounds.bottom - targetBounds.bottom)
        val leftDiff = abs(currentBounds.left - targetBounds.left)
        val rightDiff = abs(currentBounds.right - targetBounds.right)
        if (topDiff < 1e-4f && bottomDiff < 1e-4f && leftDiff < 1e-4f && rightDiff < 1e-4f) {
            currentBounds = targetBounds
            return currentBounds
        }
        currentBounds = AmbientCropBounds(
            // Snap immediately when bars shrink/disappear so active video is never clipped;
            // smoothly ease in when bars grow at an FPS-independent rate.
            top = if (targetBounds.top < currentBounds.top) targetBounds.top else lerp(currentBounds.top, targetBounds.top, effectiveSpeed),
            bottom = if (targetBounds.bottom < currentBounds.bottom) targetBounds.bottom else lerp(currentBounds.bottom, targetBounds.bottom, effectiveSpeed),
            left = if (targetBounds.left < currentBounds.left) targetBounds.left else lerp(currentBounds.left, targetBounds.left, effectiveSpeed),
            right = if (targetBounds.right < currentBounds.right) targetBounds.right else lerp(currentBounds.right, targetBounds.right, effectiveSpeed)
        )
        return currentBounds
    }

    /**
     * Runs bar detection on raw ARGB_8888 pixels. Exposed as `internal` for fast JVM unit tests.
     */
    internal fun detectPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        nowMs: Long = 0L,
        detectHorizontal: Boolean = true,
        detectVertical: Boolean = true
    ): AmbientCropBounds {
        if (width < MIN_DIMENSION || height < MIN_DIMENSION || pixels.size < width * height) {
            return currentBounds
        }

        if (!detectHorizontal && horizontalState.currentPercentage != null) {
            horizontalState.reset()
        }
        if (!detectVertical && verticalState.currentPercentage != null) {
            verticalState.reset()
        }

        if (shouldAnalyze(nowMs)) {
            lastDetectionTimeMs = nowMs

            xOffsetIndex = (xOffsetIndex + 1) % historySize.coerceAtLeast(1)
            val xOffset = computeXOffset(xOffsetIndex, historySize)

            val minPercentage = MIN_BAR_PERCENTAGE + offsetPercentage
            val firstHorizontal = horizontalState.history.isEmpty()
            val firstVertical = verticalState.history.isEmpty()

            val prevHoriz = horizontalState.currentPercentage
            val prevVert = verticalState.currentPercentage

            val horizInfo = if (detectHorizontal) {
                detectAxis(
                    pixels = pixels,
                    width = width,
                    height = height,
                    isHorizontalBar = true,
                    currentPercentage = prevHoriz ?: 0f,
                    xOffset = xOffset
                )
            } else null

            val vertInfo = if (detectVertical) {
                detectAxis(
                    pixels = pixels,
                    width = width,
                    height = height,
                    isHorizontalBar = false,
                    currentPercentage = prevVert ?: 0f,
                    xOffset = xOffset
                )
            } else null

            var horizPct = horizInfo?.let { averagePercentage(it, horizontalState, minPercentage) }
            var vertPct = vertInfo?.let { averagePercentage(it, verticalState, minPercentage) }

            if (firstHorizontal && detectHorizontal && horizPct == null) {
                horizPct = 0f
            }
            if (firstVertical && detectVertical && vertPct == null) {
                vertPct = 0f
            }

            if (horizInfo != null && horizPct != null) {
                horizontalState.currentPercentage = horizPct
                horizontalState.colorR = horizInfo.colorR
                horizontalState.colorG = horizInfo.colorG
                horizontalState.colorB = horizInfo.colorB
                horizontalState.hasColor = true
            }
            if (vertInfo != null && vertPct != null) {
                verticalState.currentPercentage = vertPct
                verticalState.colorR = vertInfo.colorR
                verticalState.colorG = vertInfo.colorG
                verticalState.colorB = vertInfo.colorB
                verticalState.hasColor = true
            }

            val barsChanged = (horizPct != null && horizPct != prevHoriz) ||
                (vertPct != null && vertPct != prevVert)

            val detectedLargeChange =
                (horizInfo?.percentage != null && horizInfo.percentage > minPercentage &&
                    abs(horizInfo.percentage - (prevHoriz ?: 0f)) > LARGE_CHANGE_THRESHOLD) ||
                    (vertInfo?.percentage != null && vertInfo.percentage > minPercentage &&
                        abs(vertInfo.percentage - (prevVert ?: 0f)) > LARGE_CHANGE_THRESHOLD)

            if (barsChanged || detectedLargeChange) {
                lastChangeTimeMs = nowMs
            } else if (lastChangeTimeMs < 0L) {
                lastChangeTimeMs = nowMs
            }

            val elapsedSinceChange = (nowMs - lastChangeTimeMs).coerceAtLeast(0L)
            currentThrottleMs = when {
                barsChanged || detectedLargeChange -> 0L
                elapsedSinceChange < THROTTLE_WARMUP_MS -> 0L
                elapsedSinceChange < THROTTLE_STABLE_MS -> THROTTLE_MEDIUM_MS
                else -> THROTTLE_IDLE_MS
            }

            val hFrac = if (detectHorizontal) ((horizontalState.currentPercentage ?: 0f) / 100f).coerceIn(0f, MAX_BAR_FRACTION) else 0f
            val vFrac = if (detectVertical) ((verticalState.currentPercentage ?: 0f) / 100f).coerceIn(0f, MAX_BAR_FRACTION) else 0f
            targetBounds = AmbientCropBounds(top = hFrac, bottom = hFrac, left = vFrac, right = vFrac)
        } else {
            val hFrac = if (detectHorizontal) targetBounds.top else 0f
            val vFrac = if (detectVertical) targetBounds.left else 0f
            if (hFrac != targetBounds.top || vFrac != targetBounds.left) {
                targetBounds = AmbientCropBounds(top = hFrac, bottom = hFrac, left = vFrac, right = vFrac)
            }
        }

        // Smooth reframing runs on every frame regardless of throttling
        return smoothBounds(nowMs)
    }

    private fun computeXOffset(index: Int, size: Int): Float {
        if (size <= 1) return 0.5f
        val half = (size + 1) / 2
        val slot = (index / 2) + (index % 2) * half
        return slot.toFloat() / (size - 1).toFloat()
    }

    /**
     * Detects bars along one axis:
     * - [isHorizontalBar] = true: top/bottom letterbox bars (scans along Y, scanlines along X).
     * - [isHorizontalBar] = false: left/right pillarbox bars (scans along X, scanlines along Y).
     */
    private fun detectAxis(
        pixels: IntArray,
        width: Int,
        height: Int,
        isHorizontalBar: Boolean,
        currentPercentage: Float,
        xOffset: Float
    ): AxisDetectionResult {
        val primaryLen = if (isHorizontalBar) height else width
        val crossLen = if (isHorizontalBar) width else height

        // Distribute 5 scanlines across the perpendicular axis with rotating xOffset
        val borderMult = -0.1f + (2f * allowedAnomaliesPercentage) / 100f
        val partSize = floor(crossLen / (SCANLINES_AMOUNT + borderMult * 2f)).toInt().coerceAtLeast(1)
        var lineCount = 0
        var pos = ceil(partSize / 2.0).toFloat() - 1f + borderMult * partSize
        val limit = crossLen - borderMult * partSize
        while (pos < limit && lineCount < SCANLINES_AMOUNT) {
            val shifted = (pos + (xOffset * (partSize / 2f) - partSize / 4f).roundToInt()).roundToInt()
            scanlinesX[lineCount++] = shifted.coerceIn(0, crossLen - 1)
            pos += partSize
        }
        if (lineCount == 0) {
            scanlinesX[0] = crossLen / 2
            lineCount = 1
        }

        // 1. Determine dominant outer edge color (outlier-resistant)
        getAverageColor(pixels, width, height, isHorizontalBar, avgColorOut)
        val refR = avgColorOut[0]
        val refG = avgColorOut[1]
        val refB = avgColorOut[2]

        // 2. If only black bars are enabled, reject non-black or chromatic outer edges
        if (!detectColored && !isBlackReferenceColor(refR, refG, refB)) {
            return AxisDetectionResult(
                percentage = 0f,
                certainty = 1f,
                colorR = refR,
                colorG = refG,
                colorB = refB,
                fullEdgeContent = currentPercentage > 0f
            )
        }

        // 3. Scan from both ends along each scanline
        val topEdges = topEdgesBuf.apply { clear() }
        val bottomEdges = bottomEdgesBuf.apply { clear() }
        detectEdges(
            pixels = pixels,
            width = width,
            height = height,
            isHorizontalBar = isHorizontalBar,
            lineCount = lineCount,
            refR = refR,
            refG = refG,
            refB = refB,
            topEdges = topEdges,
            bottomEdges = bottomEdges
        )

        val allEdges = allEdgesBuf.apply {
            clear()
            addAll(topEdges)
            addAll(bottomEdges)
        }

        // If an entire side (top/left or bottom/right) has bright content right at the frame border,
        // drop any active bar immediately instead of waiting for history majority (prevents clipping
        // asymmetric shifts like a pillarboxed subject jumping to one edge).
        val ignoreEdge = (primaryLen / 128).coerceIn(0, 2)
        val borderThreshold = ignoreEdge + 1
        val minFullSideHits = ceil(lineCount * 0.8f).toInt().coerceAtLeast(1)
        val topAtBorder = topEdges.count { it.certainty >= SURE_CERTAINTY && it.yIndex <= borderThreshold } >= minFullSideHits
        val bottomAtBorder = bottomEdges.count { it.certainty >= SURE_CERTAINTY && it.yIndex <= borderThreshold } >= minFullSideHits
        if (currentPercentage > 0f && (topAtBorder || bottomAtBorder)) {
            return AxisDetectionResult(
                percentage = 0f,
                certainty = 1f,
                colorR = refR,
                colorG = refG,
                colorB = refB,
                fullEdgeContent = true
            )
        }

        // 4. Filter outlier scanlines (subtitles/logos) and validate straightness + symmetry
        val exceedsDeviation = getExceedsDeviationLimit(
            edges = allEdges,
            topEdges = topEdges,
            bottomEdges = bottomEdges,
            lineCount = lineCount,
            maxSize = primaryLen
        )

        // 5. Compute bar percentage & certainty
        val rawPct = getPercentage(
            exceedsDeviationLimit = exceedsDeviation,
            maxSize = primaryLen,
            edges = allEdges,
            lineCount = lineCount,
            currentPercentage = currentPercentage
        )
        val percentage = if (rawPct.isNaN()) null else rawPct
        val certainty = lastPercentageCertainty

        var validCount = 0
        for (i in 0 until allEdges.size) {
            if (!allEdges[i].deviates) validCount++
        }
        val minRequiredRatio = (100f - allowedAnomaliesPercentage) / 100f
        if (!(percentage != null && percentage < currentPercentage) &&
            validCount.toFloat() / (lineCount * 2) < minRequiredRatio
        ) {
            return AxisDetectionResult(
                percentage = null,
                certainty = 0f,
                colorR = refR,
                colorG = refG,
                colorB = refB
            )
        }

        return AxisDetectionResult(
            percentage = percentage,
            certainty = certainty,
            colorR = refR,
            colorG = refG,
            colorB = refB
        )
    }

    /**
     * Port of `getAverageColor(yAxis)`: samples 4 outer lines (2 per side) and iteratively trims
     * samples furthest from the mean down to the tightest 25% cluster.
     */
    private fun getAverageColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        isHorizontalBar: Boolean,
        outRgb: IntArray
    ) {
        val primaryLen = if (isHorizontalBar) height else width
        val crossLen = if (isHorizontalBar) width else height

        val near0 = if (primaryLen >= 64) 1 else 0
        val near1 = (near0 + 1).coerceAtMost(primaryLen - 1)
        val far1 = (primaryLen - 1 - near1).coerceAtLeast(0)
        val far0 = (primaryLen - 1 - near0).coerceAtLeast(0)
        linesPrimaryBuf[0] = near0
        linesPrimaryBuf[1] = near1
        linesPrimaryBuf[2] = far1
        linesPrimaryBuf[3] = far0

        val step = ceil(crossLen / 28f).toInt().coerceAtLeast(1)
        val margin = (step * 2).coerceAtMost(crossLen / 4)

        var count = 0
        for (pCoord in linesPrimaryBuf) {
            var cCoord = margin
            while (cCoord <= crossLen - 1 - margin && count < MAX_COLOR_SAMPLES) {
                val px = if (isHorizontalBar) {
                    pixels[pCoord * width + cCoord]
                } else {
                    pixels[cCoord * width + pCoord]
                }
                sampleR[count] = (px ushr 16) and 0xFF
                sampleG[count] = (px ushr 8) and 0xFF
                sampleB[count] = px and 0xFF
                sampleIndexes[count] = count
                count++
                cCoord += step
            }
        }

        if (count == 0) {
            outRgb[0] = 0; outRgb[1] = 0; outRgb[2] = 0
            return
        }

        val minIncluded = (count / 4).coerceAtLeast(1)
        val shrinkBy = (minIncluded / 2).coerceAtLeast(1)

        var avgR = 0
        var avgG = 0
        var avgB = 0
        var included = count

        while (included >= minIncluded) {
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (i in 0 until included) {
                val idx = sampleIndexes[i]
                sumR += sampleR[idx]
                sumG += sampleG[idx]
                sumB += sampleB[idx]
            }
            avgR = (sumR + included / 2) / included
            avgG = (sumG + included / 2) / included
            avgB = (sumB + included / 2) / included

            if (included - shrinkBy < minIncluded) break

            for (i in 0 until included) {
                val idx = sampleIndexes[i]
                sampleDiffs[idx] = abs(avgR - sampleR[idx]) +
                    abs(avgG - sampleG[idx]) +
                    abs(avgB - sampleB[idx])
            }

            // Insertion sort only on the active [0 until included) prefix (excluded tail is never read again)
            for (i in 1 until included) {
                val key = sampleIndexes[i]
                val keyDiff = sampleDiffs[key]
                var j = i - 1
                while (j >= 0 && sampleDiffs[sampleIndexes[j]] > keyDiff) {
                    sampleIndexes[j + 1] = sampleIndexes[j]
                    j--
                }
                sampleIndexes[j + 1] = key
            }

            included -= shrinkBy
        }

        outRgb[0] = avgR
        outRgb[1] = avgG
        outRgb[2] = avgB
    }

    private fun isBlackReferenceColor(r: Int, g: Int, b: Int): Boolean {
        // Tolerates both full-range (0..5) and limited/TV-range (16,16,16) black
        val sum = r + g + b
        if (sum > MAX_BLACK_REFERENCE_SUM) return false
        return abs(r - g) <= MAX_BLACK_CHANNEL_DIFF &&
            abs(g - b) <= MAX_BLACK_CHANNEL_DIFF &&
            abs(b - r) <= MAX_BLACK_CHANNEL_DIFF
    }

    private fun detectEdges(
        pixels: IntArray,
        width: Int,
        height: Int,
        isHorizontalBar: Boolean,
        lineCount: Int,
        refR: Int,
        refG: Int,
        refB: Int,
        topEdges: MutableList<EdgePoint>,
        bottomEdges: MutableList<EdgePoint>
    ) {
        val primaryLen = if (isHorizontalBar) height else width
        val crossLen = if (isHorizontalBar) width else height
        val middleY = primaryLen / 2
        val middleYOffset = (primaryLen * 10 / 512).coerceAtLeast(2)
        val ignoreEdge = (primaryLen / 128).coerceIn(0, 2)
        val largeStep = (primaryLen / 128).coerceIn(1, 4)

        val avgLineRange = ((crossLen * 9) / 512).coerceIn(3, 9).let { if (it % 2 == 0) it + 1 else it }
        val avgLineStride = if (crossLen >= 256) 2 else 1

        val limits = getMaxDeviationLimits(refR, refG, refB)

        for (s in 0 until lineCount) {
            val x = scanlinesX[s]

            // --- Scan from top / left inward ---
            var step = largeStep
            var wasDeviating = false
            var wasUncertain = false
            var detectedEdges = 0

            var y = ignoreEdge
            while (y < primaryLen) {
                if (wasUncertain) {
                    wasUncertain = false
                    step = 1
                }

                getAverageLineColor(
                    pixels, width, height, isHorizontalBar,
                    x, y, avgLineRange, avgLineStride, lineColorOut
                )
                val limitNotReached = y < middleY - middleYOffset - 1
                if (!limitNotReached || detectedEdges > MAX_CERTAINTY_CHECKS) {
                    topEdges.add(EdgePoint(xIndex = x, yIndex = 0, certainty = 0f, isTop = true, deviates = true))
                    break
                }

                val isDeviating = !isColorWithinMaxDeviation(
                    lineColorOut[0], lineColorOut[1], lineColorOut[2],
                    refR, refG, refB, limits
                )

                if (wasDeviating && !isDeviating) {
                    wasDeviating = false
                    y += step
                    continue
                }
                if (wasDeviating == isDeviating) {
                    y += step
                    continue
                }

                // Backtrack and switch from coarse step to 1px precision
                if (y > ignoreEdge && step == largeStep && largeStep > 1) {
                    y = (y - step).coerceAtLeast(ignoreEdge)
                    step = 1
                    continue
                }

                val certainty = getCertainty(
                    pixels, width, height, isHorizontalBar,
                    pointX = x, pointY = y, yDirection = 1,
                    refR = refR, refG = refG, refB = refB, limits = limits
                )
                detectedEdges++

                if (certainty < SURE_CERTAINTY) {
                    wasUncertain = true
                    wasDeviating = true
                    topEdges.add(EdgePoint(xIndex = x, yIndex = y, certainty = certainty, isTop = true, deviates = true))
                    y += step
                    continue
                }

                topEdges.add(EdgePoint(xIndex = x, yIndex = y, certainty = certainty, isTop = true, deviates = false))
                break
            }

            // --- Scan from bottom / right inward ---
            step = largeStep
            wasDeviating = false
            wasUncertain = false
            detectedEdges = 0

            y = primaryLen - 1 - ignoreEdge
            while (y >= 0) {
                if (wasUncertain) {
                    wasUncertain = false
                    step = 1
                }

                getAverageLineColor(
                    pixels, width, height, isHorizontalBar,
                    x, y, avgLineRange, avgLineStride, lineColorOut
                )
                val limitNotReached = y > middleY + middleYOffset
                if (!limitNotReached || detectedEdges > MAX_CERTAINTY_CHECKS) {
                    bottomEdges.add(EdgePoint(xIndex = x, yIndex = 0, certainty = 0f, isTop = false, deviates = true))
                    break
                }

                val isDeviating = !isColorWithinMaxDeviation(
                    lineColorOut[0], lineColorOut[1], lineColorOut[2],
                    refR, refG, refB, limits
                )

                if (wasDeviating && !isDeviating) {
                    wasDeviating = false
                    y -= step
                    continue
                }
                if (wasDeviating == isDeviating) {
                    y -= step
                    continue
                }

                if (y < primaryLen - 1 - ignoreEdge && step == largeStep && largeStep > 1) {
                    y = (y + step).coerceAtMost(primaryLen - 1 - ignoreEdge)
                    step = 1
                    continue
                }

                val certainty = getCertainty(
                    pixels, width, height, isHorizontalBar,
                    pointX = x, pointY = y, yDirection = -1,
                    refR = refR, refG = refG, refB = refB, limits = limits
                )
                detectedEdges++
                val barDepth = primaryLen - 1 - y

                if (certainty < SURE_CERTAINTY) {
                    wasUncertain = true
                    wasDeviating = true
                    bottomEdges.add(EdgePoint(xIndex = x, yIndex = barDepth, certainty = certainty, isTop = false, deviates = true))
                    y -= step
                    continue
                }

                bottomEdges.add(EdgePoint(xIndex = x, yIndex = barDepth, certainty = certainty, isTop = false, deviates = false))
                break
            }
        }
    }

    private fun getAverageLineColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        isHorizontalBar: Boolean,
        crossCenter: Int,
        primaryCoord: Int,
        range: Int,
        stride: Int,
        outRgb: IntArray
    ) {
        val crossLen = if (isHorizontalBar) width else height
        val primaryLen = if (isHorizontalBar) height else width
        val clampedP = primaryCoord.coerceIn(0, primaryLen - 1)
        val half = (range - 1) / 2

        var sumR = 0
        var sumG = 0
        var sumB = 0
        for (i in 0 until range) {
            val c = (crossCenter + (i - half) * stride).coerceIn(0, crossLen - 1)
            val px = if (isHorizontalBar) {
                pixels[clampedP * width + c]
            } else {
                pixels[c * width + clampedP]
            }
            sumR += (px ushr 16) and 0xFF
            sumG += (px ushr 8) and 0xFF
            sumB += px and 0xFF
        }
        outRgb[0] = (sumR + range / 2) / range
        outRgb[1] = (sumG + range / 2) / range
        outRgb[2] = (sumB + range / 2) / range
    }

    /**
     * Port of `getCertainty`: evaluates a 2D neighborhood around `(pointX, pointY)`.
     * Pixels on the bar side must match the reference color; pixels on the content side must
     * deviate significantly from it.
     */
    private fun getCertainty(
        pixels: IntArray,
        width: Int,
        height: Int,
        isHorizontalBar: Boolean,
        pointX: Int,
        pointY: Int,
        yDirection: Int,
        refR: Int,
        refG: Int,
        refB: Int,
        limits: DeviationLimits
    ): Float {
        val primaryLen = if (isHorizontalBar) height else width
        val crossLen = if (isHorizontalBar) width else height

        val yRange = (primaryLen * 8 / 512).coerceIn(2, 8)
        val xRange = (crossLen * 6 / 512).coerceIn(1, 6)
        val stepY = if (yRange >= 6) 2 else 1
        val stepX = if (xRange >= 4) 2 else 1

        val outsideDepth = (yRange / 2).coerceAtLeast(1)
        val insideDepth = (yRange * 3 / 2).coerceAtLeast(3)

        var score = 0f
        var samples = 0

        var dx = -xRange
        while (dx <= xRange) {
            val cx = pointX + dx
            var dy = -outsideDepth
            while (dy <= insideDepth) {
                val py = pointY + dy * yDirection
                val expectInBar = dy < 0

                val r: Int
                val g: Int
                val b: Int
                if (cx in 0 until crossLen && py in 0 until primaryLen) {
                    val px = if (isHorizontalBar) {
                        pixels[py * width + cx]
                    } else {
                        pixels[cx * width + py]
                    }
                    r = (px ushr 16) and 0xFF
                    g = (px ushr 8) and 0xFF
                    b = px and 0xFF
                } else {
                    // Outside image bounds is treated as matching the bar color (same as original)
                    r = refR; g = refG; b = refB
                }

                if (expectInBar) {
                    if (isColorWithinMaxDeviation(r, g, b, refR, refG, refB, limits)) {
                        score += 1f
                    }
                } else {
                    val hueDev = abs(r - refR) + abs(g - refG) + abs(b - refB)
                    val brightDev = abs((r + g + b) - (refR + refG + refB))
                    val devScore = ((hueDev + brightDev) / limits.score / 0.05f)
                        .coerceIn(0f, 1f - MIN_DEVIATION_SCORE)
                    score += MIN_DEVIATION_SCORE + devScore
                }

                samples++
                dy += stepY
            }
            dx += stepX
        }

        if (samples == 0) return 0f
        val half = samples * 0.5f
        val certainty = ((score - half) / half).coerceIn(0f, 1f)
        return easeInOutQuad(certainty)
    }

    /**
     * Port of `getExceedsDeviationLimit`: iteratively drops outlier scanlines (e.g. subtitles or
     * corner logos) up to `allowedAnomaliesPercentage`, then validates side straightness and
     * top/bottom (or left/right) symmetry.
     */
    private fun getExceedsDeviationLimit(
        edges: MutableList<EdgePoint>,
        topEdges: List<EdgePoint>,
        bottomEdges: List<EdgePoint>,
        lineCount: Int,
        maxSize: Int
    ): Boolean {
        var hasValidTop = false
        for (i in 0 until topEdges.size) {
            if (!topEdges[i].deviates) {
                hasValidTop = true
                break
            }
        }
        var hasValidBottom = false
        for (i in 0 until bottomEdges.size) {
            if (!bottomEdges[i].deviates) {
                hasValidBottom = true
                break
            }
        }
        if (!hasValidTop || !hasValidBottom) {
            return true
        }

        val threshold = lineCount * 2 * (1f - (allowedAnomaliesPercentage - 10f).coerceAtLeast(0f) / 100f)
        var validCount = 0
        for (i in 0 until edges.size) {
            if (!edges[i].deviates) validCount++
        }
        if (validCount < threshold) {
            return true
        }

        // Iteratively discard the single scanline furthest from the mean until at threshold
        while (validCount > threshold) {
            var sum = 0f
            var cnt = 0
            for (i in 0 until edges.size) {
                val e = edges[i]
                if (!e.deviates) {
                    sum += e.yIndex
                    cnt++
                }
            }
            if (cnt == 0) break
            val avg = sum / cnt
            var worst: EdgePoint? = null
            var worstGap = -1f
            for (i in 0 until edges.size) {
                val e = edges[i]
                if (!e.deviates) {
                    val gap = abs(avg - e.yIndex)
                    if (gap > worstGap) {
                        worstGap = gap
                        worst = e
                    }
                }
            }
            if (worst == null) break
            worst.deviates = true
            validCount--
        }

        var topCount = 0
        var topSum = 0
        var topMin = Int.MAX_VALUE
        var topMax = Int.MIN_VALUE
        for (i in 0 until topEdges.size) {
            val e = topEdges[i]
            if (!e.deviates) {
                val y = e.yIndex
                topCount++
                topSum += y
                if (y < topMin) topMin = y
                if (y > topMax) topMax = y
            }
        }

        var bottomCount = 0
        var bottomSum = 0
        var bottomMin = Int.MAX_VALUE
        var bottomMax = Int.MIN_VALUE
        for (i in 0 until bottomEdges.size) {
            val e = bottomEdges[i]
            if (!e.deviates) {
                val y = e.yIndex
                bottomCount++
                bottomSum += y
                if (y < bottomMin) bottomMin = y
                if (y > bottomMax) bottomMax = y
            }
        }
        if (topCount == 0 || bottomCount == 0) return true

        // Minimum pixel tolerance prevents 1px quantization on 128x72 from rejecting clean bars
        val maxAllowedSideDeviation = max(maxSize * 0.008f, 1.5f)
        val maxTopDev = (topMax - topMin).toFloat()
        val maxBottomDev = (bottomMax - bottomMin).toFloat()
        if (maxTopDev > maxAllowedSideDeviation && maxBottomDev > maxAllowedSideDeviation) {
            return true
        }

        val avgTop = topSum.toFloat() / topCount
        val avgBottom = bottomSum.toFloat() / bottomCount
        val sidesDeviation = abs(avgTop - avgBottom)

        val maxAllowedDeviation = max(
            maxSize * (0.003f + allowedUnevenBarsPercentage * 0.0008f),
            2f
        )
        val minSideForAsymmetry = max(maxSize * 0.016f, 2f)
        val maxAllowedSidesDeviation = if (avgTop < minSideForAsymmetry || avgBottom < minSideForAsymmetry) {
            2f
        } else {
            maxAllowedDeviation
        }
        if (sidesDeviation > maxAllowedSidesDeviation) {
            return true
        }

        val maxAllDev = (max(topMax, bottomMax) - min(topMin, bottomMin)).toFloat()
        return maxAllDev > maxAllowedDeviation
    }

    /**
     * Computes detected bar percentage, or [Float.NaN] when no valid bar percentage can be derived.
     * Writes the corresponding certainty into [lastPercentageCertainty] to avoid boxing/Pair allocations.
     */
    private fun getPercentage(
        exceedsDeviationLimit: Boolean,
        maxSize: Int,
        edges: List<EdgePoint>,
        lineCount: Int,
        currentPercentage: Float
    ): Float {
        val lowerSizeThreshold = maxSize * ((currentPercentage - 2f) / 100f)
        val baseOffsetPercentage = 0.3f
        var certainty = 1f
        var size: Float

        if (exceedsDeviationLimit) {
            var uncertainCount = 0
            var certaintySum = 0.0
            var minY = Int.MAX_VALUE
            var distinctCount = 0
            for (i in 0 until edges.size) {
                val e = edges[i]
                if (e.certainty > 0.02f && e.yIndex < lowerSizeThreshold) {
                    uncertainCount++
                    certaintySum += e.certainty.toDouble()
                    if (e.yIndex < minY) minY = e.yIndex

                    val key = (if (e.isTop) 1 else -1) * (e.xIndex + 1)
                    var seen = false
                    for (j in 0 until distinctCount) {
                        if (distinctScanlinesScratch[j] == key) {
                            seen = true
                            break
                        }
                    }
                    if (!seen) {
                        if (distinctCount >= distinctScanlinesScratch.size) {
                            distinctScanlinesScratch = distinctScanlinesScratch.copyOf(distinctScanlinesScratch.size * 2)
                        }
                        distinctScanlinesScratch[distinctCount++] = key
                    }
                }
            }
            if (uncertainCount == 0 || distinctCount.toFloat() / (lineCount * 2) < 0.3f) {
                lastPercentageCertainty = 0f
                return Float.NaN
            }
            certainty = (certaintySum / uncertainCount).toFloat()
            size = minY.toFloat()
            if (size > 0f) {
                size += maxSize * (offsetPercentage / 100f)
            }
        } else {
            var validCount = 0
            for (i in 0 until edges.size) {
                val e = edges[i]
                if (!e.deviates) {
                    if (validCount >= validYScratch.size) {
                        validYScratch = validYScratch.copyOf(validYScratch.size * 2)
                    }
                    validYScratch[validCount++] = e.yIndex
                }
            }
            if (validCount == 0) {
                lastPercentageCertainty = 0f
                return Float.NaN
            }
            // Insertion sort in-place on <=10 elements
            for (i in 1 until validCount) {
                val key = validYScratch[i]
                var j = i - 1
                while (j >= 0 && validYScratch[j] > key) {
                    validYScratch[j + 1] = validYScratch[j]
                    j--
                }
                validYScratch[j + 1] = key
            }
            val startIdx = validCount / 2
            var sum = 0
            for (i in startIdx until validCount) {
                sum += validYScratch[i]
            }
            size = sum.toFloat() / (validCount - startIdx)
            if (size > 0f) {
                size += maxSize * ((baseOffsetPercentage + offsetPercentage) / 100f)
            }
        }

        val rawPct = ((size / maxSize) * 10000f).roundToInt() / 100f
        val clampedPct = min(rawPct.coerceAtLeast(0f), MAX_BAR_PERCENTAGE)
        lastPercentageCertainty = certainty
        return clampedPct
    }

    /**
     * Port of `averagePercentage`: groups recent history measurements within `GROUP_BY_PERCENTAGE`,
     * requires a clear majority shift before changing the active bar size, and resets cleanly
     * when the bar color changes dramatically (when `detectColored` is enabled).
     */
    private fun averagePercentage(
        info: AxisDetectionResult,
        state: AxisState,
        minPercentage: Float
    ): Float? {
        var percentage = info.percentage
        var certainty = info.certainty
        val currentPercentage = state.currentPercentage
        val history = state.history

        var colorChanged = false
        if (state.hasColor) {
            val colorDiff = abs(state.colorR - info.colorR) +
                abs(state.colorG - info.colorG) +
                abs(state.colorB - info.colorB)
            if (colorDiff > COLOR_CHANGE_THRESHOLD) {
                if (percentage == null || certainty < 0.8f) percentage = 0f
                certainty = 1f
                colorChanged = true
            }
        }

        if (info.fullEdgeContent) {
            history.clear()
            history.add(HistoryEntry(0f, 1f, info.colorR, info.colorG, info.colorB))
            return 0f
        }

        if (percentage == null) {
            if (history.isEmpty() && (currentPercentage == null || currentPercentage == 0f)) {
                history.add(HistoryEntry(0f, 1f, info.colorR, info.colorG, info.colorB))
                return 0f
            }
            return null
        }

        val detectedPercentage = percentage
        val newEntry = HistoryEntry(detectedPercentage, certainty, info.colorR, info.colorG, info.colorB)
        val combined = combinedHistoryBuf
        combined.clear()
        combined.addAll(history)
        combined.add(newEntry)
        for (i in 0 until combined.size) {
            val item = combined[i]
            var occ = 0
            for (j in 0 until combined.size) {
                if (abs(item.percentage - combined[j].percentage) < GROUP_BY_PERCENTAGE) occ++
            }
            item.occurrences = occ
        }

        var resolved: Float? = percentage
        if (!colorChanged) {
            var dominant = combined[0]
            for (i in 1 until combined.size) {
                if (combined[i].occurrences > dominant.occurrences) {
                    dominant = combined[i]
                }
            }
            resolved = dominant.percentage

            if (currentPercentage != null && resolved != currentPercentage) {
                val dominantOcc = dominant.occurrences
                val currentOcc = combined.firstOrNull {
                    abs(it.percentage - currentPercentage) < GROUP_BY_PERCENTAGE
                }?.occurrences ?: 0
                if (dominantOcc - currentOcc <= history.size / 2) {
                    resolved = currentPercentage
                }
            }
        }

        if (currentPercentage != null && resolved != null) {
            val adjustment = resolved - currentPercentage
            if (resolved != 0f && adjustment > -MAX_DIVERGENCE_PERCENTAGE && adjustment <= 0f) {
                val rawAdj = detectedPercentage - currentPercentage
                resolved = if (rawAdj > -MAX_DIVERGENCE_PERCENTAGE && rawAdj <= 0f) {
                    null
                } else {
                    currentPercentage
                }
            }
        }

        val ignoreRecurringLower = currentPercentage != null &&
            resolved != null &&
            resolved < currentPercentage &&
            history.any { abs(currentPercentage - it.percentage) < GROUP_BY_PERCENTAGE } &&
            history.any { abs(detectedPercentage - it.percentage) < GROUP_BY_PERCENTAGE }

        if (colorChanged && resolved != null && resolved != currentPercentage) {
            history.retainAll { abs(it.percentage - resolved) < MAX_DIVERGENCE_PERCENTAGE }
        }

        history.add(newEntry)
        while (history.size > historySize) {
            history.removeAt(0)
        }

        if (ignoreRecurringLower || resolved == null) return null
        return if (resolved < minPercentage) 0f else resolved
    }

    private fun getMaxDeviationLimits(r: Int, g: Int, b: Int): DeviationLimits {
        val brightness = r + g + b
        return when {
            brightness > 500 -> MAX_LIGHT_DEVIATION
            brightness > 20 -> MAX_DARK_DEVIATION
            else -> MAX_BLACK_DEVIATION
        }
    }

    private fun isColorWithinMaxDeviation(
        r: Int, g: Int, b: Int,
        refR: Int, refG: Int, refB: Int,
        limits: DeviationLimits
    ): Boolean {
        val hueDev = abs(r - refR) + abs(g - refG) + abs(b - refB)
        val brightDev = abs((r + g + b) - (refR + refG + refB))
        return hueDev <= limits.hue &&
            brightDev <= limits.brightness &&
            hueDev + brightDev <= limits.sum
    }

    private fun easeInOutQuad(x: Float): Float {
        return if (x < 0.5f) {
            2f * x * x
        } else {
            val t = -2f * x + 2f
            1f - (t * t) * 0.5f
        }
    }

    private fun lerp(start: Float, stop: Float, amount: Float): Float {
        val diff = stop - start
        if (abs(diff) < 0.002f) return stop
        return start + diff * amount
    }

    fun invalidateThrottle() {
        lastDetectionTimeMs = -1L
        currentThrottleMs = 0L
    }

    fun resetHorizontal() {
        horizontalState.reset()
        currentBounds = AmbientCropBounds(top = 0f, bottom = 0f, left = currentBounds.left, right = currentBounds.right)
        targetBounds = AmbientCropBounds(top = 0f, bottom = 0f, left = targetBounds.left, right = targetBounds.right)
    }

    fun resetVertical() {
        verticalState.reset()
        currentBounds = AmbientCropBounds(top = currentBounds.top, bottom = currentBounds.bottom, left = 0f, right = 0f)
        targetBounds = AmbientCropBounds(top = targetBounds.top, bottom = targetBounds.bottom, left = 0f, right = 0f)
    }

    fun reset() {
        horizontalState.reset()
        verticalState.reset()
        currentBounds = AmbientCropBounds()
        targetBounds = AmbientCropBounds()
        xOffsetIndex = 0
        lastDetectionTimeMs = -1L
        lastChangeTimeMs = -1L
        lastSmoothTimeMs = -1L
        currentThrottleMs = 0L
    }

    private companion object {
        const val REFERENCE_FPS = 30f
        const val MIN_SMOOTH_INTERVAL_MS = 4L
        const val MAX_SMOOTH_INTERVAL_MS = 250L
        const val SCANLINES_AMOUNT = 5
        const val MIN_DIMENSION = 16
        const val MAX_COLOR_SAMPLES = 160

        const val MIN_DEVIATION_SCORE = 0.25f
        const val SURE_CERTAINTY = 0.65f
        const val MAX_CERTAINTY_CHECKS = 3

        const val MIN_BAR_PERCENTAGE = 1.25f
        const val MAX_BAR_PERCENTAGE = 38f
        const val MAX_BAR_FRACTION = MAX_BAR_PERCENTAGE / 100f
        const val GROUP_BY_PERCENTAGE = 0.5f
        const val MAX_DIVERGENCE_PERCENTAGE = 0.75f
        const val COLOR_CHANGE_THRESHOLD = 50
        const val LARGE_CHANGE_THRESHOLD = 0.5f

        const val MAX_BLACK_REFERENCE_SUM = 48
        const val MAX_BLACK_CHANNEL_DIFF = 8

        const val THROTTLE_WARMUP_MS = 3000L
        const val THROTTLE_STABLE_MS = 10000L
        const val THROTTLE_MEDIUM_MS = 300L
        const val THROTTLE_IDLE_MS = 600L

        val MAX_BLACK_DEVIATION = DeviationLimits(hue = 16, brightness = 8, sum = 20, score = 155f * 6f)
        val MAX_DARK_DEVIATION = DeviationLimits(hue = 22, brightness = 22, sum = 36, score = 155f * 6f)
        val MAX_LIGHT_DEVIATION = DeviationLimits(hue = 32, brightness = 64, sum = 86, score = 255f * 6f)
    }
}
