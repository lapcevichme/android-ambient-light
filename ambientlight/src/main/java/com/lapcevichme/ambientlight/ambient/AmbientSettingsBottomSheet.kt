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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lapcevichme.ambientlight.R
import com.lapcevichme.ambientlight.compose.AmbientLightState
import kotlinx.coroutines.launch

/**
 * Styling and color palette for the ambient light settings bottom sheet.
 * Defaults to authentic YouTube dark mode styling (monochromatic white & neutral grays).
 */
@Immutable
data class AmbientSheetColors(
    val accentColor: Color = Color.White,
    val containerColor: Color = Color(0xFF1E1E1E),
    val contentColor: Color = Color.White,
    val secondaryContentColor: Color = Color(0xFFAAAAAA),
    val inactiveTrackColor: Color = Color(0x33FFFFFF),
    val cardBackgroundColor: Color = Color(0x18FFFFFF),
    val cardBorderColor: Color = Color(0x22FFFFFF),
    val statusActiveColor: Color = Color(0xFF81C784),
    val switchCheckedThumbColor: Color = Color(0xFF1E1E1E),
    val switchCheckedTrackColor: Color = Color.White,
    val switchCheckedBorderColor: Color = Color.Transparent,
    val switchUncheckedThumbColor: Color = Color(0xFFAAAAAA),
    val switchUncheckedTrackColor: Color = Color(0x28FFFFFF),
    val switchUncheckedBorderColor: Color = Color(0x33FFFFFF)
) {
    companion object {
        val Default = AmbientSheetColors()
    }
}

/**
 * Overload of [AmbientSettingsBottomSheet] taking an [AmbientLightState] directly.
 */
@Composable
fun AmbientSettingsBottomSheet(
    state: AmbientLightState,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    colors: AmbientSheetColors = AmbientSheetColors.Default
) {
    AmbientSettingsBottomSheet(
        onDismissRequest = onDismissRequest,
        isEnabled = state.isEnabled,
        onEnabledChange = { state.isEnabled = it },
        blur = state.blur,
        onBlurChange = { state.blur = it },
        brightness = state.brightness,
        onBrightnessChange = { state.brightness = it },
        vibrance = state.vibrance,
        onVibranceChange = { state.vibrance = it },
        spreadLimit = state.spreadLimit,
        onSpreadLimitChange = { state.spreadLimit = it },
        edgeSize = state.edgeSize,
        onEdgeSizeChange = { state.edgeSize = it },
        flickerReduction = state.flickerReduction,
        onFlickerReductionChange = { state.flickerReduction = it },
        contrast = state.contrast,
        onContrastChange = { state.contrast = it },
        directionTop = state.directionTop,
        onDirectionTopChange = { state.directionTop = it },
        directionBottom = state.directionBottom,
        onDirectionBottomChange = { state.directionBottom = it },
        directionLeft = state.directionLeft,
        onDirectionLeftChange = { state.directionLeft = it },
        directionRight = state.directionRight,
        onDirectionRightChange = { state.directionRight = it },
        detectLetterbox = state.detectLetterbox,
        onDetectLetterboxChange = { state.detectLetterbox = it },
        detectPillarbox = state.detectPillarbox,
        onDetectPillarboxChange = { state.detectPillarbox = it },
        cropLetterbox = state.cropLetterbox,
        onCropLetterboxChange = { state.cropLetterbox = it },
        fadeStart = state.fadeStart,
        onFadeStartChange = { state.fadeStart = it },
        fadeCurve = state.fadeCurve,
        onFadeCurveChange = { state.fadeCurve = it },
        oledMode = state.isOledMode,
        onOledModeChange = { state.isOledMode = it },
        directionalBlur = state.directionalBlur,
        onDirectionalBlurChange = { state.directionalBlur = it },
        onResetDefaults = { state.resetToDefaults() },
        modifier = modifier,
        colors = colors
    )
}

/**
 * Reusable Bottom Sheet component for ambient light configuration.
 * Designed to be easily integrated into video players and extensions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmbientSettingsBottomSheet(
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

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
            isEnabled = isEnabled,
            onEnabledChange = onEnabledChange,
            blur = blur,
            onBlurChange = onBlurChange,
            brightness = brightness,
            onBrightnessChange = onBrightnessChange,
            vibrance = vibrance,
            onVibranceChange = onVibranceChange,
            spreadLimit = spreadLimit,
            onSpreadLimitChange = onSpreadLimitChange,
            edgeSize = edgeSize,
            onEdgeSizeChange = onEdgeSizeChange,
            flickerReduction = flickerReduction,
            onFlickerReductionChange = onFlickerReductionChange,
            contrast = contrast,
            onContrastChange = onContrastChange,
            directionTop = directionTop,
            onDirectionTopChange = onDirectionTopChange,
            directionBottom = directionBottom,
            onDirectionBottomChange = onDirectionBottomChange,
            directionLeft = directionLeft,
            onDirectionLeftChange = onDirectionLeftChange,
            directionRight = directionRight,
            onDirectionRightChange = onDirectionRightChange,
            detectLetterbox = detectLetterbox,
            onDetectLetterboxChange = onDetectLetterboxChange,
            detectPillarbox = detectPillarbox,
            onDetectPillarboxChange = onDetectPillarboxChange,
            cropLetterbox = cropLetterbox,
            onCropLetterboxChange = onCropLetterboxChange,
            fadeStart = fadeStart,
            onFadeStartChange = onFadeStartChange,
            fadeCurve = fadeCurve,
            onFadeCurveChange = onFadeCurveChange,
            oledMode = oledMode,
            onOledModeChange = onOledModeChange,
            directionalBlur = directionalBlur,
            onDirectionalBlurChange = onDirectionalBlurChange,
            colors = colors,
            onClose = {
                coroutineScope.launch { sheetState.hide() }.invokeOnCompletion {
                    if (!sheetState.isVisible) {
                        onDismissRequest()
                    }
                }
            },
            onResetDefaults = onResetDefaults,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
    }
}

/**
 * Embeddable settings content Composable. Can be hosted inside a BottomSheet,
 * Dialog, or a standalone Settings screen.
 */
@Composable
fun AmbientSettingsContent(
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
    var isAdvancedExpanded by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        // Fixed Header (dragging from the header never fights verticalScroll)
        AmbientSettingsHeader(colors = colors, onClose = onClose)

        Spacer(modifier = Modifier.height(14.dp))

        // Scrollable controls body without stretch overscroll so dragging down dismisses the sheet smoothly
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState(), overscrollEffect = null)
                .padding(bottom = 24.dp)
        ) {
            AmbientEnableToggleCard(
                isEnabled = isEnabled,
                onEnabledChange = onEnabledChange,
                colors = colors
            )

            AnimatedVisibility(
                visible = isEnabled,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    AmbientBasicSettingsSection(
                        blur = blur,
                        onBlurChange = onBlurChange,
                        brightness = brightness,
                        onBrightnessChange = onBrightnessChange,
                        vibrance = vibrance,
                        onVibranceChange = onVibranceChange,
                        spreadLimit = spreadLimit,
                        onSpreadLimitChange = onSpreadLimitChange,
                        edgeSize = edgeSize,
                        onEdgeSizeChange = onEdgeSizeChange,
                        flickerReduction = flickerReduction,
                        onFlickerReductionChange = onFlickerReductionChange,
                        colors = colors
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AmbientAdvancedSettingsSection(
                        isExpanded = isAdvancedExpanded,
                        onToggleExpanded = { isAdvancedExpanded = !isAdvancedExpanded },
                        contrast = contrast,
                        onContrastChange = onContrastChange,
                        directionTop = directionTop,
                        onDirectionTopChange = onDirectionTopChange,
                        directionBottom = directionBottom,
                        onDirectionBottomChange = onDirectionBottomChange,
                        directionLeft = directionLeft,
                        onDirectionLeftChange = onDirectionLeftChange,
                        directionRight = directionRight,
                        onDirectionRightChange = onDirectionRightChange,
                        detectLetterbox = detectLetterbox,
                        onDetectLetterboxChange = onDetectLetterboxChange,
                        detectPillarbox = detectPillarbox,
                        onDetectPillarboxChange = onDetectPillarboxChange,
                        cropLetterbox = cropLetterbox,
                        onCropLetterboxChange = onCropLetterboxChange,
                        fadeStart = fadeStart,
                        onFadeStartChange = onFadeStartChange,
                        fadeCurve = fadeCurve,
                        onFadeCurveChange = onFadeCurveChange,
                        oledMode = oledMode,
                        onOledModeChange = onOledModeChange,
                        directionalBlur = directionalBlur,
                        onDirectionalBlurChange = onDirectionalBlurChange,
                        colors = colors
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
                        text = stringResource(R.string.ambient_reset_defaults),
                        color = colors.secondaryContentColor,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
