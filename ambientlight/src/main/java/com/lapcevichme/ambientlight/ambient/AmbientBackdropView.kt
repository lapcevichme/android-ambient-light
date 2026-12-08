package com.lapcevichme.ambientlight.ambient

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Parcel
import android.os.Parcelable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.View.OnLayoutChangeListener
import android.view.ViewTreeObserver
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.content.withStyledAttributes
import androidx.core.graphics.createBitmap
import com.lapcevichme.ambientlight.R
import com.lapcevichme.ambientlight.player.InterceptingTextureView
import java.lang.ref.WeakReference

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
    private var ambientShader: AmbientShaderDelegate? = null
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    // Shared bounding rect of the projected glow (used by both AGSL drawRect and legacy fallback)
    private val glowBoundsRect = RectF()

    // Fallback drawing structures for legacy Android (API 24-32), allocated lazily only when needed
    private val fallbackBufferWidth = 32
    private val fallbackBufferHeight = 32
    // Ping-pong pair of Bitmaps so RenderThread can safely draw the previous buffer while UI writes the next
    private val fallbackBuffers = arrayOfNulls<Bitmap>(2)
    private var fallbackBufferIndex = 0
    private var fallbackDisplayBuffer: Bitmap? = null
    private var fallbackBufferDirty = false
    private var fallbackColorMatrixDirty = false
    private val fallbackPixels by lazy { IntArray(fallbackBufferWidth * fallbackBufferHeight) }
    private val fallbackBlurTemp by lazy { IntArray(fallbackBufferWidth * fallbackBufferHeight) }
    private var rawFramePixels = IntArray(0)
    private var fallbackLastCrop = CropBounds()

    private val fallbackPlayer = RectF()
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fallbackColorMatrix = ColorMatrix()
    private val tempColorMatrix = ColorMatrix()

    private var hasValidFrame = false
    var framesProcessed: Long = 0
        private set

    var isAmbientEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (suppressUpdates) return
            syncPreDrawListener()
            ambientShader?.updateFullCrop(isEffectiveFullCropEnabled())
            if (value) {
                applyVideoClipBounds(lastAppliedTargetCrop)
                captureAttachedFrame()
                startSurfaceCopyLoop(immediate = true)
            } else {
                stopSurfaceCopyLoop()
                clearVideoClipBounds()
            }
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
            refreshFallbackBuffer()
            postInvalidateOnAnimation()
        }

    var brightness: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateBrightness(value)
            updateFallbackColorMatrix()
            postInvalidateOnAnimation()
        }

    var vibrance: Float = 0.0f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateVibrance(value)
            updateFallbackColorMatrix()
            postInvalidateOnAnimation()
        }

    var contrast: Float = 1.0f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateContrast(value)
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
        ambientShader?.updateDirections(directionTop, directionRight, directionBottom, directionLeft)
        updateGlowBounds()
        postInvalidateOnAnimation()
    }

    var fadeStart: Float = 0.15f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateFadeParams(fadeStart, fadeCurve)
            refreshFallbackBuffer()
            postInvalidateOnAnimation()
        }

    var fadeCurve: Float = 35f
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateFadeParams(fadeStart, fadeCurve)
            refreshFallbackBuffer()
            postInvalidateOnAnimation()
        }

    var isOledMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            ambientShader?.updateOledMode(value)
            if (value && ambientShader == null && temporalSmoother.lastWidth > 0 && temporalSmoother.lastHeight > 0) {
                computeAverageColor(
                    temporalSmoother.lastSmoothedPixels,
                    temporalSmoother.lastWidth,
                    temporalSmoother.lastHeight,
                    fallbackLastCrop,
                    immediate = true
                )
            }
            updateFallbackAlpha()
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
                lastAppliedTargetCrop = targetCrop
                ambientShader?.updateCrop(activeCrop)
                fallbackLastCrop = activeCrop
                applyVideoClipBounds(targetCrop)
                refreshFallbackBuffer()
            } else {
                letterboxDetector.invalidateThrottle()
                captureAttachedFrame()
                startSurfaceCopyLoop(immediate = true)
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
                lastAppliedTargetCrop = targetCrop
                ambientShader?.updateCrop(activeCrop)
                fallbackLastCrop = activeCrop
                applyVideoClipBounds(targetCrop)
                refreshFallbackBuffer()
            } else {
                letterboxDetector.invalidateThrottle()
                captureAttachedFrame()
                startSurfaceCopyLoop(immediate = true)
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
                ambientShader?.updateCrop(lastAppliedTargetCrop)
                fallbackLastCrop = lastAppliedTargetCrop
                applyVideoClipBounds(lastAppliedTargetCrop)
            } else {
                val activeCrop = letterboxDetector.currentCropBounds
                ambientShader?.updateCrop(activeCrop)
                fallbackLastCrop = activeCrop
                clearVideoClipBounds()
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
        updateFallbackAlpha()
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
        updateFallbackAlpha()
        refreshFallbackBuffer()
        postInvalidateOnAnimation()
    }

    private fun isEffectiveFullCropEnabled(): Boolean {
        if (!isLetterboxCropEnabled || !isAmbientEnabled) return false
        if (!isLetterboxDetectionEnabled && !isPillarboxDetectionEnabled) return false
        val videoView = attachedVideoViewRef?.get()
        if (videoView is SurfaceView && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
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

    private var attachedVideoViewRef: WeakReference<View>? = null
    private var attachedTextureViewRef: WeakReference<InterceptingTextureView>? = null
    private var attachedSurfaceViewRef: WeakReference<SurfaceView>? = null
    private var attachedLayoutListener: OnLayoutChangeListener? = null
    private var attachedPreDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    private var observedViewTreeObserver: ViewTreeObserver? = null
    private var attachedFrameListener: ((TextureView) -> Unit)? = null
    private var attachedFrameBuffer: Bitmap? = null
    private var attachedDownsampleWidth: Int = 128
    private var attachedDownsampleHeight: Int = 72
    private var listenersRegistered = false
    private var pendingOverwriteExisting = false
    private var lastCapturedFrameTimeNs = 0L
    private val videoLocation = IntArray(2)
    private val backdropLocation = IntArray(2)
    private val videoClipRect = Rect()
    private var hasAppliedVideoClip = false
    private var lastAppliedTargetCrop = CropBounds()

    // SurfaceView PixelCopy state (asynchronous capture on a dedicated HandlerThread)
    private var surfaceHolderCallback: SurfaceHolder.Callback? = null
    private var pixelCopyThread: HandlerThread? = null
    private var pixelCopyHandler: Handler? = null
    private val surfaceCopyBuffers = arrayOfNulls<Bitmap>(2)
    private var surfaceCopyBufferIndex = 0
    private var surfaceCopyInFlight = false
    private var surfaceCopyScheduled = false
    private var surfaceCopySessionId = 0
    private var hasSurfaceFrameHash = false
    private var lastSurfaceFrameHash = 0L
    private var staticSurfaceSinceMs = 0L
    private val surfaceCopyRunnable = Runnable {
        surfaceCopyScheduled = false
        requestSurfacePixelCopy()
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
        require(downsampleWidth > 0 && downsampleHeight > 0) {
            "Downsample dimensions must be positive (got ${downsampleWidth}x${downsampleHeight})"
        }
        detachAllVideoViews()
        attachedVideoViewRef = WeakReference(textureView)
        attachedTextureViewRef = WeakReference(textureView)
        attachedDownsampleWidth = downsampleWidth
        attachedDownsampleHeight = downsampleHeight
        pendingOverwriteExisting = true

        if (isAttachedToWindow) {
            registerAttachedListeners(overwriteExisting = true)
            syncAttachedVideoCoordinates()
            post { syncAttachedVideoCoordinates() }
        }
    }

    /**
     * Detaches the previously connected [InterceptingTextureView] and releases listeners and buffers.
     */
    fun detachTextureView() {
        if (attachedTextureViewRef != null) {
            detachAllVideoViews()
        }
    }

    /**
     * Connects a [SurfaceView] to this backdrop using asynchronous [PixelCopy] capture on a background
     * [HandlerThread].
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
        require(downsampleWidth > 0 && downsampleHeight > 0) {
            "Downsample dimensions must be positive (got ${downsampleWidth}x${downsampleHeight})"
        }
        detachAllVideoViews()
        attachedVideoViewRef = WeakReference(surfaceView)
        attachedSurfaceViewRef = WeakReference(surfaceView)
        attachedDownsampleWidth = downsampleWidth
        attachedDownsampleHeight = downsampleHeight

        if (isAttachedToWindow) {
            registerAttachedListeners(overwriteExisting = true)
            syncAttachedVideoCoordinates()
            post { syncAttachedVideoCoordinates() }
        }
    }

    /**
     * Detaches the previously connected [SurfaceView], stops [PixelCopy] polling, and releases its
     * background [HandlerThread] and buffers.
     */
    fun detachSurfaceView() {
        if (attachedSurfaceViewRef != null) {
            detachAllVideoViews()
        }
    }

    private fun detachAllVideoViews() {
        clearVideoClipBounds()
        unregisterAttachedListeners()
        attachedVideoViewRef = null
        attachedTextureViewRef = null
        attachedSurfaceViewRef = null
        attachedFrameBuffer = null
        surfaceCopyBuffers[0] = null
        surfaceCopyBuffers[1] = null
        resetSurfaceIdleState()
        pendingOverwriteExisting = false
        lastCapturedFrameTimeNs = 0L
    }

    private fun resetSurfaceIdleState() {
        hasSurfaceFrameHash = false
        lastSurfaceFrameHash = 0L
        staticSurfaceSinceMs = 0L
    }

    private fun registerAttachedListeners(overwriteExisting: Boolean) {
        if (listenersRegistered) return
        val textureView = attachedTextureViewRef?.get()
        val surfaceView = attachedSurfaceViewRef?.get()
        val videoView: View = textureView ?: surfaceView ?: return

        if (textureView != null) {
            pendingOverwriteExisting = false
            if (!overwriteExisting && textureView.onFrameUpdatedListener != null &&
                textureView.onFrameUpdatedListener !== attachedFrameListener
            ) {
                // Another AmbientBackdropView has taken ownership of this TextureView
                attachedVideoViewRef = null
                attachedTextureViewRef = null
                hasAppliedVideoClip = false
                return
            }

            val buffer = attachedFrameBuffer?.takeIf {
                it.width == attachedDownsampleWidth && it.height == attachedDownsampleHeight
            } ?: createBitmap(attachedDownsampleWidth, attachedDownsampleHeight).also {
                attachedFrameBuffer = it
            }

            val frameListener: (TextureView) -> Unit = { view ->
                captureFrameFrom(view, buffer)
            }
            attachedFrameListener = frameListener
            textureView.onFrameUpdatedListener = frameListener
        } else if (surfaceView != null) {
            ensurePixelCopyThread()
            val callback = object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    startSurfaceCopyLoop(immediate = true)
                }

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    syncAttachedVideoCoordinates()
                    startSurfaceCopyLoop(immediate = true)
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    stopSurfaceCopyLoop()
                }
            }
            surfaceHolderCallback = callback
            surfaceView.holder.addCallback(callback)
        }

        val listener = OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            syncAttachedVideoCoordinates()
        }
        attachedLayoutListener = listener
        videoView.addOnLayoutChangeListener(listener)
        addOnLayoutChangeListener(listener)

        listenersRegistered = true
        syncPreDrawListener()

        if (surfaceView != null && isAmbientEnabled && isShown) {
            startSurfaceCopyLoop()
        }
    }

    private fun syncPreDrawListener() {
        val shouldListen = listenersRegistered && isAmbientEnabled && isAttachedToWindow && isShown
        if (shouldListen && attachedPreDrawListener == null) {
            val preDrawListener = ViewTreeObserver.OnPreDrawListener {
                if (isAmbientEnabled && isShown && attachedVideoViewRef?.get()?.isShown == true) {
                    syncAttachedVideoCoordinates()
                }
                true
            }
            val vto = viewTreeObserver
            if (vto.isAlive) {
                vto.addOnPreDrawListener(preDrawListener)
                attachedPreDrawListener = preDrawListener
                observedViewTreeObserver = vto
            }
        } else if (!shouldListen && attachedPreDrawListener != null) {
            unregisterPreDrawListener()
        }
    }

    private fun unregisterPreDrawListener() {
        attachedPreDrawListener?.let { preDraw ->
            val savedVto = observedViewTreeObserver
            if (savedVto != null && savedVto.isAlive) {
                savedVto.removeOnPreDrawListener(preDraw)
            } else if (viewTreeObserver.isAlive) {
                viewTreeObserver.removeOnPreDrawListener(preDraw)
            }
        }
        attachedPreDrawListener = null
        observedViewTreeObserver = null
    }

    private fun ensurePixelCopyThread() {
        if (pixelCopyThread?.isAlive == true && pixelCopyHandler != null) return
        val thread = HandlerThread("AmbientPixelCopy").apply { start() }
        pixelCopyThread = thread
        pixelCopyHandler = Handler(thread.looper)
    }

    private fun releasePixelCopyThread() {
        pixelCopyHandler?.removeCallbacksAndMessages(null)
        pixelCopyThread?.quitSafely()
        pixelCopyThread = null
        pixelCopyHandler = null
    }

    private fun startSurfaceCopyLoop(immediate: Boolean = false) {
        if (immediate) {
            resetSurfaceIdleState()
        }
        if (!listenersRegistered || attachedSurfaceViewRef?.get() == null) return
        if (!isAmbientEnabled || !isAttachedToWindow || !isShown) return
        if (surfaceCopyInFlight) return
        if (!immediate && surfaceCopyScheduled) return
        scheduleNextSurfaceCopy(0L)
    }

    private fun stopSurfaceCopyLoop(resetInFlight: Boolean = false) {
        surfaceCopySessionId++
        removeCallbacks(surfaceCopyRunnable)
        surfaceCopyScheduled = false
        if (resetInFlight) {
            surfaceCopyInFlight = false
        }
    }

    private fun scheduleNextSurfaceCopy(delayMs: Long) {
        if (!listenersRegistered || attachedSurfaceViewRef?.get() == null) return
        if (!isAmbientEnabled || !isAttachedToWindow || !isShown) return
        removeCallbacks(surfaceCopyRunnable)
        surfaceCopyScheduled = true
        if (delayMs <= 0L) {
            post(surfaceCopyRunnable)
        } else {
            postDelayed(surfaceCopyRunnable, delayMs)
        }
    }

    private fun requestSurfacePixelCopy() {
        if (!listenersRegistered || !isAmbientEnabled || !isAttachedToWindow || !isShown) return
        if (surfaceCopyInFlight) return
        val surfaceView = attachedSurfaceViewRef?.get() ?: return
        if (!surfaceView.isAttachedToWindow || !surfaceView.isShown ||
            surfaceView.width <= 0 || surfaceView.height <= 0
        ) {
            scheduleNextSurfaceCopy(SURFACE_ERROR_BACKOFF_MS)
            return
        }
        val surface = surfaceView.holder.surface
        if (surface == null || !surface.isValid) {
            return
        }
        ensurePixelCopyThread()
        val copyHandler = pixelCopyHandler ?: return

        val bufIdx = surfaceCopyBufferIndex
        surfaceCopyBufferIndex = bufIdx xor 1
        val buffer = surfaceCopyBuffers[bufIdx]?.takeIf {
            it.width == attachedDownsampleWidth && it.height == attachedDownsampleHeight
        } ?: createBitmap(attachedDownsampleWidth, attachedDownsampleHeight).also {
            surfaceCopyBuffers[bufIdx] = it
        }

        val session = surfaceCopySessionId
        val startMs = SystemClock.uptimeMillis()
        surfaceCopyInFlight = true
        try {
            PixelCopy.request(
                surfaceView,
                buffer,
                { copyResult ->
                    val frameHash = if (copyResult == PixelCopy.SUCCESS) {
                        computeSurfaceFrameHash(buffer)
                    } else {
                        0L
                    }
                    post {
                        surfaceCopyInFlight = false
                        if (session != surfaceCopySessionId) {
                            // Previous session was stopped; if a newer session is active, kick it off now
                            startSurfaceCopyLoop(immediate = true)
                            return@post
                        }
                        if (copyResult == PixelCopy.SUCCESS) {
                            val nowMs = SystemClock.uptimeMillis()
                            val isSameFrame = hasSurfaceFrameHash && frameHash == lastSurfaceFrameHash
                            if (!isSameFrame) {
                                hasSurfaceFrameHash = true
                                lastSurfaceFrameHash = frameHash
                                staticSurfaceSinceMs = nowMs
                            }
                            val anyBarDetection = isLetterboxDetectionEnabled || isPillarboxDetectionEnabled
                            val isSettled = !anyBarDetection || letterboxDetector.isSettled
                            val isIdle = isSameFrame && isSettled &&
                                (nowMs - staticSurfaceSinceMs) >= SURFACE_IDLE_DELAY_MS

                            if (isIdle) {
                                scheduleNextSurfaceCopy(SURFACE_IDLE_INTERVAL_MS)
                            } else {
                                processFrame(buffer)
                                val effectiveFps = if (maxFps > 0) maxFps else DEFAULT_SURFACE_COPY_FPS
                                val intervalMs = (1000L / effectiveFps).coerceAtLeast(1L)
                                val elapsedMs = (SystemClock.uptimeMillis() - startMs).coerceAtLeast(0L)
                                scheduleNextSurfaceCopy((intervalMs - elapsedMs).coerceAtLeast(0L))
                            }
                        } else {
                            // Back off quietly on DRM (FLAG_SECURE), paused surfaces, or transient errors
                            scheduleNextSurfaceCopy(SURFACE_ERROR_BACKOFF_MS)
                        }
                    }
                },
                copyHandler
            )
        } catch (_: IllegalArgumentException) {
            // Surface became invalid between isValid check and PixelCopy.request()
            surfaceCopyInFlight = false
            scheduleNextSurfaceCopy(SURFACE_ERROR_BACKOFF_MS)
        }
    }

    /**
     * Zero-allocation 64-bit FNV-1a hash sampled on an 8x8 grid of [bitmap] to detect static/paused
     * SurfaceView frames without copying the full pixel buffer.
     */
    private fun computeSurfaceFrameHash(bitmap: Bitmap): Long {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return 0L
        val stepX = (w / 8).coerceAtLeast(1)
        val stepY = (h / 8).coerceAtLeast(1)
        var hash = -3750763034362895579L
        var y = stepY / 2
        while (y < h) {
            var x = stepX / 2
            while (x < w) {
                hash = (hash xor bitmap.getPixel(x, y).toLong()) * 1099511628211L
                x += stepX
            }
            y += stepY
        }
        return hash
    }

    private fun captureAttachedFrame() {
        val view = attachedTextureViewRef?.get() ?: return
        val buffer = attachedFrameBuffer ?: return
        captureFrameFrom(view, buffer, force = true)
    }

    private fun captureFrameFrom(view: TextureView, buffer: Bitmap, force: Boolean = false) {
        if (!isAmbientEnabled || !isAttachedToWindow || !isShown || !view.isAvailable) return
        val nowNs = System.nanoTime()
        val fpsLimit = maxFps
        if (!force && fpsLimit > 0 && lastCapturedFrameTimeNs != 0L) {
            val intervalNs = 1_000_000_000L / fpsLimit
            // Small jitter tolerance avoids halving 30/60fps streams when callbacks arrive 1-2ms early
            val toleranceNs = minOf(intervalNs / 8L, 3_000_000L)
            if (nowNs - lastCapturedFrameTimeNs < intervalNs - toleranceNs) return
        }
        lastCapturedFrameTimeNs = nowNs
        view.getBitmap(buffer)
        processFrame(buffer)
    }

    private fun unregisterAttachedListeners() {
        val videoView = attachedVideoViewRef?.get()
        val textureView = attachedTextureViewRef?.get()
        val surfaceView = attachedSurfaceViewRef?.get()

        attachedLayoutListener?.let { listener ->
            videoView?.removeOnLayoutChangeListener(listener)
            removeOnLayoutChangeListener(listener)
        }
        unregisterPreDrawListener()

        if (listenersRegistered && textureView?.onFrameUpdatedListener === attachedFrameListener) {
            textureView?.onFrameUpdatedListener = null
        }

        stopSurfaceCopyLoop(resetInFlight = true)
        surfaceHolderCallback?.let { cb ->
            surfaceView?.holder?.removeCallback(cb)
        }
        surfaceHolderCallback = null
        releasePixelCopyThread()

        attachedLayoutListener = null
        attachedFrameListener = null
        listenersRegistered = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (attachedVideoViewRef?.get() != null) {
            registerAttachedListeners(overwriteExisting = pendingOverwriteExisting)
            syncAttachedVideoCoordinates()
            // One-shot post handles re-attach where local bounds did not change inside a moved parent
            post { syncAttachedVideoCoordinates() }
        }
    }

    override fun onDetachedFromWindow() {
        clearVideoClipBounds()
        unregisterAttachedListeners()
        attachedFrameBuffer = null
        surfaceCopyBuffers[0] = null
        surfaceCopyBuffers[1] = null
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        syncPreDrawListener()
        if (visibility == VISIBLE && isShown) {
            applyVideoClipBounds(lastAppliedTargetCrop)
            startSurfaceCopyLoop(immediate = true)
        } else {
            clearVideoClipBounds()
            stopSurfaceCopyLoop()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncPreDrawListener()
        if (visibility == VISIBLE && isShown) {
            applyVideoClipBounds(lastAppliedTargetCrop)
            startSurfaceCopyLoop(immediate = true)
        } else {
            clearVideoClipBounds()
            stopSurfaceCopyLoop()
        }
    }

    private fun syncAttachedVideoCoordinates() {
        val videoView = attachedVideoViewRef?.get() ?: return
        if (!isAttachedToWindow || !videoView.isAttachedToWindow) return
        if (videoView.width <= 0 || videoView.height <= 0 || width <= 0 || height <= 0) return

        if (windowToken === videoView.windowToken) {
            videoView.getLocationInWindow(videoLocation)
            getLocationInWindow(backdropLocation)
        } else {
            videoView.getLocationOnScreen(videoLocation)
            getLocationOnScreen(backdropLocation)
        }

        val invScaleX = if (scaleX != 0f) 1f / scaleX else 1f
        val invScaleY = if (scaleY != 0f) 1f / scaleY else 1f
        val relLeft = (videoLocation[0] - backdropLocation[0]) * invScaleX
        val relTop = (videoLocation[1] - backdropLocation[1]) * invScaleY
        val relRight = relLeft + videoView.width * videoView.scaleX * invScaleX
        val relBottom = relTop + videoView.height * videoView.scaleY * invScaleY

        updateVideoPosition(relLeft, relTop, relRight, relBottom)
        if (isLetterboxCropEnabled) {
            applyVideoClipBounds(lastAppliedTargetCrop)
        }
    }

    private fun applyVideoClipBounds(crop: CropBounds) {
        val videoView = attachedVideoViewRef?.get() ?: return
        if (!isShown || !isEffectiveFullCropEnabled()) {
            clearVideoClipBounds()
            return
        }
        val w = videoView.width
        val h = videoView.height
        if (w <= 0 || h <= 0) return

        if (crop.top <= 0.001f && crop.bottom <= 0.001f && crop.left <= 0.001f && crop.right <= 0.001f) {
            clearVideoClipBounds()
            return
        }

        val insetPx = kotlin.math.ceil(resources.displayMetrics.density.toDouble()).toInt().coerceAtLeast(2)
        val left = if (crop.left > 0.001f) {
            (kotlin.math.ceil((crop.left * w).toDouble()).toInt() + insetPx).coerceIn(0, w - 1)
        } else 0
        val top = if (crop.top > 0.001f) {
            (kotlin.math.ceil((crop.top * h).toDouble()).toInt() + insetPx).coerceIn(0, h - 1)
        } else 0
        val right = if (crop.right > 0.001f) {
            (kotlin.math.floor(((1f - crop.right) * w).toDouble()).toInt() - insetPx).coerceIn(left + 1, w)
        } else w
        val bottom = if (crop.bottom > 0.001f) {
            (kotlin.math.floor(((1f - crop.bottom) * h).toDouble()).toInt() - insetPx).coerceIn(top + 1, h)
        } else h
        if (!hasAppliedVideoClip ||
            videoClipRect.left != left || videoClipRect.top != top ||
            videoClipRect.right != right || videoClipRect.bottom != bottom
        ) {
            videoClipRect.set(left, top, right, bottom)
            videoView.clipBounds = videoClipRect
            hasAppliedVideoClip = true
        }
    }

    private fun clearVideoClipBounds() {
        if (!hasAppliedVideoClip) return
        attachedVideoViewRef?.get()?.clipBounds = null
        hasAppliedVideoClip = false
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
        if (spreadLimit <= 0f) {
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
        val reach = vWidth * 1.1f * spreadLimit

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
            fallbackBufferDirty = true
        }
    }

    private fun updateFallbackColorMatrix() {
        if (suppressUpdates) return
        fallbackColorMatrixDirty = true
    }

    private fun applyFallbackColorMatrix() {
        fallbackColorMatrix.reset()

        // 1. Contrast (centered at 128)
        val c = contrast
        if (c != 1.0f) {
            val translate = (1f - c) * 128f
            tempColorMatrix.set(floatArrayOf(
                c, 0f, 0f, 0f, translate,
                0f, c, 0f, 0f, translate,
                0f, 0f, c, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            ))
            fallbackColorMatrix.postConcat(tempColorMatrix)
        }

        // 2. Vibrance / Saturation
        if (vibrance != 0.0f) {
            val sat = (1f + vibrance * 0.7f).coerceAtLeast(0f)
            tempColorMatrix.setSaturation(sat)
            fallbackColorMatrix.postConcat(tempColorMatrix)
        }

        // 3. Brightness: when dimming (< 1.0), scale only alpha so SRC_OVER produces linear dimming (not b^2)
        if (brightness != 1.0f) {
            val b = brightness.coerceAtLeast(0f)
            if (b < 1f) {
                tempColorMatrix.setScale(1f, 1f, 1f, b)
            } else {
                tempColorMatrix.setScale(b, b, b, 1f)
            }
            fallbackColorMatrix.postConcat(tempColorMatrix)
        }

        fallbackPaint.colorFilter = ColorMatrixColorFilter(fallbackColorMatrix)
    }

    private fun updateFallbackAlpha() {
        if (suppressUpdates) return
        if (!isOledMode) {
            fallbackPaint.alpha = 255
            return
        }
        val v = maxOf(lastAvgR, maxOf(lastAvgG, lastAvgB)) / 255f
        val t = ((v - 0.055f) / (0.11f - 0.055f)).coerceIn(0f, 1f)
        val factor = t * t * (3f - 2f * t)
        fallbackPaint.alpha = (255f * factor + 0.5f).toInt().coerceIn(0, 255)
    }

    private fun processFallbackFrame(crop: CropBounds) {
        fallbackLastCrop = crop
        fallbackBufferDirty = true
    }

    /**
     * CPU port of the AGSL projection: every buffer cell covering [glowBoundsRect] samples the same
     * Kroos-style projector copy (grown in [edgeSize] steps) and uses the same distance falloff.
     */
    private fun renderFallbackBuffer() {
        val fw = temporalSmoother.lastWidth
        val fh = temporalSmoother.lastHeight
        if (fw <= 0 || fh <= 0) return
        val framePixels = temporalSmoother.lastSmoothedPixels
        if (framePixels.size < fw * fh) return
        val crop = fallbackLastCrop

        val dst = glowBoundsRect
        if (dst.width() <= 0f || dst.height() <= 0f) return
        if (hasVideoPosition) {
            fallbackPlayer.set(lastPixelLeft, lastPixelTop, lastPixelRight, lastPixelBottom)
        } else {
            fallbackPlayer.set(dst)
        }
        val player = fallbackPlayer
        // Step size and reach stay relative to the full player (same as the AGSL path)
        val playerHalfW = (player.width() * 0.5f).coerceAtLeast(1f)
        val playerHalfH = (player.height() * 0.5f).coerceAtLeast(1f)
        val maxDistPx = (spreadLimit.coerceAtLeast(0.01f) * 2.2f * playerHalfW).coerceAtLeast(1f)
        val stepPx = (edgeSize * maxOf(playerHalfW, playerHalfH)).coerceAtLeast(1f)

        val bw = fallbackBufferWidth
        val bh = fallbackBufferHeight
        val dirBlurStrength = directionalBlurStrength()
        for (by in 0 until bh) {
            val fy = dst.top + (by + 0.5f) / bh * dst.height()
            for (bx in 0 until bw) {
                val fx = dst.left + (bx + 0.5f) / bw * dst.width()
                val idx = by * bw + bx

                val masked = (fy < player.top && !directionTop) || (fx > player.right && !directionRight) ||
                    (fy > player.bottom && !directionBottom) || (fx < player.left && !directionLeft)
                if (masked) {
                    fallbackPixels[idx] = 0
                    continue
                }

                if (isEffectiveFullCropEnabled()) {
                    fallbackPixels[idx] = projectFallback(
                        framePixels, fw, fh, fx, fy,
                        crop.left, crop.top, crop.right, crop.bottom,
                        stepPx, maxDistPx, dirBlurStrength
                    )
                } else {
                    // Letterbox crop only applies to the glow above/below, pillarbox crop to the glow at the
                    // sides, blended across the player's diagonals (see AmbientShader).
                    // Outside the narrow diagonal band, only one axis projection is needed.
                    val edgeX = kotlin.math.abs(fx - player.centerX()) - playerHalfW
                    val edgeY = kotlin.math.abs(fy - player.centerY()) - playerHalfH
                    val blendPx = (stepPx * 0.25f).coerceAtLeast(1f)
                    val t = ((edgeY - edgeX + blendPx) / (2f * blendPx)).coerceIn(0f, 1f)
                    fallbackPixels[idx] = when {
                        t <= 0f -> projectFallback(framePixels, fw, fh, fx, fy, crop.left, 0f, crop.right, 0f, stepPx, maxDistPx, dirBlurStrength)
                        t >= 1f -> projectFallback(framePixels, fw, fh, fx, fy, 0f, crop.top, 0f, crop.bottom, stepPx, maxDistPx, dirBlurStrength)
                        else -> {
                            val vertical = projectFallback(framePixels, fw, fh, fx, fy, 0f, crop.top, 0f, crop.bottom, stepPx, maxDistPx, dirBlurStrength)
                            val horizontal = projectFallback(framePixels, fw, fh, fx, fy, crop.left, 0f, crop.right, 0f, stepPx, maxDistPx, dirBlurStrength)
                            lerpArgb(horizontal, vertical, t * t * (3f - 2f * t))
                        }
                    }
                }
            }
        }

        // Fast box blur to softly blend the coarse cells; on API 24-30 (no RenderEffect), scale passes with blur
        val blurPasses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (isDirectionalBlurEnabled) 1 else 2
        } else if (blur <= 0f) {
            0
        } else if (isDirectionalBlurEnabled) {
            (blur / 45f).toInt().coerceIn(1, 2)
        } else {
            (blur / 15f).toInt().coerceIn(1, 6)
        }
        repeat(blurPasses) {
            fastBoxBlur(fallbackPixels, fallbackBlurTemp, bw, bh)
        }
        val buffer = fallbackBuffers[fallbackBufferIndex] ?: createBitmap(bw, bh).also {
            fallbackBuffers[fallbackBufferIndex] = it
        }
        fallbackBufferIndex = fallbackBufferIndex xor 1
        buffer.setPixels(fallbackPixels, 0, bw, 0, 0, bw, bh)
        fallbackDisplayBuffer = buffer
    }

    /**
     * CPU version of AmbientShader.project(): Kroos projector for the player rect cropped by the given
     * fractions. Returns the sampled color with the distance falloff as alpha.
     */
    private fun projectFallback(
        framePixels: IntArray, fw: Int, fh: Int,
        fx: Float, fy: Float,
        cropL: Float, cropT: Float, cropR: Float, cropB: Float,
        stepPx: Float, maxDistPx: Float,
        dirBlurStrength: Float
    ): Int {
        val player = fallbackPlayer
        val halfW = ((1f - cropL - cropR) * player.width() * 0.5f).coerceAtLeast(0.5f)
        val halfH = ((1f - cropT - cropB) * player.height() * 0.5f).coerceAtLeast(0.5f)
        val offX = fx - (player.left + cropL * player.width() + halfW)
        val offY = fy - (player.top + cropT * player.height() + halfH)
        val growPx = maxOf(kotlin.math.abs(offX) - halfW, kotlin.math.abs(offY) - halfH)

        var alpha = 1f
        var qx = offX / halfW
        var qy = offY / halfH
        if (growPx > 0f) {
            val dx = (kotlin.math.abs(offX) - halfW).coerceAtLeast(0f)
            val dy = (kotlin.math.abs(offY) - halfH).coerceAtLeast(0f)
            val dist = kotlin.math.sqrt(dx * dx + dy * dy) / maxDistPx
            if (dist >= 1f) return 0
            if (dist > fadeStart) {
                val easing = 16f / (fadeCurve.coerceAtLeast(1f) * 0.64f)
                val fadeProgress = ((dist - fadeStart) / (1f - fadeStart).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
                alpha = 1f - Math.pow(fadeProgress.toDouble(), easing.toDouble()).toFloat()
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
        return (framePixels[y * fw + x] and 0x00FFFFFF) or
            (((alpha * 255f + 0.5f).toInt().coerceIn(0, 255)) shl 24)
    }

    private fun lerpArgb(a: Int, b: Int, t: Float): Int {
        if (t <= 0f) return a
        if (t >= 1f) return b
        val aa = (a ushr 24) and 0xFF
        val ab = (b ushr 24) and 0xFF
        val outA = aa + (ab - aa) * t
        if (outA < 0.5f) return 0
        fun ch(shift: Int): Int {
            val ca = (a ushr shift) and 0xFF
            val cb = (b ushr shift) and 0xFF
            val pm = ca * aa + (cb * ab - ca * aa) * t
            return (pm / outA + 0.5f).toInt().coerceIn(0, 255) shl shift
        }
        return ((outA + 0.5f).toInt().coerceIn(0, 255) shl 24) or ch(16) or ch(8) or ch(0)
    }

    private fun fastBoxBlur(pixels: IntArray, temp: IntArray, w: Int, h: Int) {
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
                    ((a / count) shl 24) or
                        ((r / a).coerceIn(0, 255) shl 16) or
                        ((g / a).coerceIn(0, 255) shl 8) or
                        (b / a).coerceIn(0, 255)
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
                    ((a / count) shl 24) or
                        ((r / a).coerceIn(0, 255) shl 16) or
                        ((g / a).coerceIn(0, 255) shl 8) or
                        (b / a).coerceIn(0, 255)
                }
            }
        }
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

        val nowMs = SystemClock.uptimeMillis()
        val anyBarDetection = isLetterboxDetectionEnabled || isPillarboxDetectionEnabled
        val crop = if (anyBarDetection) {
            letterboxDetector.detectPixels(
                rawFramePixels, w, h, nowMs,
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
        lastAppliedTargetCrop = targetCrop
        applyVideoClipBounds(targetCrop)
        val activeCrop = if (isEffectiveFullCropEnabled()) targetCrop else crop
        val shader = ambientShader
        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val smoothed = temporalSmoother.smoothPixels(rawFramePixels, w, h, nowMs)
            shader.updateCrop(activeCrop)
            shader.updateTexture(smoothed)
            hasValidFrame = true
        } else {
            temporalSmoother.smoothPixelsOnly(rawFramePixels, w, h, nowMs)
            processFallbackFrame(activeCrop)
            hasValidFrame = true
        }
        framesProcessed++

        // Extract average ambient color for UI elevation shadow tints
        computeAverageColor(temporalSmoother.lastSmoothedPixels, w, h, activeCrop)

        postInvalidateOnAnimation()
    }

    // Smoothed average color kept as floats: integer steps of 0.2 * diff stall up to 4 levels short
    private var lastAvgR = 40f
    private var lastAvgG = 40f
    private var lastAvgB = 40f
    private var hasComputedAverage = false
    private var reportedColor = Color.TRANSPARENT

    private fun computeAverageColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        crop: CropBounds,
        immediate: Boolean = false
    ) {
        val needsListener = onDominantColorListener != null
        val needsFallbackOled = isOledMode && ambientShader == null
        if (!needsListener && !needsFallbackOled) return
        if (width <= 0 || height <= 0 || pixels.size < width * height) return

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
            lastAvgR += (sumR / total - lastAvgR) * 0.2f
            lastAvgG += (sumG / total - lastAvgG) * 0.2f
            lastAvgB += (sumB / total - lastAvgB) * 0.2f
        }

        updateFallbackAlpha()

        val color = Color.rgb(
            (lastAvgR + 0.5f).toInt().coerceIn(0, 255),
            (lastAvgG + 0.5f).toInt().coerceIn(0, 255),
            (lastAvgB + 0.5f).toInt().coerceIn(0, 255)
        )
        // Report once the color drifted noticeably from the last reported one (not per smoothing step)
        val hasChanged = reportedColor == Color.TRANSPARENT ||
            kotlin.math.abs(Color.red(color) - Color.red(reportedColor)) >= 2 ||
            kotlin.math.abs(Color.green(color) - Color.green(reportedColor)) >= 2 ||
            kotlin.math.abs(Color.blue(color) - Color.blue(reportedColor)) >= 2
        if (hasChanged) {
            reportedColor = color
            onDominantColorListener?.invoke(color)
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
        lastAppliedTargetCrop = zeroCrop
        clearVideoClipBounds()
        ambientShader?.updateCrop(zeroCrop)
        fallbackLastCrop = zeroCrop
        fallbackBufferDirty = false
        fallbackDisplayBuffer = null
        hasComputedAverage = false
        reportedColor = Color.TRANSPARENT
        hasValidFrame = false
        lastCapturedFrameTimeNs = 0L
        resetSurfaceIdleState()
        startSurfaceCopyLoop(immediate = true)
        postInvalidateOnAnimation()
    }

    override fun onSaveInstanceState(): Parcelable? {
        val superState = super.onSaveInstanceState() ?: return null
        return SavedState(superState).also { state ->
            state.isAmbientEnabled = isAmbientEnabled
            state.blur = blur
            state.brightness = brightness
            state.vibrance = vibrance
            state.contrast = contrast
            state.spreadLimit = spreadLimit
            state.edgeSize = edgeSize
            state.flickerReduction = flickerReduction
            state.isOledMode = isOledMode
            state.isLetterboxDetectionEnabled = isLetterboxDetectionEnabled
            state.isPillarboxDetectionEnabled = isPillarboxDetectionEnabled
            state.isLetterboxCropEnabled = isLetterboxCropEnabled
            state.fadeStart = fadeStart
            state.fadeCurve = fadeCurve
            state.directionTop = directionTop
            state.directionBottom = directionBottom
            state.directionLeft = directionLeft
            state.directionRight = directionRight
            state.maxFps = maxFps
            state.isDirectionalBlurEnabled = isDirectionalBlurEnabled
        }
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        if (state !is SavedState) {
            super.onRestoreInstanceState(state)
            return
        }
        super.onRestoreInstanceState(state.superState)
        suppressUpdates = true
        try {
            isAmbientEnabled = state.isAmbientEnabled
            blur = state.blur
            brightness = state.brightness
            vibrance = state.vibrance
            contrast = state.contrast
            spreadLimit = state.spreadLimit
            edgeSize = state.edgeSize
            flickerReduction = state.flickerReduction
            isOledMode = state.isOledMode
            isLetterboxDetectionEnabled = state.isLetterboxDetectionEnabled
            isPillarboxDetectionEnabled = state.isPillarboxDetectionEnabled
            isLetterboxCropEnabled = state.isLetterboxCropEnabled
            fadeStart = state.fadeStart
            fadeCurve = state.fadeCurve
            directionTop = state.directionTop
            directionBottom = state.directionBottom
            directionLeft = state.directionLeft
            directionRight = state.directionRight
            maxFps = state.maxFps
            isDirectionalBlurEnabled = state.isDirectionalBlurEnabled
        } finally {
            suppressUpdates = false
        }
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
        lastAppliedTargetCrop = restoredTarget
        ambientShader?.updateFullCrop(effectiveFullCrop)
        ambientShader?.updateCrop(restoredActive)
        fallbackLastCrop = restoredActive
        ambientShader?.updateDirectionalBlur(directionalBlurStrength())
        syncPreDrawListener()
        if (isAmbientEnabled) {
            if (effectiveFullCrop) {
                applyVideoClipBounds(restoredTarget)
            } else {
                clearVideoClipBounds()
            }
            captureAttachedFrame()
            startSurfaceCopyLoop(immediate = true)
        } else {
            stopSurfaceCopyLoop()
            clearVideoClipBounds()
        }
        updateBlurEffect()
        updateFallbackColorMatrix()
        updateFallbackAlpha()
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
            if (spreadLimit <= 0f) return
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
            if (fallbackBufferDirty) {
                fallbackBufferDirty = false
                renderFallbackBuffer()
            }
            if (fallbackColorMatrixDirty) {
                fallbackColorMatrixDirty = false
                applyFallbackColorMatrix()
            }
            val buffer = fallbackDisplayBuffer
            if (buffer != null && glowBoundsRect.width() > 0f && glowBoundsRect.height() > 0f) {
                canvas.drawBitmap(buffer, null, glowBoundsRect, fallbackPaint)
            }
        }
    }

    private class SavedState : BaseSavedState {
        var isAmbientEnabled: Boolean = true
        var blur: Float = 30f
        var brightness: Float = 1.0f
        var vibrance: Float = 0.0f
        var contrast: Float = 1.0f
        var spreadLimit: Float = 0.40f
        var edgeSize: Float = 0.12f
        var flickerReduction: Int = 10
        var isOledMode: Boolean = false
        var isLetterboxDetectionEnabled: Boolean = true
        var isPillarboxDetectionEnabled: Boolean = false
        var isLetterboxCropEnabled: Boolean = false
        var fadeStart: Float = 0.15f
        var fadeCurve: Float = 35f
        var directionTop: Boolean = true
        var directionBottom: Boolean = true
        var directionLeft: Boolean = true
        var directionRight: Boolean = true
        var maxFps: Int = 30
        var isDirectionalBlurEnabled: Boolean = false

        constructor(superState: Parcelable) : super(superState)

        private constructor(parcel: Parcel) : super(parcel) {
            isAmbientEnabled = parcel.readByte() != 0.toByte()
            blur = parcel.readFloat()
            brightness = parcel.readFloat()
            vibrance = parcel.readFloat()
            contrast = parcel.readFloat()
            spreadLimit = parcel.readFloat()
            edgeSize = parcel.readFloat()
            flickerReduction = parcel.readInt()
            isOledMode = parcel.readByte() != 0.toByte()
            isLetterboxDetectionEnabled = parcel.readByte() != 0.toByte()
            fadeStart = parcel.readFloat()
            fadeCurve = parcel.readFloat()
            directionTop = parcel.readByte() != 0.toByte()
            directionBottom = parcel.readByte() != 0.toByte()
            directionLeft = parcel.readByte() != 0.toByte()
            directionRight = parcel.readByte() != 0.toByte()
            maxFps = parcel.readInt()
            isPillarboxDetectionEnabled = parcel.readByte() != 0.toByte()
            isLetterboxCropEnabled = parcel.readByte() != 0.toByte()
            isDirectionalBlurEnabled = parcel.readByte() != 0.toByte()
        }

        override fun writeToParcel(out: Parcel, flags: Int) {
            super.writeToParcel(out, flags)
            out.writeByte(if (isAmbientEnabled) 1 else 0)
            out.writeFloat(blur)
            out.writeFloat(brightness)
            out.writeFloat(vibrance)
            out.writeFloat(contrast)
            out.writeFloat(spreadLimit)
            out.writeFloat(edgeSize)
            out.writeInt(flickerReduction)
            out.writeByte(if (isOledMode) 1 else 0)
            out.writeByte(if (isLetterboxDetectionEnabled) 1 else 0)
            out.writeFloat(fadeStart)
            out.writeFloat(fadeCurve)
            out.writeByte(if (directionTop) 1 else 0)
            out.writeByte(if (directionBottom) 1 else 0)
            out.writeByte(if (directionLeft) 1 else 0)
            out.writeByte(if (directionRight) 1 else 0)
            out.writeInt(maxFps)
            out.writeByte(if (isPillarboxDetectionEnabled) 1 else 0)
            out.writeByte(if (isLetterboxCropEnabled) 1 else 0)
            out.writeByte(if (isDirectionalBlurEnabled) 1 else 0)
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
        const val DEFAULT_SURFACE_COPY_FPS = 30
        const val SURFACE_ERROR_BACKOFF_MS = 300L
        const val SURFACE_IDLE_DELAY_MS = 1000L
        const val SURFACE_IDLE_INTERVAL_MS = 150L
    }
}
