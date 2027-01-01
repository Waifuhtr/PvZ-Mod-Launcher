package io.github.wszqkzqk.pvzportable.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Concept B — "Mor Alacakaranlık & Mezar Taşı" (Purple Twilight & Gravestone)
 * Authentic 2009 PopCap PvZ stone-and-twilight palette approved by user.
 */
object PvzColors {
    // Twilight Sky & Backdrop
    val NightIndigo = Color(0xFF201A52)
    val TwilightPurple = Color(0xFF683DB5)
    val SunsetPink = Color(0xFFFF719B)
    val NightDim = Color(0xFF16112C)

    // Carved Gravestone Surfaces
    val StoneLight = Color(0xFFD9D9E6)
    val StoneLightHighlight = Color(0xFFECECF5)
    val StoneLightShadow = Color(0xFFB5B8CE)
    val StoneMid = Color(0xFF8B91AD)
    val StoneDark = Color(0xFF686E8C)
    val StoneDeep = Color(0xFF4C516C)
    val InkOutline = Color(0xFF201B32)
    val InkMuted = Color(0xFF4A4461)

    // Iconic PvZ Accents
    val AcidLime = Color(0xFFB6F52C)
    val AcidLimeDeep = Color(0xFF69A817)
    val MoonTurquoise = Color(0xFF65E8DE)
    val MoonTurquoiseDeep = Color(0xFF22A69D)
    val MossGreen = Color(0xFF5D9E2E)

    // Wooden SeedBank & Parchment (Used in Loading Screen & Overlay)
    val WoodDark = Color(0xFF5A2C14)
    val WoodMid = Color(0xFF874323)
    val WoodLight = Color(0xFFB86B38)
    val WoodBorder = Color(0xFF3E1C0A)
    val SunGold = Color(0xFFFFD632)
    val Parchment = Color(0xFFFFF0B8)
    val ParchmentDark = Color(0xFFE7D194)

    // Semantic Status
    val DangerRed = Color(0xFFD93E36)
    val DangerBg = Color(0xFFF6D2D0)
    val WarningAmber = Color(0xFFE69118)
    val WarningBg = Color(0xFFFFECC8)
}

private val PvzTwilightScheme = darkColorScheme(
    primary = PvzColors.AcidLime,
    onPrimary = PvzColors.InkOutline,
    primaryContainer = PvzColors.StoneDark,
    onPrimaryContainer = PvzColors.StoneLightHighlight,
    secondary = PvzColors.MoonTurquoise,
    onSecondary = PvzColors.InkOutline,
    secondaryContainer = PvzColors.StoneMid,
    onSecondaryContainer = PvzColors.InkOutline,
    tertiary = PvzColors.SunGold,
    onTertiary = PvzColors.InkOutline,
    background = PvzColors.NightIndigo,
    onBackground = PvzColors.StoneLightHighlight,
    surface = PvzColors.StoneDark,
    onSurface = PvzColors.InkOutline,
    surfaceVariant = PvzColors.StoneLight,
    onSurfaceVariant = PvzColors.InkMuted,
    outline = PvzColors.InkOutline,
    error = PvzColors.DangerRed,
    onError = Color.White,
    errorContainer = PvzColors.DangerBg,
    onErrorContainer = Color(0xFF5D110D)
)

@Composable
fun PvzLauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PvzTwilightScheme,
        content = content
    )
}
