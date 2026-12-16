package io.github.lapcevichme.ambientlight.compose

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
import io.github.lapcevichme.ambientlight.InterceptingTextureView
import io.github.lapcevichme.ambientlight.SurfaceViewFrameSource
import io.github.lapcevichme.ambientlight.TextureViewFrameSource

/**
 * Low-level connector attaching an external [SurfaceView] (e.g., Media3 `PlayerView.videoSurfaceView`)
 * to [state] via asynchronous `PixelCopy`.
 */
@Composable
public fun AmbientSurfaceConnector(
    state: AmbientLightState,
    surfaceView: SurfaceView,
    trackBounds: Boolean = true,
    downsampleWidth: Int = 128,
    downsampleHeight: Int = 72,
) {
    DisposableEffect(state, surfaceView, trackBounds, downsampleWidth, downsampleHeight) {
        val source = SurfaceViewFrameSource(
            surfaceView = surfaceView,
            backdropOriginProvider = state.originProvider,
            trackBounds = trackBounds,
            downsampleWidth = downsampleWidth,
            downsampleHeight = downsampleHeight,
        )
        state.attachSource(source)
        onDispose {
            state.detachSource(source)
        }
    }
}

/**
 * Low-level connector attaching an external [InterceptingTextureView] to [state].
 */
@Composable
public fun AmbientVideoConnector(
    state: AmbientLightState,
    textureView: InterceptingTextureView,
    trackBounds: Boolean = true,
    downsampleWidth: Int = 128,
    downsampleHeight: Int = 72,
) {
    DisposableEffect(state, textureView, trackBounds, downsampleWidth, downsampleHeight) {
        val source = TextureViewFrameSource(
            textureView = textureView,
            backdropOriginProvider = state.originProvider,
            trackBounds = trackBounds,
            downsampleWidth = downsampleWidth,
            downsampleHeight = downsampleHeight,
        )
        state.attachSource(source)
        onDispose {
            state.detachSource(source)
        }
    }
}

/**
 * High-level Composable hosting a hardware-overlay [SurfaceView] that automatically attaches to
 * [state] (defaulting to [LocalAmbientLightState.current]) and reports its bounds via
 * [Modifier.ambientSourceBounds].
 */
@Composable
public fun AmbientSurfaceView(
    onAttach: (SurfaceView) -> Unit,
    modifier: Modifier = Modifier,
    onDetach: (SurfaceView) -> Unit = {},
    state: AmbientLightState? = LocalAmbientLightState.current,
    downsampleWidth: Int = 128,
    downsampleHeight: Int = 72,
    attachKey: Any? = Unit,
) {
    val context = LocalContext.current
    val surfaceView = remember(context) { SurfaceView(context) }
    val currentOnAttach by rememberUpdatedState(onAttach)
    val currentOnDetach by rememberUpdatedState(onDetach)

    if (state != null) {
        AmbientSurfaceConnector(
            state = state,
            surfaceView = surfaceView,
            trackBounds = false,
            downsampleWidth = downsampleWidth,
            downsampleHeight = downsampleHeight,
        )
    }

    DisposableEffect(surfaceView, attachKey) {
        currentOnAttach(surfaceView)
        onDispose {
            currentOnDetach(surfaceView)
        }
    }

    val finalModifier = if (state != null) {
        modifier.ambientSourceBounds(state)
    } else {
        modifier
    }

    key(surfaceView) {
        AndroidView(
            factory = {
                (surfaceView.parent as? ViewGroup)?.removeView(surfaceView)
                surfaceView
            },
            modifier = finalModifier,
        )
    }
}

/**
 * High-level Composable hosting an [InterceptingTextureView] that automatically attaches to
 * [state] (defaulting to [LocalAmbientLightState.current]) and reports its bounds via
 * [Modifier.ambientSourceBounds].
 */
@Composable
public fun AmbientVideoSurface(
    onAttach: (InterceptingTextureView) -> Unit,
    modifier: Modifier = Modifier,
    onDetach: (InterceptingTextureView) -> Unit = {},
    state: AmbientLightState? = LocalAmbientLightState.current,
    downsampleWidth: Int = 128,
    downsampleHeight: Int = 72,
    attachKey: Any? = Unit,
) {
    val context = LocalContext.current
    val textureView = remember(context) { InterceptingTextureView(context) }
    val currentOnAttach by rememberUpdatedState(onAttach)
    val currentOnDetach by rememberUpdatedState(onDetach)

    if (state != null) {
        AmbientVideoConnector(
            state = state,
            textureView = textureView,
            trackBounds = false,
            downsampleWidth = downsampleWidth,
            downsampleHeight = downsampleHeight,
        )
    }

    DisposableEffect(textureView, attachKey) {
        currentOnAttach(textureView)
        onDispose {
            currentOnDetach(textureView)
        }
    }

    val finalModifier = if (state != null) {
        modifier.ambientSourceBounds(state)
    } else {
        modifier
    }

    key(textureView) {
        AndroidView(
            factory = {
                (textureView.parent as? ViewGroup)?.removeView(textureView)
                textureView
            },
            modifier = finalModifier,
        )
    }
}
