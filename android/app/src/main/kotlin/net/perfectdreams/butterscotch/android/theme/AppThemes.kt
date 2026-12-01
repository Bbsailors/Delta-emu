package net.perfectdreams.butterscotch.android.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * The four colors a theme is made of, as "#RRGGBB" strings (that's also how custom themes are stored
 * and exported). Everything else in the Material color scheme is derived from these.
 */
@Serializable
data class ThemeColors(
    val background: String,
    val surface: String,
    val accent: String,
    val text: String,
)

/** The app's only theme, "Gece Mavisi" (night blue). It can't be changed from the settings. */
object AppThemes {
    val NIGHT = ThemeColors("#0B1220", "#131C2E", "#6EA8FE", "#E3EAF5")
}

fun parseHexColor(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6 || !clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
    return Color(0xFF000000 or clean.toLong(16))
}

fun Color.toHex(): String = String.format(Locale.ROOT, "#%06X", toArgb() and 0xFFFFFF)

fun ThemeColors.isValid(): Boolean = listOf(background, surface, accent, text).all { parseHexColor(it) != null }

fun ThemeColors.isDark(): Boolean = (parseHexColor(background) ?: Color.Black).luminance() < 0.5f

/** Builds a full Material color scheme from the four theme colors. */
fun ThemeColors.toColorScheme(): ColorScheme {
    val bg = parseHexColor(background) ?: ButterscotchBackground
    val surface = parseHexColor(surface) ?: ButterscotchSurface
    val accent = parseHexColor(accent) ?: ButterscotchPrimary
    val text = parseHexColor(text) ?: ButterscotchOnSurface

    // Text on the accent color: whichever of near black / white reads better
    val onAccent = if (accent.luminance() > 0.45f) Color(0xFF121214) else Color.White
    val surfaceVariant = lerp(surface, text, 0.07f)
    val subtleText = lerp(text, bg, 0.35f)
    val outline = lerp(surface, text, 0.18f)
    val container = lerp(surface, accent, 0.22f)

    val base = if (isDark()) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = container,
        onPrimaryContainer = text,
        inversePrimary = container,
        secondary = lerp(accent, text, 0.35f),
        onSecondary = onAccent,
        secondaryContainer = container,
        onSecondaryContainer = text,
        tertiary = lerp(accent, subtleText, 0.5f),
        onTertiary = onAccent,
        tertiaryContainer = container,
        onTertiaryContainer = text,
        background = bg,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = subtleText,
        // Pin every container tone to our surfaces so Material's default (purple) tints never show up
        surfaceTint = surface,
        surfaceDim = bg,
        surfaceBright = surfaceVariant,
        surfaceContainerLowest = bg,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceVariant,
        surfaceContainerHighest = surfaceVariant,
        outline = outline,
        outlineVariant = surfaceVariant,
        inverseSurface = text,
        inverseOnSurface = bg,
    )
}
