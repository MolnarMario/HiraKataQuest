package com.hive.hiragana.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.hive.hiragana.domain.model.AppearanceMode

private val LightColors = lightColorScheme(
    primary = FlagRed,
    onPrimary = PaperWhite,
    primaryContainer = FlagRedContainer,
    onPrimaryContainer = OnFlagRedContainer,
    secondary = GraySecondary,
    secondaryContainer = SelectedContainer,
    onSecondaryContainer = OnSelectedContainer,
    tertiaryContainer = BadgeContainer,
    onTertiaryContainer = OnBadgeContainer,
    background = LightBackground,
    surface = LightBackground,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    surfaceContainerLowest = PaperWhite,
    surfaceContainerLow = LightContainerLow,
    surfaceContainer = LightContainer,
    surfaceContainerHigh = LightContainerHigh,
    surfaceContainerHighest = LightContainerHighest,
)

// Neutral near-blacks with the same red. The surfaceContainer* roles are set too,
// so sheets, dialogs and menus don't fall back to Material's purple tint.
private val DarkColors = darkColorScheme(
    primary = FlagRedBright,
    onPrimary = OnFlagRedBright,
    primaryContainer = FlagRedContainerDark,
    onPrimaryContainer = OnSelectedContainerDark,
    secondary = GraySecondaryDark,
    onSecondary = OnGraySecondaryDark,
    secondaryContainer = SelectedContainerDark,
    onSecondaryContainer = OnSelectedContainerDark,
    tertiaryContainer = BadgeContainerDark,
    onTertiaryContainer = OnBadgeContainerDark,
    background = DarkBackground,
    surface = DarkBackground,
    onBackground = DarkOnBackground,
    onSurface = DarkOnBackground,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    surfaceContainerLowest = Color(0xFF0E0D0F),
    surfaceContainerLow = Color(0xFF1A181A),
    surfaceContainer = NightPaper,
    surfaceContainerHigh = Color(0xFF252325),
    surfaceContainerHighest = Color(0xFF2A272A),
)

/**
 * Resolves the learner's [AppearanceMode] to the boolean [HiraganaTheme]
 * consumes: SYSTEM follows the device, LIGHT/DARK force it.
 */
@Composable
fun AppearanceMode.resolvesToDark(): Boolean = when (this) {
    AppearanceMode.SYSTEM -> isSystemInDarkTheme()
    AppearanceMode.LIGHT -> false
    AppearanceMode.DARK -> true
}

/**
 * App-wide Material 3 theme. Light (the default) is white and cool gray
 * with the flag red; dark is a DELIBERATE, app-controlled near-black scheme
 * added 2026-07-26, driven by the persisted [AppearanceMode] setting (via
 * [darkTheme], resolved in MainActivity with [resolvesToDark]) — NOT by
 * isSystemInDarkTheme() alone, and NOT by platform force-dark:
 * android:forceDarkAllowed stays false in res/values/themes.xml because
 * force-dark's blind inversion produced a broken mixed look (found in the
 * first device run, 2026-07-04), so we control every dark color ourselves,
 * including the canvas ("paper") palette published through [LocalKanaColors]
 * (dark writing sheet, dimmed ghost/grid, chalk default ink).
 */
@Composable
fun HiraganaTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalKanaColors provides if (darkTheme) DarkKanaColors else LightKanaColors,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = HiraganaTypography,
            content = content,
        )
    }
}
