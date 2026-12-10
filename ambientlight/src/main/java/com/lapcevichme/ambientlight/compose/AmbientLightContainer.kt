package com.lapcevichme.ambientlight.compose

import android.annotation.SuppressLint
import android.view.SurfaceView
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.lapcevichme.ambientlight.ambient.AmbientBackdropView
import com.lapcevichme.ambientlight.ambient.AmbientConfig
import com.lapcevichme.ambientlight.player.InterceptingTextureView

/**
 * State holder controlling all parameters of the ambient light glow and rays.
 */
@Stable
class AmbientLightState(
    initialEnabled: Boolean = true,
    initialBlur: Float = 30f,
    initialBrightness: Float = 1.0f,
    initialVibrance: Float = 0.0f,
    initialSpreadLimit: Float = 0.40f,
    initialEdgeSize: Float = 0.12f,
    initialFlickerReduction: Int = 10,
    initialContrast: Float = 1.0f,
    initialIsOledMode: Boolean = false,
    initialDetectLetterbox: Boolean = true,
    initialFadeStart: Float = 0.15f,
    initialFadeCurve: Float = 35f,
    initialDirectionTop: Boolean = true,
    initialDirectionBottom: Boolean = true,
    initialDirectionLeft: Boolean = true,
    initialDirectionRight: Boolean = true,
    initialMaxFps: Int = 30,
    initialDetectPillarbox: Boolean = false,
    initialCropLetterbox: Boolean = false,
    initialDirectionalBlur: Boolean = false
) {
    var isEnabled by mutableStateOf(initialEnabled)
    var blur by mutableFloatStateOf(initialBlur)
    var brightness by mutableFloatStateOf(initialBrightness)
    var vibrance by mutableFloatStateOf(initialVibrance)
    var spreadLimit by mutableFloatStateOf(initialSpreadLimit)
    var edgeSize by mutableFloatStateOf(initialEdgeSize)
    var flickerReduction by mutableIntStateOf(initialFlickerReduction)
    var contrast by mutableFloatStateOf(initialContrast)
    var isOledMode by mutableStateOf(initialIsOledMode)
    var detectLetterbox by mutableStateOf(initialDetectLetterbox)
    var detectPillarbox by mutableStateOf(initialDetectPillarbox)
    var cropLetterbox by mutableStateOf(initialCropLetterbox)
    var fadeStart by mutableFloatStateOf(initialFadeStart)
    var fadeCurve by mutableFloatStateOf(initialFadeCurve)
    var directionTop by mutableStateOf(initialDirectionTop)
    var directionBottom by mutableStateOf(initialDirectionBottom)
    var directionLeft by mutableStateOf(initialDirectionLeft)
    var directionRight by mutableStateOf(initialDirectionRight)
    var maxFps by mutableIntStateOf(initialMaxFps)
    var directionalBlur by mutableStateOf(initialDirectionalBlur)

    constructor(initialConfig: AmbientConfig) : this(
        initialEnabled = initialConfig.isEnabled,
        initialBlur = initialConfig.blur,
        initialBrightness = initialConfig.brightness,
        initialVibrance = initialConfig.vibrance,
        initialSpreadLimit = initialConfig.spreadLimit,
        initialEdgeSize = initialConfig.edgeSize,
        initialFlickerReduction = initialConfig.flickerReduction,
        initialContrast = initialConfig.contrast,
        initialIsOledMode = initialConfig.isOledMode,
        initialDetectLetterbox = initialConfig.detectLetterbox,
        initialFadeStart = initialConfig.fadeStart,
        initialFadeCurve = initialConfig.fadeCurve,
        initialDirectionTop = initialConfig.directionTop,
        initialDirectionBottom = initialConfig.directionBottom,
        initialDirectionLeft = initialConfig.directionLeft,
        initialDirectionRight = initialConfig.directionRight,
        initialMaxFps = initialConfig.maxFps,
        initialDetectPillarbox = initialConfig.detectPillarbox,
        initialCropLetterbox = initialConfig.cropLetterbox,
        initialDirectionalBlur = initialConfig.directionalBlur
    )

    /**
     * Captures the current mutable state as an immutable [AmbientConfig] snapshot.
     */
    fun toConfig(): AmbientConfig = AmbientConfig(
        isEnabled = isEnabled,
        blur = blur,
        brightness = brightness,
        vibrance = vibrance,
        contrast = contrast,
        spreadLimit = spreadLimit,
        edgeSize = edgeSize,
        flickerReduction = flickerReduction,
        isOledMode = isOledMode,
        detectLetterbox = detectLetterbox,
        detectPillarbox = detectPillarbox,
        cropLetterbox = cropLetterbox,
        fadeStart = fadeStart,
        fadeCurve = fadeCurve,
        directionTop = directionTop,
        directionBottom = directionBottom,
        directionLeft = directionLeft,
        directionRight = directionRight,
        maxFps = maxFps,
        directionalBlur = directionalBlur
    )

    /**
     * Applies all values from [config] into this state holder.
     */
    fun applyConfig(config: AmbientConfig) {
        isEnabled = config.isEnabled
        blur = config.blur
        brightness = config.brightness
        vibrance = config.vibrance
        contrast = config.contrast
        spreadLimit = config.spreadLimit
        edgeSize = config.edgeSize
        flickerReduction = config.flickerReduction
        isOledMode = config.isOledMode
        detectLetterbox = config.detectLetterbox
        detectPillarbox = config.detectPillarbox
        cropLetterbox = config.cropLetterbox
        fadeStart = config.fadeStart
        fadeCurve = config.fadeCurve
        directionTop = config.directionTop
        directionBottom = config.directionBottom
        directionLeft = config.directionLeft
        directionRight = config.directionRight
        maxFps = config.maxFps
        directionalBlur = config.directionalBlur
    }

    /**
     * Resets all parameters to their optimal default settings.
     */
    fun resetToDefaults() {
        applyConfig(AmbientConfig.Default)
    }

    /**
     * Synchronizes this state's properties into the backing [AmbientBackdropView].
     */
    fun applyTo(backdropView: AmbientBackdropView) {
        backdropView.applyConfig(toConfig())
    }

    companion object {
        val Saver: Saver<AmbientLightState, AmbientConfig> = Saver(
            save = { it.toConfig() },
            restore = { AmbientLightState(it) }
        )
    }
}

/**
 * Creates and remembers an [AmbientLightState] initialized from an [AmbientConfig].
 */
@Composable
fun rememberAmbientLightState(
    initialConfig: AmbientConfig
): AmbientLightState {
    return rememberSaveable(saver = AmbientLightState.Saver) {
        AmbientLightState(initialConfig)
    }
}

/**
 * Creates and remembers an [AmbientLightState].
 */
@Composable
fun rememberAmbientLightState(
    initialEnabled: Boolean = true,
    initialBlur: Float = 30f,
    initialBrightness: Float = 1.0f,
    initialVibrance: Float = 0.0f,
    initialSpreadLimit: Float = 0.40f,
    initialEdgeSize: Float = 0.12f,
    initialFlickerReduction: Int = 10,
    initialContrast: Float = 1.0f,
    initialIsOledMode: Boolean = false,
    initialDetectLetterbox: Boolean = true,
    initialFadeStart: Float = 0.15f,
    initialFadeCurve: Float = 35f,
    initialDirectionTop: Boolean = true,
    initialDirectionBottom: Boolean = true,
    initialDirectionLeft: Boolean = true,
    initialDirectionRight: Boolean = true,
    initialMaxFps: Int = 30,
    initialDetectPillarbox: Boolean = false,
    initialCropLetterbox: Boolean = false,
    initialDirectionalBlur: Boolean = false
): AmbientLightState {
    return rememberSaveable(saver = AmbientLightState.Saver) {
        AmbientLightState(
            initialEnabled = initialEnabled,
            initialBlur = initialBlur,
            initialBrightness = initialBrightness,
            initialVibrance = initialVibrance,
            initialSpreadLimit = initialSpreadLimit,
            initialEdgeSize = initialEdgeSize,
            initialFlickerReduction = initialFlickerReduction,
            initialContrast = initialContrast,
            initialIsOledMode = initialIsOledMode,
            initialDetectLetterbox = initialDetectLetterbox,
            initialFadeStart = initialFadeStart,
            initialFadeCurve = initialFadeCurve,
            initialDirectionTop = initialDirectionTop,
            initialDirectionBottom = initialDirectionBottom,
            initialDirectionLeft = initialDirectionLeft,
            initialDirectionRight = initialDirectionRight,
            initialMaxFps = initialMaxFps,
            initialDetectPillarbox = initialDetectPillarbox,
            initialCropLetterbox = initialCropLetterbox,
            initialDirectionalBlur = initialDirectionalBlur
        )
    }
}

/**
 * Provides the enclosing [AmbientLightContainer]'s [AmbientBackdropView] to descendant composables
 * such as [AmbientVideoSurface] and [AmbientSurfaceView].
 */
val LocalAmbientBackdropView = staticCompositionLocalOf<AmbientBackdropView?> { null }

/**
 * Top-level Composable container placing [AmbientBackdropView] behind user content
 * and automatically keeping light parameters synchronized.
 */
@Composable
fun AmbientLightContainer(
    state: AmbientLightState,
    modifier: Modifier = Modifier,
    backdropView: AmbientBackdropView = rememberAmbientBackdropView(),
    content: @Composable BoxScope.(backdropView: AmbientBackdropView) -> Unit
) {
    Box(modifier = modifier) {
        // LAYER 0: Ambient Backdrop View matching container bounds
        key(backdropView) {
            AndroidView(
                factory = {
                    (backdropView.parent as? ViewGroup)?.removeView(backdropView)
                    backdropView
                },
                update = { view -> state.applyTo(view) },
                modifier = Modifier.matchParentSize()
            )
        }

        // LAYER 1: Foreground video content and controls
        CompositionLocalProvider(LocalAmbientBackdropView provides backdropView) {
            content(backdropView)
        }
    }
}

/**
 * Helper to remember an [AmbientBackdropView] instance bound to the local context.
 */
@Composable
fun rememberAmbientBackdropView(): AmbientBackdropView {
    val context = LocalContext.current
    return remember(context) { AmbientBackdropView(context) }
}

/**
 * Helper to link an [InterceptingTextureView] with an [AmbientBackdropView],
 * creating a zero-allocation frame capture loop and automatic position synchronization.
 */
@SuppressLint("ComposableNaming")
@Composable
fun rememberAmbientVideoConnector(
    backdropView: AmbientBackdropView,
    textureView: InterceptingTextureView,
    downsampleWidth: Int = 128,
    downsampleHeight: Int = 72
) {
    DisposableEffect(backdropView, textureView, downsampleWidth, downsampleHeight) {
        backdropView.attachTextureView(textureView, downsampleWidth, downsampleHeight)
        onDispose {
            backdropView.detachTextureView(textureView)
        }
    }
}

/**
 * Helper to link a [SurfaceView] with an [AmbientBackdropView] using asynchronous `PixelCopy`
 * capture on a background thread.
 *
 * Lower battery consumption (hardware overlay) and no synchronous GPU readback on the UI thread,
 * at the cost of a ~1-frame lag during scrolling/animations. DRM-protected content (`FLAG_SECURE`)
 * still cannot be captured. Capture rate follows [AmbientLightState.maxFps] (falling back to 30 fps
 * when `<= 0`).
 */
@SuppressLint("ComposableNaming")
@Composable
fun rememberAmbientSurfaceConnector(
    backdropView: AmbientBackdropView,
    surfaceView: SurfaceView,
    downsampleWidth: Int = 128,
    downsampleHeight: Int = 72
) {
    DisposableEffect(backdropView, surfaceView, downsampleWidth, downsampleHeight) {
        backdropView.attachSurfaceView(surfaceView, downsampleWidth, downsampleHeight)
        onDispose {
            backdropView.detachSurfaceView(surfaceView)
        }
    }
}

