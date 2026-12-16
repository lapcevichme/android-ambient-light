package io.github.lapcevichme.ambientlight

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Immutable frame + layout snapshot handed from the worker pipeline to [AmbientRenderer.draw].
 *
 * Bitmaps referenced here belong to ping-pong pairs so HWUI RenderThread can safely sample them
 * while the worker thread writes the alternate buffer.
 */
internal class AmbientRenderSnapshot(
    val config: AmbientConfig,
    val crop: AmbientCropBounds,
    val isFullCropEnabled: Boolean,
    val agslBitmap: Bitmap?,
    val agslTextureGeneration: Long,
    val fallbackBitmap: Bitmap?,
    val fallbackGlowLeft: Float,
    val fallbackGlowTop: Float,
    val fallbackGlowRight: Float,
    val fallbackGlowBottom: Float,
    val hasSourceBounds: Boolean,
    val sourceLeft: Float,
    val sourceTop: Float,
    val sourceRight: Float,
    val sourceBottom: Float,
)

/**
 * View-independent ambient light renderer shared by XML ([AmbientBackdropView]) and Compose
 * (`Modifier.ambientBackdrop`).
 *
 * Rendering paths:
 * - API 33+ hardware-accelerated Canvas: AGSL [AmbientShader] + downscaled [RenderNode] blur (`0.5x` / `0.25x`).
 * - API 31-32 hardware-accelerated Canvas: [FallbackAmbientRenderer] bitmap + downscaled [RenderNode] blur.
 * - API 24-30, AGSL driver failure, or software Canvas (Preview / screenshot tests): [FallbackAmbientRenderer] bitmap.
 */
internal class AmbientRenderer(
    private val fallbackRenderer: FallbackAmbientRenderer,
) {
    private var ambientShader: AmbientShaderDelegate? = null
    private var shaderInitialized = false
    private var shaderDisabledForTesting = false

    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowBoundsRect = RectF()
    private val fallbackBoundsRect = RectF()

    // Cached AGSL uniform state to avoid redundant JNI/RuntimeShader calls
    private var lastSyncedConfig: AmbientConfig? = null
    private var lastSyncedFullCrop: Boolean? = null
    private var lastSyncedTextureGeneration: Long = -1L
    private var lastNormLeft = Float.NaN
    private var lastNormTop = Float.NaN
    private var lastNormRight = Float.NaN
    private var lastNormBottom = Float.NaN

    // API 31+ downscaled RenderNode blur state
    private var blurRenderNode: RenderNode? = null
    private var appliedBlurRadius = 0f
    private var appliedBlurScale = 1f
    private var blurNodeWidth = 0
    private var blurNodeHeight = 0

    val isAgslAvailable: Boolean
        get() {
            if (shaderDisabledForTesting || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                return false
            }
            ensureShaderInitialized()
            return ambientShader != null
        }

    @VisibleForTesting
    fun disableShaderForTesting() {
        shaderDisabledForTesting = true
        ambientShader = null
        shaderPaint.shader = null
        clearShaderCache()
    }

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        snapshot: AmbientRenderSnapshot?,
        liveHasSourceBounds: Boolean = snapshot?.hasSourceBounds ?: false,
        liveSourceLeft: Float = snapshot?.sourceLeft ?: 0f,
        liveSourceTop: Float = snapshot?.sourceTop ?: 0f,
        liveSourceRight: Float = snapshot?.sourceRight ?: 0f,
        liveSourceBottom: Float = snapshot?.sourceBottom ?: 0f,
    ) {
        if (snapshot == null || !snapshot.config.isEnabled || width <= 0 || height <= 0) {
            return
        }

        val config = snapshot.config
        val canUseHwAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            canvas.isHardwareAccelerated &&
            !shaderDisabledForTesting &&
            snapshot.agslBitmap != null &&
            !snapshot.agslBitmap.isRecycled

        if (canUseHwAgsl) {
            ensureShaderInitialized()
        }

        val shader = if (canUseHwAgsl) ambientShader else null
        val useAgsl = shader != null
        if (!useAgsl && (snapshot.fallbackBitmap == null || snapshot.fallbackBitmap.isRecycled)) {
            return
        }

        // AGSL uses live Main-Thread source bounds so scroll/drag stays frame-accurate without a worker round-trip.
        val effectiveHasBounds = if (useAgsl) liveHasSourceBounds else snapshot.hasSourceBounds
        val effectiveLeft = if (useAgsl) liveSourceLeft else snapshot.sourceLeft
        val effectiveTop = if (useAgsl) liveSourceTop else snapshot.sourceTop
        val effectiveRight = if (useAgsl) liveSourceRight else snapshot.sourceRight
        val effectiveBottom = if (useAgsl) liveSourceBottom else snapshot.sourceBottom

        computeGlowBounds(
            outRect = glowBoundsRect,
            viewportWidth = width,
            viewportHeight = height,
            config = config,
            hasSourceBounds = effectiveHasBounds,
            sourceLeft = effectiveLeft,
            sourceTop = effectiveTop,
            sourceRight = effectiveRight,
            sourceBottom = effectiveBottom,
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas.isHardwareAccelerated) {
            val playerHeight = if (effectiveHasBounds) {
                effectiveBottom - effectiveTop
            } else {
                height.toFloat()
            }
            updateBlurEffect(config, playerHeight)
            val node = blurRenderNode
            if (node != null && appliedBlurRadius > 0f) {
                val scale = appliedBlurScale
                val nodeW = ceil(width * scale).toInt().coerceAtLeast(1)
                val nodeH = ceil(height * scale).toInt().coerceAtLeast(1)
                if (nodeW != blurNodeWidth || nodeH != blurNodeHeight) {
                    blurNodeWidth = nodeW
                    blurNodeHeight = nodeH
                    node.setPosition(0, 0, nodeW, nodeH)
                }
                val scaleX = nodeW.toFloat() / width
                val scaleY = nodeH.toFloat() / height
                val recordingCanvas = node.beginRecording(nodeW, nodeH)
                try {
                    drawAmbientContent(
                        canvas = recordingCanvas,
                        targetWidth = nodeW,
                        targetHeight = nodeH,
                        viewportWidth = width,
                        viewportHeight = height,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        snapshot = snapshot,
                        shader = shader,
                        hasSourceBounds = effectiveHasBounds,
                        sourceLeft = effectiveLeft,
                        sourceTop = effectiveTop,
                        sourceRight = effectiveRight,
                        sourceBottom = effectiveBottom,
                    )
                } finally {
                    node.endRecording()
                }
                val saveCount = canvas.save()
                canvas.scale(width.toFloat() / nodeW, height.toFloat() / nodeH)
                canvas.drawRenderNode(node)
                canvas.restoreToCount(saveCount)
                return
            }
        }

        drawAmbientContent(
            canvas = canvas,
            targetWidth = width,
            targetHeight = height,
            viewportWidth = width,
            viewportHeight = height,
            scaleX = 1f,
            scaleY = 1f,
            snapshot = snapshot,
            shader = shader,
            hasSourceBounds = effectiveHasBounds,
            sourceLeft = effectiveLeft,
            sourceTop = effectiveTop,
            sourceRight = effectiveRight,
            sourceBottom = effectiveBottom,
        )
    }

    fun discardDisplayList() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appliedBlurRadius = 0f
            appliedBlurScale = 1f
            blurNodeWidth = 0
            blurNodeHeight = 0
            blurRenderNode?.setRenderEffect(null)
            blurRenderNode?.discardDisplayList()
        }
    }

    fun release() {
        discardDisplayList()
        blurRenderNode = null
        clearShaderCache()
    }

    private fun clearShaderCache() {
        lastSyncedConfig = null
        lastSyncedFullCrop = null
        lastSyncedTextureGeneration = -1L
        lastNormLeft = Float.NaN
        lastNormTop = Float.NaN
        lastNormRight = Float.NaN
        lastNormBottom = Float.NaN
    }

    private fun ensureShaderInitialized() {
        if (shaderInitialized || shaderDisabledForTesting) return
        shaderInitialized = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        initShaderApi33()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun initShaderApi33() {
        try {
            val shader = AmbientShader()
            ambientShader = shader
            shaderPaint.shader = shader.shader
        } catch (_: Throwable) {
            // WORKAROUND: Fall back to CPU bitmap path if GPU driver fails AGSL compilation
            ambientShader = null
            shaderPaint.shader = null
        }
    }

    private fun drawAmbientContent(
        canvas: Canvas,
        targetWidth: Int,
        targetHeight: Int,
        viewportWidth: Int,
        viewportHeight: Int,
        scaleX: Float,
        scaleY: Float,
        snapshot: AmbientRenderSnapshot,
        shader: AmbientShaderDelegate?,
        hasSourceBounds: Boolean,
        sourceLeft: Float,
        sourceTop: Float,
        sourceRight: Float,
        sourceBottom: Float,
    ) {
        val config = snapshot.config
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (config.spreadLimit <= 0f) return
            syncShaderUniforms(
                shader = shader,
                snapshot = snapshot,
                viewportWidth = viewportWidth,
                viewportHeight = viewportHeight,
                hasSourceBounds = hasSourceBounds,
                sourceLeft = sourceLeft,
                sourceTop = sourceTop,
                sourceRight = sourceRight,
                sourceBottom = sourceBottom,
            )
            shader.updateResolution(targetWidth.toFloat(), targetHeight.toFloat())
            if (hasSourceBounds) {
                if (glowBoundsRect.isEmpty) return
                val left = (glowBoundsRect.left * scaleX - 2f).coerceIn(0f, targetWidth.toFloat())
                val top = (glowBoundsRect.top * scaleY - 2f).coerceIn(0f, targetHeight.toFloat())
                val right = (glowBoundsRect.right * scaleX + 2f).coerceIn(0f, targetWidth.toFloat())
                val bottom = (glowBoundsRect.bottom * scaleY + 2f).coerceIn(0f, targetHeight.toFloat())
                if (right > left && bottom > top) {
                    canvas.drawRect(left, top, right, bottom, shaderPaint)
                }
            } else {
                canvas.drawRect(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat(), shaderPaint)
            }
            return
        }

        val fallbackBitmap = snapshot.fallbackBitmap ?: return
        if (fallbackBitmap.isRecycled) return
        fallbackBoundsRect.set(
            snapshot.fallbackGlowLeft,
            snapshot.fallbackGlowTop,
            snapshot.fallbackGlowRight,
            snapshot.fallbackGlowBottom,
        )
        if (fallbackBoundsRect.isEmpty) {
            fallbackBoundsRect.set(glowBoundsRect)
        }
        if (fallbackBoundsRect.isEmpty) return

        val needsScale = scaleX != 1f || scaleY != 1f
        val saveCount = if (needsScale) {
            canvas.save().also { canvas.scale(scaleX, scaleY) }
        } else {
            0
        }
        try {
            fallbackRenderer.drawBuffer(canvas, fallbackBitmap, fallbackBoundsRect, config)
        } finally {
            if (needsScale) {
                canvas.restoreToCount(saveCount)
            }
        }
    }

    private fun syncShaderUniforms(
        shader: AmbientShaderDelegate,
        snapshot: AmbientRenderSnapshot,
        viewportWidth: Int,
        viewportHeight: Int,
        hasSourceBounds: Boolean,
        sourceLeft: Float,
        sourceTop: Float,
        sourceRight: Float,
        sourceBottom: Float,
    ) {
        val config = snapshot.config
        val prev = lastSyncedConfig
        if (prev == null || prev != config) {
            if (prev == null || prev.spreadLimit != config.spreadLimit) {
                shader.updateSpreadLimit(config.spreadLimit)
            }
            if (prev == null || prev.edgeSize != config.edgeSize) {
                shader.updateEdgeSize(config.edgeSize)
            }
            if (prev == null || prev.brightness != config.brightness) {
                shader.updateBrightness(config.brightness)
            }
            if (prev == null || prev.vibrance != config.vibrance) {
                shader.updateVibrance(config.vibrance)
            }
            if (prev == null || prev.contrast != config.contrast) {
                shader.updateContrast(config.contrast)
            }
            if (prev == null || prev.isOledMode != config.isOledMode) {
                shader.updateOledMode(config.isOledMode)
            }
            if (prev == null || prev.directions != config.directions) {
                shader.updateDirections(config.directions)
            }
            if (prev == null || prev.fadeStart != config.fadeStart || prev.fadeCurve != config.fadeCurve) {
                shader.updateFadeParams(config.fadeStart, config.fadeCurve)
            }
            if (prev == null || prev.blur != config.blur || prev.directionalBlur != config.directionalBlur) {
                shader.updateDirectionalBlur(computeDirectionalBlurStrength(config))
            }
            lastSyncedConfig = config
        }

        if (lastSyncedFullCrop != snapshot.isFullCropEnabled) {
            lastSyncedFullCrop = snapshot.isFullCropEnabled
            shader.updateFullCrop(snapshot.isFullCropEnabled)
        }

        shader.updateCrop(snapshot.crop)

        val normLeft: Float
        val normTop: Float
        val normRight: Float
        val normBottom: Float
        if (hasSourceBounds) {
            val invW = 1f / viewportWidth.toFloat()
            val invH = 1f / viewportHeight.toFloat()
            normLeft = sourceLeft * invW
            normTop = sourceTop * invH
            normRight = sourceRight * invW
            normBottom = sourceBottom * invH
        } else {
            normLeft = 0f
            normTop = 0f
            normRight = 1f
            normBottom = 0.35f
        }
        if (normLeft != lastNormLeft ||
            normTop != lastNormTop ||
            normRight != lastNormRight ||
            normBottom != lastNormBottom
        ) {
            lastNormLeft = normLeft
            lastNormTop = normTop
            lastNormRight = normRight
            lastNormBottom = normBottom
            shader.updateVideoRect(normLeft, normTop, normRight, normBottom)
        }

        val bitmap = snapshot.agslBitmap
        if (bitmap != null && snapshot.agslTextureGeneration != lastSyncedTextureGeneration) {
            lastSyncedTextureGeneration = snapshot.agslTextureGeneration
            shader.updateTexture(bitmap)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun updateBlurEffect(config: AmbientConfig, playerHeight: Float) {
        // Kroos: blurPx = blur2 * (projectorHeight / 512) * 1.275 ≈ 0.0025 * blur2 * height (CSS blur = sigma).
        // RenderEffect takes a radius and converts it with sigma = 0.57735 * radius + 0.5, so invert that.
        val effectiveBlur = if (config.directionalBlur) {
            // Directional ray blur runs in AGSL / CPU fallback; keep only ~25% transverse smoothing to hide streaks
            config.blur * 0.25f
        } else {
            config.blur
        }
        val sigma = 0.0025f * effectiveBlur * playerHeight.coerceAtLeast(0f)
        val rawRadius = if (sigma > 0.5f) (sigma - 0.5f) / 0.57735f else 0f
        val targetRadius = if (rawRadius.isFinite() && rawRadius > 1f) {
            rawRadius.coerceAtMost(MAX_BLUR_RADIUS)
        } else {
            0f
        }
        val targetScale = when {
            targetRadius >= BLUR_QUARTER_SCALE_THRESHOLD -> 0.25f
            targetRadius > 0f -> 0.5f
            else -> 1f
        }
        val sameEnabledState = (targetRadius > 0f) == (appliedBlurRadius > 0f)
        if (sameEnabledState &&
            targetScale == appliedBlurScale &&
            abs(targetRadius - appliedBlurRadius) < 0.5f
        ) {
            return
        }
        appliedBlurRadius = targetRadius
        appliedBlurScale = targetScale
        if (targetRadius > 0f) {
            // Compute blur radius in downscaled RenderNode coordinates so final upscaled sigma matches
            val clampedSigma = 0.57735f * targetRadius + 0.5f
            val scaledSigma = clampedSigma * targetScale
            val scaledRadius = ((scaledSigma - 0.5f) / 0.57735f).coerceAtLeast(0.5f)
            val node = blurRenderNode ?: RenderNode("AmbientBlur").also { blurRenderNode = it }
            node.setRenderEffect(
                RenderEffect.createBlurEffect(scaledRadius, scaledRadius, Shader.TileMode.CLAMP)
            )
        } else {
            blurRenderNode?.setRenderEffect(null)
            blurRenderNode?.discardDisplayList()
        }
    }

    internal companion object {
        private const val MAX_BLUR_RADIUS = 200f
        private const val BLUR_QUARTER_SCALE_THRESHOLD = 8f

        fun computeDirectionalBlurStrength(config: AmbientConfig): Float {
            if (!config.directionalBlur) return 0f
            return (config.blur / 30f).coerceIn(0f, 2f)
        }

        fun computeGlowBounds(
            outRect: RectF,
            viewportWidth: Int,
            viewportHeight: Int,
            config: AmbientConfig,
            hasSourceBounds: Boolean,
            sourceLeft: Float,
            sourceTop: Float,
            sourceRight: Float,
            sourceBottom: Float,
        ) {
            if (config.spreadLimit <= 0f || viewportWidth <= 0 || viewportHeight <= 0) {
                outRect.setEmpty()
                return
            }
            val viewW = viewportWidth.toFloat()
            val viewH = viewportHeight.toFloat()
            if (!hasSourceBounds) {
                outRect.set(0f, 0f, viewW, viewH)
                return
            }

            // Same physical reach on every side as the AGSL falloff (spreadLimit * 2.2 * major half-dimension)
            val vWidth = (sourceRight - sourceLeft).coerceAtLeast(1f)
            val vHeight = (sourceBottom - sourceTop).coerceAtLeast(1f)
            val reach = maxOf(vWidth, vHeight) * 1.1f * config.spreadLimit

            val dirs = config.directions
            val left = (if (dirs.left) sourceLeft - reach else sourceLeft).coerceIn(0f, viewW)
            val top = (if (dirs.top) sourceTop - reach else sourceTop).coerceIn(0f, viewH)
            val right = (if (dirs.right) sourceRight + reach else sourceRight).coerceIn(0f, viewW)
            val bottom = (if (dirs.bottom) sourceBottom + reach else sourceBottom).coerceIn(0f, viewH)

            if (right > left && bottom > top) {
                outRect.set(left, top, right, bottom)
            } else {
                outRect.setEmpty()
            }
        }
    }
}
