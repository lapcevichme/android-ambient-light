package com.lapcevichme.ambientlight.ambient

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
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

/**
 * Custom View rendering the dynamic ambient lighting glow.
 *
 * Designed to sit as the root backdrop across the entire viewing page/screen (like watch_while_layout).
 * Projects ambient light outwards from the video coordinates into the surrounding UI and screen edges.
 */
class AmbientBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val letterboxDetector = LetterboxDetector()
    private val temporalSmoother = TemporalSmoother()
    private val dominantColorTracker = DominantColorTracker()
    private val fallbackRenderer = FallbackAmbientRenderer()
    private val fallbackRenderParams = FallbackAmbientRenderer.RenderParams()
    private lateinit var captureController: VideoCaptureController
    private var ambientShader: AmbientShaderDelegate? = null
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    // Shared bounding rect of the projected glow (used by both AGSL drawRect and legacy fallback)
    private val glowBoundsRect = RectF()
    private var rawFramePixels = IntArray(0)

    private var hasValidFrame = false
    var framesProcessed: Long = 0
        private set

    var isAmbientEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            captureController.syncPreDrawListener()
            ambientShader?.updateFullCrop(isEffectiveFullCropEnabled())
            if (value) {
                captureController.applyVideoClipBounds()
                captureController.captureAttachedFrame()
                captureController.startSurfaceCopyLoop(immediate = true)
            } else {
                captureController.stopSurfaceCopyLoop()
                captureController.clearVideoClipBounds()
            }
            updateBlurEffect()
            postInvalidateOnAnimation()
        }

    /**
     * Spread reach distance: 0.15 = tight aura around video, 0.8+ = deep expansion into UI.
     */
    var spreadLimit: Float = 0.40f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateSpreadLimit(value)
            if (suppressUpdates) return
            updateGlowBounds()
            postInvalidateOnAnimation()
        }

    /**
     * Discrete elevation step thickness (Wessel Kroos edge size): 0.05..0.30.
     */
    var edgeSize: Float = 0.12f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateEdgeSize(value)
            if (suppressUpdates) return
            refreshFallbackBuffer()
            postInvalidateOnAnimation()
        }

    var brightness: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateBrightness(value)
            if (suppressUpdates) return
            updateFallbackColorMatrix()
            postInvalidateOnAnimation()
        }

    var vibrance: Float = 0.0f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateVibrance(value)
            if (suppressUpdates) return
            updateFallbackColorMatrix()
            postInvalidateOnAnimation()
        }

    var contrast: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateContrast(value)
            if (suppressUpdates) return
            updateFallbackColorMatrix()
            postInvalidateOnAnimation()
        }

    var directionTop: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            syncDirections()
        }

    var directionBottom: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            syncDirections()
        }

    var directionLeft: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            syncDirections()
        }

    var directionRight: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            syncDirections()
        }

    private fun syncDirections() {
        if (suppressUpdates) return
        ambientShader?.updateDirections(directionTop, directionRight, directionBottom, directionLeft)
        updateGlowBounds()
        postInvalidateOnAnimation()
    }

    var fadeStart: Float = 0.15f
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            ambientShader?.updateFadeParams(fadeStart, fadeCurve)
            refreshFallbackBuffer()
            postInvalidateOnAnimation()
        }

    var fadeCurve: Float = 35f
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            ambientShader?.updateFadeParams(fadeStart, fadeCurve)
            refreshFallbackBuffer()
            postInvalidateOnAnimation()
        }

    var isOledMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateOledMode(value)
            if (suppressUpdates) return
            refreshFallbackBuffer()
            postInvalidateOnAnimation()
        }

    var isLetterboxDetectionEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            val effectiveFullCrop = isEffectiveFullCropEnabled()
            ambientShader?.updateFullCrop(effectiveFullCrop)
            if (!value) {
                letterboxDetector.resetHorizontal()
                val targetCrop = letterboxDetector.targetCropBounds
                val activeCrop = if (effectiveFullCrop) targetCrop else letterboxDetector.currentCropBounds
                ambientShader?.updateCrop(activeCrop)
                fallbackRenderer.updateCrop(activeCrop)
                captureController.updateTargetCropAndClip(targetCrop)
                refreshFallbackBuffer()
            } else {
                letterboxDetector.invalidateThrottle()
                captureController.captureAttachedFrame()
                captureController.startSurfaceCopyLoop(immediate = true)
            }
            postInvalidateOnAnimation()
        }

    /**
     * Enables real-time detection of vertical black sidebars (pillarbox, e.g. 4:3 inside 16:9).
     * Disabled by default: keeps stylized videos with intentional black sides true to the creator's
     * framing and skips the second axis scan on standard 16:9 / 21:9 content.
     */
    var isPillarboxDetectionEnabled: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            val effectiveFullCrop = isEffectiveFullCropEnabled()
            ambientShader?.updateFullCrop(effectiveFullCrop)
            if (!value) {
                letterboxDetector.resetVertical()
                val targetCrop = letterboxDetector.targetCropBounds
                val activeCrop = if (effectiveFullCrop) targetCrop else letterboxDetector.currentCropBounds
                ambientShader?.updateCrop(activeCrop)
                fallbackRenderer.updateCrop(activeCrop)
                captureController.updateTargetCropAndClip(targetCrop)
                refreshFallbackBuffer()
            } else {
                letterboxDetector.invalidateThrottle()
                captureController.captureAttachedFrame()
                captureController.startSurfaceCopyLoop(immediate = true)
            }
            postInvalidateOnAnimation()
        }

    /**
     * When `true` (and [isLetterboxDetectionEnabled] or [isPillarboxDetectionEnabled] is `true`),
     * clips detected black bars on the attached video view via [View.setClipBounds] so ambient glow
     * projects directly over the letterbox/pillarbox area (like youtube-ambilight's "Remove black bars").
     *
     * Disabled by default: requires a transparent background behind the video view, may clip
     * hardcoded subtitles rendered inside black bars, and on [SurfaceView] requires API 29+.
     */
    var isLetterboxCropEnabled: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            val effectiveFullCrop = isEffectiveFullCropEnabled()
            ambientShader?.updateFullCrop(effectiveFullCrop)
            if (effectiveFullCrop) {
                val targetCrop = letterboxDetector.targetCropBounds
                ambientShader?.updateCrop(targetCrop)
                fallbackRenderer.updateCrop(targetCrop)
                captureController.updateTargetCropAndClip(targetCrop)
            } else {
                val activeCrop = letterboxDetector.currentCropBounds
                ambientShader?.updateCrop(activeCrop)
                fallbackRenderer.updateCrop(activeCrop)
                captureController.clearVideoClipBounds()
            }
            refreshFallbackBuffer()
            postInvalidateOnAnimation()
        }

    /**
     * Blur strength as in youtube-ambilight: Gaussian sigma = 0.25% of the player height per unit,
     * so the default 30 equals the extension's default and scales with the player size.
     */
    var blur: Float = 30f
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            ambientShader?.updateDirectionalBlur(directionalBlurStrength())
            updateBlurEffect()
            if (ambientShader == null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || isDirectionalBlurEnabled)) {
                refreshFallbackBuffer()
            }
            postInvalidateOnAnimation()
        }

    /**
     * Enables anisotropic directional ray blur (samples along ray depth in AGSL / CPU fallback with
     * lighter transverse smoothing) so bright rays stay crisp against adjacent black areas.
     */
    var isDirectionalBlurEnabled: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            ambientShader?.updateDirectionalBlur(directionalBlurStrength())
            updateBlurEffect()
            if (ambientShader == null) {
                refreshFallbackBuffer()
            }
            postInvalidateOnAnimation()
        }

    var flickerReduction: Int
        get() = temporalSmoother.flickerReductionPercent
        set(value) {
            temporalSmoother.flickerReductionPercent = value.coerceIn(0, 100)
        }

    /**
     * Maximum capture/update rate in frames per second for attached video views.
     *
     * For [InterceptingTextureView], setting `<= 0` disables throttling and processes every incoming
     * video frame. For [SurfaceView] (which polls frames asynchronously via [PixelCopy]), `<= 0`
     * falls back to 30 fps.
     */
    var maxFps: Int = 30
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            captureController.onMaxFpsChanged()
        }

    var onDominantColorListener: ((Int) -> Unit)? = null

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

    private var suppressUpdates = false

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
            suppressUpdates = true
            try {
                context.withStyledAttributes(attrs, R.styleable.AmbientBackdropView, defStyleAttr, 0) {
                    isAmbientEnabled = getBoolean(R.styleable.AmbientBackdropView_ambientEnabled, isAmbientEnabled)
                    blur = getFloat(R.styleable.AmbientBackdropView_ambientBlur, blur)
                    brightness = getFloat(R.styleable.AmbientBackdropView_ambientBrightness, brightness)
                    vibrance = getFloat(R.styleable.AmbientBackdropView_ambientVibrance, vibrance)
                    contrast = getFloat(R.styleable.AmbientBackdropView_ambientContrast, contrast)
                    spreadLimit = getFloat(R.styleable.AmbientBackdropView_ambientSpreadLimit, spreadLimit)
                    edgeSize = getFloat(R.styleable.AmbientBackdropView_ambientEdgeSize, edgeSize)
                    flickerReduction = getInt(R.styleable.AmbientBackdropView_ambientFlickerReduction, flickerReduction)
                    isOledMode = getBoolean(R.styleable.AmbientBackdropView_ambientOledMode, isOledMode)
                    isLetterboxDetectionEnabled = getBoolean(
                        R.styleable.AmbientBackdropView_ambientDetectLetterbox,
                        isLetterboxDetectionEnabled
                    )
                    isPillarboxDetectionEnabled = getBoolean(
                        R.styleable.AmbientBackdropView_ambientDetectPillarbox,
                        isPillarboxDetectionEnabled
                    )
                    isLetterboxCropEnabled = getBoolean(
                        R.styleable.AmbientBackdropView_ambientCropLetterbox,
                        isLetterboxCropEnabled
                    )
                    fadeStart = getFloat(R.styleable.AmbientBackdropView_ambientFadeStart, fadeStart)
                    fadeCurve = getFloat(R.styleable.AmbientBackdropView_ambientFadeCurve, fadeCurve)
                    directionTop = getBoolean(R.styleable.AmbientBackdropView_ambientDirectionTop, directionTop)
                    directionBottom = getBoolean(R.styleable.AmbientBackdropView_ambientDirectionBottom, directionBottom)
                    directionLeft = getBoolean(R.styleable.AmbientBackdropView_ambientDirectionLeft, directionLeft)
                    directionRight = getBoolean(R.styleable.AmbientBackdropView_ambientDirectionRight, directionRight)
                    maxFps = getInt(R.styleable.AmbientBackdropView_ambientMaxFps, maxFps)
                    isDirectionalBlurEnabled = getBoolean(
                        R.styleable.AmbientBackdropView_ambientDirectionalBlur,
                        isDirectionalBlurEnabled
                    )
                }
            } finally {
                suppressUpdates = false
            }
        }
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

    private var appliedBlurRadius = -1f

    private fun updateBlurEffect() {
        if (suppressUpdates || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (!isAmbientEnabled) {
            if (appliedBlurRadius != 0f) {
                appliedBlurRadius = 0f
                setRenderEffect(null)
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
        val sameEnabledState = (targetRadius > 0f) == (appliedBlurRadius > 0f)
        if (sameEnabledState && kotlin.math.abs(targetRadius - appliedBlurRadius) < 0.5f) return
        appliedBlurRadius = targetRadius
        if (targetRadius > 0f) {
            setRenderEffect(RenderEffect.createBlurEffect(targetRadius, targetRadius, Shader.TileMode.CLAMP))
        } else {
            setRenderEffect(null)
        }
    }

    /**
     * Updates the video's layout position on screen to align spatial light projection.
     */
    fun updateVideoPosition(pixelLeft: Float, pixelTop: Float, pixelRight: Float, pixelBottom: Float) {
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
    fun attachTextureView(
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
    fun detachTextureView(textureView: InterceptingTextureView? = null) {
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
    fun attachSurfaceView(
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
    fun detachSurfaceView(surfaceView: SurfaceView? = null) {
        captureController.detachSurfaceView(surfaceView)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        captureController.onAttachedToWindow()
    }

    override fun onDetachedFromWindow() {
        captureController.onDetachedFromWindow()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (::captureController.isInitialized) {
            captureController.onVisibilityChanged(visibility == VISIBLE && isShown)
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (::captureController.isInitialized) {
            captureController.onVisibilityChanged(visibility == VISIBLE && isShown)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            ambientShader?.updateResolution(w.toFloat(), h.toFloat())
            updateBlurEffect()
            if (hasVideoPosition) {
                updateVideoPosition(lastPixelLeft, lastPixelTop, lastPixelRight, lastPixelBottom)
            } else {
                updateGlowBounds()
            }
        }
    }

    private fun updateGlowBounds() {
        if (suppressUpdates) return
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

        // Same physical reach on every side as the AGSL falloff (spreadLimit * 2.2 * half video width)
        val vWidth = (lastPixelRight - lastPixelLeft).coerceAtLeast(1f)
        val reach = vWidth * 1.1f * safeSpread

        val left = if (directionLeft) lastPixelLeft - reach else lastPixelLeft
        val top = if (directionTop) lastPixelTop - reach else lastPixelTop
        val right = if (directionRight) lastPixelRight + reach else lastPixelRight
        val bottom = if (directionBottom) lastPixelBottom + reach else lastPixelBottom

        glowBoundsRect.set(left, top, right, bottom)
        refreshFallbackBuffer()
    }

    /** Marks the fallback buffer dirty so it is re-projected once before the next draw (e.g. while paused). */
    private fun refreshFallbackBuffer() {
        if (suppressUpdates) return
        if (ambientShader == null && hasValidFrame) {
            fallbackRenderer.markBufferDirty()
        }
    }

    private fun updateFallbackColorMatrix() {
        if (suppressUpdates) return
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
    fun processFrame(rawFrame: Bitmap) {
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
        framesProcessed++

        // Extract average ambient color for UI elevation shadow tints
        computeAverageColor(temporalSmoother.lastSmoothedPixels, w, h, activeCrop)

        postInvalidateOnAnimation()
    }

    private fun computeAverageColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        crop: CropBounds,
        immediate: Boolean = false
    ) {
        val listener = onDominantColorListener ?: return
        val newColor = dominantColorTracker.update(pixels, width, height, crop, immediate)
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
    fun reset() {
        letterboxDetector.reset()
        temporalSmoother.reset()
        val zeroCrop = CropBounds()
        ambientShader?.updateCrop(zeroCrop)
        fallbackRenderer.reset()
        dominantColorTracker.reset()
        hasValidFrame = false
        captureController.reset()
        postInvalidateOnAnimation()
    }

    /**
     * Captures all current ambient lighting parameters as an immutable [AmbientConfig] snapshot.
     */
    fun toConfig(): AmbientConfig = AmbientConfig(
        isEnabled = isAmbientEnabled,
        blur = blur,
        brightness = brightness,
        vibrance = vibrance,
        contrast = contrast,
        spreadLimit = spreadLimit,
        edgeSize = edgeSize,
        flickerReduction = flickerReduction,
        isOledMode = isOledMode,
        detectLetterbox = isLetterboxDetectionEnabled,
        detectPillarbox = isPillarboxDetectionEnabled,
        cropLetterbox = isLetterboxCropEnabled,
        fadeStart = fadeStart,
        fadeCurve = fadeCurve,
        directionTop = directionTop,
        directionBottom = directionBottom,
        directionLeft = directionLeft,
        directionRight = directionRight,
        maxFps = maxFps,
        directionalBlur = isDirectionalBlurEnabled
    )

    private fun matchesConfig(config: AmbientConfig): Boolean =
        isAmbientEnabled == config.isEnabled &&
            blur == config.blur &&
            brightness == config.brightness &&
            vibrance == config.vibrance &&
            contrast == config.contrast &&
            spreadLimit == config.spreadLimit &&
            edgeSize == config.edgeSize &&
            flickerReduction == config.flickerReduction &&
            isOledMode == config.isOledMode &&
            isLetterboxDetectionEnabled == config.detectLetterbox &&
            isPillarboxDetectionEnabled == config.detectPillarbox &&
            isLetterboxCropEnabled == config.cropLetterbox &&
            fadeStart == config.fadeStart &&
            fadeCurve == config.fadeCurve &&
            directionTop == config.directionTop &&
            directionBottom == config.directionBottom &&
            directionLeft == config.directionLeft &&
            directionRight == config.directionRight &&
            maxFps == config.maxFps &&
            isDirectionalBlurEnabled == config.directionalBlur

    /**
     * Applies all parameters from [config] in a single batch with one invalidation pass.
     */
    @MainThread
    fun applyConfig(config: AmbientConfig) {
        if (matchesConfig(config)) return
        val prevEnabled = isAmbientEnabled
        val prevLetterbox = isLetterboxDetectionEnabled
        val prevPillarbox = isPillarboxDetectionEnabled
        val prevCrop = isLetterboxCropEnabled
        val prevBlur = blur
        val prevDirBlur = isDirectionalBlurEnabled
        val prevSpread = spreadLimit
        val prevEdge = edgeSize
        val prevFadeStart = fadeStart
        val prevFadeCurve = fadeCurve
        val prevOled = isOledMode
        val prevBrightness = brightness
        val prevVibrance = vibrance
        val prevContrast = contrast
        val prevMaxFps = maxFps
        val dirsChanged = directionTop != config.directionTop ||
            directionBottom != config.directionBottom ||
            directionLeft != config.directionLeft ||
            directionRight != config.directionRight

        writeConfigFields(config)

        val barsDisabledHoriz = !isLetterboxDetectionEnabled && prevLetterbox
        val barsDisabledVert = !isPillarboxDetectionEnabled && prevPillarbox
        val barsEnabledNow = (isLetterboxDetectionEnabled && !prevLetterbox) ||
            (isPillarboxDetectionEnabled && !prevPillarbox)
        if (barsDisabledHoriz) letterboxDetector.resetHorizontal()
        if (barsDisabledVert) letterboxDetector.resetVertical()
        if (barsEnabledNow) letterboxDetector.invalidateThrottle()

        val barOrEnableChanged = prevEnabled != isAmbientEnabled ||
            prevLetterbox != isLetterboxDetectionEnabled ||
            prevPillarbox != isPillarboxDetectionEnabled ||
            prevCrop != isLetterboxCropEnabled
        if (barOrEnableChanged) {
            val effectiveFullCrop = isEffectiveFullCropEnabled()
            val targetCrop = letterboxDetector.targetCropBounds
            val activeCrop = if (effectiveFullCrop) targetCrop else letterboxDetector.currentCropBounds
            ambientShader?.updateFullCrop(effectiveFullCrop)
            ambientShader?.updateCrop(activeCrop)
            fallbackRenderer.updateCrop(activeCrop)
            captureController.syncPreDrawListener()
            captureController.updateTargetCropAndClip(targetCrop)
            if (isAmbientEnabled && (!prevEnabled || barsEnabledNow)) {
                captureController.captureAttachedFrame()
                captureController.startSurfaceCopyLoop(immediate = true)
            } else if (!isAmbientEnabled) {
                captureController.stopSurfaceCopyLoop()
                captureController.clearVideoClipBounds()
            }
        }

        val blurChanged = prevBlur != blur || prevDirBlur != isDirectionalBlurEnabled
        if (blurChanged) {
            ambientShader?.updateDirectionalBlur(directionalBlurStrength())
        }
        if (blurChanged || prevEnabled != isAmbientEnabled) {
            updateBlurEffect()
        }
        if (dirsChanged) {
            ambientShader?.updateDirections(directionTop, directionRight, directionBottom, directionLeft)
        }
        if (prevFadeStart != fadeStart || prevFadeCurve != fadeCurve) {
            ambientShader?.updateFadeParams(fadeStart, fadeCurve)
        }
        if (prevSpread != spreadLimit || dirsChanged) {
            updateGlowBounds()
        }
        if (prevBrightness != brightness || prevVibrance != vibrance || prevContrast != contrast) {
            updateFallbackColorMatrix()
        }
        if (prevMaxFps != maxFps) {
            captureController.onMaxFpsChanged()
        }
        val needsFallbackRefresh = prevEdge != edgeSize ||
            prevFadeStart != fadeStart ||
            prevFadeCurve != fadeCurve ||
            prevOled != isOledMode ||
            blurChanged ||
            barOrEnableChanged
        if (needsFallbackRefresh) {
            refreshFallbackBuffer()
        }
        postInvalidateOnAnimation()
    }

    private fun writeConfigFields(config: AmbientConfig) {
        suppressUpdates = true
        try {
            isAmbientEnabled = config.isEnabled
            blur = config.blur
            brightness = config.brightness
            vibrance = config.vibrance
            contrast = config.contrast
            spreadLimit = config.spreadLimit
            edgeSize = config.edgeSize
            flickerReduction = config.flickerReduction
            isOledMode = config.isOledMode
            isLetterboxDetectionEnabled = config.detectLetterbox
            isPillarboxDetectionEnabled = config.detectPillarbox
            isLetterboxCropEnabled = config.cropLetterbox
            fadeStart = config.fadeStart
            fadeCurve = config.fadeCurve
            directionTop = config.directionTop
            directionBottom = config.directionBottom
            directionLeft = config.directionLeft
            directionRight = config.directionRight
            maxFps = config.maxFps
            isDirectionalBlurEnabled = config.directionalBlur
        } finally {
            suppressUpdates = false
        }
    }

    override fun onSaveInstanceState(): Parcelable? {
        val superState = super.onSaveInstanceState() ?: return null
        return SavedState(superState, toConfig())
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        if (state !is SavedState) {
            super.onRestoreInstanceState(state)
            return
        }
        super.onRestoreInstanceState(state.superState)
        writeConfigFields(state.config)
        if (!isLetterboxDetectionEnabled) {
            letterboxDetector.resetHorizontal()
        }
        if (!isPillarboxDetectionEnabled) {
            letterboxDetector.resetVertical()
        }
        if (isLetterboxDetectionEnabled || isPillarboxDetectionEnabled) {
            letterboxDetector.invalidateThrottle()
        }
        val effectiveFullCrop = isEffectiveFullCropEnabled()
        val restoredTarget = letterboxDetector.targetCropBounds
        val restoredActive = if (effectiveFullCrop) restoredTarget else letterboxDetector.currentCropBounds
        ambientShader?.updateFullCrop(effectiveFullCrop)
        ambientShader?.updateCrop(restoredActive)
        fallbackRenderer.updateCrop(restoredActive)
        ambientShader?.updateDirections(directionTop, directionRight, directionBottom, directionLeft)
        ambientShader?.updateFadeParams(fadeStart, fadeCurve)
        ambientShader?.updateDirectionalBlur(directionalBlurStrength())
        captureController.syncPreDrawListener()
        captureController.updateTargetCropAndClip(restoredTarget)
        if (isAmbientEnabled) {
            captureController.captureAttachedFrame()
            captureController.startSurfaceCopyLoop(immediate = true)
        } else {
            captureController.stopSurfaceCopyLoop()
        }
        updateBlurEffect()
        updateFallbackColorMatrix()
        updateGlowBounds()
        if (ambientShader == null) {
            refreshFallbackBuffer()
        }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isAmbientEnabled || !hasValidFrame) return

        val shader = ambientShader
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!spreadLimit.isFinite() || spreadLimit <= 0f) return
            if (hasVideoPosition) {
                val left = (glowBoundsRect.left - 2f).coerceIn(0f, width.toFloat())
                val top = (glowBoundsRect.top - 2f).coerceIn(0f, height.toFloat())
                val right = (glowBoundsRect.right + 2f).coerceIn(0f, width.toFloat())
                val bottom = (glowBoundsRect.bottom + 2f).coerceIn(0f, height.toFloat())
                if (right > left && bottom > top) {
                    canvas.drawRect(left, top, right, bottom, shaderPaint)
                }
            } else {
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shaderPaint)
            }
        } else {
            fallbackRenderParams.spreadLimit = spreadLimit
            fallbackRenderParams.edgeSize = edgeSize
            fallbackRenderParams.fadeStart = fadeStart
            fallbackRenderParams.fadeCurve = fadeCurve
            fallbackRenderParams.blur = blur
            fallbackRenderParams.directionalBlurStrength = directionalBlurStrength()
            fallbackRenderParams.isDirectionalBlurEnabled = isDirectionalBlurEnabled
            fallbackRenderParams.isFullCropEnabled = isEffectiveFullCropEnabled()
            fallbackRenderParams.isOledMode = isOledMode
            fallbackRenderParams.directionTop = directionTop
            fallbackRenderParams.directionRight = directionRight
            fallbackRenderParams.directionBottom = directionBottom
            fallbackRenderParams.directionLeft = directionLeft
            fallbackRenderParams.contrast = contrast
            fallbackRenderParams.vibrance = vibrance
            fallbackRenderParams.brightness = brightness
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
                params = fallbackRenderParams
            )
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
        const val MAX_BLUR_RADIUS = 500f
    }
}
