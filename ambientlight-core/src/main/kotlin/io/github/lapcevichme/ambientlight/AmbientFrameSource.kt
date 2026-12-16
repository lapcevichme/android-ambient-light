package io.github.lapcevichme.ambientlight

import android.graphics.Bitmap
import android.os.Handler

/**
 * Provides the window origin and cumulative scale of the ambient backdrop container so attached
 * [android.view.View]-based frame sources can map their bounds into backdrop-local coordinates.
 */
public fun interface AmbientOriginProvider {
    /**
     * Writes `[windowX, windowY, scaleX, scaleY]` into [outOrigin] (length >= 4) and returns
     * `true` when the backdrop origin is currently valid.
     */
    public fun getOrigin(outOrigin: FloatArray): Boolean
}

/**
 * Receiver interface passed to an [AmbientFrameSource] when attached to an [AmbientEngine].
 */
public interface AmbientFrameSink {
    public val workerHandler: Handler
    public val config: AmbientConfig
    public fun isBarDetectionSettled(): Boolean
    public fun submitPixelsFromWorker(pixels: IntArray, width: Int, height: Int, timestampMs: Long)
    public fun submitBitmap(bitmap: Bitmap)
    public fun updateSourceBounds(left: Float, top: Float, right: Float, bottom: Float)
}

/**
 * Pluggable source of video or image frames for [AmbientEngine].
 */
public interface AmbientFrameSource {
    public fun attach(sink: AmbientFrameSink)
    public fun detach()
    public fun setPaused(paused: Boolean) {}
    public fun onCropChanged(crop: AmbientCropBounds, applyViewClip: Boolean) {}
}
