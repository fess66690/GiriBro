package ru.petproject.giribro.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import ru.petproject.giribro.data.AccentPalette
import ru.petproject.giribro.data.DisciplinePalette
import ru.petproject.giribro.ui.components.LocalDisciplinePalette

private data class AccentColors(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val darkPrimary: Color
)

private fun accentColors(palette: AccentPalette): AccentColors = when (palette) {
    AccentPalette.LIME -> AccentColors(
        primary = Color(0xFF5A6B00),
        onPrimary = Color.White,
        primaryContainer = Lime,
        darkPrimary = Lime
    )
    AccentPalette.ORANGE -> AccentColors(
        primary = Color(0xFFB85C00),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFD7B0),
        darkPrimary = Color(0xFFFFB86B)
    )
    AccentPalette.BLUE -> AccentColors(
        primary = Color(0xFF2D6EA8),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD3E7FF),
        darkPrimary = Color(0xFF8FCBFF)
    )
    AccentPalette.RED -> AccentColors(
        primary = Color(0xFFB23A3A),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFDAD8),
        darkPrimary = Color(0xFFFF8F8A)
    )
    AccentPalette.MONO -> AccentColors(
        primary = Color(0xFF4A4A4A),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDADADA),
        darkPrimary = Color(0xFFD0D0D0)
    )
}

private fun darkScheme(accent: AccentColors) = darkColorScheme(
    primary = accent.darkPrimary,
    onPrimary = if (accent.darkPrimary == Lime) OnLime else Color(0xFF111111),
    primaryContainer = accent.primary,
    onPrimaryContainer = accent.darkPrimary,
    secondary = Amber,
    onSecondary = Color(0xFF1A1300),
    background = BackgroundDark,
    onBackground = OnSurfaceDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    outline = OutlineDark,
    error = Color(0xFFFF8A80)
)

private fun lightScheme(accent: AccentColors) = lightColorScheme(
    primary = accent.primary,
    onPrimary = accent.onPrimary,
    primaryContainer = accent.primaryContainer,
    onPrimaryContainer = Color(0xFF1A1A1A),
    secondary = Color(0xFFA66800),
    background = BackgroundLight,
    onBackground = OnSurfaceLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    outline = OutlineLight,
    error = Color(0xFFB3261E)
)

@Composable
fun GiriBroTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    accentPalette: AccentPalette = AccentPalette.LIME,
    disciplinePalette: DisciplinePalette = DisciplinePalette.CLASSIC,
    content: @Composable () -> Unit
) {
    val accent = accentColors(accentPalette)
    CompositionLocalProvider(LocalDisciplinePalette provides disciplinePalette) {
        MaterialTheme(
            colorScheme = if (darkTheme) darkScheme(accent) else lightScheme(accent),
            typography = GiriBroTypography,
            content = content
        )
    }
}
