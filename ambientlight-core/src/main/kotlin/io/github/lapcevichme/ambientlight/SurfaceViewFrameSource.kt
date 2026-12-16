package io.github.lapcevichme.ambientlight

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.lang.ref.WeakReference

/**
 * [AmbientFrameSource] that captures frames asynchronously from a [SurfaceView] via [PixelCopy]
 * directly on [AmbientFrameSink.workerHandler], with static-frame idle backoff and optional
 * `View.clipBounds` bar cropping.
 */
public class SurfaceViewFrameSource @JvmOverloads constructor(
    surfaceView: SurfaceView,
    backdropOriginProvider: AmbientOriginProvider? = null,
    trackBounds: Boolean = true,
    private val downsampleWidth: Int = 128,
    private val downsampleHeight: Int = 72,
) : AmbientFrameSource {

    init {
        require(downsampleWidth > 0 && downsampleHeight > 0) {
            "Downsample dimensions must be positive (got ${downsampleWidth}x${downsampleHeight})"
        }
    }

    private val surfaceViewRef = WeakReference(surfaceView)
    private val boundsTracker = ViewBoundsTracker(surfaceView, backdropOriginProvider, trackBounds)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var sink: AmbientFrameSink? = null
    private var paused = false
    private var surfaceHolderCallback: SurfaceHolder.Callback? = null

    private val copyBuffers = arrayOfNulls<Bitmap>(2)
    private val pixelBuffers = arrayOfNulls<IntArray>(2)
    private var bufferIndex = 0

    // Main-thread session/scheduling state
    @Volatile
    private var sessionId = 0
    private var copyInFlight = false
    private var copyInFlightSessionId = -1
    private var copyScheduled = false

    // Worker-thread idle detection state (accessed exclusively on sink.workerHandler)
    private var hasFrameHash = false
    private var lastFrameHash = 0L
    private var staticSinceMs = 0L

    private val copyRunnable = Runnable {
        copyScheduled = false
        requestPixelCopy()
    }

    internal val surfaceView: SurfaceView?
        get() = surfaceViewRef.get()

    override fun attach(sink: AmbientFrameSink) {
        if (this.sink === sink) return
        detach()
        this.sink = sink
        boundsTracker.attach(sink)

        val view = surfaceViewRef.get() ?: return
        val callback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                startLoop(immediate = true)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                boundsTracker.syncBounds()
                startLoop(immediate = true)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                stopLoop()
            }
        }
        surfaceHolderCallback = callback
        view.holder.addCallback(callback)

        if (!paused) {
            startLoop(immediate = true)
        }
    }

    override fun detach() {
        val currentSink = sink
        stopLoop(resetInFlight = true)
        surfaceHolderCallback?.let { cb ->
            surfaceViewRef.get()?.holder?.removeCallback(cb)
        }
        surfaceHolderCallback = null
        boundsTracker.detach()
        sink = null
        copyBuffers[0] = null
        copyBuffers[1] = null
        pixelBuffers[0] = null
        pixelBuffers[1] = null
        currentSink?.workerHandler?.post { resetIdleState() }
    }

    override fun setPaused(paused: Boolean) {
        if (this.paused == paused) return
        this.paused = paused
        boundsTracker.setPaused(paused)
        if (paused) {
            stopLoop()
        } else {
            startLoop(immediate = true)
        }
    }

    override fun onCropChanged(crop: AmbientCropBounds, applyViewClip: Boolean) {
        boundsTracker.onCropChanged(crop, applyViewClip)
    }

    internal fun wakeUp() {
        startLoop(immediate = true)
    }

    private fun resetIdleState() {
        hasFrameHash = false
        lastFrameHash = 0L
        staticSinceMs = 0L
    }

    private fun startLoop(immediate: Boolean = false) {
        val currentSink = sink ?: return
        if (paused || !currentSink.config.isEnabled) return
        if (immediate) {
            currentSink.workerHandler.post { resetIdleState() }
        }
        if (copyInFlight) return
        if (!immediate && copyScheduled) return
        scheduleNextCopy(0L)
    }

    private fun stopLoop(resetInFlight: Boolean = false) {
        sessionId++
        mainHandler.removeCallbacks(copyRunnable)
        copyScheduled = false
        if (resetInFlight) {
            copyInFlight = false
            copyInFlightSessionId = -1
        }
    }

    private fun scheduleNextCopy(delayMs: Long) {
        val currentSink = sink ?: return
        if (paused || !currentSink.config.isEnabled) return
        mainHandler.removeCallbacks(copyRunnable)
        copyScheduled = true
        if (delayMs <= 0L) {
            mainHandler.post(copyRunnable)
        } else {
            mainHandler.postDelayed(copyRunnable, delayMs)
        }
    }

    private fun requestPixelCopy() {
        val currentSink = sink ?: return
        if (paused || !currentSink.config.isEnabled) return
        if (copyInFlight) return

        val view = surfaceViewRef.get() ?: return
        if (!view.isAttachedToWindow || !view.isShown || view.width <= 0 || view.height <= 0) {
            scheduleNextCopy(SURFACE_ERROR_BACKOFF_MS)
            return
        }
        val surface = view.holder.surface
        if (surface == null || !surface.isValid) {
            return
        }

        val bufIdx = bufferIndex
        bufferIndex = bufIdx xor 1
        val w = downsampleWidth
        val h = downsampleHeight
        val buffer = copyBuffers[bufIdx]?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { copyBuffers[bufIdx] = it }
        val pixelCount = w * h
        val pixels = pixelBuffers[bufIdx]?.takeIf { it.size == pixelCount }
            ?: IntArray(pixelCount).also { pixelBuffers[bufIdx] = it }

        val session = sessionId
        val startMs = SystemClock.uptimeMillis()
        copyInFlight = true
        copyInFlightSessionId = session

        val workerHandler = currentSink.workerHandler
        try {
            PixelCopy.request(
                view,
                buffer,
                { copyResult ->
                    // Runs directly on workerHandler — no raw pixel bounce through the Main Thread.
                    val nextDelayMs: Long = if (copyResult == PixelCopy.SUCCESS && session == sessionId) {
                        buffer.getPixels(pixels, 0, w, 0, 0, w, h)
                        val nowMs = SystemClock.uptimeMillis()
                        val frameHash = computeSurfaceFrameHash(pixels, w, h)
                        val isSameFrame = hasFrameHash && frameHash == lastFrameHash
                        if (!isSameFrame) {
                            hasFrameHash = true
                            lastFrameHash = frameHash
                            staticSinceMs = nowMs
                        }
                        val isIdle = isSameFrame &&
                            currentSink.isBarDetectionSettled() &&
                            (nowMs - staticSinceMs) >= SURFACE_IDLE_DELAY_MS
                        if (isIdle) {
                            SURFACE_IDLE_INTERVAL_MS
                        } else {
                            currentSink.submitPixelsFromWorker(pixels, w, h, nowMs)
                            val fps = currentSink.config.maxFps
                            val effectiveFps = if (fps > 0) {
                                fps.coerceAtMost(AmbientConfig.MAX_FPS_LIMIT)
                            } else {
                                DEFAULT_SURFACE_COPY_FPS
                            }
                            val intervalMs = (1000L / effectiveFps).coerceAtLeast(1L)
                            val elapsedMs = (SystemClock.uptimeMillis() - startMs).coerceAtLeast(0L)
                            (intervalMs - elapsedMs).coerceAtLeast(0L)
                        }
                    } else {
                        // Back off quietly on DRM (FLAG_SECURE), paused surfaces, or transient errors
                        SURFACE_ERROR_BACKOFF_MS
                    }

                    mainHandler.post {
                        if (session == copyInFlightSessionId) {
                            copyInFlight = false
                            copyInFlightSessionId = -1
                        }
                        if (session != sessionId) {
                            if (!copyInFlight && !paused && sink != null) {
                                startLoop(immediate = true)
                            }
                            return@post
                        }
                        scheduleNextCopy(nextDelayMs)
                    }
                },
                workerHandler,
            )
        } catch (_: IllegalArgumentException) {
            // Surface became invalid between isValid check and PixelCopy.request()
            if (session == copyInFlightSessionId) {
                copyInFlight = false
                copyInFlightSessionId = -1
            }
            scheduleNextCopy(SURFACE_ERROR_BACKOFF_MS)
        }
    }

    internal companion object {
        private const val DEFAULT_SURFACE_COPY_FPS = 30
        private const val SURFACE_ERROR_BACKOFF_MS = 300L
        private const val SURFACE_IDLE_DELAY_MS = 1000L
        private const val SURFACE_IDLE_INTERVAL_MS = 150L

        /**
         * Zero-allocation 64-bit FNV-1a hash sampled on an 8x8 grid of [pixels] to detect
         * static/paused SurfaceView frames.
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
