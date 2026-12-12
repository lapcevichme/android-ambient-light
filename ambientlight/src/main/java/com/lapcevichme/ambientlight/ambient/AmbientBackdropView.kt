package com.lapcevichme.ambientlight.ambient

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.os.Parcel
import android.os.Parcelable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.SurfaceView
import android.view.View
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.content.withStyledAttributes
import com.lapcevichme.ambientlight.R
import com.lapcevichme.ambientlight.player.InterceptingTextureView
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Custom View rendering the dynamic ambient lighting glow.
 *
 * Designed to sit as the root backdrop across the entire viewing page/screen (like watch_while_layout).
 * Projects ambient light outwards from the video coordinates into the surrounding UI and screen edges.
 */
public class AmbientBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val letterboxDetector = LetterboxDetector()
    private val temporalSmoother = TemporalSmoother()
    private val dominantColorTracker = DominantColorTracker()
    private val fallbackRenderer = FallbackAmbientRenderer()
    private lateinit var captureController: VideoCaptureController
    private var ambientShader: AmbientShaderDelegate? = null
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    // Shared bounding rect of the projected glow (used by both AGSL drawRect and legacy fallback)
    private val glowBoundsRect = RectF()
    private var rawFramePixels = IntArray(0)

    private var config: AmbientConfig = AmbientConfig.Default
    private var hasValidFrame = false
    public var framesProcessed: Long = 0
        private set

    public var isAmbientEnabled: Boolean
        get() = config.isEnabled
        set(value) {
            applyConfig(config.copy(isEnabled = value))
        }

    /**
     * Spread reach distance: 0.15 = tight aura around video, 0.8+ = deep expansion into UI.
     */
    public var spreadLimit: Float
        get() = config.spreadLimit
        set(value) {
            applyConfig(config.copy(spreadLimit = value))
        }

    /**
     * Discrete elevation step thickness (Wessel Kroos edge size): 0.05..0.30.
     */
    public var edgeSize: Float
        get() = config.edgeSize
        set(value) {
            applyConfig(config.copy(edgeSize = value))
        }

    public var brightness: Float
        get() = config.brightness
        set(value) {
            applyConfig(config.copy(brightness = value))
        }

    public var vibrance: Float
        get() = config.vibrance
        set(value) {
            applyConfig(config.copy(vibrance = value))
        }

    public var contrast: Float
        get() = config.contrast
        set(value) {
            applyConfig(config.copy(contrast = value))
        }

    public var directionTop: Boolean
        get() = config.directionTop
        set(value) {
            applyConfig(config.copy(directionTop = value))
        }

    public var directionBottom: Boolean
        get() = config.directionBottom
        set(value) {
            applyConfig(config.copy(directionBottom = value))
        }

    public var directionLeft: Boolean
        get() = config.directionLeft
        set(value) {
            applyConfig(config.copy(directionLeft = value))
        }

    public var directionRight: Boolean
        get() = config.directionRight
        set(value) {
            applyConfig(config.copy(directionRight = value))
        }

    public var fadeStart: Float
        get() = config.fadeStart
        set(value) {
            applyConfig(config.copy(fadeStart = value))
        }

    public var fadeCurve: Float
        get() = config.fadeCurve
        set(value) {
            applyConfig(config.copy(fadeCurve = value))
        }

    public var isOledMode: Boolean
        get() = config.isOledMode
        set(value) {
            applyConfig(config.copy(isOledMode = value))
        }

    public var isLetterboxDetectionEnabled: Boolean
        get() = config.detectLetterbox
        set(value) {
            applyConfig(config.copy(detectLetterbox = value))
        }

    /**
     * Enables real-time detection of vertical black sidebars (pillarbox, e.g. 4:3 inside 16:9).
     * Disabled by default: keeps stylized videos with intentional black sides true to the creator's
     * framing and skips the second axis scan on standard 16:9 / 21:9 content.
     */
    public var isPillarboxDetectionEnabled: Boolean
        get() = config.detectPillarbox
        set(value) {
            applyConfig(config.copy(detectPillarbox = value))
        }

    /**
     * When `true` (and [isLetterboxDetectionEnabled] or [isPillarboxDetectionEnabled] is `true`),
     * clips detected black bars on the attached video view via [View.setClipBounds] so ambient glow
     * projects directly over the letterbox/pillarbox area (like youtube-ambilight's "Remove black bars").
     *
     * Disabled by default: requires a transparent background behind the video view, may clip
     * hardcoded subtitles rendered inside black bars, and on [SurfaceView] requires API 29+.
     */
    public var isLetterboxCropEnabled: Boolean
        get() = config.cropLetterbox
        set(value) {
            applyConfig(config.copy(cropLetterbox = value))
        }

    /**
     * Blur strength as in youtube-ambilight: Gaussian sigma = 0.25% of the player height per unit,
     * so the default 30 equals the extension's default and scales with the player size.
     */
    public var blur: Float
        get() = config.blur
        set(value) {
            applyConfig(config.copy(blur = value))
        }

    /**
     * Enables anisotropic directional ray blur (samples along ray depth in AGSL / CPU fallback with
     * lighter transverse smoothing) so bright rays stay crisp against adjacent black areas.
     */
    public var isDirectionalBlurEnabled: Boolean
        get() = config.directionalBlur
        set(value) {
            applyConfig(config.copy(directionalBlur = value))
        }

    public var flickerReduction: Int
        get() = config.flickerReduction
        set(value) {
            applyConfig(config.copy(flickerReduction = value))
        }

    /**
     * Maximum capture/update rate in frames per second for attached video views.
     *
     * For [InterceptingTextureView], setting `<= 0` disables throttling and processes every incoming
     * video frame. For [SurfaceView] (which polls frames asynchronously via [PixelCopy]), `<= 0`
     * falls back to 30 fps.
     */
    public var maxFps: Int
        get() = config.maxFps
        set(value) {
            applyConfig(config.copy(maxFps = value))
        }

    public var onDominantColorListener: ((Int) -> Unit)? = null

    // Normalized coordinates of the active video stream within this backdrop [0..1]
    private var videoNormLeft = 0f
    private var videoNormTop = 0f
    private var videoNormRight = 1f
    private var videoNormBottom = 0.35f

    private var hasVideoPosition = false
    private var lastPixelLeft = 0f
    private var lastPixelTop = 0f
    private var lastPixelRight = 0f
    private var lastPixelBottom = 0f
    private var lastPositionBackdropWidth = -1
    private var lastPositionBackdropHeight = -1

    init {
        captureController = VideoCaptureController(
            hostView = this,
            isAmbientEnabled = { isAmbientEnabled },
            isEffectiveFullCropEnabled = { isEffectiveFullCropEnabled() },
            isBarDetectionSettled = {
                val anyBarDetection = isLetterboxDetectionEnabled || isPillarboxDetectionEnabled
                !anyBarDetection || letterboxDetector.isSettled
            },
            maxFpsProvider = { maxFps },
            onVideoPositionChanged = { l, t, r, b -> updateVideoPosition(l, t, r, b) },
            onFrameCaptured = { frame -> processFrame(frame) },
            onPixelsCaptured = { pixels, w, h -> processFramePixels(pixels, w, h) }
        )
        setWillNotDraw(false)
        if (attrs != null) {
            val defaults = AmbientConfig.Default
            context.withStyledAttributes(attrs, R.styleable.AmbientBackdropView, defStyleAttr, 0) {
                config = normalizeConfig(
                    AmbientConfig(
                        isEnabled = getBoolean(R.styleable.AmbientBackdropView_ambientEnabled, defaults.isEnabled),
                        blur = getFloat(R.styleable.AmbientBackdropView_ambientBlur, defaults.blur),
                        brightness = getFloat(R.styleable.AmbientBackdropView_ambientBrightness, defaults.brightness),
                        vibrance = getFloat(R.styleable.AmbientBackdropView_ambientVibrance, defaults.vibrance),
                        contrast = getFloat(R.styleable.AmbientBackdropView_ambientContrast, defaults.contrast),
                        spreadLimit = getFloat(R.styleable.AmbientBackdropView_ambientSpreadLimit, defaults.spreadLimit),
                        edgeSize = getFloat(R.styleable.AmbientBackdropView_ambientEdgeSize, defaults.edgeSize),
                        flickerReduction = getInt(
                            R.styleable.AmbientBackdropView_ambientFlickerReduction,
                            defaults.flickerReduction
                        ),
                        isOledMode = getBoolean(R.styleable.AmbientBackdropView_ambientOledMode, defaults.isOledMode),
                        detectLetterbox = getBoolean(
                            R.styleable.AmbientBackdropView_ambientDetectLetterbox,
                            defaults.detectLetterbox
                        ),
                        detectPillarbox = getBoolean(
                            R.styleable.AmbientBackdropView_ambientDetectPillarbox,
                            defaults.detectPillarbox
                        ),
                        cropLetterbox = getBoolean(
                            R.styleable.AmbientBackdropView_ambientCropLetterbox,
                            defaults.cropLetterbox
                        ),
                        fadeStart = getFloat(R.styleable.AmbientBackdropView_ambientFadeStart, defaults.fadeStart),
                        fadeCurve = getFloat(R.styleable.AmbientBackdropView_ambientFadeCurve, defaults.fadeCurve),
                        directionTop = getBoolean(
                            R.styleable.AmbientBackdropView_ambientDirectionTop,
                            defaults.directionTop
                        ),
                        directionBottom = getBoolean(
                            R.styleable.AmbientBackdropView_ambientDirectionBottom,
                            defaults.directionBottom
                        ),
                        directionLeft = getBoolean(
                            R.styleable.AmbientBackdropView_ambientDirectionLeft,
                            defaults.directionLeft
                        ),
                        directionRight = getBoolean(
                            R.styleable.AmbientBackdropView_ambientDirectionRight,
                            defaults.directionRight
                        ),
                        maxFps = getInt(R.styleable.AmbientBackdropView_ambientMaxFps, defaults.maxFps),
                        directionalBlur = getBoolean(
                            R.styleable.AmbientBackdropView_ambientDirectionalBlur,
                            defaults.directionalBlur
                        )
                    )
                )
            }
        }
        temporalSmoother.flickerReductionPercent = config.flickerReduction
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            initShader()
        }
        updateBlurEffect()
        updateFallbackColorMatrix()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun initShader() {
        try {
            val shader = AmbientShader()
            ambientShader = shader
            shader.updateSpreadLimit(spreadLimit)
            shader.updateEdgeSize(edgeSize)
            shader.updateBrightness(brightness)
            shader.updateVibrance(vibrance)
            shader.updateContrast(contrast)
            shader.updateDirections(directionTop, directionRight, directionBottom, directionLeft)
            shader.updateFadeParams(fadeStart, fadeCurve)
            shader.updateOledMode(isOledMode)
            shader.updateFullCrop(isEffectiveFullCropEnabled())
            shader.updateDirectionalBlur(directionalBlurStrength())
            shader.updateVideoRect(videoNormLeft, videoNormTop, videoNormRight, videoNormBottom)
            shaderPaint.shader = shader.shader
        } catch (_: Throwable) {
            // WORKAROUND: Fall back to scaled bitmap path if GPU driver fails AGSL compilation
            ambientShader = null
        }
    }

    /**
     * Forces the legacy CPU fallback path (API 24-32) so instrumentation tests on API 33+
     * devices can verify fallback projection, ColorMatrix brightness, and OLED suppression.
     */
    @VisibleForTesting
    internal fun disableShaderForTesting() {
        ambientShader = null
        shaderPaint.shader = null
        updateBlurEffect()
        updateGlowBounds()
        updateFallbackColorMatrix()
        refreshFallbackBuffer()
        postInvalidateOnAnimation()
    }

    private fun isEffectiveFullCropEnabled(): Boolean {
        if (!isLetterboxCropEnabled || !isAmbientEnabled) return false
        if (!isLetterboxDetectionEnabled && !isPillarboxDetectionEnabled) return false
        if (captureController.isAttachedToSurfaceView && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return true
    }

    private fun directionalBlurStrength(): Float {
        if (!isDirectionalBlurEnabled) return 0f
        val safeBlur = if (blur.isFinite()) blur.coerceAtLeast(0f) else 0f
        return (safeBlur / 30f).coerceIn(0f, 2f)
    }

    private var blurRenderNode: RenderNode? = null
    private var appliedBlurRadius = 0f
    private var appliedBlurScale = 1f
    private var blurNodeWidth = 0
    private var blurNodeHeight = 0

    private fun updateBlurEffect() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (!isAmbientEnabled || !hasValidFrame) {
            if (appliedBlurRadius != 0f) {
                appliedBlurRadius = 0f
                appliedBlurScale = 1f
                blurRenderNode?.setRenderEffect(null)
                blurRenderNode?.discardDisplayList()
            }
            return
        }
        val playerHeight = if (hasVideoPosition) lastPixelBottom - lastPixelTop else height.toFloat()
        // Kroos: blurPx = blur2 * (projectorHeight / 512) * 1.275 ≈ 0.0025 * blur2 * height (CSS blur = sigma).
        // RenderEffect takes a radius and converts it with sigma = 0.57735 * radius + 0.5, so invert that.
        val safeBlur = if (blur.isFinite()) blur.coerceAtLeast(0f) else 0f
        val effectiveBlur = if (isDirectionalBlurEnabled) {
            // Directional ray blur runs in AGSL / CPU fallback; keep only ~25% transverse smoothing to hide streaks
            safeBlur * 0.25f
        } else {
            safeBlur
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

    /**
     * Updates the video's layout position on screen to align spatial light projection.
     */
    public fun updateVideoPosition(pixelLeft: Float, pixelTop: Float, pixelRight: Float, pixelBottom: Float) {
        if (hasVideoPosition &&
            pixelLeft == lastPixelLeft &&
            pixelTop == lastPixelTop &&
            pixelRight == lastPixelRight &&
            pixelBottom == lastPixelBottom &&
            width == lastPositionBackdropWidth &&
            height == lastPositionBackdropHeight
        ) {
            return
        }
        hasVideoPosition = true
        lastPixelLeft = pixelLeft
        lastPixelTop = pixelTop
        lastPixelRight = pixelRight
        lastPixelBottom = pixelBottom

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        lastPositionBackdropWidth = width
        lastPositionBackdropHeight = height

        videoNormLeft = pixelLeft / w
        videoNormTop = pixelTop / h
        videoNormRight = pixelRight / w
        videoNormBottom = pixelBottom / h

        ambientShader?.updateVideoRect(videoNormLeft, videoNormTop, videoNormRight, videoNormBottom)
        updateBlurEffect()
        updateGlowBounds()
        postInvalidateOnAnimation()
    }

    /**
     * Connects an [InterceptingTextureView] directly to this backdrop for classic Android Views / XML layouts.
     *
     * Automatically extracts downsampled frames with zero continuous allocations and keeps spatial
     * light coordinates synchronized across layout changes. Listeners and buffers are automatically
     * released when this view is detached from the window; call [detachTextureView] explicitly when
     * tearing down a screen or reassigning the [textureView] to another backdrop.
     */
    @JvmOverloads
    public fun attachTextureView(
        textureView: InterceptingTextureView,
        downsampleWidth: Int = 128,
        downsampleHeight: Int = 72
    ) {
        captureController.attachTextureView(textureView, downsampleWidth, downsampleHeight)
    }

    /**
     * Detaches the previously connected [InterceptingTextureView] and releases listeners and buffers.
     *
     * When [textureView] is provided, detachment only occurs if that exact view is still attached,
     * preventing a disposing screen/composable from detaching a newly attached player view.
     */
    @JvmOverloads
    public fun detachTextureView(textureView: InterceptingTextureView? = null) {
        captureController.detachTextureView(textureView)
    }

    /**
     * Connects a [SurfaceView] to this backdrop using asynchronous [android.view.PixelCopy] capture on a background
     * [android.os.HandlerThread].
     *
     * Compared to [attachTextureView], [SurfaceView] renders through a hardware overlay (lower battery
     * usage and no synchronous GPU readback on the UI thread), at the cost of a ~1-frame latency/lag
     * during rapid scrolling or animations. DRM-protected content (`FLAG_SECURE` / Widevine L1) is
     * still blocked by the OS and will silently skip frames.
     *
     * Capture rate is governed by [maxFps] (falling back to 30 fps when `maxFps <= 0`).
     */
    @JvmOverloads
    public fun attachSurfaceView(
        surfaceView: SurfaceView,
        downsampleWidth: Int = 128,
        downsampleHeight: Int = 72
    ) {
        captureController.attachSurfaceView(surfaceView, downsampleWidth, downsampleHeight)
    }

    /**
     * Detaches the previously connected [SurfaceView], stops [android.view.PixelCopy] polling, and releases its
     * background [android.os.HandlerThread] and buffers.
     *
     * When [surfaceView] is provided, detachment only occurs if that exact view is still attached,
     * preventing a disposing screen/composable from detaching a newly attached player view.
     */
    @JvmOverloads
    public fun detachSurfaceView(surfaceView: SurfaceView? = null) {
        captureController.detachSurfaceView(surfaceView)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        captureController.onAttachedToWindow()
    }

    override fun onDetachedFromWindow() {
        captureController.onDetachedFromWindow()
        temporalSmoother.releaseBuffers()
        fallbackRenderer.releaseBuffers()
        rawFramePixels = IntArray(0)
        hasValidFrame = false
        updateBlurEffect()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            blurRenderNode?.discardDisplayList()
        }
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (::captureController.isInitialized) {
            captureController.onVisibilityChanged(visibility == VISIBLE && isShown && windowVisibility == VISIBLE)
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (::captureController.isInitialized) {
            captureController.onWindowVisibilityChanged(visibility)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            updateBlurEffect()
            if (hasVideoPosition) {
                updateVideoPosition(lastPixelLeft, lastPixelTop, lastPixelRight, lastPixelBottom)
            } else {
                updateGlowBounds()
            }
        }
    }

    private fun updateGlowBounds() {
        val safeSpread = if (spreadLimit.isFinite()) spreadLimit else 0f
        if (safeSpread <= 0f) {
            glowBoundsRect.setEmpty()
            return
        }
        if (!hasVideoPosition || width <= 0 || height <= 0) {
            glowBoundsRect.set(0f, 0f, width.toFloat(), height.toFloat())
            refreshFallbackBuffer()
            return
        }

        // Same physical reach on every side as the AGSL falloff (spreadLimit * 2.2 * major half-dimension)
        val vWidth = (lastPixelRight - lastPixelLeft).coerceAtLeast(1f)
        val vHeight = (lastPixelBottom - lastPixelTop).coerceAtLeast(1f)
        val reach = maxOf(vWidth, vHeight) * 1.1f * safeSpread

        val viewW = width.toFloat()
        val viewH = height.toFloat()
        val left = (if (directionLeft) lastPixelLeft - reach else lastPixelLeft).coerceIn(0f, viewW)
        val top = (if (directionTop) lastPixelTop - reach else lastPixelTop).coerceIn(0f, viewH)
        val right = (if (directionRight) lastPixelRight + reach else lastPixelRight).coerceIn(0f, viewW)
        val bottom = (if (directionBottom) lastPixelBottom + reach else lastPixelBottom).coerceIn(0f, viewH)

        if (right > left && bottom > top) {
            glowBoundsRect.set(left, top, right, bottom)
        } else {
            glowBoundsRect.setEmpty()
        }
        refreshFallbackBuffer()
    }

    /** Marks the fallback buffer dirty so it is re-projected once before the next draw (e.g. while paused). */
    private fun refreshFallbackBuffer() {
        if (ambientShader == null && hasValidFrame) {
            fallbackRenderer.markBufferDirty()
        }
    }

    private fun updateFallbackColorMatrix() {
        fallbackRenderer.markColorMatrixDirty()
    }

    private fun processFallbackFrame(crop: CropBounds) {
        fallbackRenderer.updateCrop(crop, markDirty = true)
    }

    /**
     * Ingests a downsampled video frame (e.g., 128x72) and executes the ambient pipeline.
     *
     * Must be called on the main (UI) thread.
     */
    @MainThread
    public fun processFrame(rawFrame: Bitmap) {
        if (!isAmbientEnabled || rawFrame.isRecycled) return
        val w = rawFrame.width
        val h = rawFrame.height
        if (w <= 0 || h <= 0) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && rawFrame.config == Bitmap.Config.HARDWARE) return

        // Single getPixels() read shared across letterbox detection, temporal smoothing, average color, and fallback
        val pixelCount = w * h
        if (rawFramePixels.size != pixelCount) rawFramePixels = IntArray(pixelCount)
        rawFrame.getPixels(rawFramePixels, 0, w, 0, 0, w, h)
        processFramePixels(rawFramePixels, w, h)
    }

    @MainThread
    internal fun processFramePixels(pixels: IntArray, w: Int, h: Int) {
        if (!isAmbientEnabled || w <= 0 || h <= 0 || pixels.size < w * h) return

        val nowMs = SystemClock.uptimeMillis()
        val anyBarDetection = isLetterboxDetectionEnabled || isPillarboxDetectionEnabled
        val crop = if (anyBarDetection) {
            letterboxDetector.detectPixels(
                pixels, w, h, nowMs,
                detectHorizontal = isLetterboxDetectionEnabled,
                detectVertical = isPillarboxDetectionEnabled
            )
        } else {
            CropBounds()
        }
        val targetCrop = if (anyBarDetection) {
            letterboxDetector.targetCropBounds
        } else {
            CropBounds()
        }
        captureController.updateTargetCropAndClip(targetCrop)
        val activeCrop = if (isEffectiveFullCropEnabled()) targetCrop else crop
        val hadValidFrame = hasValidFrame
        val shader = ambientShader
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val smoothed = temporalSmoother.smoothPixels(pixels, w, h, nowMs)
            shader.updateCrop(activeCrop)
            shader.updateTexture(smoothed)
            hasValidFrame = true
        } else {
            temporalSmoother.smoothPixelsOnly(pixels, w, h, nowMs)
            processFallbackFrame(activeCrop)
            hasValidFrame = true
        }
        if (!hadValidFrame) {
            updateBlurEffect()
        }
        framesProcessed++

        // Extract average ambient color for UI elevation shadow tints
        val colorSourcePixels = if (shader != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            flickerReduction <= 0
        ) {
            pixels
        } else {
            temporalSmoother.lastSmoothedPixels
        }
        computeAverageColor(colorSourcePixels, w, h, activeCrop, nowMs)

        postInvalidateOnAnimation()
    }

    private fun computeAverageColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        crop: CropBounds,
        frameTimeMs: Long
    ) {
        val listener = onDominantColorListener ?: return
        val newColor = dominantColorTracker.update(pixels, width, height, crop, frameTimeMs = frameTimeMs)
        if (newColor != null) {
            listener.invoke(newColor)
        }
    }

    /**
     * Resets smoothing and detector history (e.g. on seek or video change).
     *
     * Must be called on the main (UI) thread.
     */
    @MainThread
    public fun reset() {
        letterboxDetector.reset()
        temporalSmoother.reset()
        val zeroCrop = CropBounds()
        ambientShader?.updateCrop(zeroCrop)
        fallbackRenderer.reset()
        dominantColorTracker.reset()
        hasValidFrame = false
        updateBlurEffect()
        captureController.reset()
        postInvalidateOnAnimation()
    }

    /**
     * Captures all current ambient lighting parameters as an immutable [AmbientConfig] snapshot.
     */
    public fun toConfig(): AmbientConfig = config

    private fun normalizeConfig(raw: AmbientConfig): AmbientConfig = raw.normalized()

    /**
     * Applies all parameters from [config] in a single batch with one invalidation pass.
     */
    @MainThread
    public fun applyConfig(config: AmbientConfig) {
        val normalized = normalizeConfig(config)
        if (normalized == this.config) return
        val prev = this.config
        this.config = normalized
        syncConfig(prev = prev, next = normalized, forceAll = false)
    }

    private fun syncConfig(prev: AmbientConfig, next: AmbientConfig, forceAll: Boolean) {
        if (forceAll || prev.flickerReduction != next.flickerReduction) {
            temporalSmoother.flickerReductionPercent = next.flickerReduction
        }

        val enabledChanged = prev.isEnabled != next.isEnabled
        val spreadChanged = prev.spreadLimit != next.spreadLimit
        val edgeChanged = prev.edgeSize != next.edgeSize
        val brightnessChanged = prev.brightness != next.brightness
        val vibranceChanged = prev.vibrance != next.vibrance
        val contrastChanged = prev.contrast != next.contrast
        val oledChanged = prev.isOledMode != next.isOledMode
        val dirsChanged = prev.directionTop != next.directionTop ||
            prev.directionBottom != next.directionBottom ||
            prev.directionLeft != next.directionLeft ||
            prev.directionRight != next.directionRight
        val fadeChanged = prev.fadeStart != next.fadeStart || prev.fadeCurve != next.fadeCurve
        val blurChanged = prev.blur != next.blur
        val dirBlurChanged = prev.directionalBlur != next.directionalBlur

        val shader = ambientShader
        if (shader != null) {
            if (forceAll || spreadChanged) shader.updateSpreadLimit(next.spreadLimit)
            if (forceAll || edgeChanged) shader.updateEdgeSize(next.edgeSize)
            if (forceAll || brightnessChanged) shader.updateBrightness(next.brightness)
            if (forceAll || vibranceChanged) shader.updateVibrance(next.vibrance)
            if (forceAll || contrastChanged) shader.updateContrast(next.contrast)
            if (forceAll || oledChanged) shader.updateOledMode(next.isOledMode)
            if (forceAll || dirsChanged) {
                shader.updateDirections(next.directionTop, next.directionRight, next.directionBottom, next.directionLeft)
            }
            if (forceAll || fadeChanged) shader.updateFadeParams(next.fadeStart, next.fadeCurve)
            if (forceAll || blurChanged || dirBlurChanged) {
                shader.updateDirectionalBlur(directionalBlurStrength())
            }
        }

        val barsDisabledHoriz = !next.detectLetterbox && (forceAll || prev.detectLetterbox)
        val barsDisabledVert = !next.detectPillarbox && (forceAll || prev.detectPillarbox)
        val barsEnabledNow = (next.detectLetterbox && (forceAll || !prev.detectLetterbox)) ||
            (next.detectPillarbox && (forceAll || !prev.detectPillarbox))
        if (barsDisabledHoriz) letterboxDetector.resetHorizontal()
        if (barsDisabledVert) letterboxDetector.resetVertical()
        if (barsEnabledNow) letterboxDetector.invalidateThrottle()

        val barOrEnableChanged = enabledChanged ||
            prev.detectLetterbox != next.detectLetterbox ||
            prev.detectPillarbox != next.detectPillarbox ||
            prev.cropLetterbox != next.cropLetterbox
        if (forceAll || barOrEnableChanged) {
            val effectiveFullCrop = isEffectiveFullCropEnabled()
            val targetCrop = letterboxDetector.targetCropBounds
            val activeCrop = if (effectiveFullCrop) targetCrop else letterboxDetector.currentCropBounds
            shader?.updateFullCrop(effectiveFullCrop)
            shader?.updateCrop(activeCrop)
            fallbackRenderer.updateCrop(activeCrop)
            captureController.syncPreDrawListener()
            captureController.updateTargetCropAndClip(targetCrop)
            if (next.isEnabled && (forceAll || enabledChanged || barsEnabledNow)) {
                captureController.captureAttachedFrame()
                captureController.startSurfaceCopyLoop(immediate = true)
            } else if (!next.isEnabled) {
                captureController.stopSurfaceCopyLoop()
                captureController.clearVideoClipBounds()
            }
        }

        if (forceAll || blurChanged || dirBlurChanged || enabledChanged) {
            updateBlurEffect()
        }
        if (forceAll || spreadChanged || dirsChanged) {
            updateGlowBounds()
        }
        val colorChanged = brightnessChanged || vibranceChanged || contrastChanged
        if (forceAll || colorChanged) {
            updateFallbackColorMatrix()
        }
        if (prev.maxFps != next.maxFps) {
            captureController.onMaxFpsChanged()
        }

        val blurNeedsFallbackRefresh = dirBlurChanged ||
            (blurChanged && (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || next.directionalBlur))
        val needsFallbackRefresh = forceAll ||
            edgeChanged ||
            fadeChanged ||
            oledChanged ||
            blurNeedsFallbackRefresh ||
            barOrEnableChanged
        if (needsFallbackRefresh) {
            refreshFallbackBuffer()
        }

        val visualChanged = forceAll ||
            barOrEnableChanged ||
            blurChanged ||
            dirBlurChanged ||
            spreadChanged ||
            edgeChanged ||
            fadeChanged ||
            oledChanged ||
            colorChanged ||
            dirsChanged
        if (visualChanged) {
            postInvalidateOnAnimation()
        }
    }

    override fun onSaveInstanceState(): Parcelable? {
        val superState = super.onSaveInstanceState() ?: return null
        return SavedState(superState, config)
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        if (state !is SavedState) {
            super.onRestoreInstanceState(state)
            return
        }
        super.onRestoreInstanceState(state.superState)
        val prev = this.config
        val normalized = normalizeConfig(state.config)
        this.config = normalized
        syncConfig(prev = prev, next = normalized, forceAll = true)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isAmbientEnabled || !hasValidFrame) return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            canvas.isHardwareAccelerated &&
            appliedBlurRadius > 0f
        ) {
            val node = blurRenderNode
            if (node != null) {
                val scale = appliedBlurScale
                val nodeW = ceil(w * scale).toInt().coerceAtLeast(1)
                val nodeH = ceil(h * scale).toInt().coerceAtLeast(1)
                if (nodeW != blurNodeWidth || nodeH != blurNodeHeight) {
                    blurNodeWidth = nodeW
                    blurNodeHeight = nodeH
                    node.setPosition(0, 0, nodeW, nodeH)
                }
                val scaleX = nodeW.toFloat() / w
                val scaleY = nodeH.toFloat() / h
                val recordingCanvas = node.beginRecording(nodeW, nodeH)
                try {
                    drawAmbientContent(recordingCanvas, nodeW, nodeH, scaleX, scaleY)
                } finally {
                    node.endRecording()
                }
                val saveCount = canvas.save()
                canvas.scale(w.toFloat() / nodeW, h.toFloat() / nodeH)
                canvas.drawRenderNode(node)
                canvas.restoreToCount(saveCount)
                return
            }
        }

        drawAmbientContent(canvas, w, h, scaleX = 1f, scaleY = 1f)
    }

    private fun drawAmbientContent(
        canvas: Canvas,
        targetWidth: Int,
        targetHeight: Int,
        scaleX: Float,
        scaleY: Float
    ) {
        val shader = ambientShader
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!spreadLimit.isFinite() || spreadLimit <= 0f) return
            shader.updateResolution(targetWidth.toFloat(), targetHeight.toFloat())
            if (hasVideoPosition) {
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
        } else {
            val needsScale = scaleX != 1f || scaleY != 1f
            val saveCount = if (needsScale) {
                canvas.save().also { canvas.scale(scaleX, scaleY) }
            } else {
                0
            }
            try {
                fallbackRenderer.draw(
                    canvas = canvas,
                    glowBounds = glowBoundsRect,
                    hasVideoPosition = hasVideoPosition,
                    playerLeft = lastPixelLeft,
                    playerTop = lastPixelTop,
                    playerRight = lastPixelRight,
                    playerBottom = lastPixelBottom,
                    framePixels = temporalSmoother.lastSmoothedPixels,
                    frameWidth = temporalSmoother.lastWidth,
                    frameHeight = temporalSmoother.lastHeight,
                    config = config,
                    directionalBlurStrength = directionalBlurStrength(),
                    isFullCropEnabled = isEffectiveFullCropEnabled()
                )
            } finally {
                if (needsScale) {
                    canvas.restoreToCount(saveCount)
                }
            }
        }
    }

    private class SavedState : BaseSavedState {
        val config: AmbientConfig

        constructor(superState: Parcelable, config: AmbientConfig) : super(superState) {
            this.config = config
        }

        private constructor(parcel: Parcel) : super(parcel) {
            config = AmbientConfig.CREATOR.createFromParcel(parcel)
        }

        override fun writeToParcel(out: Parcel, flags: Int) {
            super.writeToParcel(out, flags)
            config.writeToParcel(out, flags)
        }

        companion object {
            @JvmField
            val CREATOR: Parcelable.Creator<SavedState> = object : Parcelable.Creator<SavedState> {
                override fun createFromParcel(source: Parcel): SavedState = SavedState(source)
                override fun newArray(size: Int): Array<SavedState?> = arrayOfNulls(size)
            }
        }
    }

    private companion object {
        const val MAX_BLUR_RADIUS = 200f
        const val BLUR_QUARTER_SCALE_THRESHOLD = 8f
    }
}
