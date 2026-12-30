package io.github.wszqkzqk.pvzportable.ui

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

private val PvzDarkScheme = darkColorScheme(
    primary = Color(0xFF7BE46A),
    onPrimary = Color(0xFF0A2E07),
    primaryContainer = Color(0xFF1F5419),
    onPrimaryContainer = Color(0xFFC8F7BE),
    secondary = Color(0xFFFFD54F),
    onSecondary = Color(0xFF3A2B00),
    background = Color(0xFF101512),
    surface = Color(0xFF161D19),
    surfaceVariant = Color(0xFF222D26),
    error = Color(0xFFFF6B6B)
)

private val PvzLightScheme = lightColorScheme(
    primary = Color(0xFF266C1E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA9F49B),
    onPrimaryContainer = Color(0xFF052103),
    secondary = Color(0xFF8C6200),
    background = Color(0xFFF5FBF3),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE3EFE0)
)

@Composable
fun PvzLauncherTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> PvzDarkScheme
        else -> PvzLightScheme
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
