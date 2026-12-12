package com.lapcevichme.ambientlight.ambient

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource
import com.lapcevichme.ambientlight.R

/**
 * Customizable text labels for [AmbientSettingsBottomSheet] and [AmbientSettingsContent].
 *
 * Use [AmbientSheetStrings.default] to inherit localized library resources and override only
 * the strings you need (e.g. `AmbientSheetStrings.default(subtitle = "My Player")`), or override
 * all fields to localize into languages not bundled with the library.
 */
@Immutable
public class AmbientSheetStrings private constructor(
    public val title: String,
    public val subtitle: String,
    public val close: String,
    public val enable: String,
    public val statusActive: String,
    public val statusDisabled: String,
    public val sectionBasic: String,
    public val blur: String,
    public val brightness: String,
    public val vibrance: String,
    public val spreadLimit: String,
    public val edgeSize: String,
    public val flickerReduction: String,
    public val sectionAdvanced: String,
    public val sectionAdvancedDesc: String,
    public val sectionDirections: String,
    public val directionTop: String,
    public val directionBottom: String,
    public val directionLeft: String,
    public val directionRight: String,
    public val sectionFilters: String,
    public val contrast: String,
    public val oledMode: String,
    public val oledModeDesc: String,
    public val directionalBlur: String,
    public val directionalBlurDesc: String,
    public val sectionBars: String,
    public val letterbox: String,
    public val letterboxDesc: String,
    public val pillarbox: String,
    public val pillarboxDesc: String,
    public val cropLetterbox: String,
    public val cropLetterboxDesc: String,
    public val sectionFade: String,
    public val fadeStart: String,
    public val fadeCurve: String,
    public val resetDefaults: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AmbientSheetStrings) return false
        return title == other.title &&
            subtitle == other.subtitle &&
            close == other.close &&
            enable == other.enable &&
            statusActive == other.statusActive &&
            statusDisabled == other.statusDisabled &&
            sectionBasic == other.sectionBasic &&
            blur == other.blur &&
            brightness == other.brightness &&
            vibrance == other.vibrance &&
            spreadLimit == other.spreadLimit &&
            edgeSize == other.edgeSize &&
            flickerReduction == other.flickerReduction &&
            sectionAdvanced == other.sectionAdvanced &&
            sectionAdvancedDesc == other.sectionAdvancedDesc &&
            sectionDirections == other.sectionDirections &&
            directionTop == other.directionTop &&
            directionBottom == other.directionBottom &&
            directionLeft == other.directionLeft &&
            directionRight == other.directionRight &&
            sectionFilters == other.sectionFilters &&
            contrast == other.contrast &&
            oledMode == other.oledMode &&
            oledModeDesc == other.oledModeDesc &&
            directionalBlur == other.directionalBlur &&
            directionalBlurDesc == other.directionalBlurDesc &&
            sectionBars == other.sectionBars &&
            letterbox == other.letterbox &&
            letterboxDesc == other.letterboxDesc &&
            pillarbox == other.pillarbox &&
            pillarboxDesc == other.pillarboxDesc &&
            cropLetterbox == other.cropLetterbox &&
            cropLetterboxDesc == other.cropLetterboxDesc &&
            sectionFade == other.sectionFade &&
            fadeStart == other.fadeStart &&
            fadeCurve == other.fadeCurve &&
            resetDefaults == other.resetDefaults
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + subtitle.hashCode()
        result = 31 * result + close.hashCode()
        result = 31 * result + enable.hashCode()
        result = 31 * result + statusActive.hashCode()
        result = 31 * result + statusDisabled.hashCode()
        result = 31 * result + sectionBasic.hashCode()
        result = 31 * result + blur.hashCode()
        result = 31 * result + brightness.hashCode()
        result = 31 * result + vibrance.hashCode()
        result = 31 * result + spreadLimit.hashCode()
        result = 31 * result + edgeSize.hashCode()
        result = 31 * result + flickerReduction.hashCode()
        result = 31 * result + sectionAdvanced.hashCode()
        result = 31 * result + sectionAdvancedDesc.hashCode()
        result = 31 * result + sectionDirections.hashCode()
        result = 31 * result + directionTop.hashCode()
        result = 31 * result + directionBottom.hashCode()
        result = 31 * result + directionLeft.hashCode()
        result = 31 * result + directionRight.hashCode()
        result = 31 * result + sectionFilters.hashCode()
        result = 31 * result + contrast.hashCode()
        result = 31 * result + oledMode.hashCode()
        result = 31 * result + oledModeDesc.hashCode()
        result = 31 * result + directionalBlur.hashCode()
        result = 31 * result + directionalBlurDesc.hashCode()
        result = 31 * result + sectionBars.hashCode()
        result = 31 * result + letterbox.hashCode()
        result = 31 * result + letterboxDesc.hashCode()
        result = 31 * result + pillarbox.hashCode()
        result = 31 * result + pillarboxDesc.hashCode()
        result = 31 * result + cropLetterbox.hashCode()
        result = 31 * result + cropLetterboxDesc.hashCode()
        result = 31 * result + sectionFade.hashCode()
        result = 31 * result + fadeStart.hashCode()
        result = 31 * result + fadeCurve.hashCode()
        result = 31 * result + resetDefaults.hashCode()
        return result
    }

    override fun toString(): String = "AmbientSheetStrings(title=$title, subtitle=$subtitle)"

    public companion object {
        @Composable
        public fun default(
            title: String = stringResource(R.string.ambient_title),
            subtitle: String = stringResource(R.string.ambient_subtitle),
            close: String = stringResource(R.string.ambient_close),
            enable: String = stringResource(R.string.ambient_enable),
            statusActive: String = stringResource(R.string.ambient_status_active),
            statusDisabled: String = stringResource(R.string.ambient_status_disabled),
            sectionBasic: String = stringResource(R.string.ambient_section_basic),
            blur: String = stringResource(R.string.ambient_blur),
            brightness: String = stringResource(R.string.ambient_brightness),
            vibrance: String = stringResource(R.string.ambient_vibrance),
            spreadLimit: String = stringResource(R.string.ambient_spread_limit),
            edgeSize: String = stringResource(R.string.ambient_edge_size),
            flickerReduction: String = stringResource(R.string.ambient_flicker_reduction),
            sectionAdvanced: String = stringResource(R.string.ambient_section_advanced),
            sectionAdvancedDesc: String = stringResource(R.string.ambient_section_advanced_desc),
            sectionDirections: String = stringResource(R.string.ambient_section_directions),
            directionTop: String = stringResource(R.string.ambient_direction_top),
            directionBottom: String = stringResource(R.string.ambient_direction_bottom),
            directionLeft: String = stringResource(R.string.ambient_direction_left),
            directionRight: String = stringResource(R.string.ambient_direction_right),
            sectionFilters: String = stringResource(R.string.ambient_section_filters),
            contrast: String = stringResource(R.string.ambient_contrast),
            oledMode: String = stringResource(R.string.ambient_oled_mode),
            oledModeDesc: String = stringResource(R.string.ambient_oled_mode_desc),
            directionalBlur: String = stringResource(R.string.ambient_directional_blur),
            directionalBlurDesc: String = stringResource(R.string.ambient_directional_blur_desc),
            sectionBars: String = stringResource(R.string.ambient_section_bars),
            letterbox: String = stringResource(R.string.ambient_letterbox),
            letterboxDesc: String = stringResource(R.string.ambient_letterbox_desc),
            pillarbox: String = stringResource(R.string.ambient_pillarbox),
            pillarboxDesc: String = stringResource(R.string.ambient_pillarbox_desc),
            cropLetterbox: String = stringResource(R.string.ambient_crop_letterbox),
            cropLetterboxDesc: String = stringResource(R.string.ambient_crop_letterbox_desc),
            sectionFade: String = stringResource(R.string.ambient_section_fade),
            fadeStart: String = stringResource(R.string.ambient_fade_start),
            fadeCurve: String = stringResource(R.string.ambient_fade_curve),
            resetDefaults: String = stringResource(R.string.ambient_reset_defaults)
        ): AmbientSheetStrings = AmbientSheetStrings(
            title = title,
            subtitle = subtitle,
            close = close,
            enable = enable,
            statusActive = statusActive,
            statusDisabled = statusDisabled,
            sectionBasic = sectionBasic,
            blur = blur,
            brightness = brightness,
            vibrance = vibrance,
            spreadLimit = spreadLimit,
            edgeSize = edgeSize,
            flickerReduction = flickerReduction,
            sectionAdvanced = sectionAdvanced,
            sectionAdvancedDesc = sectionAdvancedDesc,
            sectionDirections = sectionDirections,
            directionTop = directionTop,
            directionBottom = directionBottom,
            directionLeft = directionLeft,
            directionRight = directionRight,
            sectionFilters = sectionFilters,
            contrast = contrast,
            oledMode = oledMode,
            oledModeDesc = oledModeDesc,
            directionalBlur = directionalBlur,
            directionalBlurDesc = directionalBlurDesc,
            sectionBars = sectionBars,
            letterbox = letterbox,
            letterboxDesc = letterboxDesc,
            pillarbox = pillarbox,
            pillarboxDesc = pillarboxDesc,
            cropLetterbox = cropLetterbox,
            cropLetterboxDesc = cropLetterboxDesc,
            sectionFade = sectionFade,
            fadeStart = fadeStart,
            fadeCurve = fadeCurve,
            resetDefaults = resetDefaults
        )
    }
}
