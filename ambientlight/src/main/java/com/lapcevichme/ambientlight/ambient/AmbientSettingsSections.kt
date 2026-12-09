package com.lapcevichme.ambientlight.ambient

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lapcevichme.ambientlight.R
import kotlin.math.roundToInt

@Composable
internal fun AmbientSettingsHeader(
    colors: AmbientSheetColors,
    onClose: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Settings,
            contentDescription = null,
            tint = colors.accentColor,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.size(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.ambient_title),
                color = colors.contentColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.ambient_subtitle),
                color = colors.secondaryContentColor,
                fontSize = 12.sp
            )
        }
        if (onClose != null) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.ambient_close),
                    tint = colors.contentColor
                )
            }
        }
    }
}

@Composable
internal fun AmbientEnableToggleCard(
    isEnabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    colors: AmbientSheetColors
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.cardBackgroundColor,
        border = BorderStroke(1.dp, colors.cardBorderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = stringResource(R.string.ambient_enable),
                    color = colors.contentColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (isEnabled) {
                        stringResource(R.string.ambient_status_active)
                    } else {
                        stringResource(R.string.ambient_status_disabled)
                    },
                    color = if (isEnabled) colors.statusActiveColor else colors.secondaryContentColor,
                    fontSize = 12.sp
                )
            }
            Switch(
                checked = isEnabled,
                onCheckedChange = onEnabledChange,
                colors = ambientSwitchColors(colors)
            )
        }
    }
}

@Composable
internal fun AmbientBasicSettingsSection(
    blur: Float,
    onBlurChange: (Float) -> Unit,
    brightness: Float,
    onBrightnessChange: (Float) -> Unit,
    vibrance: Float,
    onVibranceChange: (Float) -> Unit,
    spreadLimit: Float,
    onSpreadLimitChange: (Float) -> Unit,
    edgeSize: Float,
    onEdgeSizeChange: (Float) -> Unit,
    flickerReduction: Int,
    onFlickerReductionChange: (Int) -> Unit,
    colors: AmbientSheetColors
) {
    AmbientSectionHeader(
        title = stringResource(R.string.ambient_section_basic),
        colors = colors,
        bottomPadding = 8.dp
    )

    // Blur Radius
    AmbientSliderItem(
        label = stringResource(R.string.ambient_blur),
        valueText = AmbientSettingsFormatters.formatWholePercent(blur),
        value = blur,
        onValueChange = onBlurChange,
        valueRange = 0f..100f,
        colors = colors
    )

    // Brightness
    AmbientSliderItem(
        label = stringResource(R.string.ambient_brightness),
        valueText = AmbientSettingsFormatters.formatFractionPercent(brightness),
        value = brightness,
        onValueChange = onBrightnessChange,
        valueRange = 0f..2.0f,
        colors = colors
    )

    // Vibrance
    AmbientSliderItem(
        label = stringResource(R.string.ambient_vibrance),
        valueText = AmbientSettingsFormatters.formatFractionPercent(vibrance),
        value = vibrance,
        onValueChange = onVibranceChange,
        valueRange = 0f..1f,
        colors = colors
    )

    // Spread Limit
    AmbientSliderItem(
        label = stringResource(R.string.ambient_spread_limit),
        valueText = AmbientSettingsFormatters.formatMultiplier(spreadLimit),
        value = spreadLimit,
        onValueChange = onSpreadLimitChange,
        valueRange = 0f..2.5f,
        colors = colors
    )

    // Edge Size
    AmbientSliderItem(
        label = stringResource(R.string.ambient_edge_size),
        valueText = AmbientSettingsFormatters.formatFractionPercent(edgeSize),
        value = edgeSize,
        onValueChange = onEdgeSizeChange,
        valueRange = 0f..0.50f,
        colors = colors
    )

    // Flicker Reduction (Smoothing)
    AmbientSliderItem(
        label = stringResource(R.string.ambient_flicker_reduction),
        valueText = "$flickerReduction%",
        value = flickerReduction.toFloat(),
        onValueChange = { onFlickerReductionChange(it.roundToInt()) },
        valueRange = 0f..100f,
        colors = colors
    )
}

@Composable
internal fun AmbientAdvancedSettingsSection(
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    contrast: Float,
    onContrastChange: (Float) -> Unit,
    directionTop: Boolean,
    onDirectionTopChange: (Boolean) -> Unit,
    directionBottom: Boolean,
    onDirectionBottomChange: (Boolean) -> Unit,
    directionLeft: Boolean,
    onDirectionLeftChange: (Boolean) -> Unit,
    directionRight: Boolean,
    onDirectionRightChange: (Boolean) -> Unit,
    detectLetterbox: Boolean,
    onDetectLetterboxChange: (Boolean) -> Unit,
    detectPillarbox: Boolean,
    onDetectPillarboxChange: (Boolean) -> Unit,
    cropLetterbox: Boolean,
    onCropLetterboxChange: (Boolean) -> Unit,
    fadeStart: Float,
    onFadeStartChange: (Float) -> Unit,
    fadeCurve: Float,
    onFadeCurveChange: (Float) -> Unit,
    oledMode: Boolean,
    onOledModeChange: (Boolean) -> Unit,
    directionalBlur: Boolean,
    onDirectionalBlurChange: (Boolean) -> Unit,
    colors: AmbientSheetColors
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.cardBackgroundColor,
        border = BorderStroke(
            1.dp,
            if (isExpanded) colors.accentColor.copy(alpha = 0.4f) else colors.cardBorderColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpanded)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = null,
                    tint = if (isExpanded) colors.accentColor else colors.secondaryContentColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = stringResource(R.string.ambient_section_advanced),
                        color = colors.contentColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.ambient_section_advanced_desc),
                        color = colors.secondaryContentColor,
                        fontSize = 11.sp
                    )
                }
            }
            Icon(
                imageVector = ChevronDownIcon,
                contentDescription = null,
                tint = colors.secondaryContentColor,
                modifier = Modifier
                    .size(22.dp)
                    .rotate(if (isExpanded) 180f else 0f)
            )
        }
    }

    AnimatedVisibility(
        visible = isExpanded,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp)
        ) {
            // Section: DIRECTIONS
            AmbientSectionHeader(
                title = stringResource(R.string.ambient_section_directions),
                colors = colors,
                bottomPadding = 8.dp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DirectionChip(stringResource(R.string.ambient_direction_top), directionTop, onDirectionTopChange, colors, Modifier.weight(1f))
                DirectionChip(stringResource(R.string.ambient_direction_bottom), directionBottom, onDirectionBottomChange, colors, Modifier.weight(1f))
                DirectionChip(stringResource(R.string.ambient_direction_left), directionLeft, onDirectionLeftChange, colors, Modifier.weight(1f))
                DirectionChip(stringResource(R.string.ambient_direction_right), directionRight, onDirectionRightChange, colors, Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Section: CONTRAST & OLED
            AmbientSectionHeader(
                title = stringResource(R.string.ambient_section_filters),
                colors = colors
            )

            AmbientSliderItem(
                label = stringResource(R.string.ambient_contrast),
                valueText = AmbientSettingsFormatters.formatFractionPercent(contrast),
                value = contrast,
                onValueChange = onContrastChange,
                valueRange = 0.5f..1.5f,
                colors = colors
            )

            AmbientSwitchItem(
                title = stringResource(R.string.ambient_oled_mode),
                description = stringResource(R.string.ambient_oled_mode_desc),
                checked = oledMode,
                onCheckedChange = onOledModeChange,
                colors = colors
            )

            Spacer(modifier = Modifier.height(14.dp))

            AmbientSwitchItem(
                title = stringResource(R.string.ambient_directional_blur),
                description = stringResource(R.string.ambient_directional_blur_desc),
                checked = directionalBlur,
                onCheckedChange = onDirectionalBlurChange,
                colors = colors
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Section: BLACK BARS / LETTERBOX
            AmbientSectionHeader(
                title = stringResource(R.string.ambient_section_bars),
                colors = colors
            )

            AmbientSwitchItem(
                title = stringResource(R.string.ambient_letterbox),
                description = stringResource(R.string.ambient_letterbox_desc),
                checked = detectLetterbox,
                onCheckedChange = onDetectLetterboxChange,
                colors = colors
            )

            Spacer(modifier = Modifier.height(14.dp))

            AmbientSwitchItem(
                title = stringResource(R.string.ambient_pillarbox),
                description = stringResource(R.string.ambient_pillarbox_desc),
                checked = detectPillarbox,
                onCheckedChange = onDetectPillarboxChange,
                colors = colors
            )

            AnimatedVisibility(visible = detectLetterbox || detectPillarbox) {
                Column {
                    Spacer(modifier = Modifier.height(14.dp))
                    AmbientSwitchItem(
                        title = stringResource(R.string.ambient_crop_letterbox),
                        description = stringResource(R.string.ambient_crop_letterbox_desc),
                        checked = cropLetterbox,
                        onCheckedChange = onCropLetterboxChange,
                        colors = colors
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Section: SPREAD FADE CURVE
            AmbientSectionHeader(
                title = stringResource(R.string.ambient_section_fade),
                colors = colors
            )

            AmbientSliderItem(
                label = stringResource(R.string.ambient_fade_start),
                valueText = AmbientSettingsFormatters.formatFractionPercent(fadeStart),
                value = fadeStart,
                onValueChange = onFadeStartChange,
                valueRange = 0.0f..0.40f,
                colors = colors
            )

            AmbientSliderItem(
                label = stringResource(R.string.ambient_fade_curve),
                valueText = AmbientSettingsFormatters.formatRoundedInt(fadeCurve),
                value = fadeCurve,
                onValueChange = onFadeCurveChange,
                valueRange = 10f..70f,
                colors = colors
            )
        }
    }
}
