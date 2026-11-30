package com.lograre.app.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.lograre.app.R
import com.lograre.app.data.preferences.PauseDurations
import com.lograre.app.ui.components.GlassCard
import com.lograre.app.ui.components.ZenBackButton
import com.lograre.app.ui.components.ZenBackground
import com.lograre.app.ui.components.ZenPillChip
import com.lograre.app.ui.components.waterRipple
import com.lograre.app.ui.theme.AppTheme
import com.lograre.app.ui.theme.LocalZenPalette
import com.lograre.app.ui.theme.LocalZenTypography
import com.lograre.app.ui.theme.ThemeMode
import com.lograre.app.ui.theme.ZenDimens
import com.lograre.app.ui.theme.ZenShapes

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    currentThemeMode: ThemeMode,
    pauseDurations: PauseDurations,
    accessibilityEnabled: Boolean,
    isPinConfigured: Boolean,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onPauseOnOpenSecondsChanged: (Int) -> Unit,
    onPauseOnExpirySecondsChanged: (Int) -> Unit,
    onOpenPermissionsClick: () -> Unit,
    onOpenChangePinClick: () -> Unit,
    onBackClick: () -> Unit
) {
    val palette = LocalZenPalette.current
    val typo = LocalZenTypography.current
    val largeFont = LocalDensity.current.fontScale >= 1.5f

    ZenBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = ZenDimens.ScreenHorizontalPadding,
                    end = ZenDimens.ScreenHorizontalPadding,
                    top = ZenDimens.Space16,
                    bottom = ZenDimens.Space32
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
                    text = stringResource(R.string.settings_title),
                    style = typo.title,
                    color = palette.text,
                    modifier = Modifier.weight(1f)
                )
            }

            // Apariencia
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(ZenDimens.Space16)) {
                    Text(
                        text = stringResource(R.string.appearance_title),
                        style = typo.subtitle,
                        color = palette.text
                    )

                    if (largeFont) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(ZenDimens.Space8),
                            verticalArrangement = Arrangement.spacedBy(ZenDimens.Space8)
                        ) {
                            ZenPillChip(
                                text = stringResource(R.string.theme_mode_system),
                                selected = currentThemeMode == ThemeMode.SYSTEM,
                                onClick = { onSelectThemeMode(ThemeMode.SYSTEM) }
                            )
                            ZenPillChip(
                                text = stringResource(R.string.theme_mode_light),
                                selected = currentThemeMode == ThemeMode.LIGHT,
                                onClick = { onSelectThemeMode(ThemeMode.LIGHT) }
                            )
                            ZenPillChip(
                                text = stringResource(R.string.theme_mode_dark),
                                selected = currentThemeMode == ThemeMode.DARK,
                                onClick = { onSelectThemeMode(ThemeMode.DARK) }
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(ZenDimens.Space8)
                        ) {
                            ZenPillChip(
                                text = stringResource(R.string.theme_mode_system),
                                selected = currentThemeMode == ThemeMode.SYSTEM,
                                onClick = { onSelectThemeMode(ThemeMode.SYSTEM) },
                                modifier = Modifier.weight(1f)
                            )
                            ZenPillChip(
                                text = stringResource(R.string.theme_mode_light),
                                selected = currentThemeMode == ThemeMode.LIGHT,
                                onClick = { onSelectThemeMode(ThemeMode.LIGHT) },
                                modifier = Modifier.weight(1f)
                            )
                            ZenPillChip(
                                text = stringResource(R.string.theme_mode_dark),
                                selected = currentThemeMode == ThemeMode.DARK,
                                onClick = { onSelectThemeMode(ThemeMode.DARK) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Pausas
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(ZenDimens.Space16)) {
                    Text(
                        text = stringResource(R.string.settings_pauses_title),
                        style = typo.subtitle,
                        color = palette.text
                    )

                    PauseDurationControl(
                        title = stringResource(R.string.settings_pause_open_title),
                        description = stringResource(R.string.settings_pause_open_desc),
                        rangeHint = stringResource(R.string.settings_pause_open_range),
                        currentSeconds = pauseDurations.pauseOnOpenSeconds,
                        minSeconds = PauseDurations.MIN_PAUSE_ON_OPEN_SECONDS,
                        maxSeconds = PauseDurations.MAX_PAUSE_ON_OPEN_SECONDS,
                        stepSeconds = PAUSE_OPEN_STEP_SECONDS,
                        presets = listOf(
                            15 to R.string.pause_preset_15s,
                            30 to R.string.pause_preset_30s,
                            60 to R.string.pause_preset_1m,
                            120 to R.string.pause_preset_2m
                        ),
                        onSecondsChanged = onPauseOnOpenSecondsChanged
                    )

                    HorizontalDivider(color = palette.border)

                    PauseDurationControl(
                        title = stringResource(R.string.settings_pause_expiry_title),
                        description = stringResource(R.string.settings_pause_expiry_desc),
                        rangeHint = stringResource(R.string.settings_pause_expiry_range),
                        currentSeconds = pauseDurations.pauseOnExpirySeconds,
                        minSeconds = PauseDurations.MIN_PAUSE_ON_EXPIRY_SECONDS,
                        maxSeconds = PauseDurations.MAX_PAUSE_ON_EXPIRY_SECONDS,
                        stepSeconds = PAUSE_EXPIRY_STEP_SECONDS,
                        presets = listOf(
                            60 to R.string.pause_preset_1m,
                            120 to R.string.pause_preset_2m,
                            300 to R.string.pause_preset_5m,
                            600 to R.string.pause_preset_10m
                        ),
                        onSecondsChanged = onPauseOnExpirySecondsChanged
                    )
                }
            }

            // Opciones (Permisos + Cambiar PIN condicional)
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(ZenDimens.Space12)) {
                    Text(
                        text = stringResource(R.string.settings_other_title),
                        style = typo.subtitle,
                        color = palette.text
                    )

                    SettingsActionRow(
                        title = stringResource(R.string.settings_permissions_item),
                        badge = if (!accessibilityEnabled) stringResource(R.string.settings_permissions_pending) else null,
                        onClick = onOpenPermissionsClick
                    )

                    if (isPinConfigured) {
                        SettingsActionRow(
                            title = stringResource(R.string.settings_change_pin_item),
                            badge = null,
                            onClick = onOpenChangePinClick
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PauseDurationControl(
    title: String,
    description: String,
    rangeHint: String,
    currentSeconds: Int,
    minSeconds: Int,
    maxSeconds: Int,
    stepSeconds: Int,
    presets: List<Pair<Int, Int>>,
    onSecondsChanged: (Int) -> Unit
) {
    val palette = LocalZenPalette.current
    val typo = LocalZenTypography.current
    val canDecrease = currentSeconds > minSeconds
    val canIncrease = currentSeconds < maxSeconds

    Column(verticalArrangement = Arrangement.spacedBy(ZenDimens.Space12)) {
        Column(verticalArrangement = Arrangement.spacedBy(ZenDimens.Space4)) {
            Text(
                text = title,
                style = typo.body,
                color = palette.text
            )
            Text(
                text = description,
                style = typo.label,
                color = palette.textSecondary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepperCircleButton(
                symbol = "−",
                contentDescription = stringResource(R.string.settings_pause_decrease_cd),
                enabled = canDecrease,
                onClick = { onSecondsChanged((currentSeconds - stepSeconds).coerceAtLeast(minSeconds)) }
            )

            Text(
                text = DurationFormatter.formatMillis(currentSeconds * 1_000L),
                style = typo.title,
                color = palette.text,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )

            StepperCircleButton(
                symbol = "+",
                contentDescription = stringResource(R.string.settings_pause_increase_cd),
                enabled = canIncrease,
                onClick = { onSecondsChanged((currentSeconds + stepSeconds).coerceAtMost(maxSeconds)) }
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ZenDimens.Space8),
            verticalArrangement = Arrangement.spacedBy(ZenDimens.Space8)
        ) {
            presets.forEach { (seconds, labelRes) ->
                ZenPillChip(
                    text = stringResource(labelRes),
                    selected = currentSeconds == seconds,
                    onClick = { onSecondsChanged(seconds) }
                )
            }
        }

        Text(
            text = rangeHint,
            style = typo.label,
            color = palette.textSecondary
        )
    }
}

@Composable
private fun StepperCircleButton(
    symbol: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalZenPalette.current
    val typo = LocalZenTypography.current

    Box(
        modifier = Modifier
            .size(ZenDimens.MinTouchTarget)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(palette.surface, CircleShape)
            .border(ZenDimens.BorderWidth, palette.border, CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .waterRipple(
                enabled = enabled,
                onClickLabel = contentDescription,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            style = typo.title,
            color = palette.text,
            modifier = Modifier.clearAndSetSemantics {}
        )
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    badge: String?,
    onClick: () -> Unit
) {
    val palette = LocalZenPalette.current
    val typo = LocalZenTypography.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = ZenDimens.MinTouchTarget)
            .clip(ZenShapes.Pill)
            .background(palette.surface, ZenShapes.Pill)
            .border(ZenDimens.BorderWidth, palette.border, ZenShapes.Pill)
            .waterRipple(role = Role.Button, onClick = onClick)
            .padding(horizontal = ZenDimens.Space16, vertical = ZenDimens.Space12),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = typo.subtitle,
            color = palette.text
        )
        if (badge != null) {
            Box(
                modifier = Modifier
                    .background(palette.accent2, ZenShapes.Pill)
                    .padding(horizontal = ZenDimens.Space12, vertical = ZenDimens.Space4)
            ) {
                Text(
                    text = badge,
                    style = typo.label,
                    color = palette.onAccent2
                )
            }
        }
    }
}

private const val PAUSE_OPEN_STEP_SECONDS = 15
private const val PAUSE_EXPIRY_STEP_SECONDS = 30

@Preview(name = "Ajustes — Claro", showBackground = true, widthDp = 380, heightDp = 760)
@Composable
private fun SettingsScreenLightPreview() {
    AppTheme(themeMode = ThemeMode.LIGHT) {
        SettingsScreen(
            currentThemeMode = ThemeMode.SYSTEM,
            pauseDurations = PauseDurations(pauseOnExpirySeconds = 60, pauseOnOpenSeconds = 15),
            accessibilityEnabled = false,
            isPinConfigured = false,
            onSelectThemeMode = {},
            onPauseOnOpenSecondsChanged = {},
            onPauseOnExpirySecondsChanged = {},
            onOpenPermissionsClick = {},
            onOpenChangePinClick = {},
            onBackClick = {}
        )
    }
}

@Preview(name = "Ajustes — Oscuro", showBackground = true, widthDp = 380, heightDp = 760)
@Composable
private fun SettingsScreenDarkPreview() {
    AppTheme(themeMode = ThemeMode.DARK) {
        SettingsScreen(
            currentThemeMode = ThemeMode.DARK,
            pauseDurations = PauseDurations(pauseOnExpirySeconds = 180, pauseOnOpenSeconds = 30),
            accessibilityEnabled = true,
            isPinConfigured = true,
            onSelectThemeMode = {},
            onPauseOnOpenSecondsChanged = {},
            onPauseOnExpirySecondsChanged = {},
            onOpenPermissionsClick = {},
            onOpenChangePinClick = {},
            onBackClick = {}
        )
    }
}
