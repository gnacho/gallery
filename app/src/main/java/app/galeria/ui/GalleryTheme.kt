package app.galeria.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat

private val GalleryDarkColors = darkColorScheme(
    primary = Color(0xFF6B9BFF),
    onPrimary = Color.White,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF17181B),
    onSurfaceVariant = Color(0xFFC8CAD0),
    primaryContainer = Color(0xFF14305F),
    onPrimaryContainer = Color(0xFFD8E4FF),
    secondary = Color(0xFF6B9BFF),
    secondaryContainer = Color(0xFF14305F),
    onSecondaryContainer = Color(0xFFD8E4FF),
    surfaceContainerLowest = Color(0xFF0E0F11),
    surfaceContainerLow = Color(0xFF0E0F11),
    surfaceContainer = Color(0xFF17181B),
    surfaceContainerHigh = Color(0xFF202126),
    surfaceContainerHighest = Color(0xFF2A2B31),
)

private val GalleryLightColors = lightColorScheme(
    primary = Color(0xFF245FC7),
    onPrimary = Color.White,
    background = Color(0xFFFAFAFC),
    onBackground = Color(0xFF17181B),
    surface = Color(0xFFFAFAFC),
    onSurface = Color(0xFF17181B),
    surfaceVariant = Color(0xFFE8EAF0),
    onSurfaceVariant = Color(0xFF454852),
    primaryContainer = Color(0xFFD8E4FF),
    onPrimaryContainer = Color(0xFF0B2A5E),
    secondary = Color(0xFF245FC7),
    secondaryContainer = Color(0xFFD8E4FF),
    onSecondaryContainer = Color(0xFF0B2A5E),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF0F1F5),
    surfaceContainerHigh = Color(0xFFEBEDF2),
    surfaceContainerHighest = Color(0xFFE5E7EE),
)

@Composable
fun GalleryTheme(dynamicColor: Boolean = false, darkTheme: Boolean? = null, content: @Composable () -> Unit) {
    val dark = darkTheme ?: isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        dynamicColor && dark -> dynamicDarkColorScheme(context)
        dynamicColor -> dynamicLightColorScheme(context)
        dark -> GalleryDarkColors
        else -> GalleryLightColors
    }
    MaterialTheme(colorScheme = colors) {
        Surface(color = colors.background, contentColor = colors.onBackground, content = content)
    }
}

/** For what sits on a photo or on black, whatever the theme of the app is. */
@Composable
fun OnDark(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = GalleryDarkColors) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}

/** Keeps the icons of the system bars readable: light ones over black, whatever the theme of the app is. */
@Composable
internal fun SystemBarIcons(onBlack: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val light = !onBlack && !isSystemInDarkTheme()
    SideEffect {
        // The veil that the system puts behind the buttons for contrast, which black does not need.
        window.isNavigationBarContrastEnforced = !onBlack
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}
