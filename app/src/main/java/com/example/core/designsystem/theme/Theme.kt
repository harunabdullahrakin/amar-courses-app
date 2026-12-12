package com.example.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.core.common.LocalAppStrings
import com.example.core.common.stringsFor
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode

private val LightColorScheme = lightColorScheme(
    primary = BrandOrange600,
    onPrimary = Color.White,
    primaryContainer = BrandOrange100,
    onPrimaryContainer = BrandOrange950,
    secondary = Teal700,
    onSecondary = Color.White,
    secondaryContainer = Teal100,
    onSecondaryContainer = Teal950,
    tertiary = Amber600,
    onTertiary = Color.White,
    tertiaryContainer = Amber100,
    onTertiaryContainer = Amber900,
    background = IvoryBg,
    onBackground = InkPrimary,
    surface = StoneSurface,
    onSurface = InkPrimary,
    surfaceVariant = StoneVariant,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = IvoryBg,
    surfaceContainer = StoneVariant,
    surfaceContainerHigh = BrandOrange50,
    outline = StoneOutline,
    outlineVariant = StoneBorder,
    error = Rose600,
    onError = Color.White,
    errorContainer = Rose100,
    onErrorContainer = Color(0xFF881337)
)

private val DarkColorScheme = darkColorScheme(
    primary = BrandOrange400,
    onPrimary = BrandOrange950,
    primaryContainer = Color(0xFF56210B),
    onPrimaryContainer = BrandOrange100,
    secondary = Teal400,
    onSecondary = Teal950,
    secondaryContainer = Teal900,
    onSecondaryContainer = Teal100,
    tertiary = Amber400,
    onTertiary = Amber900,
    tertiaryContainer = Color(0xFF45230A),
    onTertiaryContainer = Amber100,
    background = ObsidianBg,
    onBackground = ObsidianTextPrimary,
    surface = ObsidianSurface,
    onSurface = ObsidianTextPrimary,
    surfaceVariant = ObsidianContainer,
    onSurfaceVariant = ObsidianTextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianContainer,
    surfaceContainerHigh = ObsidianContainerHigh,
    outline = ObsidianOutline,
    outlineVariant = Color(0xFF332B26),
    error = Rose400,
    onError = Color(0xFF4C0519),
    errorContainer = Color(0xFF5A1025),
    onErrorContainer = Rose100
)

val AmarCoursesShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AmarCoursesTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    language: AppLanguage = AppLanguage.ENGLISH,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val typography = remember(language) { buildAmarCoursesTypography(language) }
    val strings = remember(language) { stringsFor(language) }

    CompositionLocalProvider(LocalAppStrings provides strings) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = AmarCoursesShapes,
            content = content
        )
    }
}
