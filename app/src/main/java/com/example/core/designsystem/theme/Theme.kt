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
    primary = Teal700,
    onPrimary = Color.White,
    primaryContainer = Teal100,
    onPrimaryContainer = Teal950,
    secondary = Coral600,
    onSecondary = Color.White,
    secondaryContainer = Coral100,
    onSecondaryContainer = Coral900,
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
    surfaceContainerHigh = Teal50,
    outline = StoneOutline,
    outlineVariant = StoneBorder,
    error = Rose600,
    onError = Color.White,
    errorContainer = Rose100,
    onErrorContainer = Color(0xFF881337)
)

private val DarkColorScheme = darkColorScheme(
    primary = Teal400,
    onPrimary = Teal950,
    primaryContainer = Teal900,
    onPrimaryContainer = Teal100,
    secondary = Coral400,
    onSecondary = Coral900,
    secondaryContainer = Color(0xFF4A200D),
    onSecondaryContainer = Coral100,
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
    outlineVariant = Color(0xFF243035),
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
