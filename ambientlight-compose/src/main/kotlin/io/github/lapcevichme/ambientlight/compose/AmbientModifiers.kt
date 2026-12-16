package io.github.lapcevichme.ambientlight.compose

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow

/**
 * Draws the dynamic ambient light backdrop natively in Compose behind the modified composable,
 * invalidating only the draw phase when new frames arrive (zero subtree recomposition).
 */
public fun Modifier.ambientBackdrop(state: AmbientLightState): Modifier =
    this
        .onGloballyPositioned { coords ->
            val origin = coords.positionInWindow()
            state.updateBackdropWindowOrigin(origin.x, origin.y)
        }
        .drawBehind {
            // Reading frameTickState inside drawBehind scopes invalidation strictly to the draw phase.
            state.frameTickState.intValue
            val w = size.width.toInt()
            val h = size.height.toInt()
            if (w > 0 && h > 0) {
                drawIntoCanvas { canvas ->
                    state.engine.draw(canvas.nativeCanvas, w, h)
                }
            }
        }

/**
 * Reports the modified composable's layout bounds relative to the enclosing [ambientBackdrop]
 * container so ambient glow aligns spatially without `ViewTreeObserver.OnPreDrawListener` traversal.
 */
public fun Modifier.ambientSourceBounds(state: AmbientLightState): Modifier =
    this.onGloballyPositioned { coords ->
        val pos = coords.positionInWindow()
        state.updateComposeSourceWindowBounds(
            windowX = pos.x,
            windowY = pos.y,
            width = coords.size.width.toFloat(),
            height = coords.size.height.toFloat(),
        )
    }
