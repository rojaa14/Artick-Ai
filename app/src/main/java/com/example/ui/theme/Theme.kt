package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme =
  darkColorScheme(
    primary = GeoDimBlue,
    secondary = GeoSecondaryBlue,
    tertiary = GeoSecondaryBlue,
    background = GeoDarkBg,
    surface = GeoDarkSurface,
    onBackground = GeoTextPrimaryDark,
    onSurface = GeoTextPrimaryDark,
    surfaceVariant = GeoSurfaceVariantDark,
    outline = GeoBorderDark
  )

private val LightColorScheme =
  lightColorScheme(
    primary = GeoLightBlue,
    secondary = GeoSecondaryBlue,
    tertiary = GeoLightBlue,
    background = GeoBackgroundLight,
    surface = Color.White,
    onBackground = GeoTextPrimary,
    onSurface = GeoTextPrimary,
    surfaceVariant = GeoSurfaceVariant,
    outline = GeoBorder
  )

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  // Disable dynamic system color to maintain Arctic's intentional icy brand identity
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      darkTheme -> DarkColorScheme
      else -> LightColorScheme
    }

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
