package com.lapcevichme.ambientlight.app.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt

internal val ChevronDownIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ChevronDown",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).path(fill = SolidColor(Color.White)) {
        moveTo(7.41f, 8.59f)
        lineTo(12f, 13.17f)
        lineTo(16.59f, 8.59f)
        lineTo(18f, 10f)
        lineTo(12f, 16f)
        lineTo(6f, 10f)
        close()
    }.build()
}

internal object AmbientSettingsFormatters {
    fun formatWholePercent(value: Float): String {
        val safe = if (value.isFinite()) value.roundToInt() else 0
        return "$safe%"
    }

    fun formatFractionPercent(fraction: Float): String {
        val safe = if (fraction.isFinite()) (fraction * 100f).roundToInt() else 0
        return "$safe%"
    }

    fun formatMultiplier(value: Float): String {
        val safe = if (value.isFinite()) value else 0f
        return "${String.format(Locale.US, "%.2f", safe)}x"
    }

    fun formatRoundedInt(value: Float): String {
        val safe = if (value.isFinite()) value.roundToInt() else 0
        return "$safe"
    }
}

@Composable
internal fun ambientSwitchColors(colors: AmbientSheetColors): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = colors.switchCheckedThumbColor,
    checkedTrackColor = colors.switchCheckedTrackColor,
    checkedBorderColor = colors.switchCheckedBorderColor,
    uncheckedThumbColor = colors.switchUncheckedThumbColor,
    uncheckedTrackColor = colors.switchUncheckedTrackColor,
    uncheckedBorderColor = colors.switchUncheckedBorderColor,
)

@Composable
internal fun AmbientSectionHeader(
    title: String,
    colors: AmbientSheetColors,
    bottomPadding: Dp = 6.dp,
) {
    Text(
        text = title,
        color = colors.secondaryContentColor,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(bottom = bottomPadding),
    )
}

@Composable
internal fun DirectionChip(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    colors: AmbientSheetColors,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 6.dp,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (checked) colors.accentColor.copy(alpha = 0.16f) else colors.cardBackgroundColor,
        border = BorderStroke(1.dp, if (checked) colors.accentColor else colors.cardBorderColor),
        modifier = modifier.clickable { onCheckedChange(!checked) },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (checked) colors.accentColor else colors.secondaryContentColor,
                fontSize = 12.sp,
                fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun AmbientSwitchItem(
    title: String,
    description: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    colors: AmbientSheetColors,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                color = colors.contentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            if (description != null) {
                Text(
                    text = description,
                    color = colors.secondaryContentColor,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = ambientSwitchColors(colors),
        )
    }
}

@Composable
internal fun AmbientSliderItem(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    formatValue: (Float) -> String,
    colors: AmbientSheetColors,
    steps: Int = 0,
) {
    val clampedValue = if (value.isFinite()) {
        value.coerceIn(valueRange.start, valueRange.endInclusive)
    } else {
        valueRange.start
    }
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = colors.contentColor.copy(alpha = 0.85f), fontSize = 13.sp)
            Text(formatValue(clampedValue), color = colors.accentColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = clampedValue,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = colors.accentColor,
                activeTrackColor = colors.accentColor,
                inactiveTrackColor = colors.inactiveTrackColor,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
