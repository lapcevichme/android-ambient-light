package io.github.lapcevichme.ambientlight

import androidx.compose.runtime.Immutable

/**
 * Normalized `[0f..1f]` insets of detected black bars (letterbox / pillarbox) within a video frame.
 *
 * Non-finite (`NaN` / `Infinity`) inputs are sanitized to `0f` and values are clamped to `[0f, 1f]`.
 */
@Immutable
public class AmbientCropBounds(
    top: Float = 0f,
    bottom: Float = 0f,
    left: Float = 0f,
    right: Float = 0f,
) {
    public val top: Float = sanitize(top)
    public val bottom: Float = sanitize(bottom)
    public val left: Float = sanitize(left)
    public val right: Float = sanitize(right)

    public val isEmpty: Boolean
        get() = top == 0f && bottom == 0f && left == 0f && right == 0f

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AmbientCropBounds) return false
        return top == other.top &&
            bottom == other.bottom &&
            left == other.left &&
            right == other.right
    }

    override fun hashCode(): Int {
        var result = top.hashCode()
        result = 31 * result + bottom.hashCode()
        result = 31 * result + left.hashCode()
        result = 31 * result + right.hashCode()
        return result
    }

    override fun toString(): String =
        "AmbientCropBounds(top=$top, bottom=$bottom, left=$left, right=$right)"

    public companion object {
        public val None: AmbientCropBounds = AmbientCropBounds()

        private fun sanitize(value: Float): Float =
            if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    }
}
