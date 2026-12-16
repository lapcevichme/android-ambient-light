package io.github.lapcevichme.ambientlight

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Core lifecycle, off-main-thread processing pipeline, and renderer coordinator for AmbientLight.
 *
 * All CPU pixel analysis ([LetterboxDetector], [TemporalSmoother], [DominantColorTracker], and
 * [FallbackAmbientRenderer]) runs on a dedicated worker [HandlerThread] started lazily and cleanly
 * torn down by [release]. UI callbacks ([onFrameReady], [onDominantColorChanged],
 * [onDetectedCropChanged]) are guaranteed to be invoked on the Main Thread.
 */
public class AmbientEngine internal constructor(
    initialConfig: AmbientConfig,
    private val workerDispatcherOverride: ((Runnable) -> Unit)?,
    private val mainDispatcherOverride: ((Runnable) -> Unit)?,
) {
    public constructor(
        initialConfig: AmbientConfig = AmbientConfig.Default,
    ) : this(initialConfig, null, null)

    // Worker-owned pipeline instances (no locks inside hot pixel loops)
    private val letterboxDetector = LetterboxDetector()
    private val temporalSmoother = TemporalSmoother(initialConfig.flickerReduction)
    private val dominantColorTracker = DominantColorTracker()
    private val fallbackRenderer = FallbackAmbientRenderer()
    private val renderer = AmbientRenderer(fallbackRenderer)

    // Lazy worker HandlerThread (can restart cleanly if reused after release())
    private val workerLock = Any()
    private var workerThread: HandlerThread? = null
    private var workerHandlerInstance: Handler? = null

    private val mainHandler: Handler? by lazy {
        if (mainDispatcherOverride != null) null else Handler(Looper.getMainLooper())
    }

    // Shared atomic / volatile state across Main & Worker threads
    @Volatile
    private var currentConfig: AmbientConfig = initialConfig

    @Volatile
    private var paused: Boolean = false

    @Volatile
    private var isBarDetectionSettledFlag: Boolean = true

    @Volatile
    private var forceFallbackBuffer: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU

    private val framesProcessedCounter = AtomicLong(0L)
    private val detectedCropRef = AtomicReference(AmbientCropBounds.None)
    private val targetCropRef = AtomicReference(AmbientCropBounds.None)
    private val dominantColorRef = AtomicReference<Int?>(null)
    private val renderSnapshotRef = AtomicReference<AmbientRenderSnapshot?>(null)
    private val reprojectScheduled = AtomicBoolean(false)

    // Layout bounds & viewport size (written from Main/Compose, read by worker for fallback projection)
    @Volatile
    private var hasSourceBounds: Boolean = false
    @Volatile
    private var sourceLeft: Float = 0f
    @Volatile
    private var sourceTop: Float = 0f
    @Volatile
    private var sourceRight: Float = 0f
    @Volatile
    private var sourceBottom: Float = 0f
    @Volatile
    private var viewportWidth: Int = 0
    @Volatile
    private var viewportHeight: Int = 0

    // Caller-side preallocated 2-slot coalescing Bitmaps for submitFrame(Bitmap) (guarded by submitLock).
    // Caller never writes to workerReadingSlot, and worker drains pendingSubmitSlot without racing.
    private val submitLock = Any()
    private val submitDownscaleBitmap = arrayOfNulls<Bitmap>(2)
    private val submitDownscaleCanvas = arrayOfNulls<Canvas>(2)
    private var workerReadingSlot = -1
    private var pendingSubmitSlot = -1
    private var pendingSubmitW = 0
    private var pendingSubmitH = 0
    private var pendingSubmitTimeMs = 0L
    private var submitWorkerScheduled = false
    private val submitSrcRect = Rect()
    private val submitDstRect = Rect()
    private val submitScalePaint = Paint(Paint.FILTER_BITMAP_FLAG)

    // Worker-only scratch & retained last frame for coalesced paused/static re-projection
    private var workerSubmitPixels = IntArray(0)
    private var lastFramePixels = IntArray(0)
    private var lastFrameWidth = 0
    private var lastFrameHeight = 0
    private var lastFrameCrop = AmbientCropBounds.None
    private var lastFrameAgslBitmap: Bitmap? = null
    private var agslTextureGeneration = 0L
    private val workerGlowBoundsScratch = RectF()

    // Attached source (Main Thread)
    private var attachedSource: AmbientFrameSource? = null

    public var config: AmbientConfig
        get() = currentConfig
        set(value) {
            val prev = currentConfig
            if (prev == value) return
            currentConfig = value
            onConfigUpdated(prev, value)
        }

    public val framesProcessed: Long
        get() = framesProcessedCounter.get()

    public val detectedCrop: AmbientCropBounds
        get() = detectedCropRef.get()

    public val dominantColor: Int?
        get() = dominantColorRef.get()

    public var onFrameReady: (() -> Unit)? = null
    public var onDominantColorChanged: ((Int) -> Unit)? = null
    public var onDetectedCropChanged: ((AmbientCropBounds) -> Unit)? = null

    private val sink = object : AmbientFrameSink {
        override val workerHandler: Handler
            get() = ensureWorkerHandler()

        override val config: AmbientConfig
            get() = currentConfig

        override fun isBarDetectionSettled(): Boolean = isBarDetectionSettledFlag

        override fun submitPixelsFromWorker(pixels: IntArray, width: Int, height: Int, timestampMs: Long) {
            processPixelsOnWorker(pixels, width, height, timestampMs)
        }

        override fun submitBitmap(bitmap: Bitmap) {
            submitFrame(bitmap)
        }

        override fun updateSourceBounds(left: Float, top: Float, right: Float, bottom: Float) {
            this@AmbientEngine.updateSourceBounds(left, top, right, bottom)
        }
    }

    public fun attachSource(source: AmbientFrameSource) {
        if (attachedSource === source) return
        attachedSource?.detach()
        attachedSource = source
        source.attach(sink)
        if (paused) {
            source.setPaused(true)
        }
        val crop = targetCropRef.get()
        if (!crop.isEmpty) {
            source.onCropChanged(crop, isEffectiveFullCropEnabled(currentConfig))
        }
    }

    public fun detachSource(source: AmbientFrameSource? = null) {
        val current = attachedSource ?: return
        if (source != null && current !== source) return
        attachedSource = null
        current.detach()
    }

    /**
     * Submits a [Bitmap] frame (e.g., from a video view, album art, or custom renderer).
     *
     * Handles `Bitmap.Config.HARDWARE` (API 26+) and arbitrary high-resolution bitmaps safely by
     * copying/downscaling into a preallocated software ping-pong buffer on the caller side before
     * handing off `getPixels()` and analysis to the worker thread. Never retains a reference to
     * [bitmap].
     */
    public fun submitFrame(bitmap: Bitmap) {
        if (!currentConfig.isEnabled || bitmap.isRecycled) return
        val srcW = bitmap.width
        val srcH = bitmap.height
        if (srcW <= 0 || srcH <= 0) return

        val shouldScheduleWorker: Boolean
        synchronized(submitLock) {
            val isHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                bitmap.config == Bitmap.Config.HARDWARE
            val needsDownscale = srcW > MAX_SUBMIT_WIDTH || srcH > MAX_SUBMIT_HEIGHT
            val targetW = if (needsDownscale) MAX_SUBMIT_WIDTH else srcW
            val targetH = if (needsDownscale) MAX_SUBMIT_HEIGHT else srcH

            // Pick whichever slot the worker is NOT currently reading so rapid submitFrame() bursts never tear.
            val idx = if (workerReadingSlot == 0) 1 else 0

            val existing = submitDownscaleBitmap[idx]
            if (existing == null || existing.width != targetW || existing.height != targetH || existing.isRecycled) {
                val created = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                submitDownscaleBitmap[idx] = created
                submitDownscaleCanvas[idx] = Canvas(created)
            }
            val dstCanvas = submitDownscaleCanvas[idx]!!

            val softwareSource: Bitmap? = if (isHardware) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                bitmap
            }
            if (softwareSource == null) return
            try {
                submitSrcRect.set(0, 0, srcW, srcH)
                submitDstRect.set(0, 0, targetW, targetH)
                dstCanvas.drawBitmap(softwareSource, submitSrcRect, submitDstRect, submitScalePaint)
            } finally {
                if (isHardware) {
                    softwareSource.recycle()
                }
            }

            pendingSubmitSlot = idx
            pendingSubmitW = targetW
            pendingSubmitH = targetH
            pendingSubmitTimeMs = currentTimeMs()
            shouldScheduleWorker = !submitWorkerScheduled
            if (shouldScheduleWorker) {
                submitWorkerScheduled = true
            }
        }

        if (shouldScheduleWorker) {
            postToWorker { drainPendingSubmittedFramesOnWorker() }
        }
    }

    private fun drainPendingSubmittedFramesOnWorker() {
        val slot: Int
        val bmp: Bitmap?
        val targetW: Int
        val targetH: Int
        val timestampMs: Long
        synchronized(submitLock) {
            slot = pendingSubmitSlot
            if (slot < 0) {
                workerReadingSlot = -1
                submitWorkerScheduled = false
                return
            }
            pendingSubmitSlot = -1
            workerReadingSlot = slot
            bmp = submitDownscaleBitmap[slot]
            targetW = pendingSubmitW
            targetH = pendingSubmitH
            timestampMs = pendingSubmitTimeMs
        }

        var completedNormally = false
        var reschedule = false
        try {
            val validPixels = try {
                if (bmp != null && !bmp.isRecycled && targetW > 0 && targetH > 0) {
                    val pixelCount = targetW * targetH
                    if (workerSubmitPixels.size != pixelCount) {
                        workerSubmitPixels = IntArray(pixelCount)
                    }
                    bmp.getPixels(workerSubmitPixels, 0, targetW, 0, 0, targetW, targetH)
                    true
                } else {
                    false
                }
            } finally {
                synchronized(submitLock) {
                    workerReadingSlot = -1
                }
            }

            if (validPixels) {
                processPixelsOnWorker(workerSubmitPixels, targetW, targetH, timestampMs)
            }
            completedNormally = true
        } finally {
            synchronized(submitLock) {
                // Process at most one frame per Looper turn so config/reset/release messages are never starved.
                // On abnormal exit, always clear submitWorkerScheduled so future submitFrame() calls recover.
                if (completedNormally && pendingSubmitSlot >= 0) {
                    reschedule = true
                } else {
                    submitWorkerScheduled = false
                }
            }
        }

        if (reschedule) {
            postToWorker { drainPendingSubmittedFramesOnWorker() }
        }
    }

    public fun updateSourceBounds(left: Float, top: Float, right: Float, bottom: Float) {
        if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite()) return
        if (hasSourceBounds &&
            left == sourceLeft &&
            top == sourceTop &&
            right == sourceRight &&
            bottom == sourceBottom
        ) {
            return
        }
        hasSourceBounds = true
        sourceLeft = left
        sourceTop = top
        sourceRight = right
        sourceBottom = bottom

        if (currentConfig.isEnabled && renderSnapshotRef.get() != null) {
            if (forceFallbackBuffer) {
                scheduleReprojection()
            } else {
                // AGSL reads live bounds directly in draw(); avoid a 1-frame worker round-trip during scroll/drag.
                dispatchToMain { onFrameReady?.invoke() }
            }
        }
    }

    public fun setPaused(paused: Boolean) {
        if (this.paused == paused) return
        this.paused = paused
        attachedSource?.setPaused(paused)
    }

    public fun reset() {
        detectedCropRef.set(AmbientCropBounds.None)
        targetCropRef.set(AmbientCropBounds.None)
        dominantColorRef.set(null)
        renderSnapshotRef.set(null)
        isBarDetectionSettledFlag = true

        postToWorker {
            letterboxDetector.reset()
            temporalSmoother.reset()
            dominantColorTracker.reset()
            lastFrameWidth = 0
            lastFrameHeight = 0
            lastFrameCrop = AmbientCropBounds.None
            lastFrameAgslBitmap = null
        }

        dispatchToMain {
            attachedSource?.onCropChanged(AmbientCropBounds.None, applyViewClip = false)
            onDetectedCropChanged?.invoke(AmbientCropBounds.None)
            onFrameReady?.invoke()
        }
    }

    public fun draw(canvas: Canvas, width: Int, height: Int) {
        if (!currentConfig.isEnabled || width <= 0 || height <= 0) return
        val sizeChanged = width != viewportWidth || height != viewportHeight
        if (sizeChanged) {
            viewportWidth = width
            viewportHeight = height
        }

        val snapshot = renderSnapshotRef.get()
        val isSoftwareCanvas = !canvas.isHardwareAccelerated
        val needsFallback = isSoftwareCanvas || !renderer.isAgslAvailable
        if (needsFallback && !forceFallbackBuffer) {
            forceFallbackBuffer = true
            if (snapshot != null && snapshot.fallbackBitmap == null) {
                scheduleReprojection()
            }
        } else if (sizeChanged && needsFallback && snapshot != null) {
            scheduleReprojection()
        }

        renderer.draw(
            canvas = canvas,
            width = width,
            height = height,
            snapshot = snapshot,
            liveHasSourceBounds = hasSourceBounds,
            liveSourceLeft = sourceLeft,
            liveSourceTop = sourceTop,
            liveSourceRight = sourceRight,
            liveSourceBottom = sourceBottom,
        )
    }

    public fun release() {
        detachSource()
        renderSnapshotRef.set(null)
        renderer.release()
        synchronized(submitLock) {
            pendingSubmitSlot = -1
            workerReadingSlot = -1
            submitWorkerScheduled = false
            submitDownscaleBitmap[0] = null
            submitDownscaleBitmap[1] = null
            submitDownscaleCanvas[0] = null
            submitDownscaleCanvas[1] = null
        }
        synchronized(workerLock) {
            val handler = workerHandlerInstance
            val thread = workerThread
            workerHandlerInstance = null
            workerThread = null
            handler?.removeCallbacksAndMessages(null)
            handler?.post {
                temporalSmoother.releaseBuffers()
                fallbackRenderer.releaseBuffers()
                letterboxDetector.reset()
                dominantColorTracker.reset()
                workerSubmitPixels = IntArray(0)
                lastFramePixels = IntArray(0)
                lastFrameWidth = 0
                lastFrameHeight = 0
                lastFrameAgslBitmap = null
            }
            thread?.quitSafely()
        }
    }

    @VisibleForTesting
    internal fun disableShaderForTesting() {
        renderer.disableShaderForTesting()
        forceFallbackBuffer = true
        if (renderSnapshotRef.get() != null) {
            scheduleReprojection()
        }
    }

    @VisibleForTesting
    internal fun submitPixelsForTesting(pixels: IntArray, width: Int, height: Int, timestampMs: Long) {
        postToWorker {
            processPixelsOnWorker(pixels, width, height, timestampMs)
        }
    }

    private fun onConfigUpdated(prev: AmbientConfig, next: AmbientConfig) {
        val barsDisabledHoriz = !next.detectLetterbox && prev.detectLetterbox
        val barsDisabledVert = !next.detectPillarbox && prev.detectPillarbox
        val barsEnabledNow = (next.detectLetterbox && !prev.detectLetterbox) ||
            (next.detectPillarbox && !prev.detectPillarbox)

        postToWorker {
            temporalSmoother.flickerReductionPercent = next.flickerReduction
            if (barsDisabledHoriz) letterboxDetector.resetHorizontal()
            if (barsDisabledVert) letterboxDetector.resetVertical()
            if (barsEnabledNow) letterboxDetector.invalidateThrottle()
        }

        val source = attachedSource
        if (!next.isEnabled) {
            source?.onCropChanged(AmbientCropBounds.None, applyViewClip = false)
            dispatchToMain { onFrameReady?.invoke() }
            return
        }

        if (prev.isEnabled != next.isEnabled ||
            prev.detectLetterbox != next.detectLetterbox ||
            prev.detectPillarbox != next.detectPillarbox ||
            prev.cropLetterbox != next.cropLetterbox
        ) {
            val targetCrop = targetCropRef.get()
            source?.onCropChanged(targetCrop, isEffectiveFullCropEnabled(next))
            if (source is SurfaceViewFrameSource) {
                source.wakeUp()
            } else if (source is TextureViewFrameSource && (!prev.isEnabled || barsEnabledNow)) {
                source.captureNow()
            }
        } else if (prev.maxFps != next.maxFps && source is SurfaceViewFrameSource) {
            source.wakeUp()
        }

        if (renderSnapshotRef.get() != null) {
            scheduleReprojection()
        }
    }

    private fun scheduleReprojection() {
        if (!reprojectScheduled.compareAndSet(false, true)) return
        postToWorker {
            reprojectScheduled.set(false)
            reprojectLastFrameOnWorker()
        }
    }

    private fun reprojectLastFrameOnWorker() {
        val cfg = currentConfig
        if (!cfg.isEnabled) return
        val w = lastFrameWidth
        val h = lastFrameHeight
        if (w <= 0 || h <= 0 || lastFramePixels.size < w * h) return

        val anyBarDetection = cfg.detectLetterbox || cfg.detectPillarbox
        val fullCrop = isEffectiveFullCropEnabled(cfg)
        val targetCrop = if (anyBarDetection) letterboxDetector.targetCropBounds else AmbientCropBounds.None
        isBarDetectionSettledFlag = !anyBarDetection || letterboxDetector.isSettled
        val activeCrop = when {
            !anyBarDetection -> AmbientCropBounds.None
            fullCrop -> targetCrop
            else -> letterboxDetector.currentCropBounds
        }
        val prevCrop = detectedCropRef.getAndSet(activeCrop)
        val prevTarget = targetCropRef.getAndSet(targetCrop)
        val cropChanged = prevCrop != activeCrop
        val targetCropChanged = prevTarget != targetCrop
        lastFrameCrop = activeCrop
        publishSnapshotFromWorker(
            cfg = cfg,
            activeCrop = activeCrop,
            fullCrop = fullCrop,
            agslBitmap = lastFrameAgslBitmap,
            agslTextureGeneration = agslTextureGeneration,
            fallbackSourcePixels = lastFramePixels,
            frameWidth = w,
            frameHeight = h,
        )
        dispatchToMain {
            if (targetCropChanged) {
                attachedSource?.onCropChanged(targetCrop, fullCrop)
            }
            if (cropChanged) {
                onDetectedCropChanged?.invoke(activeCrop)
            }
            onFrameReady?.invoke()
        }
    }

    private fun processPixelsOnWorker(pixels: IntArray, w: Int, h: Int, timestampMs: Long) {
        val cfg = currentConfig
        if (!cfg.isEnabled || w <= 0 || h <= 0 || pixels.size < w * h) return

        temporalSmoother.flickerReductionPercent = cfg.flickerReduction
        val anyBarDetection = cfg.detectLetterbox || cfg.detectPillarbox
        val crop = if (anyBarDetection) {
            letterboxDetector.detectPixels(
                pixels, w, h, timestampMs,
                detectHorizontal = cfg.detectLetterbox,
                detectVertical = cfg.detectPillarbox,
            )
        } else {
            AmbientCropBounds.None
        }
        val targetCrop = if (anyBarDetection) letterboxDetector.targetCropBounds else AmbientCropBounds.None
        isBarDetectionSettledFlag = !anyBarDetection || letterboxDetector.isSettled

        val fullCrop = isEffectiveFullCropEnabled(cfg)
        val activeCrop = if (fullCrop) targetCrop else crop

        val prevCrop = detectedCropRef.getAndSet(activeCrop)
        val prevTarget = targetCropRef.getAndSet(targetCrop)
        val cropChanged = prevCrop != activeCrop
        val targetCropChanged = prevTarget != targetCrop

        val useAgslBitmap = !forceFallbackBuffer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val agslBitmap: Bitmap?
        val smoothedPixels: IntArray
        if (useAgslBitmap) {
            agslBitmap = temporalSmoother.smoothPixels(pixels, w, h, timestampMs)
            agslTextureGeneration++
            smoothedPixels = if (cfg.flickerReduction <= 0) pixels else temporalSmoother.lastSmoothedPixels
        } else {
            agslBitmap = null
            temporalSmoother.smoothPixelsOnly(pixels, w, h, timestampMs)
            smoothedPixels = temporalSmoother.lastSmoothedPixels
        }

        // Retain latest smoothed pixels on worker for coalesced paused/static re-projection
        val pixelCount = w * h
        if (lastFramePixels.size != pixelCount) {
            lastFramePixels = IntArray(pixelCount)
        }
        System.arraycopy(smoothedPixels, 0, lastFramePixels, 0, pixelCount)
        lastFrameWidth = w
        lastFrameHeight = h
        lastFrameCrop = activeCrop
        lastFrameAgslBitmap = agslBitmap

        publishSnapshotFromWorker(
            cfg = cfg,
            activeCrop = activeCrop,
            fullCrop = fullCrop,
            agslBitmap = agslBitmap,
            agslTextureGeneration = agslTextureGeneration,
            fallbackSourcePixels = lastFramePixels,
            frameWidth = w,
            frameHeight = h,
        )

        framesProcessedCounter.incrementAndGet()

        val newDominantColor = dominantColorTracker.update(
            pixels = lastFramePixels,
            width = w,
            height = h,
            crop = activeCrop,
            frameTimeMs = timestampMs,
        )
        if (newDominantColor != null) {
            dominantColorRef.set(newDominantColor)
        }

        dispatchToMain {
            if (targetCropChanged) {
                attachedSource?.onCropChanged(targetCrop, fullCrop)
            }
            if (cropChanged) {
                onDetectedCropChanged?.invoke(activeCrop)
            }
            if (newDominantColor != null) {
                onDominantColorChanged?.invoke(newDominantColor)
            }
            onFrameReady?.invoke()
        }
    }

    private fun publishSnapshotFromWorker(
        cfg: AmbientConfig,
        activeCrop: AmbientCropBounds,
        fullCrop: Boolean,
        agslBitmap: Bitmap?,
        agslTextureGeneration: Long,
        fallbackSourcePixels: IntArray,
        frameWidth: Int,
        frameHeight: Int,
    ) {
        val hasBounds = hasSourceBounds
        val sLeft = sourceLeft
        val sTop = sourceTop
        val sRight = sourceRight
        val sBottom = sourceBottom

        var fallbackBitmap: Bitmap? = null
        var fbLeft = 0f
        var fbTop = 0f
        var fbRight = 0f
        var fbBottom = 0f

        if (forceFallbackBuffer || agslBitmap == null) {
            val vpW = if (viewportWidth > 0) viewportWidth else (sRight - sLeft).toInt().coerceAtLeast(frameWidth)
            val vpH = if (viewportHeight > 0) viewportHeight else (sBottom - sTop).toInt().coerceAtLeast(frameHeight)
            AmbientRenderer.computeGlowBounds(
                outRect = workerGlowBoundsScratch,
                viewportWidth = vpW,
                viewportHeight = vpH,
                config = cfg,
                hasSourceBounds = hasBounds,
                sourceLeft = sLeft,
                sourceTop = sTop,
                sourceRight = sRight,
                sourceBottom = sBottom,
            )
            if (!workerGlowBoundsScratch.isEmpty) {
                fallbackBitmap = fallbackRenderer.renderToBuffer(
                    glowBounds = workerGlowBoundsScratch,
                    hasVideoPosition = hasBounds,
                    playerLeft = sLeft,
                    playerTop = sTop,
                    playerRight = sRight,
                    playerBottom = sBottom,
                    framePixels = fallbackSourcePixels,
                    frameWidth = frameWidth,
                    frameHeight = frameHeight,
                    crop = activeCrop,
                    config = cfg,
                    directionalBlurStrength = AmbientRenderer.computeDirectionalBlurStrength(cfg),
                    isFullCropEnabled = fullCrop,
                )
                fbLeft = workerGlowBoundsScratch.left
                fbTop = workerGlowBoundsScratch.top
                fbRight = workerGlowBoundsScratch.right
                fbBottom = workerGlowBoundsScratch.bottom
            }
        }

        renderSnapshotRef.set(
            AmbientRenderSnapshot(
                config = cfg,
                crop = activeCrop,
                isFullCropEnabled = fullCrop,
                agslBitmap = agslBitmap,
                agslTextureGeneration = agslTextureGeneration,
                fallbackBitmap = fallbackBitmap,
                fallbackGlowLeft = fbLeft,
                fallbackGlowTop = fbTop,
                fallbackGlowRight = fbRight,
                fallbackGlowBottom = fbBottom,
                hasSourceBounds = hasBounds,
                sourceLeft = sLeft,
                sourceTop = sTop,
                sourceRight = sRight,
                sourceBottom = sBottom,
            )
        )
    }

    private fun isEffectiveFullCropEnabled(cfg: AmbientConfig): Boolean {
        if (!cfg.cropLetterbox || !cfg.isEnabled) return false
        if (!cfg.detectLetterbox && !cfg.detectPillarbox) return false
        if (attachedSource is SurfaceViewFrameSource && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false
        }
        return true
    }

    private fun ensureWorkerHandler(): Handler {
        synchronized(workerLock) {
            val existing = workerHandlerInstance
            if (existing != null && workerThread?.isAlive == true) {
                return existing
            }
            val thread = HandlerThread("AmbientLightWorker").apply { start() }
            val handler = Handler(thread.looper)
            workerThread = thread
            workerHandlerInstance = handler
            return handler
        }
    }

    private fun postToWorker(action: () -> Unit) {
        val override = workerDispatcherOverride
        if (override != null) {
            override.invoke(Runnable(action))
            return
        }
        ensureWorkerHandler().post(action)
    }

    private fun dispatchToMain(action: () -> Unit) {
        val override = mainDispatcherOverride
        if (override != null) {
            override.invoke(Runnable(action))
            return
        }
        val handler = mainHandler
        if (handler == null || Looper.myLooper() === Looper.getMainLooper()) {
            action()
        } else {
            handler.post(action)
        }
    }

    private fun currentTimeMs(): Long =
        if (workerDispatcherOverride != null) System.nanoTime() / 1_000_000L else SystemClock.uptimeMillis()

    private companion object {
        private const val MAX_SUBMIT_WIDTH = 128
        private const val MAX_SUBMIT_HEIGHT = 72
    }
}
