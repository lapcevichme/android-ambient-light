package com.lapcevichme.ambientlight.ambient

import android.os.Parcel
import android.os.Parcelable
import androidx.compose.runtime.Immutable

/**
 * Immutable configuration snapshot for all ambient light rendering and capture parameters.
 *
 * Implements [Parcelable] so it can be stored directly in `SavedStateHandle`, `Bundle`, or
 * Compose `rememberSaveable` without a custom `Saver`.
 */
@Immutable
public data class AmbientConfig(
    public val isEnabled: Boolean = true,
    public val blur: Float = 30f,
    public val brightness: Float = 1.0f,
    public val vibrance: Float = 0.0f,
    public val contrast: Float = 1.0f,
    public val spreadLimit: Float = 0.40f,
    public val edgeSize: Float = 0.12f,
    public val flickerReduction: Int = 10,
    public val isOledMode: Boolean = false,
    public val detectLetterbox: Boolean = true,
    public val detectPillarbox: Boolean = false,
    public val cropLetterbox: Boolean = false,
    public val fadeStart: Float = 0.15f,
    public val fadeCurve: Float = 35f,
    public val directionTop: Boolean = true,
    public val directionBottom: Boolean = true,
    public val directionLeft: Boolean = true,
    public val directionRight: Boolean = true,
    public val maxFps: Int = 30,
    public val directionalBlur: Boolean = false
) : Parcelable {

    private constructor(parcel: Parcel) : this(
        isEnabled = parcel.readByte() != 0.toByte(),
        blur = parcel.readFloat(),
        brightness = parcel.readFloat(),
        vibrance = parcel.readFloat(),
        contrast = parcel.readFloat(),
        spreadLimit = parcel.readFloat(),
        edgeSize = parcel.readFloat(),
        flickerReduction = parcel.readInt(),
        isOledMode = parcel.readByte() != 0.toByte(),
        detectLetterbox = parcel.readByte() != 0.toByte(),
        detectPillarbox = parcel.readByte() != 0.toByte(),
        cropLetterbox = parcel.readByte() != 0.toByte(),
        fadeStart = parcel.readFloat(),
        fadeCurve = parcel.readFloat(),
        directionTop = parcel.readByte() != 0.toByte(),
        directionBottom = parcel.readByte() != 0.toByte(),
        directionLeft = parcel.readByte() != 0.toByte(),
        directionRight = parcel.readByte() != 0.toByte(),
        maxFps = parcel.readInt(),
        directionalBlur = parcel.readByte() != 0.toByte()
    )

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeByte(if (isEnabled) 1 else 0)
        dest.writeFloat(blur)
        dest.writeFloat(brightness)
        dest.writeFloat(vibrance)
        dest.writeFloat(contrast)
        dest.writeFloat(spreadLimit)
        dest.writeFloat(edgeSize)
        dest.writeInt(flickerReduction)
        dest.writeByte(if (isOledMode) 1 else 0)
        dest.writeByte(if (detectLetterbox) 1 else 0)
        dest.writeByte(if (detectPillarbox) 1 else 0)
        dest.writeByte(if (cropLetterbox) 1 else 0)
        dest.writeFloat(fadeStart)
        dest.writeFloat(fadeCurve)
        dest.writeByte(if (directionTop) 1 else 0)
        dest.writeByte(if (directionBottom) 1 else 0)
        dest.writeByte(if (directionLeft) 1 else 0)
        dest.writeByte(if (directionRight) 1 else 0)
        dest.writeInt(maxFps)
        dest.writeByte(if (directionalBlur) 1 else 0)
    }

    override fun describeContents(): Int = 0

    /**
     * Returns a sanitized copy with non-finite (`NaN` / `Infinity`) values replaced by defaults
     * and out-of-range parameters clamped to safe bounds. Returns `this` without allocating when
     * all fields are already valid.
     */
    public fun normalized(): AmbientConfig {
        val safeBlur = if (blur.isFinite()) blur.coerceAtLeast(0f) else Default.blur
        val safeBrightness = if (brightness.isFinite()) brightness.coerceAtLeast(0f) else Default.brightness
        val safeVibrance = if (vibrance.isFinite()) vibrance.coerceIn(-1f, 1f) else Default.vibrance
        val safeContrast = if (contrast.isFinite()) contrast.coerceAtLeast(0f) else Default.contrast
        val safeSpread = if (spreadLimit.isFinite()) spreadLimit.coerceAtLeast(0f) else Default.spreadLimit
        val safeEdge = if (edgeSize.isFinite()) edgeSize.coerceAtLeast(0f) else Default.edgeSize
        val safeFlicker = flickerReduction.coerceIn(0, 100)
        val safeFadeStart = if (fadeStart.isFinite()) fadeStart.coerceIn(0f, 1f) else Default.fadeStart
        val safeFadeCurve = if (fadeCurve.isFinite()) fadeCurve.coerceAtLeast(1f) else Default.fadeCurve
        val safeMaxFps = if (maxFps <= 0) 0 else maxFps.coerceAtMost(MAX_FPS_LIMIT)

        if (safeBlur == blur &&
            safeBrightness == brightness &&
            safeVibrance == vibrance &&
            safeContrast == contrast &&
            safeSpread == spreadLimit &&
            safeEdge == edgeSize &&
            safeFlicker == flickerReduction &&
            safeFadeStart == fadeStart &&
            safeFadeCurve == fadeCurve &&
            safeMaxFps == maxFps
        ) {
            return this
        }
        return copy(
            blur = safeBlur,
            brightness = safeBrightness,
            vibrance = safeVibrance,
            contrast = safeContrast,
            spreadLimit = safeSpread,
            edgeSize = safeEdge,
            flickerReduction = safeFlicker,
            fadeStart = safeFadeStart,
            fadeCurve = safeFadeCurve,
            maxFps = safeMaxFps
        )
    }

    public companion object {
        public const val MAX_FPS_LIMIT: Int = 120
        public val Default: AmbientConfig = AmbientConfig()

        @JvmField
        public val CREATOR: Parcelable.Creator<AmbientConfig> = object : Parcelable.Creator<AmbientConfig> {
            override fun createFromParcel(source: Parcel): AmbientConfig = AmbientConfig(source)
            override fun newArray(size: Int): Array<AmbientConfig?> = arrayOfNulls(size)
        }
    }
}
