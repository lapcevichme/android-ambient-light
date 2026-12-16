package io.github.lapcevichme.ambientlight.compose

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.lapcevichme.ambientlight.AmbientConfig
import io.github.lapcevichme.ambientlight.AmbientCropBounds
import io.github.lapcevichme.ambientlight.AmbientEngine
import io.github.lapcevichme.ambientlight.AmbientFrameSource
import io.github.lapcevichme.ambientlight.AmbientOriginProvider

/**
 * Compose state holder owning an [AmbientEngine] and exposing snapshot-backed [config],
 * [dominantColor], and [detectedCrop] for reactive UI and zero-recomposition backdrop drawing.
 */
@Stable
public class AmbientLightState(
    initialConfig: AmbientConfig = AmbientConfig.Default,
) {
    private var configState: AmbientConfig by mutableStateOf(initialConfig)
    private var dominantColorState: Color? by mutableStateOf(null)
    private var detectedCropState: AmbientCropBounds by mutableStateOf(AmbientCropBounds.None)

    // Bumped on Main Thread by engine.onFrameReady; read inside Modifier.drawBehind so frames
    // invalidate only the draw phase without recomposing the Compose subtree.
    internal val frameTickState: MutableIntState = mutableIntStateOf(0)

    internal val engine: AmbientEngine = AmbientEngine(initialConfig).apply {
        onFrameReady = { frameTickState.intValue++ }
        onDominantColorChanged = { argb -> dominantColorState = Color(argb) }
        onDetectedCropChanged = { crop -> detectedCropState = crop }
    }

    // Window-space origin of Modifier.ambientBackdrop and optional Compose-reported source bounds
    internal var hasBackdropOrigin: Boolean = false
        private set
    internal var backdropWindowX: Float = 0f
        private set
    internal var backdropWindowY: Float = 0f
        private set

    private var hasComposeSourceBounds: Boolean = false
    private var sourceWindowX: Float = 0f
    private var sourceWindowY: Float = 0f
    private var sourceWidth: Float = 0f
    private var sourceHeight: Float = 0f

    internal val originProvider: AmbientOriginProvider = AmbientOriginProvider { outOrigin ->
        if (!hasBackdropOrigin) return@AmbientOriginProvider false
        outOrigin[0] = backdropWindowX
        outOrigin[1] = backdropWindowY
        outOrigin[2] = 1f
        outOrigin[3] = 1f
        true
    }

    public var config: AmbientConfig
        get() = configState
        set(value) {
            if (configState == value) return
            configState = value
            engine.config = value
        }

    public val dominantColor: Color?
        get() = dominantColorState

    public val detectedCrop: AmbientCropBounds
        get() = detectedCropState

    public fun updateConfig(block: AmbientConfig.Builder.() -> Unit) {
        config = config.copy(block)
    }

    public fun resetToDefaults() {
        config = AmbientConfig.Default
    }

    public fun attachSource(source: AmbientFrameSource) {
        engine.attachSource(source)
    }

    public fun detachSource(source: AmbientFrameSource? = null) {
        engine.detachSource(source)
    }

    public fun setPaused(paused: Boolean) {
        engine.setPaused(paused)
    }

    public fun submitFrame(bitmap: ImageBitmap) {
        engine.submitFrame(bitmap.asAndroidBitmap())
    }

    public fun submitFrame(bitmap: Bitmap) {
        engine.submitFrame(bitmap)
    }

    public fun reset() {
        engine.reset()
        dominantColorState = null
        detectedCropState = AmbientCropBounds.None
    }

    internal fun updateBackdropWindowOrigin(x: Float, y: Float) {
        if (hasBackdropOrigin && x == backdropWindowX && y == backdropWindowY) return
        hasBackdropOrigin = true
        backdropWindowX = x
        backdropWindowY = y
        if (hasComposeSourceBounds) {
            pushComposeSourceBounds()
        }
    }

    internal fun updateComposeSourceWindowBounds(
        windowX: Float,
        windowY: Float,
        width: Float,
        height: Float,
    ) {
        if (hasComposeSourceBounds &&
            windowX == sourceWindowX &&
            windowY == sourceWindowY &&
            width == sourceWidth &&
            height == sourceHeight
        ) {
            return
        }
        hasComposeSourceBounds = true
        sourceWindowX = windowX
        sourceWindowY = windowY
        sourceWidth = width
        sourceHeight = height
        pushComposeSourceBounds()
    }

    internal fun release() {
        engine.release()
    }

    private fun pushComposeSourceBounds() {
        val ox = if (hasBackdropOrigin) backdropWindowX else 0f
        val oy = if (hasBackdropOrigin) backdropWindowY else 0f
        val left = sourceWindowX - ox
        val top = sourceWindowY - oy
        engine.updateSourceBounds(
            left = left,
            top = top,
            right = left + sourceWidth,
            bottom = top + sourceHeight,
        )
    }
}

/**
 * Creates and remembers an [AmbientLightState] whose [AmbientConfig] is saved across process
 * recreation and configuration changes via [rememberSaveable], automatically pauses/resumes with
 * [LocalLifecycleOwner], and releases its worker thread on disposal.
 */
@Composable
public fun rememberAmbientLightState(
    initialConfig: AmbientConfig = AmbientConfig.Default,
): AmbientLightState {
    // Persist only the Parcelable AmbientConfig; construct AmbientLightState via regular remember
    // so navigation backstack transitions never resurrect a previously released engine instance.
    val savedConfig = rememberSaveable { mutableStateOf(initialConfig) }
    val state = remember { AmbientLightState(savedConfig.value) }

    LaunchedEffect(state.config) {
        savedConfig.value = state.config
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(state, lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        state.setPaused(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> state.setPaused(false)
                Lifecycle.Event.ON_STOP -> state.setPaused(true)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(state) {
        onDispose {
            state.release()
        }
    }

    return state
}
