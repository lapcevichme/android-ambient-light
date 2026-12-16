package io.github.lapcevichme.ambientlight

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Parcel
import android.os.Parcelable
import android.util.AttributeSet
import android.view.SurfaceView
import android.view.View
import androidx.annotation.VisibleForTesting
import io.github.lapcevichme.ambientlight.core.R

/**
 * Classic Android [View] backdrop rendering dynamic ambient light glow behind a video or image.
 *
 * Thin wrapper around [AmbientEngine] that parses XML attributes, persists [AmbientConfig] via
 * [onSaveInstanceState] / [onRestoreInstanceState], and automatically pauses/resumes capture
 * with window and view visibility.
 */
public class AmbientBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private lateinit var engine: AmbientEngine
    private val locationScratch = IntArray(2)
    private val scaleScratch = FloatArray(2)
    private var hostWindowVisible = true

    private val originProvider = AmbientOriginProvider { outOrigin ->
        if (!isAttachedToWindow || width <= 0 || height <= 0) return@AmbientOriginProvider false
        getLocationInWindow(locationScratch)
        ViewBoundsTracker.computeCumulativeScale(this, scaleScratch)
        outOrigin[0] = locationScratch[0].toFloat()
        outOrigin[1] = locationScratch[1].toFloat()
        outOrigin[2] = scaleScratch[0]
        outOrigin[3] = scaleScratch[1]
        true
    }

    private var attachedSource: AmbientFrameSource? = null
    private var activeSurfaceSource: SurfaceViewFrameSource? = null
    private var activeTextureSource: TextureViewFrameSource? = null

    public var config: AmbientConfig
        get() = engine.config
        set(value) {
            engine.config = value
        }

    public val framesProcessed: Long
        get() = engine.framesProcessed

    public val detectedCrop: AmbientCropBounds
        get() = engine.detectedCrop

    public val dominantColor: Int?
        get() = engine.dominantColor

    public var onDominantColorChanged: ((Int) -> Unit)?
        get() = engine.onDominantColorChanged
        set(value) {
            engine.onDominantColorChanged = value
        }

    public var onDetectedCropChanged: ((AmbientCropBounds) -> Unit)?
        get() = engine.onDetectedCropChanged
        set(value) {
            engine.onDetectedCropChanged = value
        }

    init {
        setWillNotDraw(false)
        val initialConfig = parseAttrs(context, attrs, defStyleAttr)
        engine = AmbientEngine(initialConfig).apply {
            onFrameReady = { postInvalidateOnAnimation() }
        }
    }

    public fun applyConfig(config: AmbientConfig) {
        engine.config = config
    }

    public fun toConfig(): AmbientConfig = engine.config

    public fun attachSource(source: AmbientFrameSource) {
        attachedSource = source
        activeSurfaceSource = null
        activeTextureSource = null
        engine.attachSource(source)
        updateEnginePausedState()
    }

    public fun detachSource(source: AmbientFrameSource? = null) {
        if (source == null || source === attachedSource) attachedSource = null
        if (source == null || source === activeSurfaceSource) activeSurfaceSource = null
        if (source == null || source === activeTextureSource) activeTextureSource = null
        engine.detachSource(source)
    }

    @JvmOverloads
    public fun attachSurfaceView(
        surfaceView: SurfaceView,
        downsampleWidth: Int = 128,
        downsampleHeight: Int = 72,
    ) {
        val source = SurfaceViewFrameSource(
            surfaceView = surfaceView,
            backdropOriginProvider = originProvider,
            trackBounds = true,
            downsampleWidth = downsampleWidth,
            downsampleHeight = downsampleHeight,
        )
        attachedSource = source
        activeTextureSource = null
        activeSurfaceSource = source
        engine.attachSource(source)
        updateEnginePausedState()
    }

    @JvmOverloads
    public fun detachSurfaceView(surfaceView: SurfaceView? = null) {
        val current = activeSurfaceSource ?: return
        if (surfaceView != null && current.surfaceView !== surfaceView) return
        if (attachedSource === current) attachedSource = null
        activeSurfaceSource = null
        engine.detachSource(current)
    }

    @JvmOverloads
    public fun attachTextureView(
        textureView: InterceptingTextureView,
        downsampleWidth: Int = 128,
        downsampleHeight: Int = 72,
    ) {
        val source = TextureViewFrameSource(
            textureView = textureView,
            backdropOriginProvider = originProvider,
            trackBounds = true,
            downsampleWidth = downsampleWidth,
            downsampleHeight = downsampleHeight,
        )
        attachedSource = source
        activeSurfaceSource = null
        activeTextureSource = source
        engine.attachSource(source)
        updateEnginePausedState()
    }

    @JvmOverloads
    public fun detachTextureView(textureView: InterceptingTextureView? = null) {
        val current = activeTextureSource ?: return
        if (textureView != null && current.textureView !== textureView) return
        if (attachedSource === current) attachedSource = null
        activeTextureSource = null
        engine.detachSource(current)
    }

    public fun submitFrame(bitmap: Bitmap) {
        engine.submitFrame(bitmap)
    }

    public fun updateSourceBounds(left: Float, top: Float, right: Float, bottom: Float) {
        engine.updateSourceBounds(left, top, right, bottom)
    }

    public fun reset() {
        engine.reset()
    }

    @VisibleForTesting
    internal fun disableShaderForTesting() {
        engine.disableShaderForTesting()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        hostWindowVisible = windowVisibility == VISIBLE
        attachedSource?.let { engine.attachSource(it) }
        updateEnginePausedState()
    }

    override fun onDetachedFromWindow() {
        engine.setPaused(true)
        engine.release()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateEnginePausedState()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        hostWindowVisible = visibility == VISIBLE
        updateEnginePausedState()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        engine.draw(canvas, width, height)
    }

    override fun onSaveInstanceState(): Parcelable? {
        val superState = super.onSaveInstanceState() ?: return null
        return SavedState(superState, engine.config)
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        if (state !is SavedState) {
            super.onRestoreInstanceState(state)
            return
        }
        super.onRestoreInstanceState(state.superState)
        engine.config = state.config
    }

    private fun updateEnginePausedState() {
        if (!::engine.isInitialized) return
        val visible = ViewBoundsTracker.isViewVisibleToUser(
            isAttachedToWindow = isAttachedToWindow,
            isShown = isShown,
            windowVisibility = windowVisibility,
            lastReportedWindowVisible = hostWindowVisible,
        )
        engine.setPaused(!visible)
    }

    private fun parseAttrs(context: Context, attrs: AttributeSet?, defStyleAttr: Int): AmbientConfig {
        if (attrs == null) return AmbientConfig.Default
        val defaults = AmbientConfig.Default
        val typedArray = context.obtainStyledAttributes(attrs, R.styleable.AmbientBackdropView, defStyleAttr, 0)
        return try {
            AmbientConfig {
                isEnabled = typedArray.getBoolean(R.styleable.AmbientBackdropView_ambientEnabled, defaults.isEnabled)
                blur = typedArray.getFloat(R.styleable.AmbientBackdropView_ambientBlur, defaults.blur)
                brightness = typedArray.getFloat(R.styleable.AmbientBackdropView_ambientBrightness, defaults.brightness)
                vibrance = typedArray.getFloat(R.styleable.AmbientBackdropView_ambientVibrance, defaults.vibrance)
                contrast = typedArray.getFloat(R.styleable.AmbientBackdropView_ambientContrast, defaults.contrast)
                spreadLimit = typedArray.getFloat(R.styleable.AmbientBackdropView_ambientSpreadLimit, defaults.spreadLimit)
                edgeSize = typedArray.getFloat(R.styleable.AmbientBackdropView_ambientEdgeSize, defaults.edgeSize)
                flickerReduction = typedArray.getInt(
                    R.styleable.AmbientBackdropView_ambientFlickerReduction,
                    defaults.flickerReduction,
                )
                isOledMode = typedArray.getBoolean(R.styleable.AmbientBackdropView_ambientOledMode, defaults.isOledMode)
                detectLetterbox = typedArray.getBoolean(
                    R.styleable.AmbientBackdropView_ambientDetectLetterbox,
                    defaults.detectLetterbox,
                )
                detectPillarbox = typedArray.getBoolean(
                    R.styleable.AmbientBackdropView_ambientDetectPillarbox,
                    defaults.detectPillarbox,
                )
                cropLetterbox = typedArray.getBoolean(
                    R.styleable.AmbientBackdropView_ambientCropLetterbox,
                    defaults.cropLetterbox,
                )
                fadeStart = typedArray.getFloat(R.styleable.AmbientBackdropView_ambientFadeStart, defaults.fadeStart)
                fadeCurve = typedArray.getFloat(R.styleable.AmbientBackdropView_ambientFadeCurve, defaults.fadeCurve)
                directions = AmbientDirections(
                    top = typedArray.getBoolean(R.styleable.AmbientBackdropView_ambientDirectionTop, defaults.directions.top),
                    right = typedArray.getBoolean(R.styleable.AmbientBackdropView_ambientDirectionRight, defaults.directions.right),
                    bottom = typedArray.getBoolean(R.styleable.AmbientBackdropView_ambientDirectionBottom, defaults.directions.bottom),
                    left = typedArray.getBoolean(R.styleable.AmbientBackdropView_ambientDirectionLeft, defaults.directions.left),
                )
                maxFps = typedArray.getInt(R.styleable.AmbientBackdropView_ambientMaxFps, defaults.maxFps)
                directionalBlur = typedArray.getBoolean(
                    R.styleable.AmbientBackdropView_ambientDirectionalBlur,
                    defaults.directionalBlur,
                )
            }
        } finally {
            typedArray.recycle()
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
}
