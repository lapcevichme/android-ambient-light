package com.lapcevichme.ambientlight.app.settings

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
import io.github.lapcevichme.ambientlight.AmbientConfig
import io.github.lapcevichme.ambientlight.compose.AmbientLightState
import kotlinx.coroutines.launch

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
    val switchUncheckedBorderColor: Color = Color(0x33FFFFFF),
) {
    companion object {
        val Default: AmbientSheetColors = AmbientSheetColors()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmbientSettingsBottomSheet(
    state: AmbientLightState,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    colors: AmbientSheetColors = AmbientSheetColors.Default,
    strings: AmbientSheetStrings = AmbientSheetStrings.default(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)
    val onConfigChange = remember(state) { { next: AmbientConfig -> state.config = next } }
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
                color = colors.secondaryContentColor.copy(alpha = 0.45f),
            )
        },
        modifier = modifier,
    ) {
        AmbientSettingsContent(
            config = state.config,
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
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }
}

@Composable
fun AmbientSettingsContent(
    config: AmbientConfig,
    onConfigChange: (AmbientConfig) -> Unit,
    modifier: Modifier = Modifier,
    colors: AmbientSheetColors = AmbientSheetColors.Default,
    onClose: (() -> Unit)? = null,
    onResetDefaults: (() -> Unit)? = { onConfigChange(AmbientConfig.Default) },
    strings: AmbientSheetStrings = AmbientSheetStrings.default(),
) {
    var isAdvancedExpanded by rememberSaveable { mutableStateOf(false) }

    val currentConfig by rememberUpdatedState(config)
    val currentOnConfigChange by rememberUpdatedState(onConfigChange)
    val updateConfig: (AmbientConfig.Builder.() -> Unit) -> Unit = remember {
        { block ->
            currentOnConfigChange(currentConfig.copy(block))
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
    ) {
        AmbientSettingsHeader(colors = colors, strings = strings, onClose = onClose)

        Spacer(modifier = Modifier.height(14.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState(), overscrollEffect = null)
                .padding(bottom = 24.dp),
        ) {
            AmbientEnableToggleCard(
                isEnabled = config.isEnabled,
                onEnabledChange = { v -> updateConfig { isEnabled = v } },
                colors = colors,
                strings = strings,
            )

            AnimatedVisibility(
                visible = config.isEnabled,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(modifier = Modifier.padding(top = 16.dp)) {
                    AmbientPresetsSection(
                        config = config,
                        onSelectPreset = currentOnConfigChange,
                        colors = colors,
                        strings = strings,
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AmbientBasicSettingsSection(
                        config = config,
                        updateConfig = updateConfig,
                        colors = colors,
                        strings = strings,
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    AmbientAdvancedSettingsSection(
                        isExpanded = isAdvancedExpanded,
                        onToggleExpanded = { isAdvancedExpanded = !isAdvancedExpanded },
                        config = config,
                        updateConfig = updateConfig,
                        colors = colors,
                        strings = strings,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (onResetDefaults != null) {
                TextButton(
                    onClick = onResetDefaults,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(
                        text = strings.resetDefaults,
                        color = colors.secondaryContentColor,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}
