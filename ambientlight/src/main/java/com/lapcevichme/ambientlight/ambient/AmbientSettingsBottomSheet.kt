package com.lapcevichme.ambientlight.ambient

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lapcevichme.ambientlight.compose.AmbientLightState
import kotlinx.coroutines.launch

/**
 * Styling and color palette for the ambient light settings bottom sheet.
 * Defaults to authentic YouTube dark mode styling (monochromatic white & neutral grays).
 */
@Immutable
public data class AmbientSheetColors(
    public val accentColor: Color = Color.White,
    public val containerColor: Color = Color(0xFF1E1E1E),
    public val contentColor: Color = Color.White,
    public val secondaryContentColor: Color = Color(0xFFAAAAAA),
    public val inactiveTrackColor: Color = Color(0x33FFFFFF),
    public val cardBackgroundColor: Color = Color(0x18FFFFFF),
    public val cardBorderColor: Color = Color(0x22FFFFFF),
    public val statusActiveColor: Color = Color(0xFF81C784),
    public val switchCheckedThumbColor: Color = Color(0xFF1E1E1E),
    public val switchCheckedTrackColor: Color = Color.White,
    public val switchCheckedBorderColor: Color = Color.Transparent,
    public val switchUncheckedThumbColor: Color = Color(0xFFAAAAAA),
    public val switchUncheckedTrackColor: Color = Color(0x28FFFFFF),
    public val switchUncheckedBorderColor: Color = Color(0x33FFFFFF)
) {
    public companion object {
        public val Default: AmbientSheetColors = AmbientSheetColors()
    }
}

/**
 * Overload of [AmbientSettingsBottomSheet] taking an [AmbientLightState] directly.
 *
 * Reads [AmbientLightState] inside the sheet body so slider drags do not recompose the outer
 * [ModalBottomSheet] container.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun AmbientSettingsBottomSheet(
    state: AmbientLightState,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    colors: AmbientSheetColors = AmbientSheetColors.Default,
    strings: AmbientSheetStrings = AmbientSheetStrings.default()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)
    val onConfigChange = remember(state) { { next: AmbientConfig -> state.applyConfig(next) } }
    val onResetDefaults = remember(state) { { state.resetToDefaults() } }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = colors.containerColor,
        contentColor = colors.contentColor,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = colors.secondaryContentColor.copy(alpha = 0.45f)
            )
        },
        modifier = modifier
    ) {
        AmbientSettingsContent(
            config = state.toConfig(),
            onConfigChange = onConfigChange,
            colors = colors,
            strings = strings,
            onClose = {
                coroutineScope.launch { sheetState.hide() }.invokeOnCompletion {
                    if (!sheetState.isVisible) {
                        currentOnDismissRequest()
                    }
                }
            },
            onResetDefaults = onResetDefaults,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
    }
}

/**
 * Reusable Bottom Sheet component for ambient light configuration driven by an immutable
 * [AmbientConfig] (ideal for ViewModel / MVI / `StateFlow` architectures).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun AmbientSettingsBottomSheet(
    config: AmbientConfig,
    onConfigChange: (AmbientConfig) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    colors: AmbientSheetColors = AmbientSheetColors.Default,
    onResetDefaults: (() -> Unit)? = { onConfigChange(AmbientConfig.Default) },
    strings: AmbientSheetStrings = AmbientSheetStrings.default()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = colors.containerColor,
        contentColor = colors.contentColor,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = colors.secondaryContentColor.copy(alpha = 0.45f)
            )
        },
        modifier = modifier
    ) {
        AmbientSettingsContent(
            config = config,
            onConfigChange = onConfigChange,
            colors = colors,
            strings = strings,
            onClose = {
                coroutineScope.launch { sheetState.hide() }.invokeOnCompletion {
                    if (!sheetState.isVisible) {
                        currentOnDismissRequest()
                    }
                }
            },
            onResetDefaults = onResetDefaults,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
    }
}

/**
 * Reusable Bottom Sheet component for ambient light configuration.
 * Designed to be easily integrated into video players and extensions.
 */
@Deprecated(
    message = "Use the AmbientConfig or AmbientLightState overload instead."
)
@Composable
public fun AmbientSettingsBottomSheet(
    onDismissRequest: () -> Unit,
    isEnabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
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
    modifier: Modifier = Modifier,
    colors: AmbientSheetColors = AmbientSheetColors.Default,
    // Advanced Wessel Kroos parameters
    contrast: Float = 1.0f,
    onContrastChange: (Float) -> Unit = {},
    directionTop: Boolean = true,
    onDirectionTopChange: (Boolean) -> Unit = {},
    directionBottom: Boolean = true,
    onDirectionBottomChange: (Boolean) -> Unit = {},
    directionLeft: Boolean = true,
    onDirectionLeftChange: (Boolean) -> Unit = {},
    directionRight: Boolean = true,
    onDirectionRightChange: (Boolean) -> Unit = {},
    detectLetterbox: Boolean = true,
    onDetectLetterboxChange: (Boolean) -> Unit = {},
    fadeStart: Float = 0.15f,
    onFadeStartChange: (Float) -> Unit = {},
    fadeCurve: Float = 35f,
    onFadeCurveChange: (Float) -> Unit = {},
    oledMode: Boolean = false,
    onOledModeChange: (Boolean) -> Unit = {},
    onResetDefaults: (() -> Unit)? = null,
    detectPillarbox: Boolean = false,
    onDetectPillarboxChange: (Boolean) -> Unit = {},
    cropLetterbox: Boolean = false,
    onCropLetterboxChange: (Boolean) -> Unit = {},
    directionalBlur: Boolean = false,
    onDirectionalBlurChange: (Boolean) -> Unit = {}
) {
    val config = AmbientConfig(
        isEnabled = isEnabled,
        blur = blur,
        brightness = brightness,
        vibrance = vibrance,
        contrast = contrast,
        spreadLimit = spreadLimit,
        edgeSize = edgeSize,
        flickerReduction = flickerReduction,
        isOledMode = oledMode,
        detectLetterbox = detectLetterbox,
        detectPillarbox = detectPillarbox,
        cropLetterbox = cropLetterbox,
        fadeStart = fadeStart,
        fadeCurve = fadeCurve,
        directionTop = directionTop,
        directionBottom = directionBottom,
        directionLeft = directionLeft,
        directionRight = directionRight,
        directionalBlur = directionalBlur
    )
    AmbientSettingsBottomSheet(
        config = config,
        onConfigChange = { next ->
            dispatchLegacyConfigDiff(
                prev = config,
                next = next,
                onEnabledChange = onEnabledChange,
                onBlurChange = onBlurChange,
                onBrightnessChange = onBrightnessChange,
                onVibranceChange = onVibranceChange,
                onSpreadLimitChange = onSpreadLimitChange,
                onEdgeSizeChange = onEdgeSizeChange,
                onFlickerReductionChange = onFlickerReductionChange,
                onContrastChange = onContrastChange,
                onDirectionTopChange = onDirectionTopChange,
                onDirectionBottomChange = onDirectionBottomChange,
                onDirectionLeftChange = onDirectionLeftChange,
                onDirectionRightChange = onDirectionRightChange,
                onDetectLetterboxChange = onDetectLetterboxChange,
                onDetectPillarboxChange = onDetectPillarboxChange,
                onCropLetterboxChange = onCropLetterboxChange,
                onFadeStartChange = onFadeStartChange,
                onFadeCurveChange = onFadeCurveChange,
                onOledModeChange = onOledModeChange,
                onDirectionalBlurChange = onDirectionalBlurChange
            )
        },
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        colors = colors,
        onResetDefaults = onResetDefaults
    )
}

/**
 * Embeddable settings content Composable driven by an immutable [AmbientConfig].
 * Can be hosted inside a BottomSheet, Dialog, or a standalone Settings screen.
 */
@Composable
public fun AmbientSettingsContent(
    config: AmbientConfig,
    onConfigChange: (AmbientConfig) -> Unit,
    modifier: Modifier = Modifier,
    colors: AmbientSheetColors = AmbientSheetColors.Default,
    onClose: (() -> Unit)? = null,
    onResetDefaults: (() -> Unit)? = { onConfigChange(AmbientConfig.Default) },
    strings: AmbientSheetStrings = AmbientSheetStrings.default()
) {
    var isAdvancedExpanded by rememberSaveable { mutableStateOf(false) }

    // Stable functional updater: avoids re-allocating per-control lambdas on every slider tick
    // while keeping strict unidirectional data flow (recomposition is the single source of truth).
    val currentConfig by rememberUpdatedState(config)
    val currentOnConfigChange by rememberUpdatedState(onConfigChange)
    val updateConfig = remember {
        { transform: (AmbientConfig) -> AmbientConfig ->
            currentOnConfigChange(transform(currentConfig))
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        // Fixed Header (dragging from the header never fights verticalScroll)
        AmbientSettingsHeader(colors = colors, strings = strings, onClose = onClose)

        Spacer(modifier = Modifier.height(14.dp))

        // Scrollable controls body without stretch overscroll so dragging down dismisses the sheet smoothly
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState(), overscrollEffect = null)
                .padding(bottom = 24.dp)
        ) {
            AmbientEnableToggleCard(
                isEnabled = config.isEnabled,
                onEnabledChange = { v -> updateConfig { it.copy(isEnabled = v) } },
                colors = colors,
                strings = strings
            )

            AnimatedVisibility(
                visible = config.isEnabled,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    AmbientBasicSettingsSection(
                        config = config,
                        updateConfig = updateConfig,
                        colors = colors,
                        strings = strings
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AmbientAdvancedSettingsSection(
                        isExpanded = isAdvancedExpanded,
                        onToggleExpanded = { isAdvancedExpanded = !isAdvancedExpanded },
                        config = config,
                        updateConfig = updateConfig,
                        colors = colors,
                        strings = strings
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Reset to defaults
            if (onResetDefaults != null) {
                TextButton(
                    onClick = onResetDefaults,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = strings.resetDefaults,
                        color = colors.secondaryContentColor,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

/**
 * Embeddable settings content Composable. Can be hosted inside a BottomSheet,
 * Dialog, or a standalone Settings screen.
 */
@Deprecated(
    message = "Use the AmbientConfig overload instead."
)
@Composable
public fun AmbientSettingsContent(
    isEnabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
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
    modifier: Modifier = Modifier,
    colors: AmbientSheetColors = AmbientSheetColors.Default,
    // Advanced Wessel Kroos parameters
    contrast: Float = 1.0f,
    onContrastChange: (Float) -> Unit = {},
    directionTop: Boolean = true,
    onDirectionTopChange: (Boolean) -> Unit = {},
    directionBottom: Boolean = true,
    onDirectionBottomChange: (Boolean) -> Unit = {},
    directionLeft: Boolean = true,
    onDirectionLeftChange: (Boolean) -> Unit = {},
    directionRight: Boolean = true,
    onDirectionRightChange: (Boolean) -> Unit = {},
    detectLetterbox: Boolean = true,
    onDetectLetterboxChange: (Boolean) -> Unit = {},
    fadeStart: Float = 0.15f,
    onFadeStartChange: (Float) -> Unit = {},
    fadeCurve: Float = 35f,
    onFadeCurveChange: (Float) -> Unit = {},
    oledMode: Boolean = false,
    onOledModeChange: (Boolean) -> Unit = {},
    onClose: (() -> Unit)? = null,
    onResetDefaults: (() -> Unit)? = null,
    detectPillarbox: Boolean = false,
    onDetectPillarboxChange: (Boolean) -> Unit = {},
    cropLetterbox: Boolean = false,
    onCropLetterboxChange: (Boolean) -> Unit = {},
    directionalBlur: Boolean = false,
    onDirectionalBlurChange: (Boolean) -> Unit = {}
) {
    val config = AmbientConfig(
        isEnabled = isEnabled,
        blur = blur,
        brightness = brightness,
        vibrance = vibrance,
        contrast = contrast,
        spreadLimit = spreadLimit,
        edgeSize = edgeSize,
        flickerReduction = flickerReduction,
        isOledMode = oledMode,
        detectLetterbox = detectLetterbox,
        detectPillarbox = detectPillarbox,
        cropLetterbox = cropLetterbox,
        fadeStart = fadeStart,
        fadeCurve = fadeCurve,
        directionTop = directionTop,
        directionBottom = directionBottom,
        directionLeft = directionLeft,
        directionRight = directionRight,
        directionalBlur = directionalBlur
    )
    AmbientSettingsContent(
        config = config,
        onConfigChange = { next ->
            dispatchLegacyConfigDiff(
                prev = config,
                next = next,
                onEnabledChange = onEnabledChange,
                onBlurChange = onBlurChange,
                onBrightnessChange = onBrightnessChange,
                onVibranceChange = onVibranceChange,
                onSpreadLimitChange = onSpreadLimitChange,
                onEdgeSizeChange = onEdgeSizeChange,
                onFlickerReductionChange = onFlickerReductionChange,
                onContrastChange = onContrastChange,
                onDirectionTopChange = onDirectionTopChange,
                onDirectionBottomChange = onDirectionBottomChange,
                onDirectionLeftChange = onDirectionLeftChange,
                onDirectionRightChange = onDirectionRightChange,
                onDetectLetterboxChange = onDetectLetterboxChange,
                onDetectPillarboxChange = onDetectPillarboxChange,
                onCropLetterboxChange = onCropLetterboxChange,
                onFadeStartChange = onFadeStartChange,
                onFadeCurveChange = onFadeCurveChange,
                onOledModeChange = onOledModeChange,
                onDirectionalBlurChange = onDirectionalBlurChange
            )
        },
        modifier = modifier,
        colors = colors,
        onClose = onClose,
        onResetDefaults = onResetDefaults
    )
}

private fun dispatchLegacyConfigDiff(
    prev: AmbientConfig,
    next: AmbientConfig,
    onEnabledChange: (Boolean) -> Unit,
    onBlurChange: (Float) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onVibranceChange: (Float) -> Unit,
    onSpreadLimitChange: (Float) -> Unit,
    onEdgeSizeChange: (Float) -> Unit,
    onFlickerReductionChange: (Int) -> Unit,
    onContrastChange: (Float) -> Unit,
    onDirectionTopChange: (Boolean) -> Unit,
    onDirectionBottomChange: (Boolean) -> Unit,
    onDirectionLeftChange: (Boolean) -> Unit,
    onDirectionRightChange: (Boolean) -> Unit,
    onDetectLetterboxChange: (Boolean) -> Unit,
    onDetectPillarboxChange: (Boolean) -> Unit,
    onCropLetterboxChange: (Boolean) -> Unit,
    onFadeStartChange: (Float) -> Unit,
    onFadeCurveChange: (Float) -> Unit,
    onOledModeChange: (Boolean) -> Unit,
    onDirectionalBlurChange: (Boolean) -> Unit
) {
    if (next.isEnabled != prev.isEnabled) onEnabledChange(next.isEnabled)
    if (next.blur != prev.blur) onBlurChange(next.blur)
    if (next.brightness != prev.brightness) onBrightnessChange(next.brightness)
    if (next.vibrance != prev.vibrance) onVibranceChange(next.vibrance)
    if (next.spreadLimit != prev.spreadLimit) onSpreadLimitChange(next.spreadLimit)
    if (next.edgeSize != prev.edgeSize) onEdgeSizeChange(next.edgeSize)
    if (next.flickerReduction != prev.flickerReduction) onFlickerReductionChange(next.flickerReduction)
    if (next.contrast != prev.contrast) onContrastChange(next.contrast)
    if (next.directionTop != prev.directionTop) onDirectionTopChange(next.directionTop)
    if (next.directionBottom != prev.directionBottom) onDirectionBottomChange(next.directionBottom)
    if (next.directionLeft != prev.directionLeft) onDirectionLeftChange(next.directionLeft)
    if (next.directionRight != prev.directionRight) onDirectionRightChange(next.directionRight)
    if (next.detectLetterbox != prev.detectLetterbox) onDetectLetterboxChange(next.detectLetterbox)
    if (next.detectPillarbox != prev.detectPillarbox) onDetectPillarboxChange(next.detectPillarbox)
    if (next.cropLetterbox != prev.cropLetterbox) onCropLetterboxChange(next.cropLetterbox)
    if (next.fadeStart != prev.fadeStart) onFadeStartChange(next.fadeStart)
    if (next.fadeCurve != prev.fadeCurve) onFadeCurveChange(next.fadeCurve)
    if (next.isOledMode != prev.isOledMode) onOledModeChange(next.isOledMode)
    if (next.directionalBlur != prev.directionalBlur) onDirectionalBlurChange(next.directionalBlur)
}
