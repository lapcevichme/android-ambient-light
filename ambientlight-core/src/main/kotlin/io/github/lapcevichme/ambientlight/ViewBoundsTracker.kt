package io.github.lapcevichme.ambientlight

import android.graphics.Rect
import android.os.Build
import android.view.SurfaceView
import android.view.View
import android.view.View.OnLayoutChangeListener
import android.view.ViewTreeObserver
import java.lang.ref.WeakReference
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Tracks a video [View]'s bounds relative to an ambient backdrop container and applies optional
 * `View.clipBounds` for detected letterbox/pillarbox bars.
 *
 * When [trackBounds] is `false` (e.g., Compose `Modifier.ambientSourceBounds` owns layout bounds),
 * skips [ViewTreeObserver.OnPreDrawListener] and [OnLayoutChangeListener] registration so Compose
 * bounds are never overwritten.
 */
internal class ViewBoundsTracker(
    view: View,
    private val originProvider: AmbientOriginProvider?,
    private val trackBounds: Boolean,
) {
    private val viewRef = WeakReference(view)
    private var sink: AmbientFrameSink? = null
    private var paused = false

    private var layoutListener: OnLayoutChangeListener? = null
    private var preDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    private var observedVto: ViewTreeObserver? = null

    private val videoLocation = IntArray(2)
    private val originScratch = FloatArray(4)
    private val videoScaleScratch = FloatArray(2)
    private val relativeRectScratch = FloatArray(4)
    private val clipCoordsScratch = IntArray(4)
    private val videoClipRect = Rect()

    private var hasPositionSignature = false
    private var lastVideoSignature = 0L
    private var lastOriginX = Float.NaN
    private var lastOriginY = Float.NaN
    private var lastOriginScaleX = Float.NaN
    private var lastOriginScaleY = Float.NaN

    private var hasAppliedVideoClip = false
    private var lastClippedWidth = -1
    private var lastClippedHeight = -1
    private var lastClippedCrop: AmbientCropBounds? = null
    private var lastTargetCrop: AmbientCropBounds = AmbientCropBounds.None
    private var lastApplyViewClip = false

    private val syncRunnable = Runnable { syncBounds() }

    fun attach(sink: AmbientFrameSink) {
        this.sink = sink
        hasPositionSignature = false
        val view = viewRef.get() ?: return
        val listener = OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            if (trackBounds) {
                syncBounds()
            } else if (lastApplyViewClip) {
                val newW = right - left
                val newH = bottom - top
                if (newW != lastClippedWidth || newH != lastClippedHeight) {
                    applyClipBounds(lastTargetCrop, applyViewClip = true)
                }
            }
        }
        layoutListener = listener
        view.addOnLayoutChangeListener(listener)
        if (trackBounds) {
            syncPreDrawListener()
            syncBounds()
            view.post(syncRunnable)
        }
    }

    fun detach() {
        val view = viewRef.get()
        view?.removeCallbacks(syncRunnable)
        clearClipBounds()
        layoutListener?.let { view?.removeOnLayoutChangeListener(it) }
        layoutListener = null
        unregisterPreDrawListener()
        sink = null
        hasPositionSignature = false
    }

    fun setPaused(paused: Boolean) {
        this.paused = paused
        syncPreDrawListener()
        if (paused) {
            clearClipBounds()
        } else {
            if (trackBounds) syncBounds()
            applyClipBounds(lastTargetCrop, lastApplyViewClip)
        }
    }

    fun onCropChanged(crop: AmbientCropBounds, applyViewClip: Boolean) {
        lastTargetCrop = crop
        lastApplyViewClip = applyViewClip
        applyClipBounds(crop, applyViewClip)
    }

    fun syncBounds() {
        if (!trackBounds) return
        val currentSink = sink ?: return
        val view = viewRef.get() ?: return
        if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return

        val hasOrigin = originProvider?.getOrigin(originScratch) == true
        val hostX: Float
        val hostY: Float
        val hostScaleX: Float
        val hostScaleY: Float
        if (hasOrigin) {
            hostX = originScratch[0]
            hostY = originScratch[1]
            hostScaleX = originScratch[2]
            hostScaleY = originScratch[3]
        } else {
            hostX = 0f
            hostY = 0f
            hostScaleX = 1f
            hostScaleY = 1f
        }

        view.getLocationInWindow(videoLocation)
        computeCumulativeScale(view, videoScaleScratch)
        computeRelativeVideoRect(
            videoLocX = videoLocation[0].toFloat(),
            videoLocY = videoLocation[1].toFloat(),
            videoWidth = view.width,
            videoHeight = view.height,
            videoScaleX = videoScaleScratch[0],
            videoScaleY = videoScaleScratch[1],
            hostLocX = hostX,
            hostLocY = hostY,
            hostScaleX = hostScaleX,
            hostScaleY = hostScaleY,
            outRect = relativeRectScratch,
        )

        lastVideoSignature = computeViewHierarchySignature(view)
        lastOriginX = hostX
        lastOriginY = hostY
        lastOriginScaleX = hostScaleX
        lastOriginScaleY = hostScaleY
        hasPositionSignature = true

        currentSink.updateSourceBounds(
            relativeRectScratch[0],
            relativeRectScratch[1],
            relativeRectScratch[2],
            relativeRectScratch[3],
        )
        if (lastApplyViewClip) {
            applyClipBounds(lastTargetCrop, applyViewClip = true)
        }
    }

    private fun syncPreDrawListener() {
        val view = viewRef.get()
        val shouldListen = trackBounds && sink != null && !paused && view != null
        if (shouldListen && preDrawListener == null) {
            val listener = ViewTreeObserver.OnPreDrawListener {
                val target = viewRef.get()
                if (!paused && target != null && target.isShown) {
                    val videoSig = computeViewHierarchySignature(target)
                    val hasOrigin = originProvider?.getOrigin(originScratch) == true
                    val ox = if (hasOrigin) originScratch[0] else 0f
                    val oy = if (hasOrigin) originScratch[1] else 0f
                    val osx = if (hasOrigin) originScratch[2] else 1f
                    val osy = if (hasOrigin) originScratch[3] else 1f
                    if (!hasPositionSignature ||
                        videoSig != lastVideoSignature ||
                        ox != lastOriginX ||
                        oy != lastOriginY ||
                        osx != lastOriginScaleX ||
                        osy != lastOriginScaleY
                    ) {
                        syncBounds()
                    }
                }
                true
            }
            val vto = view.viewTreeObserver
            if (vto.isAlive) {
                vto.addOnPreDrawListener(listener)
                preDrawListener = listener
                observedVto = vto
            }
        } else if (!shouldListen && preDrawListener != null) {
            unregisterPreDrawListener()
        }
    }

    private fun unregisterPreDrawListener() {
        preDrawListener?.let { listener ->
            val savedVto = observedVto
            val viewVto = viewRef.get()?.viewTreeObserver
            if (savedVto != null && savedVto.isAlive) {
                savedVto.removeOnPreDrawListener(listener)
            } else if (viewVto != null && viewVto.isAlive) {
                viewVto.removeOnPreDrawListener(listener)
            }
        }
        preDrawListener = null
        observedVto = null
    }

    private fun applyClipBounds(crop: AmbientCropBounds, applyViewClip: Boolean) {
        val view = viewRef.get() ?: return
        val canClipSurface = view !is SurfaceView || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        if (paused || !applyViewClip || !canClipSurface) {
            clearClipBounds()
            return
        }
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return
        if (w == lastClippedWidth && h == lastClippedHeight && crop == lastClippedCrop) return
        lastClippedWidth = w
        lastClippedHeight = h
        lastClippedCrop = crop

        val density = view.resources.displayMetrics.density
        val hasClip = computeClipBoundsRect(crop, w, h, density, clipCoordsScratch)
        if (!hasClip) {
            clearClipBounds()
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
            view.clipBounds = videoClipRect
            hasAppliedVideoClip = true
        }
    }

    private fun clearClipBounds() {
        lastClippedWidth = -1
        lastClippedHeight = -1
        lastClippedCrop = null
        if (!hasAppliedVideoClip) return
        viewRef.get()?.clipBounds = null
        hasAppliedVideoClip = false
    }

    internal companion object {
        fun isViewVisibleToUser(
            isAttachedToWindow: Boolean,
            isShown: Boolean,
            windowVisibility: Int,
            lastReportedWindowVisible: Boolean = true,
        ): Boolean =
            isAttachedToWindow && isShown && windowVisibility == View.VISIBLE && lastReportedWindowVisible

        fun computeRelativeVideoRect(
            videoLocX: Float,
            videoLocY: Float,
            videoWidth: Int,
            videoHeight: Int,
            videoScaleX: Float,
            videoScaleY: Float,
            hostLocX: Float,
            hostLocY: Float,
            hostScaleX: Float,
            hostScaleY: Float,
            outRect: FloatArray,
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

        fun computeClipBoundsRect(
            crop: AmbientCropBounds,
            width: Int,
            height: Int,
            density: Float,
            outRect: IntArray,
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

        fun computeCumulativeScale(view: View, outScale: FloatArray) {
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

        fun computeViewHierarchySignature(view: View): Long {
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
    }
}
