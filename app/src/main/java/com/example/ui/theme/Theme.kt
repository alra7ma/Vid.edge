package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.domain.model.ThemeMode
import java.util.Locale

private val VidehatakDarkScheme =
  darkColorScheme(
    primary = ChampagneGold,
    onPrimary = Color(0xFF1D1500),
    primaryContainer = ChampagneGoldDeep,
    onPrimaryContainer = ChampagneGoldBright,
    secondary = CinemaCyan,
    onSecondary = Color(0xFF001E2E),
    secondaryContainer = CinemaCyanDeep,
    onSecondaryContainer = CinemaCyanBright,
    tertiary = EmeraldReady,
    onTertiary = Color(0xFF002116),
    tertiaryContainer = EmeraldDeep,
    onTertiaryContainer = Color(0xFFA7F3D0),
    error = CoralAlert,
    onError = Color(0xFF33000B),
    errorContainer = CoralDeep,
    onErrorContainer = Color(0xFFFFDAD6),
    background = ObsidianVoid,
    onBackground = DarkTextPrimary,
    surface = ObsidianSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = DarkTextMuted,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianCardHigh,
    outline = DarkOutline,
    outlineVariant = Color(0xFF1E293B),
  )

private val VidehatakLightScheme =
  lightColorScheme(
    primary = BurnishedGold,
    onPrimary = Color.White,
    primaryContainer = BurnishedGoldSoft,
    onPrimaryContainer = Color(0xFF332100),
    secondary = SapphireBlue,
    onSecondary = Color.White,
    secondaryContainer = SapphireSoft,
    onSecondaryContainer = Color(0xFF00263D),
    tertiary = EmeraldLight,
    onTertiary = Color.White,
    tertiaryContainer = EmeraldLightSoft,
    onTertiaryContainer = Color(0xFF00291B),
    error = Color(0xFFBE123C),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF4C0519),
    background = PearlBackground,
    onBackground = LightTextPrimary,
    surface = PearlSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = PearlCard,
    onSurfaceVariant = LightTextMuted,
    surfaceContainerLowest = PearlSurface,
    surfaceContainerLow = PearlBackground,
    surfaceContainer = PearlCard,
    surfaceContainerHigh = PearlCardHigh,
    outline = LightOutline,
    outlineVariant = Color(0xFFE7E0D2),
  )

val VidehatakShapes =
  Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
  )

@Composable
fun VidehatakTheme(
  themeMode: ThemeMode = ThemeMode.DARK,
  appLanguage: String = "ar",
  content: @Composable () -> Unit,
) {
  val useDark =
    when (themeMode) {
      ThemeMode.SYSTEM -> isSystemInDarkTheme()
      ThemeMode.DARK -> true
      ThemeMode.LIGHT -> false
    }

  val colorScheme = if (useDark) VidehatakDarkScheme else VidehatakLightScheme
  val layoutDir =
    when (appLanguage) {
      "en" -> LayoutDirection.Ltr
      "ar" -> LayoutDirection.Rtl
      else -> if (Locale.getDefault().language.equals("ar", ignoreCase = true)) LayoutDirection.Rtl else LayoutDirection.Ltr
    }

  CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = VidehatakTypography,
      shapes = VidehatakShapes,
      content = content,
    )
  }
}
