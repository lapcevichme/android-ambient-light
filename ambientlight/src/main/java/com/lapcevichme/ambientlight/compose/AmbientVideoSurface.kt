package com.lapcevichme.ambientlight.compose

import android.view.SurfaceView
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.lapcevichme.ambientlight.ambient.AmbientBackdropView
import com.lapcevichme.ambientlight.player.InterceptingTextureView

/**
 * High-level Composable hosting an [InterceptingTextureView] that automatically connects to the
 * enclosing [AmbientLightContainer]'s [AmbientBackdropView] via [LocalAmbientBackdropView].
 *
 * Designed to work with any video player (Media3/ExoPlayer, `MediaPlayer`, VLC, etc.) without
 * forcing a player dependency on the library:
 *
 * ```kotlin
 * AmbientLightContainer(state = ambientState, modifier = Modifier.fillMaxWidth().height(320.dp)) {
 *     AmbientVideoSurface(
 *         modifier = Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(16f / 9f),
 *         onAttach = { exoPlayer.setVideoTextureView(it) },
 *         onDetach = { exoPlayer.clearVideoTextureView(it) }
 *     )
 * }
 * ```
 *
 * @param onAttach Called when the [InterceptingTextureView] is ready to be attached to your player.
 * @param onDetach Called on disposal (or when [attachKey] changes) so you can detach from the player.
 * @param modifier Modifier applied to the underlying [AndroidView].
 * @param backdropView Target [AmbientBackdropView]; defaults to [LocalAmbientBackdropView.current].
 * @param downsampleWidth Width of the preallocated downsampled frame buffer (default `128`).
 * @param downsampleHeight Height of the preallocated downsampled frame buffer (default `72`).
 * @param attachKey Optional key (e.g. your player instance) to re-run [onAttach]/[onDetach] when it changes.
 */
@Composable
fun AmbientVideoSurface(
    onAttach: (InterceptingTextureView) -> Unit,
    modifier: Modifier = Modifier,
    onDetach: (InterceptingTextureView) -> Unit = {},
    backdropView: AmbientBackdropView? = LocalAmbientBackdropView.current,
    downsampleWidth: Int = 128,
    downsampleHeight: Int = 72,
    attachKey: Any? = Unit
) {
    val context = LocalContext.current
    val textureView = remember(context) { InterceptingTextureView(context) }
    val currentOnAttach by rememberUpdatedState(onAttach)
    val currentOnDetach by rememberUpdatedState(onDetach)

    if (backdropView != null) {
        rememberAmbientVideoConnector(
            backdropView = backdropView,
            textureView = textureView,
            downsampleWidth = downsampleWidth,
            downsampleHeight = downsampleHeight
        )
    }

    DisposableEffect(textureView, attachKey) {
        currentOnAttach(textureView)
        onDispose {
            currentOnDetach(textureView)
        }
    }

    key(textureView) {
        AndroidView(
            factory = {
                (textureView.parent as? ViewGroup)?.removeView(textureView)
                textureView
            },
            modifier = modifier
        )
    }
}

/**
 * High-level Composable hosting a hardware-overlay [SurfaceView] that automatically connects to the
 * enclosing [AmbientLightContainer]'s [AmbientBackdropView] via asynchronous `PixelCopy`.
 *
 * Lower battery consumption than [AmbientVideoSurface], at the cost of a ~1-frame lag during fast
 * scrolling/animations and no support for DRM-protected (`FLAG_SECURE`) streams.
 *
 * @param onAttach Called when the [SurfaceView] is ready to be attached to your player.
 * @param onDetach Called on disposal (or when [attachKey] changes) so you can detach from the player.
 * @param modifier Modifier applied to the underlying [AndroidView].
 * @param backdropView Target [AmbientBackdropView]; defaults to [LocalAmbientBackdropView.current].
 * @param downsampleWidth Width of the preallocated downsampled frame buffer (default `128`).
 * @param downsampleHeight Height of the preallocated downsampled frame buffer (default `72`).
 * @param attachKey Optional key (e.g. your player instance) to re-run [onAttach]/[onDetach] when it changes.
 */
@Composable
fun AmbientSurfaceView(
    onAttach: (SurfaceView) -> Unit,
    modifier: Modifier = Modifier,
    onDetach: (SurfaceView) -> Unit = {},
    backdropView: AmbientBackdropView? = LocalAmbientBackdropView.current,
    downsampleWidth: Int = 128,
    downsampleHeight: Int = 72,
    attachKey: Any? = Unit
) {
    val context = LocalContext.current
    val surfaceView = remember(context) { SurfaceView(context) }
    val currentOnAttach by rememberUpdatedState(onAttach)
    val currentOnDetach by rememberUpdatedState(onDetach)

    if (backdropView != null) {
        rememberAmbientSurfaceConnector(
            backdropView = backdropView,
            surfaceView = surfaceView,
            downsampleWidth = downsampleWidth,
            downsampleHeight = downsampleHeight
        )
    }

    DisposableEffect(surfaceView, attachKey) {
        currentOnAttach(surfaceView)
        onDispose {
            currentOnDetach(surfaceView)
        }
    }

    key(surfaceView) {
        AndroidView(
            factory = {
                (surfaceView.parent as? ViewGroup)?.removeView(surfaceView)
                surfaceView
            },
            modifier = modifier
        )
    }
}
