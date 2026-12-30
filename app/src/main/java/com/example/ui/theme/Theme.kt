package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val SwapMeLightColorScheme = lightColorScheme(
    primary = SwapMePrimary,
    onPrimary = SwapMeOnPrimary,
    primaryContainer = SwapMeLightBlue,
    onPrimaryContainer = SwapMePrimaryDark,
    secondary = SwapMeSuccess,
    onSecondary = SwapMeOnSuccess,
    secondaryContainer = SwapMeSuccessContainer,
    onSecondaryContainer = SwapMeText,
    tertiary = SwapMeWarning,
    onTertiary = SwapMeOnPrimary,
    tertiaryContainer = SwapMeWarningContainer,
    onTertiaryContainer = SwapMeText,
    background = SwapMeBackground,
    onBackground = SwapMeText,
    surface = SwapMeBackground,
    onSurface = SwapMeText,
    surfaceVariant = SwapMeSecondaryBackground,
    onSurfaceVariant = SwapMeTextMuted,
    surfaceContainerLowest = SwapMeBackground,
    surfaceContainerLow = SwapMeSecondaryBackground,
    surfaceContainer = SwapMeLightBlue,
    surfaceContainerHigh = SwapMeLightBlue,
    surfaceContainerHighest = SwapMeOutline,
    outline = SwapMeOutline,
    outlineVariant = SwapMeOutlineStrong,
    error = SwapMeError,
    onError = SwapMeOnPrimary,
    errorContainer = SwapMeErrorContainer,
    onErrorContainer = SwapMeError,
    scrim = SwapMeScrim,
)

/**
 * SwapMe menggunakan palet dominan putih dengan aksen biru muda (#168BCC / #E8F5FF),
 * border tipis #DCEAF4, dan tanpa tema gelap agar terasa bersih dan profesional.
 */
@Composable
fun SwapMeTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = SwapMeLightColorScheme,
        typography = SwapMeTypography,
        shapes = SwapMeShapes,
        content = content,
    )
}
