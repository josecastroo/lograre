package com.lograre.app.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.lograre.app.R
import com.lograre.app.domain.model.AppLimitMode
import com.lograre.app.ui.components.GlassCard
import com.lograre.app.ui.components.ZenBackButton
import com.lograre.app.ui.components.ZenBackground
import com.lograre.app.ui.components.ZenButton
import com.lograre.app.ui.components.ZenButtonStyle
import com.lograre.app.ui.components.rememberAnimationsEnabled
import com.lograre.app.ui.theme.AppTheme
import com.lograre.app.ui.theme.LocalZenPalette
import com.lograre.app.ui.theme.LocalZenTypography
import com.lograre.app.ui.theme.ThemeMode
import com.lograre.app.ui.theme.ZenDimens

@Composable
fun ModeSelectorScreen(
    state: ModeSelectorState,
    availableModes: List<AppLimitMode>,
    onSelectMode: (AppLimitMode) -> Unit,
    onContinueClick: () -> Unit,
    onBackClick: () -> Unit
) {
    val palette = LocalZenPalette.current
    val typo = LocalZenTypography.current

    ZenBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = ZenDimens.ScreenHorizontalPadding,
                        end = ZenDimens.ScreenHorizontalPadding,
                        top = ZenDimens.Space16,
                        bottom = 128.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(ZenDimens.Space16)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ZenDimens.Space12),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ZenBackButton(onClick = onBackClick)
                    Text(
                        text = stringResource(R.string.mode_selector_title),
                        style = typo.title,
                        color = palette.text,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = stringResource(R.string.mode_selector_subtitle, state.appLabel),
                    style = typo.body,
                    color = palette.textSecondary
                )

                Spacer(modifier = Modifier.height(ZenDimens.Space4))

                availableModes.forEach { mode ->
                    ModeOptionCard(
                        mode = mode,
                        selected = state.selectedMode == mode,
                        onClick = { onSelectMode(mode) }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(
                        horizontal = ZenDimens.ScreenHorizontalPadding,
                        vertical = ZenDimens.Space24
                    )
            ) {
                ZenButton(
                    text = stringResource(R.string.action_continue),
                    onClick = onContinueClick,
                    style = ZenButtonStyle.PRIMARY,
                    enabled = state.selectedMode != null
                )
            }
        }
    }
}

@Composable
private fun ModeOptionCard(
    mode: AppLimitMode,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalZenPalette.current
    val typo = LocalZenTypography.current
    val animationsEnabled = rememberAnimationsEnabled()

    val title = stringResource(modeTitleRes(mode))
    val description = stringResource(modeDescriptionRes(mode))

    val dotFill = animateColorAsState(
        targetValue = if (selected) palette.accent else Color.Transparent,
        animationSpec = tween(durationMillis = if (animationsEnabled) 220 else 0),
        label = "mode_option_dot"
    ).value

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { this.selected = selected },
        onClick = onClick,
        onClickLabel = title
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ZenDimens.Space16),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(ZenDimens.Space4)
            ) {
                Text(
                    text = title,
                    style = typo.subtitle,
                    color = palette.text
                )
                Text(
                    text = description,
                    style = typo.body,
                    color = palette.textSecondary
                )
            }

            Box(
                modifier = Modifier
                    .size(24.dp)
                    .background(dotFill, CircleShape)
                    .border(
                        width = ZenDimens.PinDotBorderWidth,
                        color = palette.accent,
                        shape = CircleShape
                    )
            )
        }
    }
}

internal fun modeTitleRes(mode: AppLimitMode): Int = when (mode) {
    AppLimitMode.PIN -> R.string.mode_pin_title
    AppLimitMode.PAUSE_ON_EXPIRY -> R.string.mode_pause_on_expiry_title
    AppLimitMode.PAUSE_ON_OPEN -> R.string.mode_pause_on_open_title
}

private fun modeDescriptionRes(mode: AppLimitMode): Int = when (mode) {
    AppLimitMode.PIN -> R.string.mode_pin_desc
    AppLimitMode.PAUSE_ON_EXPIRY -> R.string.mode_pause_on_expiry_desc
    AppLimitMode.PAUSE_ON_OPEN -> R.string.mode_pause_on_open_desc
}

@Preview(name = "ModeSelector — Claro", showBackground = true, widthDp = 380, heightDp = 760)
@Composable
private fun ModeSelectorLightPreview() {
    AppTheme(themeMode = ThemeMode.LIGHT) {
        ModeSelectorScreen(
            state = ModeSelectorState(
                packageName = "com.instagram.android",
                appLabel = "Instagram",
                isNewApp = true,
                selectedMode = null
            ),
            availableModes = listOf(AppLimitMode.PIN),
            onSelectMode = {},
            onContinueClick = {},
            onBackClick = {}
        )
    }
}

@Preview(name = "ModeSelector — Oscuro", showBackground = true, widthDp = 380, heightDp = 760)
@Composable
private fun ModeSelectorDarkPreview() {
    AppTheme(themeMode = ThemeMode.DARK) {
        ModeSelectorScreen(
            state = ModeSelectorState(
                packageName = "com.instagram.android",
                appLabel = "Instagram",
                isNewApp = true,
                selectedMode = AppLimitMode.PIN
            ),
            availableModes = listOf(AppLimitMode.PIN),
            onSelectMode = {},
            onContinueClick = {},
            onBackClick = {}
        )
    }
}
