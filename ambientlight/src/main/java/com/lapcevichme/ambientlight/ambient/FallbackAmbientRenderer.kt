package com.lapcevichme.ambientlight.ambient

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import androidx.core.graphics.createBitmap
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Legacy CPU ambient projection renderer (API 24-32, or when AGSL compilation fails).
 *
 * Ports the AGSL Kroos-style edge projection, directional ray blur, diagonal corner blending,
 * box blur, and ColorMatrix adjustments onto a coarse ping-pong Bitmap pair.
 */
internal class FallbackAmbientRenderer(
    private val bufferWidth: Int = 32,
    private val bufferHeight: Int = 32
) {
    // Ping-pong pair of Bitmaps so RenderThread can safely draw the previous buffer while UI writes the next
    private val buffers = arrayOfNulls<Bitmap>(2)
    private var bufferIndex = 0
    private var displayBuffer: Bitmap? = null
    private var bufferDirty = false
    private var colorMatrixDirty = false
    private val pixels by lazy { IntArray(bufferWidth * bufferHeight) }
    private val blurTemp by lazy { IntArray(bufferWidth * bufferHeight) }
    private val fadeLut = FloatArray(FADE_LUT_SIZE + 1)
    private var lastFadeCurve = Float.NaN
    var lastCrop: CropBounds = CropBounds()
        private set

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val colorMatrix = ColorMatrix()
    private val tempColorMatrix = ColorMatrix()

    fun markBufferDirty() {
        bufferDirty = true
    }

    fun markColorMatrixDirty() {
        colorMatrixDirty = true
    }

    fun updateCrop(crop: CropBounds, markDirty: Boolean = false) {
        lastCrop = crop
        if (markDirty) {
            bufferDirty = true
        }
    }

    fun reset() {
        lastCrop = CropBounds()
        bufferDirty = false
        displayBuffer = null
    }

    fun releaseBuffers() {
        buffers[0] = null
        buffers[1] = null
        bufferIndex = 0
        displayBuffer = null
        bufferDirty = false
    }

    fun draw(
        canvas: Canvas,
        glowBounds: RectF,
        hasVideoPosition: Boolean,
        playerLeft: Float,
        playerTop: Float,
        playerRight: Float,
        playerBottom: Float,
        framePixels: IntArray,
        frameWidth: Int,
        frameHeight: Int,
        config: AmbientConfig,
        directionalBlurStrength: Float,
        isFullCropEnabled: Boolean
    ) {
        if (bufferDirty) {
            bufferDirty = false
            renderBuffer(
                glowBounds = glowBounds,
                hasVideoPosition = hasVideoPosition,
                playerLeft = playerLeft,
                playerTop = playerTop,
                playerRight = playerRight,
                playerBottom = playerBottom,
                framePixels = framePixels,
                frameWidth = frameWidth,
                frameHeight = frameHeight,
                config = config,
                directionalBlurStrength = directionalBlurStrength,
                isFullCropEnabled = isFullCropEnabled
            )
        }
        if (colorMatrixDirty) {
            colorMatrixDirty = false
            applyColorMatrix(config.contrast, config.vibrance, config.brightness)
        }
        val buffer = displayBuffer
        if (buffer != null && glowBounds.width() > 0f && glowBounds.height() > 0f) {
            canvas.drawBitmap(buffer, null, glowBounds, paint)
        }
    }

    private fun applyColorMatrix(contrast: Float, vibrance: Float, brightness: Float) {
        val safeContrast = if (contrast.isFinite()) contrast.coerceAtLeast(0f) else 1.0f
        val safeVibrance = if (vibrance.isFinite()) vibrance.coerceIn(-1f, 1f) else 0.0f
        val safeBrightness = if (brightness.isFinite()) brightness.coerceAtLeast(0f) else 1.0f

        if (safeContrast == 1.0f && safeVibrance == 0.0f && safeBrightness == 1.0f) {
            paint.colorFilter = null
            return
        }

        colorMatrix.reset()

        // 1. Contrast (centered at 128)
        if (safeContrast != 1.0f) {
            val translate = (1f - safeContrast) * 128f
            tempColorMatrix.set(
                floatArrayOf(
                    safeContrast, 0f, 0f, 0f, translate,
                    0f, safeContrast, 0f, 0f, translate,
                    0f, 0f, safeContrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            colorMatrix.postConcat(tempColorMatrix)
        }

        // 2. Vibrance / Saturation
        if (safeVibrance != 0.0f) {
            val sat = (1f + safeVibrance * 0.7f).coerceAtLeast(0f)
            tempColorMatrix.setSaturation(sat)
            colorMatrix.postConcat(tempColorMatrix)
        }

        // 3. Brightness: when dimming (< 1.0), scale only alpha so SRC_OVER produces linear dimming (not b^2)
        if (safeBrightness != 1.0f) {
            if (safeBrightness < 1f) {
                tempColorMatrix.setScale(1f, 1f, 1f, safeBrightness)
            } else {
                tempColorMatrix.setScale(safeBrightness, safeBrightness, safeBrightness, 1f)
            }
            colorMatrix.postConcat(tempColorMatrix)
        }

        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
    }

    private fun renderBuffer(
        glowBounds: RectF,
        hasVideoPosition: Boolean,
        playerLeft: Float,
        playerTop: Float,
        playerRight: Float,
        playerBottom: Float,
        framePixels: IntArray,
        frameWidth: Int,
        frameHeight: Int,
        config: AmbientConfig,
        directionalBlurStrength: Float,
        isFullCropEnabled: Boolean
    ) {
        if (frameWidth <= 0 || frameHeight <= 0 || framePixels.size < frameWidth * frameHeight) return
        if (glowBounds.width() <= 0f || glowBounds.height() <= 0f) return

        val pLeft = if (hasVideoPosition) playerLeft else glowBounds.left
        val pTop = if (hasVideoPosition) playerTop else glowBounds.top
        val pRight = if (hasVideoPosition) playerRight else glowBounds.right
        val pBottom = if (hasVideoPosition) playerBottom else glowBounds.bottom

        updateFadeLut(config.fadeCurve)

        renderPixels(
            outPixels = pixels,
            tempPixels = blurTemp,
            bw = bufferWidth,
            bh = bufferHeight,
            framePixels = framePixels,
            fw = frameWidth,
            fh = frameHeight,
            dstLeft = glowBounds.left,
            dstTop = glowBounds.top,
            dstWidth = glowBounds.width(),
            dstHeight = glowBounds.height(),
            playerLeft = pLeft,
            playerTop = pTop,
            playerRight = pRight,
            playerBottom = pBottom,
            crop = lastCrop,
            config = config,
            directionalBlurStrength = directionalBlurStrength,
            isFullCropEnabled = isFullCropEnabled,
            hasRenderEffectBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            fadeLut = fadeLut
        )

        val buffer = buffers[bufferIndex] ?: createBitmap(bufferWidth, bufferHeight).also {
            buffers[bufferIndex] = it
        }
        bufferIndex = bufferIndex xor 1
        buffer.setPixels(pixels, 0, bufferWidth, 0, 0, bufferWidth, bufferHeight)
        displayBuffer = buffer
    }

    private fun updateFadeLut(fadeCurve: Float) {
        val safeCurve = if (fadeCurve.isFinite()) fadeCurve.coerceAtLeast(1f) else 35f
        if (safeCurve == lastFadeCurve) return
        lastFadeCurve = safeCurve
        val easing = 16.0 / (safeCurve * 0.64)
        for (i in 0..FADE_LUT_SIZE) {
            val progress = i.toDouble() / FADE_LUT_SIZE
            fadeLut[i] = (1.0 - progress.pow(easing)).toFloat().coerceIn(0f, 1f)
        }
    }

    internal companion object {
        private const val FADE_LUT_SIZE = 128
        private const val OLED_BLACK_LOW = 0.055f
        private const val OLED_BLACK_HIGH = 0.11f

        fun computeBlurPasses(
            blur: Float,
            isDirectionalBlurEnabled: Boolean,
            hasRenderEffectBlur: Boolean
        ): Int {
            val safeBlur = if (blur.isFinite()) blur else 0f
            return if (hasRenderEffectBlur) {
                if (isDirectionalBlurEnabled) 1 else 2
            } else if (safeBlur <= 0f) {
                0
            } else if (isDirectionalBlurEnabled) {
                (safeBlur / 45f).toInt().coerceIn(1, 2)
            } else {
                (safeBlur / 15f).toInt().coerceIn(1, 6)
            }
        }

        /**
         * Pure CPU port of the AGSL projection into [outPixels] (`bw x bh`).
         */
        fun renderPixels(
            outPixels: IntArray,
            tempPixels: IntArray,
            bw: Int,
            bh: Int,
            framePixels: IntArray,
            fw: Int,
            fh: Int,
            dstLeft: Float,
            dstTop: Float,
            dstWidth: Float,
            dstHeight: Float,
            playerLeft: Float,
            playerTop: Float,
            playerRight: Float,
            playerBottom: Float,
            crop: CropBounds,
            config: AmbientConfig,
            directionalBlurStrength: Float = 0f,
            isFullCropEnabled: Boolean = false,
            hasRenderEffectBlur: Boolean,
            fadeLut: FloatArray? = null
        ) {
            val playerWidth = playerRight - playerLeft
            val playerHeight = playerBottom - playerTop
            val playerCenterX = (playerLeft + playerRight) * 0.5f
            val playerCenterY = (playerTop + playerBottom) * 0.5f
            // Step size and reach stay relative to the full player (same as the AGSL path)
            val playerHalfW = (playerWidth * 0.5f).coerceAtLeast(1f)
            val playerHalfH = (playerHeight * 0.5f).coerceAtLeast(1f)
            val safeSpread = if (config.spreadLimit.isFinite()) config.spreadLimit.coerceAtLeast(0.01f) else 0.01f
            val safeEdgeSize = if (config.edgeSize.isFinite()) config.edgeSize.coerceAtLeast(0f) else 0.12f
            val safeFadeStart = if (config.fadeStart.isFinite()) config.fadeStart.coerceIn(0f, 1f) else 0.15f
            val safeFadeCurve = if (config.fadeCurve.isFinite()) config.fadeCurve.coerceAtLeast(1f) else 35f
            val dirBlurStrength = if (directionalBlurStrength.isFinite()) {
                directionalBlurStrength.coerceAtLeast(0f)
            } else {
                0f
            }
            val playerMajorHalf = maxOf(playerHalfW, playerHalfH)
            val maxDistPx = (safeSpread * 2.2f * playerMajorHalf).coerceAtLeast(1f)
            val stepPx = (safeEdgeSize * playerMajorHalf).coerceAtLeast(1f)
            val oledMode = config.isOledMode

            for (by in 0 until bh) {
                val fy = dstTop + (by + 0.5f) / bh * dstHeight
                for (bx in 0 until bw) {
                    val fx = dstLeft + (bx + 0.5f) / bw * dstWidth
                    val idx = by * bw + bx

                    val masked = (fy < playerTop && !config.directionTop) ||
                        (fx > playerRight && !config.directionRight) ||
                        (fy > playerBottom && !config.directionBottom) ||
                        (fx < playerLeft && !config.directionLeft)
                    if (masked) {
                        outPixels[idx] = 0
                        continue
                    }

                    if (isFullCropEnabled) {
                        outPixels[idx] = projectFallback(
                            framePixels, fw, fh, fx, fy,
                            playerLeft, playerTop, playerWidth, playerHeight,
                            crop.left, crop.top, crop.right, crop.bottom,
                            stepPx, maxDistPx, safeFadeStart, safeFadeCurve, dirBlurStrength,
                            oledMode, fadeLut
                        )
                    } else {
                        // Letterbox crop only applies to the glow above/below, pillarbox crop to the glow at the
                        // sides, blended across the player's diagonals (see AmbientShader).
                        // Outside the narrow diagonal band, only one axis projection is needed.
                        val edgeX = abs(fx - playerCenterX) - playerHalfW
                        val edgeY = abs(fy - playerCenterY) - playerHalfH
                        val blendPx = (stepPx * 0.25f).coerceAtLeast(1f)
                        val t = ((edgeY - edgeX + blendPx) / (2f * blendPx)).coerceIn(0f, 1f)
                        outPixels[idx] = when {
                            t <= 0f -> projectFallback(
                                framePixels, fw, fh, fx, fy,
                                playerLeft, playerTop, playerWidth, playerHeight,
                                crop.left, 0f, crop.right, 0f,
                                stepPx, maxDistPx, safeFadeStart, safeFadeCurve, dirBlurStrength,
                                oledMode, fadeLut
                            )
                            t >= 1f -> projectFallback(
                                framePixels, fw, fh, fx, fy,
                                playerLeft, playerTop, playerWidth, playerHeight,
                                0f, crop.top, 0f, crop.bottom,
                                stepPx, maxDistPx, safeFadeStart, safeFadeCurve, dirBlurStrength,
                                oledMode, fadeLut
                            )
                            else -> {
                                val vertical = projectFallback(
                                    framePixels, fw, fh, fx, fy,
                                    playerLeft, playerTop, playerWidth, playerHeight,
                                    0f, crop.top, 0f, crop.bottom,
                                    stepPx, maxDistPx, safeFadeStart, safeFadeCurve, dirBlurStrength,
                                    oledMode, fadeLut
                                )
                                val horizontal = projectFallback(
                                    framePixels, fw, fh, fx, fy,
                                    playerLeft, playerTop, playerWidth, playerHeight,
                                    crop.left, 0f, crop.right, 0f,
                                    stepPx, maxDistPx, safeFadeStart, safeFadeCurve, dirBlurStrength,
                                    oledMode, fadeLut
                                )
                                lerpArgb(horizontal, vertical, t * t * (3f - 2f * t))
                            }
                        }
                    }
                }
            }

            // Fast box blur to softly blend the coarse cells; on API 24-30 (no RenderEffect), scale passes with blur
            val blurPasses = computeBlurPasses(config.blur, config.directionalBlur, hasRenderEffectBlur)
            repeat(blurPasses) {
                fastBoxBlur(outPixels, tempPixels, bw, bh)
            }
        }

        /**
         * CPU version of AmbientShader.project(): Kroos projector for the player rect cropped by the given
         * fractions. Returns the sampled color with the distance falloff as alpha.
         */
        fun projectFallback(
            framePixels: IntArray,
            fw: Int,
            fh: Int,
            fx: Float,
            fy: Float,
            playerLeft: Float,
            playerTop: Float,
            playerWidth: Float,
            playerHeight: Float,
            cropL: Float,
            cropT: Float,
            cropR: Float,
            cropB: Float,
            stepPx: Float,
            maxDistPx: Float,
            fadeStart: Float,
            fadeCurve: Float,
            dirBlurStrength: Float,
            isOledMode: Boolean = false,
            fadeLut: FloatArray? = null
        ): Int {
            val halfW = ((1f - cropL - cropR) * playerWidth * 0.5f).coerceAtLeast(0.5f)
            val halfH = ((1f - cropT - cropB) * playerHeight * 0.5f).coerceAtLeast(0.5f)
            val offX = fx - (playerLeft + cropL * playerWidth + halfW)
            val offY = fy - (playerTop + cropT * playerHeight + halfH)
            val growPx = maxOf(abs(offX) - halfW, abs(offY) - halfH)

            var alpha = 1f
            var qx = offX / halfW
            var qy = offY / halfH
            if (growPx > 0f) {
                val dx = (abs(offX) - halfW).coerceAtLeast(0f)
                val dy = (abs(offY) - halfH).coerceAtLeast(0f)
                val dist = sqrt(dx * dx + dy * dy) / maxDistPx
                if (dist >= 1f) return 0
                if (dist > fadeStart) {
                    val fadeProgress = ((dist - fadeStart) / (1f - fadeStart).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
                    alpha = if (fadeLut != null && fadeLut.size > FADE_LUT_SIZE) {
                        val scaled = fadeProgress * FADE_LUT_SIZE
                        val i0 = scaled.toInt().coerceIn(0, FADE_LUT_SIZE - 1)
                        val frac = scaled - i0
                        fadeLut[i0] + (fadeLut[i0 + 1] - fadeLut[i0]) * frac
                    } else {
                        val easing = 16f / (fadeCurve.coerceAtLeast(1f) * 0.64f)
                        1f - fadeProgress.toDouble().pow(easing.toDouble()).toFloat()
                    }
                }

                if (dirBlurStrength > 0.001f) {
                    val baseSteps = growPx / stepPx
                    val depthSpan = (0.5f + baseSteps * 0.75f) * dirBlurStrength
                    val cropScaleX = 1f - cropL - cropR
                    val cropScaleY = 1f - cropT - cropB
                    var sumR = 0
                    var sumG = 0
                    var sumB = 0
                    val taps = 5
                    for (i in 0 until taps) {
                        val t = i / (taps - 1).toFloat()
                        val sampleLevel = baseSteps + 0.15f + t * depthSpan
                        val sqx = offX / (halfW + sampleLevel * stepPx)
                        val sqy = offY / (halfH + sampleLevel * stepPx)
                        val u = cropL + (sqx.coerceIn(-1f, 1f) * 0.5f + 0.5f) * cropScaleX
                        val v = cropT + (sqy.coerceIn(-1f, 1f) * 0.5f + 0.5f) * cropScaleY
                        val sx = (u * fw).toInt().coerceIn(0, fw - 1)
                        val sy = (v * fh).toInt().coerceIn(0, fh - 1)
                        val px = framePixels[sy * fw + sx]
                        sumR += (px ushr 16) and 0xFF
                        sumG += (px ushr 8) and 0xFF
                        sumB += px and 0xFF
                    }
                    val r = (sumR / taps).coerceIn(0, 255)
                    val g = (sumG / taps).coerceIn(0, 255)
                    val b = (sumB / taps).coerceIn(0, 255)
                    if (isOledMode) {
                        alpha *= oledSuppressionFactor(r, g, b)
                        if (alpha <= 0f) return 0
                    }
                    val a = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
                    return (a shl 24) or (r shl 16) or (g shl 8) or b
                }

                // Sample the smallest copy (grown by equal pixel steps) containing the cell
                val level = growPx / stepPx + 0.5f
                qx = offX / (halfW + level * stepPx)
                qy = offY / (halfH + level * stepPx)
            }
            val u = cropL + (qx.coerceIn(-1f, 1f) * 0.5f + 0.5f) * (1f - cropL - cropR)
            val v = cropT + (qy.coerceIn(-1f, 1f) * 0.5f + 0.5f) * (1f - cropT - cropB)
            val x = (u * fw).toInt().coerceIn(0, fw - 1)
            val y = (v * fh).toInt().coerceIn(0, fh - 1)
            val sampled = framePixels[y * fw + x]
            if (isOledMode) {
                val r = (sampled ushr 16) and 0xFF
                val g = (sampled ushr 8) and 0xFF
                val b = sampled and 0xFF
                alpha *= oledSuppressionFactor(r, g, b)
                if (alpha <= 0f) return 0
            }
            return (sampled and 0x00FFFFFF) or
                (((alpha * 255f + 0.5f).toInt().coerceIn(0, 255)) shl 24)
        }

        private fun oledSuppressionFactor(r: Int, g: Int, b: Int): Float {
            val v = maxOf(r, maxOf(g, b)) / 255f
            val t = ((v - OLED_BLACK_LOW) / (OLED_BLACK_HIGH - OLED_BLACK_LOW)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun lerpArgb(a: Int, b: Int, t: Float): Int {
            if (t <= 0f) return a
            if (t >= 1f) return b
            val aa = (a ushr 24) and 0xFF
            val ab = (b ushr 24) and 0xFF
            val outA = aa + (ab - aa) * t
            if (outA < 0.5f) return 0
            val invOutA = 1f / outA
            val ra = ((a ushr 16) and 0xFF) * aa
            val ga = ((a ushr 8) and 0xFF) * aa
            val ba = (a and 0xFF) * aa
            val rb = ((b ushr 16) and 0xFF) * ab
            val gb = ((b ushr 8) and 0xFF) * ab
            val bb = (b and 0xFF) * ab
            val outR = ((ra + (rb - ra) * t) * invOutA + 0.5f).toInt().coerceIn(0, 255)
            val outG = ((ga + (gb - ga) * t) * invOutA + 0.5f).toInt().coerceIn(0, 255)
            val outB = ((ba + (bb - ba) * t) * invOutA + 0.5f).toInt().coerceIn(0, 255)
            return ((outA + 0.5f).toInt().coerceIn(0, 255) shl 24) or
                (outR shl 16) or
                (outG shl 8) or
                outB
        }

        fun fastBoxBlur(pixels: IntArray, temp: IntArray, w: Int, h: Int) {
            // Horizontal pass (premultiplied RGB weighted by alpha to avoid dark halos at transparent edges)
            for (y in 0 until h) {
                val rowOffset = y * w
                for (x in 0 until w) {
                    var r = 0; var g = 0; var b = 0; var a = 0; var count = 0
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx in 0 until w) {
                            val p = pixels[rowOffset + nx]
                            val pa = (p ushr 24) and 0xFF
                            a += pa
                            if (pa > 0) {
                                r += ((p ushr 16) and 0xFF) * pa
                                g += ((p ushr 8) and 0xFF) * pa
                                b += (p and 0xFF) * pa
                            }
                            count++
                        }
                    }
                    temp[rowOffset + x] = if (a == 0) {
                        0
                    } else {
                        val halfA = a ushr 1
                        (((a + (count ushr 1)) / count) shl 24) or
                            (((r + halfA) / a).coerceIn(0, 255) shl 16) or
                            (((g + halfA) / a).coerceIn(0, 255) shl 8) or
                            ((b + halfA) / a).coerceIn(0, 255)
                    }
                }
            }
            // Vertical pass
            for (y in 0 until h) {
                val rowOffset = y * w
                for (x in 0 until w) {
                    var r = 0; var g = 0; var b = 0; var a = 0; var count = 0
                    for (dy in -1..1) {
                        val ny = y + dy
                        if (ny in 0 until h) {
                            val p = temp[ny * w + x]
                            val pa = (p ushr 24) and 0xFF
                            a += pa
                            if (pa > 0) {
                                r += ((p ushr 16) and 0xFF) * pa
                                g += ((p ushr 8) and 0xFF) * pa
                                b += (p and 0xFF) * pa
                            }
                            count++
                        }
                    }
                    pixels[rowOffset + x] = if (a == 0) {
                        0
                    } else {
                        val halfA = a ushr 1
                        (((a + (count ushr 1)) / count) shl 24) or
                            (((r + halfA) / a).coerceIn(0, 255) shl 16) or
                            (((g + halfA) / a).coerceIn(0, 255) shl 8) or
                            ((b + halfA) / a).coerceIn(0, 255)
                    }
                }
            }
        }
    }
}
