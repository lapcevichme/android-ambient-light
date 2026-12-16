package com.lapcevichme.ambientlight.app.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lapcevichme.ambientlight.AmbientConfig
import io.github.lapcevichme.ambientlight.AmbientDirections
import kotlin.math.roundToInt

@Composable
internal fun AmbientSettingsHeader(
    colors: AmbientSheetColors,
    strings: AmbientSheetStrings,
    onClose: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.Settings,
            contentDescription = null,
            tint = colors.accentColor,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.size(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = strings.title,
                color = colors.contentColor,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = strings.subtitle,
                color = colors.secondaryContentColor,
                fontSize = 12.sp,
            )
        }
        if (onClose != null) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = strings.close,
                    tint = colors.contentColor,
                )
            }
        }
    }
}

@Composable
internal fun AmbientEnableToggleCard(
    isEnabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    colors: AmbientSheetColors,
    strings: AmbientSheetStrings,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.cardBackgroundColor,
        border = BorderStroke(1.dp, colors.cardBorderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = strings.enable,
                    color = colors.contentColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (isEnabled) strings.statusActive else strings.statusDisabled,
                    color = if (isEnabled) colors.statusActiveColor else colors.secondaryContentColor,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = isEnabled,
                onCheckedChange = onEnabledChange,
                colors = ambientSwitchColors(colors),
            )
        }
    }
}

@Composable
internal fun AmbientPresetsSection(
    config: AmbientConfig,
    onSelectPreset: (AmbientConfig) -> Unit,
    colors: AmbientSheetColors,
    strings: AmbientSheetStrings,
) {
    val presets = listOf(
        strings.presetDefault to AmbientConfig.Default,
        strings.presetSubtle to AmbientConfig.Subtle,
        strings.presetCinema to AmbientConfig.Cinema,
        strings.presetVivid to AmbientConfig.Vivid,
        strings.presetBattery to AmbientConfig.BatterySaver,
    )

    AmbientSectionHeader(
        title = strings.sectionPresets,
        colors = colors,
        bottomPadding = 8.dp,
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        presets.forEach { (label, preset) ->
            DirectionChip(
                label = label,
                checked = config == preset,
                onCheckedChange = { onSelectPreset(preset) },
                colors = colors,
                horizontalPadding = 12.dp,
            )
        }
    }
}

@Composable
internal fun AmbientBasicSettingsSection(
    config: AmbientConfig,
    updateConfig: (AmbientConfig.Builder.() -> Unit) -> Unit,
    colors: AmbientSheetColors,
    strings: AmbientSheetStrings,
) {
    AmbientSectionHeader(
        title = strings.sectionBasic,
        colors = colors,
        bottomPadding = 8.dp,
    )

    AmbientSliderItem(
        label = strings.blur,
        value = config.blur,
        onValueChange = { v -> updateConfig { blur = v } },
        valueRange = 0f..100f,
        formatValue = AmbientSettingsFormatters::formatWholePercent,
        colors = colors,
    )

    AmbientSliderItem(
        label = strings.brightness,
        value = config.brightness,
        onValueChange = { v -> updateConfig { brightness = v } },
        valueRange = 0f..2.0f,
        formatValue = AmbientSettingsFormatters::formatFractionPercent,
        colors = colors,
    )

    AmbientSliderItem(
        label = strings.vibrance,
        value = config.vibrance,
        onValueChange = { v -> updateConfig { vibrance = v } },
        valueRange = -1f..1f,
        formatValue = AmbientSettingsFormatters::formatFractionPercent,
        colors = colors,
    )

    AmbientSliderItem(
        label = strings.spreadLimit,
        value = config.spreadLimit,
        onValueChange = { v -> updateConfig { spreadLimit = v } },
        valueRange = 0f..2.5f,
        formatValue = AmbientSettingsFormatters::formatMultiplier,
        colors = colors,
    )

    AmbientSliderItem(
        label = strings.edgeSize,
        value = config.edgeSize,
        onValueChange = { v -> updateConfig { edgeSize = v } },
        valueRange = 0f..0.50f,
        formatValue = AmbientSettingsFormatters::formatFractionPercent,
        colors = colors,
    )

    AmbientSliderItem(
        label = strings.flickerReduction,
        value = config.flickerReduction.toFloat(),
        onValueChange = { v -> updateConfig { flickerReduction = v.roundToInt() } },
        valueRange = 0f..100f,
        formatValue = AmbientSettingsFormatters::formatWholePercent,
        colors = colors,
    )
}

@Composable
internal fun AmbientAdvancedSettingsSection(
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    config: AmbientConfig,
    updateConfig: (AmbientConfig.Builder.() -> Unit) -> Unit,
    colors: AmbientSheetColors,
    strings: AmbientSheetStrings,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.cardBackgroundColor,
        border = BorderStroke(
            1.dp,
            if (isExpanded) colors.accentColor.copy(alpha = 0.4f) else colors.cardBorderColor,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpanded),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = null,
                    tint = if (isExpanded) colors.accentColor else colors.secondaryContentColor,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = strings.sectionAdvanced,
                        color = colors.contentColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = strings.sectionAdvancedDesc,
                        color = colors.secondaryContentColor,
                        fontSize = 11.sp,
                    )
                }
            }
            Icon(
                imageVector = ChevronDownIcon,
                contentDescription = null,
                tint = colors.secondaryContentColor,
                modifier = Modifier
                    .size(22.dp)
                    .rotate(if (isExpanded) 180f else 0f),
            )
        }
    }

    AnimatedVisibility(
        visible = isExpanded,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
        ) {
            AmbientSectionHeader(
                title = strings.sectionDirections,
                colors = colors,
                bottomPadding = 8.dp,
            )
            val dirs = config.directions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DirectionChip(
                    label = strings.directionTop,
                    checked = dirs.top,
                    onCheckedChange = { v ->
                        updateConfig {
                            directions = AmbientDirections(v, directions.right, directions.bottom, directions.left)
                        }
                    },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                )
                DirectionChip(
                    label = strings.directionBottom,
                    checked = dirs.bottom,
                    onCheckedChange = { v ->
                        updateConfig {
                            directions = AmbientDirections(directions.top, directions.right, v, directions.left)
                        }
                    },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                )
                DirectionChip(
                    label = strings.directionLeft,
                    checked = dirs.left,
                    onCheckedChange = { v ->
                        updateConfig {
                            directions = AmbientDirections(directions.top, directions.right, directions.bottom, v)
                        }
                    },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                )
                DirectionChip(
                    label = strings.directionRight,
                    checked = dirs.right,
                    onCheckedChange = { v ->
                        updateConfig {
                            directions = AmbientDirections(directions.top, v, directions.bottom, directions.left)
                        }
                    },
                    colors = colors,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            AmbientSectionHeader(
                title = strings.sectionFilters,
                colors = colors,
            )

            AmbientSliderItem(
                label = strings.contrast,
                value = config.contrast,
                onValueChange = { v -> updateConfig { contrast = v } },
                valueRange = 0.5f..1.5f,
                formatValue = AmbientSettingsFormatters::formatFractionPercent,
                colors = colors,
            )

            AmbientSwitchItem(
                title = strings.oledMode,
                description = strings.oledModeDesc,
                checked = config.isOledMode,
                onCheckedChange = { v -> updateConfig { isOledMode = v } },
                colors = colors,
            )

            Spacer(modifier = Modifier.height(14.dp))

            AmbientSwitchItem(
                title = strings.directionalBlur,
                description = strings.directionalBlurDesc,
                checked = config.directionalBlur,
                onCheckedChange = { v -> updateConfig { directionalBlur = v } },
                colors = colors,
            )

            Spacer(modifier = Modifier.height(14.dp))

            AmbientSectionHeader(
                title = strings.sectionBars,
                colors = colors,
            )

            AmbientSwitchItem(
                title = strings.letterbox,
                description = strings.letterboxDesc,
                checked = config.detectLetterbox,
                onCheckedChange = { v -> updateConfig { detectLetterbox = v } },
                colors = colors,
            )

            Spacer(modifier = Modifier.height(14.dp))

            AmbientSwitchItem(
                title = strings.pillarbox,
                description = strings.pillarboxDesc,
                checked = config.detectPillarbox,
                onCheckedChange = { v -> updateConfig { detectPillarbox = v } },
                colors = colors,
            )

            AnimatedVisibility(visible = config.detectLetterbox || config.detectPillarbox) {
                Column {
                    Spacer(modifier = Modifier.height(14.dp))
                    AmbientSwitchItem(
                        title = strings.cropLetterbox,
                        description = strings.cropLetterboxDesc,
                        checked = config.cropLetterbox,
                        onCheckedChange = { v -> updateConfig { cropLetterbox = v } },
                        colors = colors,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            AmbientSectionHeader(
                title = strings.sectionFade,
                colors = colors,
            )

            AmbientSliderItem(
                label = strings.fadeStart,
                value = config.fadeStart,
                onValueChange = { v -> updateConfig { fadeStart = v } },
                valueRange = 0.0f..0.40f,
                formatValue = AmbientSettingsFormatters::formatFractionPercent,
                colors = colors,
            )

            AmbientSliderItem(
                label = strings.fadeCurve,
                value = config.fadeCurve,
                onValueChange = { v -> updateConfig { fadeCurve = v } },
                valueRange = 10f..70f,
                formatValue = AmbientSettingsFormatters::formatRoundedInt,
                colors = colors,
            )
        }
    }
}
