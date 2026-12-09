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
data class AmbientConfig(
    val isEnabled: Boolean = true,
    val blur: Float = 30f,
    val brightness: Float = 1.0f,
    val vibrance: Float = 0.0f,
    val contrast: Float = 1.0f,
    val spreadLimit: Float = 0.40f,
    val edgeSize: Float = 0.12f,
    val flickerReduction: Int = 10,
    val isOledMode: Boolean = false,
    val detectLetterbox: Boolean = true,
    val detectPillarbox: Boolean = false,
    val cropLetterbox: Boolean = false,
    val fadeStart: Float = 0.15f,
    val fadeCurve: Float = 35f,
    val directionTop: Boolean = true,
    val directionBottom: Boolean = true,
    val directionLeft: Boolean = true,
    val directionRight: Boolean = true,
    val maxFps: Int = 30,
    val directionalBlur: Boolean = false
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

    companion object {
        val Default = AmbientConfig()

        @JvmField
        val CREATOR: Parcelable.Creator<AmbientConfig> = object : Parcelable.Creator<AmbientConfig> {
            override fun createFromParcel(source: Parcel): AmbientConfig = AmbientConfig(source)
            override fun newArray(size: Int): Array<AmbientConfig?> = arrayOfNulls(size)
        }
    }
}
