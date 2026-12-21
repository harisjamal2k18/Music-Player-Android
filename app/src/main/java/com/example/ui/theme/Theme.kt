package com.example.ui.theme

import android.os.Build
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme =
  darkColorScheme(
    primary = CrimsonPrimary,
    onPrimary = OnCrimson,
    secondary = CrimsonSecondary,
    tertiary = CrimsonTertiary,
    background = NoirBlackBg,
    surface = NoirDarkSurface,
    onBackground = NoirTextPrimary,
    onSurface = NoirTextPrimary,
    surfaceVariant = NoirSurfaceVariant,
    onSurfaceVariant = NoirTextSecondary,
    primaryContainer = NoirSurfaceVariant,
    onPrimaryContainer = CrimsonPrimary,
    secondaryContainer = NoirDarkSurface,
    onSecondaryContainer = CrimsonSecondary,
    tertiaryContainer = NoirSurfaceVariant,
    onTertiaryContainer = CrimsonTertiary
  )

private val LightColorScheme =
  lightColorScheme(
    primary = CrimsonPrimary,
    onPrimary = OnCrimson,
    secondary = CrimsonSecondary,
    tertiary = CrimsonTertiary,
    background = Color(0xFFFFFBFB), // Soft warm off-white rose background
    surface = Color(0xFFFFFFFF), // Pure white surface elements
    onBackground = Color(0xFF1F1A1B), // Dark espresso text color
    onSurface = Color(0xFF1F1A1B),
    surfaceVariant = Color(0xFFFDEEF1), // Subtle warm tint for containers
    onSurfaceVariant = Color(0xFF534346), // Muted dark contrast text
    primaryContainer = Color(0xFFFFD9E1), // Softer warm rose container
    onPrimaryContainer = Color(0xFF3F0013), // Deep dark rose primary accent
    secondaryContainer = Color(0xFFFFF0F2),
    onSecondaryContainer = Color(0xFF3F0013),
    tertiaryContainer = Color(0xFFFFD9E1),
    onTertiaryContainer = Color(0xFF3F0013)
  )

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  // Disabling system dynamic color override to respect the elegant theme values
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }

      darkTheme -> DarkColorScheme
      else -> LightColorScheme
    }

  val view = LocalView.current
  if (!view.isInEditMode) {
    SideEffect {
      val context = view.context
      var currentContext = context
      var activity: Activity? = null
      while (currentContext is ContextWrapper) {
        if (currentContext is Activity) {
          activity = currentContext
          break
        }
        currentContext = currentContext.baseContext
      }
      val window = activity?.window
      if (window != null) {
        val insetsController = WindowCompat.getInsetsController(window, view)
        insetsController.isAppearanceLightStatusBars = !darkTheme
        insetsController.isAppearanceLightNavigationBars = !darkTheme
      }
    }
  }

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}
