package com.lapcevichme.ambientlight.ambient

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.View.OnLayoutChangeListener
import android.view.ViewTreeObserver
import androidx.core.graphics.createBitmap
import com.lapcevichme.ambientlight.player.InterceptingTextureView
import java.lang.ref.WeakReference
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Manages video view attachment ([InterceptingTextureView] and [SurfaceView]), frame capture
 * (synchronous `TextureView.getBitmap` or asynchronous `PixelCopy` on a background [HandlerThread]
 * with idle backoff), layout/scroll coordinate synchronization, and `View.setClipBounds` for bar clipping.
 */
internal class VideoCaptureController(
    private val hostView: View,
    private val isAmbientEnabled: () -> Boolean,
    private val isEffectiveFullCropEnabled: () -> Boolean,
    private val isBarDetectionSettled: () -> Boolean,
    private val maxFpsProvider: () -> Int,
    private val onVideoPositionChanged: (Float, Float, Float, Float) -> Unit,
    private val onFrameCaptured: (Bitmap) -> Unit,
    private val onPixelsCaptured: (IntArray, Int, Int) -> Unit
) {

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
    private var hostWindowVisible = true
    private var pendingOverwriteExisting = false
    private var lastCapturedFrameTimeNs = 0L
    private val videoLocation = IntArray(2)
    private val backdropLocation = IntArray(2)
    private val videoScaleScratch = FloatArray(2)
    private val hostScaleScratch = FloatArray(2)
    private val relativeRectScratch = FloatArray(4)
    private val videoClipRect = Rect()
    private val clipCoordsScratch = IntArray(4)
    private var hasAppliedVideoClip = false
    private var lastClippedWidth = -1
    private var lastClippedHeight = -1
    private var lastClippedCrop: CropBounds? = null
    private var lastAppliedTargetCrop: CropBounds = CropBounds()

    // SurfaceView PixelCopy state (asynchronous capture on a dedicated HandlerThread)
    private var surfaceHolderCallback: SurfaceHolder.Callback? = null
    private var pixelCopyThread: HandlerThread? = null
    private var pixelCopyHandler: Handler? = null
    private val surfaceCopyBuffers = arrayOfNulls<Bitmap>(2)
    private val surfaceCopyPixelBuffers = arrayOfNulls<IntArray>(2)
    private var surfaceCopyBufferIndex = 0
    private var surfaceCopyInFlight = false
    private var surfaceCopyInFlightSessionId = -1
    private var surfaceCopyScheduled = false
    private var surfaceCopySessionId = 0
    private var hasSurfaceFrameHash = false
    private var lastSurfaceFrameHash = 0L
    private var staticSurfaceSinceMs = 0L
    private var hasPositionSignature = false
    private var lastVideoSignature = 0L
    private var lastHostSignature = 0L
    private val syncCoordinatesRunnable = Runnable { syncAttachedVideoCoordinates() }
    private val surfaceCopyRunnable = Runnable {
        surfaceCopyScheduled = false
        requestSurfacePixelCopy()
    }

    val isAttachedToSurfaceView: Boolean
        get() = attachedVideoViewRef?.get() is SurfaceView

    private fun isHostVisible(): Boolean =
        isViewVisibleToUser(
            isAttachedToWindow = hostView.isAttachedToWindow,
            isShown = hostView.isShown,
            windowVisibility = hostView.windowVisibility,
            lastReportedWindowVisible = hostWindowVisible
        )

    fun attachTextureView(
        textureView: InterceptingTextureView,
        downsampleWidth: Int,
        downsampleHeight: Int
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

        if (hostView.isAttachedToWindow) {
            registerAttachedListeners(overwriteExisting = true)
            syncAttachedVideoCoordinates()
            captureAttachedFrame()
            hostView.post(syncCoordinatesRunnable)
        }
    }

    fun detachTextureView(textureView: InterceptingTextureView? = null) {
        val current = attachedTextureViewRef ?: return
        if (textureView != null && current.get() !== textureView) return
        detachAllVideoViews()
    }

    fun attachSurfaceView(
        surfaceView: SurfaceView,
        downsampleWidth: Int,
        downsampleHeight: Int
    ) {
        require(downsampleWidth > 0 && downsampleHeight > 0) {
            "Downsample dimensions must be positive (got ${downsampleWidth}x${downsampleHeight})"
        }
        detachAllVideoViews()
        attachedVideoViewRef = WeakReference(surfaceView)
        attachedSurfaceViewRef = WeakReference(surfaceView)
        attachedDownsampleWidth = downsampleWidth
        attachedDownsampleHeight = downsampleHeight

        if (hostView.isAttachedToWindow) {
            registerAttachedListeners(overwriteExisting = true)
            syncAttachedVideoCoordinates()
            hostView.post(syncCoordinatesRunnable)
        }
    }

    fun detachSurfaceView(surfaceView: SurfaceView? = null) {
        val current = attachedSurfaceViewRef ?: return
        if (surfaceView != null && current.get() !== surfaceView) return
        detachAllVideoViews()
    }

    fun onMaxFpsChanged() {
        if (attachedSurfaceViewRef?.get() != null) {
            startSurfaceCopyLoop(immediate = true)
        }
    }

    fun onAttachedToWindow() {
        hasPositionSignature = false
        hostWindowVisible = hostView.windowVisibility == View.VISIBLE
        if (attachedVideoViewRef?.get() != null) {
            registerAttachedListeners(overwriteExisting = pendingOverwriteExisting)
            syncAttachedVideoCoordinates()
            captureAttachedFrame()
            // One-shot post handles re-attach where local bounds did not change inside a moved parent
            hostView.post(syncCoordinatesRunnable)
        }
    }

    fun onDetachedFromWindow() {
        hasPositionSignature = false
        clearVideoClipBounds()
        unregisterAttachedListeners()
        attachedFrameBuffer = null
        surfaceCopyBuffers[0] = null
        surfaceCopyBuffers[1] = null
        surfaceCopyPixelBuffers[0] = null
        surfaceCopyPixelBuffers[1] = null
    }

    fun onVisibilityChanged(isVisible: Boolean) {
        syncPreDrawListener()
        if (isVisible && isHostVisible()) {
            applyVideoClipBounds(lastAppliedTargetCrop)
            captureAttachedFrame()
            startSurfaceCopyLoop(immediate = true)
        } else {
            clearVideoClipBounds()
            stopSurfaceCopyLoop()
        }
    }

    fun onWindowVisibilityChanged(windowVisibility: Int) {
        hostWindowVisible = windowVisibility == View.VISIBLE
        onVisibilityChanged(hostWindowVisible && hostView.isShown)
    }

    fun reset() {
        lastAppliedTargetCrop = CropBounds()
        clearVideoClipBounds()
        lastCapturedFrameTimeNs = 0L
        resetSurfaceIdleState()
        startSurfaceCopyLoop(immediate = true)
    }

    fun updateTargetCropAndClip(crop: CropBounds) {
        lastAppliedTargetCrop = crop
        applyVideoClipBounds(crop)
    }

    fun applyVideoClipBounds(crop: CropBounds = lastAppliedTargetCrop) {
        val videoView = attachedVideoViewRef?.get() ?: return
        if (!isHostVisible() || !isEffectiveFullCropEnabled()) {
            clearVideoClipBounds()
            return
        }
        val w = videoView.width
        val h = videoView.height
        if (w <= 0 || h <= 0) return
        if (w == lastClippedWidth && h == lastClippedHeight && crop == lastClippedCrop) return
        lastClippedWidth = w
        lastClippedHeight = h
        lastClippedCrop = crop

        val hasClip = computeClipBoundsRect(
            crop = crop,
            width = w,
            height = h,
            density = hostView.resources.displayMetrics.density,
            outRect = clipCoordsScratch
        )
        if (!hasClip) {
            clearVideoClipBounds()
            lastClippedWidth = w
            lastClippedHeight = h
            lastClippedCrop = crop
            return
        }

        val left = clipCoordsScratch[0]
        val top = clipCoordsScratch[1]
        val right = clipCoordsScratch[2]
        val bottom = clipCoordsScratch[3]
        if (!hasAppliedVideoClip ||
            videoClipRect.left != left || videoClipRect.top != top ||
            videoClipRect.right != right || videoClipRect.bottom != bottom
        ) {
            videoClipRect.set(left, top, right, bottom)
            videoView.clipBounds = videoClipRect
            hasAppliedVideoClip = true
        }
    }

    fun clearVideoClipBounds() {
        lastClippedWidth = -1
        lastClippedHeight = -1
        lastClippedCrop = null
        if (!hasAppliedVideoClip) return
        attachedVideoViewRef?.get()?.clipBounds = null
        hasAppliedVideoClip = false
    }

    fun syncPreDrawListener() {
        val shouldListen = listenersRegistered && isAmbientEnabled() && isHostVisible()
        if (shouldListen && attachedPreDrawListener == null) {
            val preDrawListener = ViewTreeObserver.OnPreDrawListener {
                if (isAmbientEnabled() && isHostVisible()) {
                    val videoView = attachedVideoViewRef?.get()
                    if (videoView != null && videoView.isShown) {
                        if (hostView.windowToken !== videoView.windowToken) {
                            syncAttachedVideoCoordinates()
                        } else {
                            val videoSig = computeViewHierarchySignature(videoView)
                            val hostSig = computeViewHierarchySignature(hostView)
                            if (!hasPositionSignature ||
                                videoSig != lastVideoSignature ||
                                hostSig != lastHostSignature
                            ) {
                                syncAttachedVideoCoordinates(
                                    precomputedVideoSig = videoSig,
                                    precomputedHostSig = hostSig,
                                    hasPrecomputedSignature = true
                                )
                            }
                        }
                    }
                }
                true
            }
            val vto = hostView.viewTreeObserver
            if (vto.isAlive) {
                vto.addOnPreDrawListener(preDrawListener)
                attachedPreDrawListener = preDrawListener
                observedViewTreeObserver = vto
            }
        } else if (!shouldListen && attachedPreDrawListener != null) {
            unregisterPreDrawListener()
        }
    }

    fun captureAttachedFrame() {
        val view = attachedTextureViewRef?.get() ?: return
        val buffer = attachedFrameBuffer ?: return
        captureFrameFrom(view, buffer, force = true)
    }

    fun startSurfaceCopyLoop(immediate: Boolean = false) {
        if (immediate) {
            resetSurfaceIdleState()
        }
        if (!listenersRegistered || attachedSurfaceViewRef?.get() == null) return
        if (!isAmbientEnabled() || !isHostVisible()) return
        if (surfaceCopyInFlight) return
        if (!immediate && surfaceCopyScheduled) return
        scheduleNextSurfaceCopy(0L)
    }

    fun stopSurfaceCopyLoop(resetInFlight: Boolean = false) {
        surfaceCopySessionId++
        hostView.removeCallbacks(surfaceCopyRunnable)
        surfaceCopyScheduled = false
        if (resetInFlight) {
            surfaceCopyInFlight = false
            surfaceCopyInFlightSessionId = -1
        }
    }

    fun syncAttachedVideoCoordinates(
        precomputedVideoSig: Long = 0L,
        precomputedHostSig: Long = 0L,
        hasPrecomputedSignature: Boolean = false
    ) {
        val videoView = attachedVideoViewRef?.get() ?: return
        if (!hostView.isAttachedToWindow || !videoView.isAttachedToWindow) return
        if (videoView.width <= 0 || videoView.height <= 0 || hostView.width <= 0 || hostView.height <= 0) return

        if (hostView.windowToken === videoView.windowToken) {
            if (hasPrecomputedSignature) {
                lastVideoSignature = precomputedVideoSig
                lastHostSignature = precomputedHostSig
            } else {
                lastVideoSignature = computeViewHierarchySignature(videoView)
                lastHostSignature = computeViewHierarchySignature(hostView)
            }
            hasPositionSignature = true
            videoView.getLocationInWindow(videoLocation)
            hostView.getLocationInWindow(backdropLocation)
        } else {
            hasPositionSignature = false
            videoView.getLocationOnScreen(videoLocation)
            hostView.getLocationOnScreen(backdropLocation)
        }

        computeCumulativeScale(videoView, videoScaleScratch)
        computeCumulativeScale(hostView, hostScaleScratch)
        computeRelativeVideoRect(
            videoLocX = videoLocation[0],
            videoLocY = videoLocation[1],
            videoWidth = videoView.width,
            videoHeight = videoView.height,
            videoScaleX = videoScaleScratch[0],
            videoScaleY = videoScaleScratch[1],
            hostLocX = backdropLocation[0],
            hostLocY = backdropLocation[1],
            hostScaleX = hostScaleScratch[0],
            hostScaleY = hostScaleScratch[1],
            outRect = relativeRectScratch
        )

        onVideoPositionChanged(
            relativeRectScratch[0],
            relativeRectScratch[1],
            relativeRectScratch[2],
            relativeRectScratch[3]
        )
        if (isEffectiveFullCropEnabled()) {
            applyVideoClipBounds(lastAppliedTargetCrop)
        }
    }

    private fun computeViewHierarchySignature(view: View): Long {
        var hash = -3750763034362895579L
        var current: View? = view
        while (current != null) {
            hash = (hash xor current.left.toLong()) * 1099511628211L
            hash = (hash xor current.top.toLong()) * 1099511628211L
            hash = (hash xor current.width.toLong()) * 1099511628211L
            hash = (hash xor current.height.toLong()) * 1099511628211L
            hash = (hash xor current.scrollX.toLong()) * 1099511628211L
            hash = (hash xor current.scrollY.toLong()) * 1099511628211L
            hash = (hash xor current.translationX.toRawBits().toLong()) * 1099511628211L
            hash = (hash xor current.translationY.toRawBits().toLong()) * 1099511628211L
            hash = (hash xor current.scaleX.toRawBits().toLong()) * 1099511628211L
            hash = (hash xor current.scaleY.toRawBits().toLong()) * 1099511628211L
            hash = (hash xor current.pivotX.toRawBits().toLong()) * 1099511628211L
            hash = (hash xor current.pivotY.toRawBits().toLong()) * 1099511628211L
            current = current.parent as? View
        }
        return hash
    }

    private fun computeCumulativeScale(view: View, outScale: FloatArray) {
        var sx = 1f
        var sy = 1f
        var current: View? = view
        while (current != null) {
            sx *= current.scaleX
            sy *= current.scaleY
            current = current.parent as? View
        }
        outScale[0] = sx
        outScale[1] = sy
    }

    private fun detachAllVideoViews() {
        hasPositionSignature = false
        clearVideoClipBounds()
        unregisterAttachedListeners()
        attachedVideoViewRef = null
        attachedTextureViewRef = null
        attachedSurfaceViewRef = null
        attachedFrameBuffer = null
        surfaceCopyBuffers[0] = null
        surfaceCopyBuffers[1] = null
        surfaceCopyPixelBuffers[0] = null
        surfaceCopyPixelBuffers[1] = null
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
        hostView.addOnLayoutChangeListener(listener)

        listenersRegistered = true
        syncPreDrawListener()

        if (surfaceView != null && isAmbientEnabled() && isHostVisible()) {
            startSurfaceCopyLoop()
        }
    }

    private fun unregisterPreDrawListener() {
        attachedPreDrawListener?.let { preDraw ->
            val savedVto = observedViewTreeObserver
            if (savedVto != null && savedVto.isAlive) {
                savedVto.removeOnPreDrawListener(preDraw)
            } else if (hostView.viewTreeObserver.isAlive) {
                hostView.viewTreeObserver.removeOnPreDrawListener(preDraw)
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

    private fun scheduleNextSurfaceCopy(delayMs: Long) {
        if (!listenersRegistered || attachedSurfaceViewRef?.get() == null) return
        if (!isAmbientEnabled() || !isHostVisible()) return
        hostView.removeCallbacks(surfaceCopyRunnable)
        surfaceCopyScheduled = true
        if (delayMs <= 0L) {
            hostView.post(surfaceCopyRunnable)
        } else {
            hostView.postDelayed(surfaceCopyRunnable, delayMs)
        }
    }

    private fun requestSurfacePixelCopy() {
        if (!listenersRegistered || !isAmbientEnabled() || !isHostVisible()) return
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
        val w = attachedDownsampleWidth
        val h = attachedDownsampleHeight
        val buffer = surfaceCopyBuffers[bufIdx]?.takeIf {
            it.width == w && it.height == h
        } ?: createBitmap(w, h).also {
            surfaceCopyBuffers[bufIdx] = it
        }
        val pixelCount = w * h
        val pixels = surfaceCopyPixelBuffers[bufIdx]?.takeIf {
            it.size == pixelCount
        } ?: IntArray(pixelCount).also {
            surfaceCopyPixelBuffers[bufIdx] = it
        }

        val session = surfaceCopySessionId
        val startMs = SystemClock.uptimeMillis()
        surfaceCopyInFlight = true
        surfaceCopyInFlightSessionId = session
        try {
            PixelCopy.request(
                surfaceView,
                buffer,
                { copyResult ->
                    val frameHash = if (copyResult == PixelCopy.SUCCESS) {
                        buffer.getPixels(pixels, 0, w, 0, 0, w, h)
                        computeSurfaceFrameHash(pixels, w, h)
                    } else {
                        0L
                    }
                    hostView.post {
                        if (session == surfaceCopyInFlightSessionId) {
                            surfaceCopyInFlight = false
                            surfaceCopyInFlightSessionId = -1
                        }
                        if (session != surfaceCopySessionId) {
                            // Previous session was stopped; if a newer session is active and not yet in flight, kick it off now
                            if (!surfaceCopyInFlight) {
                                startSurfaceCopyLoop(immediate = true)
                            }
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
                            val isIdle = isSameFrame && isBarDetectionSettled() &&
                                (nowMs - staticSurfaceSinceMs) >= SURFACE_IDLE_DELAY_MS

                            if (isIdle) {
                                scheduleNextSurfaceCopy(SURFACE_IDLE_INTERVAL_MS)
                            } else {
                                onPixelsCaptured(pixels, w, h)
                                val fps = maxFpsProvider()
                                val effectiveFps = if (fps > 0) {
                                    fps.coerceAtMost(AmbientConfig.MAX_FPS_LIMIT)
                                } else {
                                    DEFAULT_SURFACE_COPY_FPS
                                }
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
            if (session == surfaceCopyInFlightSessionId) {
                surfaceCopyInFlight = false
                surfaceCopyInFlightSessionId = -1
            }
            scheduleNextSurfaceCopy(SURFACE_ERROR_BACKOFF_MS)
        }
    }

    private fun captureFrameFrom(view: TextureView, buffer: Bitmap, force: Boolean = false) {
        if (!isAmbientEnabled() || !isHostVisible() || !view.isAvailable) return
        val nowNs = System.nanoTime()
        if (shouldThrottleTextureFrame(nowNs, lastCapturedFrameTimeNs, maxFpsProvider(), force)) {
            return
        }
        lastCapturedFrameTimeNs = nowNs
        view.getBitmap(buffer)
        onFrameCaptured(buffer)
    }

    private fun unregisterAttachedListeners() {
        val videoView = attachedVideoViewRef?.get()
        val textureView = attachedTextureViewRef?.get()
        val surfaceView = attachedSurfaceViewRef?.get()

        attachedLayoutListener?.let { listener ->
            videoView?.removeOnLayoutChangeListener(listener)
            hostView.removeOnLayoutChangeListener(listener)
        }
        unregisterPreDrawListener()

        if (listenersRegistered && textureView?.onFrameUpdatedListener === attachedFrameListener) {
            textureView?.onFrameUpdatedListener = null
        }

        hostView.removeCallbacks(syncCoordinatesRunnable)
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

    internal companion object {
        const val DEFAULT_SURFACE_COPY_FPS = 30
        const val SURFACE_ERROR_BACKOFF_MS = 300L
        const val SURFACE_IDLE_DELAY_MS = 1000L
        const val SURFACE_IDLE_INTERVAL_MS = 150L

        /**
         * Returns `true` only when the host view is attached, shown in its view hierarchy, and its
         * window is visible (`View.isShown()` alone stays `true` when an Activity goes to background).
         */
        fun isViewVisibleToUser(
            isAttachedToWindow: Boolean,
            isShown: Boolean,
            windowVisibility: Int,
            lastReportedWindowVisible: Boolean = true
        ): Boolean =
            isAttachedToWindow && isShown && windowVisibility == View.VISIBLE && lastReportedWindowVisible

        /**
         * Maps a video view's window/screen location and cumulative scale into the host backdrop's
         * local coordinate space, writing `[left, top, right, bottom]` into [outRect].
         */
        fun computeRelativeVideoRect(
            videoLocX: Int,
            videoLocY: Int,
            videoWidth: Int,
            videoHeight: Int,
            videoScaleX: Float,
            videoScaleY: Float,
            hostLocX: Int,
            hostLocY: Int,
            hostScaleX: Float,
            hostScaleY: Float,
            outRect: FloatArray
        ) {
            val invHostScaleX = if (hostScaleX.isFinite() && hostScaleX != 0f) 1f / hostScaleX else 1f
            val invHostScaleY = if (hostScaleY.isFinite() && hostScaleY != 0f) 1f / hostScaleY else 1f
            val safeVideoScaleX = if (videoScaleX.isFinite()) videoScaleX else 1f
            val safeVideoScaleY = if (videoScaleY.isFinite()) videoScaleY else 1f
            val relLeft = (videoLocX - hostLocX) * invHostScaleX
            val relTop = (videoLocY - hostLocY) * invHostScaleY
            outRect[0] = relLeft
            outRect[1] = relTop
            outRect[2] = relLeft + videoWidth * safeVideoScaleX * invHostScaleX
            outRect[3] = relTop + videoHeight * safeVideoScaleY * invHostScaleY
        }

        /**
         * Computes `[left, top, right, bottom]` pixel clip bounds for [crop] inside a view of
         * size `width x height`, inset by `ceil(density).coerceAtLeast(2)` to avoid 1-2px fringe bars.
         *
         * @return `true` if a non-empty clip rect was written to [outRect], or `false` if no bars need clipping.
         */
        fun computeClipBoundsRect(
            crop: CropBounds,
            width: Int,
            height: Int,
            density: Float,
            outRect: IntArray
        ): Boolean {
            if (width <= 0 || height <= 0) return false
            if (crop.top <= 0.001f && crop.bottom <= 0.001f && crop.left <= 0.001f && crop.right <= 0.001f) {
                return false
            }
            val insetPx = ceil(density.toDouble()).toInt().coerceAtLeast(2)
            val left = if (crop.left > 0.001f) {
                (ceil((crop.left * width).toDouble()).toInt() + insetPx).coerceIn(0, width - 1)
            } else 0
            val top = if (crop.top > 0.001f) {
                (ceil((crop.top * height).toDouble()).toInt() + insetPx).coerceIn(0, height - 1)
            } else 0
            val right = if (crop.right > 0.001f) {
                (floor(((1f - crop.right) * width).toDouble()).toInt() - insetPx).coerceIn(left + 1, width)
            } else width
            val bottom = if (crop.bottom > 0.001f) {
                (floor(((1f - crop.bottom) * height).toDouble()).toInt() - insetPx).coerceIn(top + 1, height)
            } else height

            outRect[0] = left
            outRect[1] = top
            outRect[2] = right
            outRect[3] = bottom
            return true
        }

        /**
         * Returns `true` when a `TextureView` frame callback arrives too early for the configured [maxFps].
         */
        fun shouldThrottleTextureFrame(
            nowNs: Long,
            lastFrameTimeNs: Long,
            maxFps: Int,
            force: Boolean
        ): Boolean {
            if (force || maxFps <= 0 || lastFrameTimeNs == 0L) return false
            val intervalNs = 1_000_000_000L / maxFps
            // Small jitter tolerance avoids halving 30/60fps streams when callbacks arrive 1-2ms early
            val toleranceNs = minOf(intervalNs / 8L, 3_000_000L)
            return nowNs - lastFrameTimeNs < intervalNs - toleranceNs
        }

        /**
         * Zero-allocation 64-bit FNV-1a hash sampled on an 8x8 grid of [pixels] to detect static/paused
         * SurfaceView frames.
         */
        fun computeSurfaceFrameHash(pixels: IntArray, width: Int, height: Int): Long {
            if (width <= 0 || height <= 0 || pixels.size < width * height) return 0L
            val stepX = (width / 8).coerceAtLeast(1)
            val stepY = (height / 8).coerceAtLeast(1)
            var hash = -3750763034362895579L
            var y = stepY / 2
            while (y < height) {
                val row = y * width
                var x = stepX / 2
                while (x < width) {
                    hash = (hash xor pixels[row + x].toLong()) * 1099511628211L
                    x += stepX
                }
                y += stepY
            }
            return hash
        }
    }
}
