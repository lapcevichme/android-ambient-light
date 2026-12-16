package io.github.lapcevichme.ambientlight

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.TextureView
import java.lang.ref.WeakReference

/**
 * [AmbientFrameSource] that captures frames from an [InterceptingTextureView] into a ping-pong
 * downsampled [Bitmap] buffer on the UI thread and dispatches `getPixels()` and pixel analysis
 * to [AmbientFrameSink.workerHandler].
 */
public class TextureViewFrameSource @JvmOverloads constructor(
    textureView: InterceptingTextureView,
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

    private val textureViewRef = WeakReference(textureView)
    private val boundsTracker = ViewBoundsTracker(textureView, backdropOriginProvider, trackBounds)

    private var sink: AmbientFrameSink? = null
    private var paused = false
    private var frameListener: ((TextureView) -> Unit)? = null
    private val captureBuffers = arrayOfNulls<Bitmap>(2)
    private val pixelBuffers = arrayOfNulls<IntArray>(2)
    private var captureBufferIndex = 0
    private var lastCapturedFrameTimeNs = 0L

    @Volatile
    private var captureSessionId = 0

    internal val textureView: InterceptingTextureView?
        get() = textureViewRef.get()

    override fun attach(sink: AmbientFrameSink) {
        if (this.sink === sink) return
        detach()
        this.sink = sink
        boundsTracker.attach(sink)

        val view = textureViewRef.get() ?: return
        val listener: (TextureView) -> Unit = { tv -> captureFrame(tv, force = false) }
        frameListener = listener
        view.onFrameUpdatedListener = listener

        if (!paused) {
            captureFrame(view, force = true)
        }
    }

    override fun detach() {
        captureSessionId++
        val view = textureViewRef.get()
        if (view != null && view.onFrameUpdatedListener === frameListener) {
            view.onFrameUpdatedListener = null
        }
        frameListener = null
        boundsTracker.detach()
        sink = null
        captureBuffers[0] = null
        captureBuffers[1] = null
        pixelBuffers[0] = null
        pixelBuffers[1] = null
        captureBufferIndex = 0
        lastCapturedFrameTimeNs = 0L
    }

    override fun setPaused(paused: Boolean) {
        if (this.paused == paused) return
        this.paused = paused
        boundsTracker.setPaused(paused)
        if (!paused) {
            textureViewRef.get()?.let { captureFrame(it, force = true) }
        }
    }

    override fun onCropChanged(crop: AmbientCropBounds, applyViewClip: Boolean) {
        boundsTracker.onCropChanged(crop, applyViewClip)
    }

    internal fun captureNow() {
        textureViewRef.get()?.let { captureFrame(it, force = true) }
    }

    private fun captureFrame(view: TextureView, force: Boolean) {
        val currentSink = sink ?: return
        if (paused || !currentSink.config.isEnabled || !view.isAvailable) return
        val nowNs = System.nanoTime()
        if (shouldThrottleTextureFrame(nowNs, lastCapturedFrameTimeNs, currentSink.config.maxFps, force)) {
            return
        }
        lastCapturedFrameTimeNs = nowNs

        val bufIdx = captureBufferIndex
        captureBufferIndex = bufIdx xor 1
        val w = downsampleWidth
        val h = downsampleHeight
        val buffer = captureBuffers[bufIdx]?.takeIf {
            it.width == w && it.height == h
        } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            captureBuffers[bufIdx] = it
        }
        view.getBitmap(buffer)

        val session = captureSessionId
        val timestampMs = SystemClock.uptimeMillis()
        currentSink.workerHandler.post {
            if (session != captureSessionId || buffer.isRecycled) return@post
            val pixelCount = w * h
            val pixels = pixelBuffers[bufIdx]?.takeIf { it.size == pixelCount }
                ?: IntArray(pixelCount).also { pixelBuffers[bufIdx] = it }
            buffer.getPixels(pixels, 0, w, 0, 0, w, h)
            currentSink.submitPixelsFromWorker(pixels, w, h, timestampMs)
        }
    }

    internal companion object {
        /**
         * Returns `true` when a `TextureView` frame callback arrives too early for the configured [maxFps].
         */
        fun shouldThrottleTextureFrame(
            nowNs: Long,
            lastFrameTimeNs: Long,
            maxFps: Int,
            force: Boolean,
        ): Boolean {
            if (force || maxFps <= 0 || lastFrameTimeNs == 0L) return false
            val intervalNs = 1_000_000_000L / maxFps
            // Small jitter tolerance avoids halving 30/60fps streams when callbacks arrive 1-2ms early
            val toleranceNs = minOf(intervalNs / 8L, 3_000_000L)
            return nowNs - lastFrameTimeNs < intervalNs - toleranceNs
        }
    }
}
