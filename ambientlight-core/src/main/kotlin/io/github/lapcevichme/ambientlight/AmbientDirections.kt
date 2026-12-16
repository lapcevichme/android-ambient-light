package io.github.lapcevichme.ambientlight

import androidx.compose.runtime.Immutable

/**
 * Directional mask controlling which sides around the video/image source emit ambient glow.
 */
@Immutable
public class AmbientDirections(
    public val top: Boolean = true,
    public val right: Boolean = true,
    public val bottom: Boolean = true,
    public val left: Boolean = true,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AmbientDirections) return false
        return top == other.top &&
            right == other.right &&
            bottom == other.bottom &&
            left == other.left
    }

    override fun hashCode(): Int {
        var result = top.hashCode()
        result = 31 * result + right.hashCode()
        result = 31 * result + bottom.hashCode()
        result = 31 * result + left.hashCode()
        return result
    }

    override fun toString(): String =
        "AmbientDirections(top=$top, right=$right, bottom=$bottom, left=$left)"

    public companion object {
        public val All: AmbientDirections = AmbientDirections(
            top = true,
            right = true,
            bottom = true,
            left = true,
        )

        public val Vertical: AmbientDirections = AmbientDirections(
            top = true,
            right = false,
            bottom = true,
            left = false,
        )

        public val Horizontal: AmbientDirections = AmbientDirections(
            top = false,
            right = true,
            bottom = false,
            left = true,
        )
    }
}
