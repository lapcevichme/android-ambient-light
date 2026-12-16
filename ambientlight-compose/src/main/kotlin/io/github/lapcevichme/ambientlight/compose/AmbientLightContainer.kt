package io.github.lapcevichme.ambientlight.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * Provides the enclosing [AmbientLightContainer]'s [AmbientLightState] to descendant composables
 * such as [AmbientSurfaceView] and [AmbientVideoSurface].
 */
public val LocalAmbientLightState: ProvidableCompositionLocal<AmbientLightState?> =
    staticCompositionLocalOf { null }

/**
 * Convenience container that applies [Modifier.ambientBackdrop] and provides
 * [LocalAmbientLightState] to [content].
 */
@Composable
public fun AmbientLightContainer(
    state: AmbientLightState,
    modifier: Modifier = Modifier,
    onDominantColorChanged: ((Color) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val currentOnDominantColorChanged by rememberUpdatedState(onDominantColorChanged)
    val dominantColor = state.dominantColor
    LaunchedEffect(dominantColor) {
        if (dominantColor != null) {
            currentOnDominantColorChanged?.invoke(dominantColor)
        }
    }

    Box(modifier = modifier.ambientBackdrop(state)) {
        CompositionLocalProvider(LocalAmbientLightState provides state) {
            content()
        }
    }
}
