package io.github.lapcevichme.ambientlight

import android.os.Parcel
import android.os.Parcelable
import androidx.compose.runtime.Immutable

/**
 * Immutable configuration snapshot for all ambient light rendering and capture parameters.
 *
 * All numeric fields are sanitized on construction (non-finite `NaN` / `Infinity` values fall back
 * to [Default] and out-of-range parameters are clamped to safe bounds).
 *
 * Implements [Parcelable] manually so it can be stored directly in `SavedStateHandle`, `Bundle`,
 * or Compose `rememberSaveable` without extra plugins or custom savers.
 */
@Immutable
public class AmbientConfig private constructor(
    public val isEnabled: Boolean,
    public val blur: Float,
    public val brightness: Float,
    public val vibrance: Float,
    public val contrast: Float,
    public val spreadLimit: Float,
    public val edgeSize: Float,
    public val fadeStart: Float,
    public val fadeCurve: Float,
    public val flickerReduction: Int,
    public val isOledMode: Boolean,
    public val directionalBlur: Boolean,
    public val detectLetterbox: Boolean,
    public val detectPillarbox: Boolean,
    public val cropLetterbox: Boolean,
    public val directions: AmbientDirections,
    public val maxFps: Int,
) : Parcelable {

    public fun newBuilder(): Builder = Builder().apply {
        isEnabled = this@AmbientConfig.isEnabled
        blur = this@AmbientConfig.blur
        brightness = this@AmbientConfig.brightness
        vibrance = this@AmbientConfig.vibrance
        contrast = this@AmbientConfig.contrast
        spreadLimit = this@AmbientConfig.spreadLimit
        edgeSize = this@AmbientConfig.edgeSize
        fadeStart = this@AmbientConfig.fadeStart
        fadeCurve = this@AmbientConfig.fadeCurve
        flickerReduction = this@AmbientConfig.flickerReduction
        isOledMode = this@AmbientConfig.isOledMode
        directionalBlur = this@AmbientConfig.directionalBlur
        detectLetterbox = this@AmbientConfig.detectLetterbox
        detectPillarbox = this@AmbientConfig.detectPillarbox
        cropLetterbox = this@AmbientConfig.cropLetterbox
        directions = this@AmbientConfig.directions
        maxFps = this@AmbientConfig.maxFps
    }

    public fun copy(block: Builder.() -> Unit): AmbientConfig = newBuilder().apply(block).build()

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeByte(if (isEnabled) 1 else 0)
        dest.writeFloat(blur)
        dest.writeFloat(brightness)
        dest.writeFloat(vibrance)
        dest.writeFloat(contrast)
        dest.writeFloat(spreadLimit)
        dest.writeFloat(edgeSize)
        dest.writeFloat(fadeStart)
        dest.writeFloat(fadeCurve)
        dest.writeInt(flickerReduction)
        dest.writeByte(if (isOledMode) 1 else 0)
        dest.writeByte(if (directionalBlur) 1 else 0)
        dest.writeByte(if (detectLetterbox) 1 else 0)
        dest.writeByte(if (detectPillarbox) 1 else 0)
        dest.writeByte(if (cropLetterbox) 1 else 0)
        dest.writeByte(if (directions.top) 1 else 0)
        dest.writeByte(if (directions.right) 1 else 0)
        dest.writeByte(if (directions.bottom) 1 else 0)
        dest.writeByte(if (directions.left) 1 else 0)
        dest.writeInt(maxFps)
    }

    override fun describeContents(): Int = 0

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AmbientConfig) return false
        return isEnabled == other.isEnabled &&
            blur == other.blur &&
            brightness == other.brightness &&
            vibrance == other.vibrance &&
            contrast == other.contrast &&
            spreadLimit == other.spreadLimit &&
            edgeSize == other.edgeSize &&
            fadeStart == other.fadeStart &&
            fadeCurve == other.fadeCurve &&
            flickerReduction == other.flickerReduction &&
            isOledMode == other.isOledMode &&
            directionalBlur == other.directionalBlur &&
            detectLetterbox == other.detectLetterbox &&
            detectPillarbox == other.detectPillarbox &&
            cropLetterbox == other.cropLetterbox &&
            directions == other.directions &&
            maxFps == other.maxFps
    }

    override fun hashCode(): Int {
        var result = isEnabled.hashCode()
        result = 31 * result + blur.hashCode()
        result = 31 * result + brightness.hashCode()
        result = 31 * result + vibrance.hashCode()
        result = 31 * result + contrast.hashCode()
        result = 31 * result + spreadLimit.hashCode()
        result = 31 * result + edgeSize.hashCode()
        result = 31 * result + fadeStart.hashCode()
        result = 31 * result + fadeCurve.hashCode()
        result = 31 * result + flickerReduction
        result = 31 * result + isOledMode.hashCode()
        result = 31 * result + directionalBlur.hashCode()
        result = 31 * result + detectLetterbox.hashCode()
        result = 31 * result + detectPillarbox.hashCode()
        result = 31 * result + cropLetterbox.hashCode()
        result = 31 * result + directions.hashCode()
        result = 31 * result + maxFps
        return result
    }

    override fun toString(): String =
        "AmbientConfig(" +
            "isEnabled=$isEnabled, " +
            "blur=$blur, " +
            "brightness=$brightness, " +
            "vibrance=$vibrance, " +
            "contrast=$contrast, " +
            "spreadLimit=$spreadLimit, " +
            "edgeSize=$edgeSize, " +
            "fadeStart=$fadeStart, " +
            "fadeCurve=$fadeCurve, " +
            "flickerReduction=$flickerReduction, " +
            "isOledMode=$isOledMode, " +
            "directionalBlur=$directionalBlur, " +
            "detectLetterbox=$detectLetterbox, " +
            "detectPillarbox=$detectPillarbox, " +
            "cropLetterbox=$cropLetterbox, " +
            "directions=$directions, " +
            "maxFps=$maxFps" +
            ")"

    public class Builder {
        public var isEnabled: Boolean = DEFAULT_ENABLED
        public var blur: Float = DEFAULT_BLUR
        public var brightness: Float = DEFAULT_BRIGHTNESS
        public var vibrance: Float = DEFAULT_VIBRANCE
        public var contrast: Float = DEFAULT_CONTRAST
        public var spreadLimit: Float = DEFAULT_SPREAD_LIMIT
        public var edgeSize: Float = DEFAULT_EDGE_SIZE
        public var fadeStart: Float = DEFAULT_FADE_START
        public var fadeCurve: Float = DEFAULT_FADE_CURVE
        public var flickerReduction: Int = DEFAULT_FLICKER_REDUCTION
        public var isOledMode: Boolean = DEFAULT_OLED_MODE
        public var directionalBlur: Boolean = DEFAULT_DIRECTIONAL_BLUR
        public var detectLetterbox: Boolean = DEFAULT_DETECT_LETTERBOX
        public var detectPillarbox: Boolean = DEFAULT_DETECT_PILLARBOX
        public var cropLetterbox: Boolean = DEFAULT_CROP_LETTERBOX
        public var directions: AmbientDirections = AmbientDirections.All
        public var maxFps: Int = DEFAULT_MAX_FPS

        public fun build(): AmbientConfig = AmbientConfig(
            isEnabled = isEnabled,
            blur = if (blur.isFinite()) blur.coerceAtLeast(0f) else DEFAULT_BLUR,
            brightness = if (brightness.isFinite()) brightness.coerceAtLeast(0f) else DEFAULT_BRIGHTNESS,
            vibrance = if (vibrance.isFinite()) vibrance.coerceIn(-1f, 1f) else DEFAULT_VIBRANCE,
            contrast = if (contrast.isFinite()) contrast.coerceAtLeast(0f) else DEFAULT_CONTRAST,
            spreadLimit = if (spreadLimit.isFinite()) spreadLimit.coerceAtLeast(0f) else DEFAULT_SPREAD_LIMIT,
            edgeSize = if (edgeSize.isFinite()) edgeSize.coerceAtLeast(0f) else DEFAULT_EDGE_SIZE,
            fadeStart = if (fadeStart.isFinite()) fadeStart.coerceIn(0f, 1f) else DEFAULT_FADE_START,
            fadeCurve = if (fadeCurve.isFinite()) fadeCurve.coerceAtLeast(1f) else DEFAULT_FADE_CURVE,
            flickerReduction = flickerReduction.coerceIn(0, 100),
            isOledMode = isOledMode,
            directionalBlur = directionalBlur,
            detectLetterbox = detectLetterbox,
            detectPillarbox = detectPillarbox,
            cropLetterbox = cropLetterbox,
            directions = directions,
            maxFps = if (maxFps <= 0) 0 else maxFps.coerceAtMost(MAX_FPS_LIMIT),
        )
    }

    public companion object {
        public const val MAX_FPS_LIMIT: Int = 120

        private const val DEFAULT_ENABLED = true
        private const val DEFAULT_BLUR = 30f
        private const val DEFAULT_BRIGHTNESS = 1.0f
        private const val DEFAULT_VIBRANCE = 0.0f
        private const val DEFAULT_CONTRAST = 1.0f
        private const val DEFAULT_SPREAD_LIMIT = 0.40f
        private const val DEFAULT_EDGE_SIZE = 0.12f
        private const val DEFAULT_FADE_START = 0.15f
        private const val DEFAULT_FADE_CURVE = 35f
        private const val DEFAULT_FLICKER_REDUCTION = 10
        private const val DEFAULT_OLED_MODE = false
        private const val DEFAULT_DIRECTIONAL_BLUR = false
        private const val DEFAULT_DETECT_LETTERBOX = true
        private const val DEFAULT_DETECT_PILLARBOX = false
        private const val DEFAULT_CROP_LETTERBOX = false
        private const val DEFAULT_MAX_FPS = 30

        public val Default: AmbientConfig = Builder().build()

        public val Subtle: AmbientConfig = Builder().apply {
            blur = 38f
            brightness = 0.65f
            spreadLimit = 0.28f
            flickerReduction = 20
        }.build()

        public val Cinema: AmbientConfig = Builder().apply {
            blur = 35f
            brightness = 0.90f
            spreadLimit = 0.55f
            flickerReduction = 25
            isOledMode = true
            detectLetterbox = true
        }.build()

        public val Vivid: AmbientConfig = Builder().apply {
            blur = 25f
            brightness = 1.15f
            vibrance = 0.45f
            contrast = 1.10f
            spreadLimit = 0.50f
        }.build()

        public val BatterySaver: AmbientConfig = Builder().apply {
            blur = 20f
            brightness = 0.85f
            spreadLimit = 0.30f
            flickerReduction = 30
            directionalBlur = false
            maxFps = 15
        }.build()

        @JvmField
        public val CREATOR: Parcelable.Creator<AmbientConfig> =
            object : Parcelable.Creator<AmbientConfig> {
                override fun createFromParcel(source: Parcel): AmbientConfig = Builder().apply {
                    isEnabled = source.readByte() != 0.toByte()
                    blur = source.readFloat()
                    brightness = source.readFloat()
                    vibrance = source.readFloat()
                    contrast = source.readFloat()
                    spreadLimit = source.readFloat()
                    edgeSize = source.readFloat()
                    fadeStart = source.readFloat()
                    fadeCurve = source.readFloat()
                    flickerReduction = source.readInt()
                    isOledMode = source.readByte() != 0.toByte()
                    directionalBlur = source.readByte() != 0.toByte()
                    detectLetterbox = source.readByte() != 0.toByte()
                    detectPillarbox = source.readByte() != 0.toByte()
                    cropLetterbox = source.readByte() != 0.toByte()
                    val top = source.readByte() != 0.toByte()
                    val right = source.readByte() != 0.toByte()
                    val bottom = source.readByte() != 0.toByte()
                    val left = source.readByte() != 0.toByte()
                    directions = AmbientDirections(top = top, right = right, bottom = bottom, left = left)
                    maxFps = source.readInt()
                }.build()

                override fun newArray(size: Int): Array<AmbientConfig?> = arrayOfNulls(size)
            }
    }
}

public inline fun AmbientConfig(block: AmbientConfig.Builder.() -> Unit): AmbientConfig =
    AmbientConfig.Builder().apply(block).build()
