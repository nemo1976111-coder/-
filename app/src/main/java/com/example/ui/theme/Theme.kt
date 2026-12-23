package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import com.example.model.LibraryThemePreset

private val DefaultDarkColorScheme = darkColorScheme(
    primary = EmeraldDarkPrimary,
    onPrimary = EmeraldDarkOnPrimary,
    primaryContainer = EmeraldDarkContainer,
    onPrimaryContainer = EmeraldDarkOnContainer,
    secondary = GoldDarkSecondary,
    onSecondary = GoldDarkOnSecondary,
    secondaryContainer = GoldDarkContainer,
    onSecondaryContainer = GoldDarkOnContainer,
    tertiary = SlateContainer,
    onTertiary = SlateOnContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnBackground,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLow = DarkSurfaceContainer,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant
)

private val DefaultLightColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldOnContainer,
    secondary = GoldSecondary,
    onSecondary = GoldOnSecondary,
    secondaryContainer = GoldContainer,
    onSecondaryContainer = GoldOnContainer,
    tertiary = SlateTertiary,
    onTertiary = SlateOnTertiary,
    tertiaryContainer = SlateContainer,
    onTertiaryContainer = SlateOnContainer,
    background = ParchmentBackground,
    onBackground = ParchmentOnBackground,
    surface = ParchmentSurface,
    onSurface = ParchmentOnBackground,
    surfaceVariant = ParchmentSurfaceVariant,
    onSurfaceVariant = ParchmentOnSurfaceVariant,
    surfaceContainerLow = ParchmentSurfaceContainerLow,
    surfaceContainer = ParchmentSurfaceContainer,
    surfaceContainerHigh = ParchmentSurfaceContainerHigh,
    outline = ParchmentOutline,
    outlineVariant = ParchmentOutlineVariant
)

private val OrchidSilkLightColorScheme = lightColorScheme(
    primary = OrchidPrimary,
    onPrimary = OrchidOnPrimary,
    primaryContainer = OrchidContainer,
    onPrimaryContainer = OrchidOnContainer,
    secondary = OrchidSecondary,
    onSecondary = OrchidOnSecondary,
    secondaryContainer = OrchidSecondaryContainer,
    onSecondaryContainer = OrchidOnSecondaryContainer,
    tertiary = OrchidTertiary,
    onTertiary = OrchidOnTertiary,
    tertiaryContainer = OrchidTertiaryContainer,
    onTertiaryContainer = OrchidOnTertiaryContainer,
    background = OrchidLightBackground,
    onBackground = OrchidLightOnBackground,
    surface = OrchidLightSurface,
    onSurface = OrchidLightOnBackground,
    surfaceVariant = OrchidLightSurfaceVariant,
    onSurfaceVariant = OrchidLightOnSurfaceVariant,
    surfaceContainerLow = OrchidLightSurfaceContainerLow,
    surfaceContainer = OrchidLightSurfaceContainer,
    surfaceContainerHigh = OrchidLightSurfaceContainerHigh,
    outline = OrchidLightOutline,
    outlineVariant = OrchidLightOutlineVariant
)

private val OrchidSilkDarkColorScheme = darkColorScheme(
    primary = OrchidDarkPrimary,
    onPrimary = OrchidDarkOnPrimary,
    primaryContainer = OrchidDarkContainer,
    onPrimaryContainer = OrchidDarkOnContainer,
    secondary = OrchidDarkSecondary,
    onSecondary = OrchidDarkOnSecondary,
    secondaryContainer = OrchidDarkSecondaryContainer,
    onSecondaryContainer = OrchidDarkOnSecondaryContainer,
    tertiary = OrchidTertiaryContainer,
    onTertiary = OrchidOnTertiaryContainer,
    background = OrchidDarkBackground,
    onBackground = OrchidDarkOnBackground,
    surface = OrchidDarkSurface,
    onSurface = OrchidDarkOnBackground,
    surfaceVariant = OrchidDarkSurfaceVariant,
    onSurfaceVariant = OrchidDarkOnSurfaceVariant,
    surfaceContainerLow = OrchidDarkSurfaceContainerLow,
    surfaceContainer = OrchidDarkSurfaceContainer,
    surfaceContainerHigh = OrchidDarkSurfaceContainerHigh,
    outline = OrchidDarkOutline,
    outlineVariant = OrchidDarkOutlineVariant
)

private val VelvetIrisLightColorScheme = lightColorScheme(
    primary = IrisPrimary,
    onPrimary = IrisOnPrimary,
    primaryContainer = IrisContainer,
    onPrimaryContainer = IrisOnContainer,
    secondary = IrisSecondary,
    onSecondary = IrisOnSecondary,
    secondaryContainer = IrisSecondaryContainer,
    onSecondaryContainer = IrisOnSecondaryContainer,
    tertiary = IrisTertiary,
    onTertiary = IrisOnTertiary,
    tertiaryContainer = IrisTertiaryContainer,
    onTertiaryContainer = IrisOnTertiaryContainer,
    background = IrisLightBackground,
    onBackground = IrisLightOnBackground,
    surface = IrisLightSurface,
    onSurface = IrisLightOnBackground,
    surfaceVariant = IrisLightSurfaceVariant,
    onSurfaceVariant = IrisLightOnSurfaceVariant,
    surfaceContainerLow = IrisLightSurfaceContainerLow,
    surfaceContainer = IrisLightSurfaceContainer,
    surfaceContainerHigh = IrisLightSurfaceContainerHigh,
    outline = IrisLightOutline,
    outlineVariant = IrisLightOutlineVariant
)

private val VelvetIrisDarkColorScheme = darkColorScheme(
    primary = IrisDarkPrimary,
    onPrimary = IrisDarkOnPrimary,
    primaryContainer = IrisDarkContainer,
    onPrimaryContainer = IrisDarkOnContainer,
    secondary = IrisDarkSecondary,
    onSecondary = IrisDarkOnSecondary,
    secondaryContainer = IrisDarkSecondaryContainer,
    onSecondaryContainer = IrisDarkOnSecondaryContainer,
    tertiary = IrisTertiaryContainer,
    onTertiary = IrisOnTertiaryContainer,
    background = IrisDarkBackground,
    onBackground = IrisDarkOnBackground,
    surface = IrisDarkSurface,
    onSurface = IrisDarkOnBackground,
    surfaceVariant = IrisDarkSurfaceVariant,
    onSurfaceVariant = IrisDarkOnSurfaceVariant,
    surfaceContainerLow = IrisDarkSurfaceContainerLow,
    surfaceContainer = IrisDarkSurfaceContainer,
    surfaceContainerHigh = IrisDarkSurfaceContainerHigh,
    outline = IrisDarkOutline,
    outlineVariant = IrisDarkOutlineVariant
)

@Composable
fun GhazaliyaLibraryTheme(
    themePreset: LibraryThemePreset = LibraryThemePreset.DEFAULT,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = when (themePreset) {
        LibraryThemePreset.DEFAULT -> if (darkTheme) DefaultDarkColorScheme else DefaultLightColorScheme
        LibraryThemePreset.ORCHID_SILK -> if (darkTheme) OrchidSilkDarkColorScheme else OrchidSilkLightColorScheme
        LibraryThemePreset.VELVET_IRIS -> if (darkTheme) VelvetIrisDarkColorScheme else VelvetIrisLightColorScheme
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
