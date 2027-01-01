package io.github.wszqkzqk.pvzportable.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Handcrafted Plants vs. Zombies backyard palette:
 * Night mossy lawn surfaces, carved wood planks, bright sprout greens, and warm sun gold.
 * Intentionally avoids Material You dynamic wallpaper colors so the PvZ identity always shines.
 */
object PvzColors {
    val NightLawnBg = Color(0xFF0E1910)
    val DeepMossSurface = Color(0xFF152518)
    val LawnCardBg = Color(0xFF1B3020)
    val LawnCardAlt = Color(0xFF213A26)
    val LawnTileLight = Color(0xFF27452B)
    val LawnTileDark = Color(0xFF1D3521)

    val WoodDark = Color(0xFF3E2411)
    val WoodMid = Color(0xFF6B3F1D)
    val WoodLight = Color(0xFF9E6633)
    val WoodBorder = Color(0xFFB57A3F)

    val GrassBright = Color(0xFF6CE048)
    val GrassAction = Color(0xFF3EA82C)
    val GrassDeep = Color(0xFF245D1C)

    val SunGold = Color(0xFFFFD444)
    val SunAmber = Color(0xFFE09E1B)
    val ParchmentCream = Color(0xFFF5ECD2)
    val LeafMuted = Color(0xFFB0C8B2)

    val StoneSurface = Color(0xFF242B28)
    val StoneBorder = Color(0xFF4A5D50)

    val DangerRed = Color(0xFFE0524D)
    val DangerBg = Color(0xFF3D1918)
    val WarningAmber = Color(0xFFFFB74D)
    val WarningBg = Color(0xFF382A12)
}

private val PvzBackyardScheme = darkColorScheme(
    primary = PvzColors.GrassBright,
    onPrimary = Color(0xFF0C2607),
    primaryContainer = PvzColors.GrassDeep,
    onPrimaryContainer = Color(0xFFD5FBC9),
    secondary = PvzColors.SunGold,
    onSecondary = Color(0xFF382400),
    secondaryContainer = PvzColors.WoodDark,
    onSecondaryContainer = PvzColors.ParchmentCream,
    tertiary = PvzColors.WoodLight,
    onTertiary = PvzColors.ParchmentCream,
    background = PvzColors.NightLawnBg,
    onBackground = PvzColors.ParchmentCream,
    surface = PvzColors.DeepMossSurface,
    onSurface = PvzColors.ParchmentCream,
    surfaceVariant = PvzColors.LawnCardBg,
    onSurfaceVariant = PvzColors.LeafMuted,
    outline = PvzColors.StoneBorder,
    error = PvzColors.DangerRed,
    onError = Color.White,
    errorContainer = PvzColors.DangerBg,
    onErrorContainer = Color(0xFFFFD6D4)
)

@Composable
fun PvzLauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PvzBackyardScheme,
        content = content
    )
}
