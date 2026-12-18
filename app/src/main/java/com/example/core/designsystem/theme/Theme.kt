package com.example.core.designsystem.theme

import android.os.Build

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.core.common.LocalAppStrings
import com.example.core.common.stringsFor
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AppAccent

private val LightColorScheme = lightColorScheme(
    primary = Emerald600,
    onPrimary = Color.White,
    primaryContainer = Emerald100,
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = BrandOrange600,
    onSecondary = Color.White,
    secondaryContainer = BrandOrange100,
    onSecondaryContainer = BrandOrange950,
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
    surfaceContainerHigh = Color(0xFFE5E7EB),
    outline = StoneOutline,
    outlineVariant = StoneBorder,
    error = Rose600,
    onError = Color.White,
    errorContainer = Rose100,
    onErrorContainer = Color(0xFF881337)
)

private val DarkColorScheme = darkColorScheme(
    primary = Emerald500,
    onPrimary = Color(0xFF022C22),
    primaryContainer = Color(0xFF0C3B2E),
    onPrimaryContainer = Emerald100,
    secondary = BrandOrange400,
    onSecondary = BrandOrange950,
    secondaryContainer = Color(0xFF56210B),
    onSecondaryContainer = BrandOrange100,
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
    outlineVariant = Color(0xFF262B36),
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
    accent: AppAccent = AppAccent.AMAR,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.AMOLED -> true
    }

    val context = LocalContext.current
    val colorScheme = remember(context, darkTheme, themeMode, accent) {
        val base = if (darkTheme) DarkColorScheme else LightColorScheme
        val palette = when {
            accent == AppAccent.AMAR -> base
            accent == AppAccent.DYNAMIC && Build.VERSION.SDK_INT >= 31 ->
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            else -> {
                val light = Color(accent.light)
                val dark = Color(accent.dark)
                base.copy(
                    primary = if (darkTheme) dark else light,
                    onPrimary = if (darkTheme) Color.Black else Color.White,
                    primaryContainer = if (darkTheme) light else dark,
                    onPrimaryContainer = if (darkTheme) Color.White else Color.Black,
                )
            }
        }
        if (themeMode != AppThemeMode.AMOLED) palette else palette.copy(
            background = Color.Black, surface = Color.Black,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0A0A0A),
            surfaceContainer = Color(0xFF141414), surfaceContainerHigh = Color(0xFF1E1E1E),
        )
    }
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
