package io.github.lapcevichme.ambientlight

import android.content.Context
import android.graphics.SurfaceTexture
import android.util.AttributeSet
import android.view.TextureView

/**
 * [TextureView] that safely intercepts `onSurfaceTextureUpdated` frames even when ExoPlayer
 * overwrites the [SurfaceTextureListener] via `setVideoTextureView()`.
 */
public class InterceptingTextureView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : TextureView(context, attrs, defStyleAttr) {

    private var exoListener: SurfaceTextureListener? = null
    public var onFrameUpdatedListener: ((TextureView) -> Unit)? = null

    private val wrapper = object : SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            exoListener?.onSurfaceTextureAvailable(surface, width, height)
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            exoListener?.onSurfaceTextureSizeChanged(surface, width, height)
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            return exoListener?.onSurfaceTextureDestroyed(surface) ?: true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
            exoListener?.onSurfaceTextureUpdated(surface)
            onFrameUpdatedListener?.invoke(this@InterceptingTextureView)
        }
    }

    init {
        super.setSurfaceTextureListener(wrapper)
    }

    override fun setSurfaceTextureListener(listener: SurfaceTextureListener?) {
        // HACK: ExoPlayer calls setSurfaceTextureListener() on attach, which normally wipes out
        // external listeners. We intercept it and forward lifecycle events through [wrapper].
        exoListener = listener
        super.setSurfaceTextureListener(wrapper)
    }

    override fun getSurfaceTextureListener(): SurfaceTextureListener? = exoListener
}
