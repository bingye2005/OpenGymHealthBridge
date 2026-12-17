package com.fitbridge.opengymhealth.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val TealPrimary = Color(0xFF14B8A6)
val TealBright = Color(0xFF2DD4BF)
val CoralHr = Color(0xFFFF6B6B)
val IndigoSleep = Color(0xFF818CF8)
val AmberWarn = Color(0xFFF59E0B)
val SlateBgDark = Color(0xFF0B1318)
val SlateSurfaceDark = Color(0xFF121E25)
val SlateCardDark = Color(0xFF182831)
val SlateTextDark = Color(0xFFE6F0F2)
val SlateMutedDark = Color(0xFF94AAB3)

private val DarkColors = darkColorScheme(
    primary = TealBright,
    onPrimary = Color(0xFF042622),
    primaryContainer = Color(0xFF0F3D39),
    onPrimaryContainer = Color(0xFFB7F6ED),
    secondary = IndigoSleep,
    onSecondary = Color(0xFF121636),
    tertiary = CoralHr,
    background = SlateBgDark,
    onBackground = SlateTextDark,
    surface = SlateSurfaceDark,
    onSurface = SlateTextDark,
    surfaceVariant = SlateCardDark,
    onSurfaceVariant = SlateMutedDark,
    outline = Color(0xFF2B414D)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0D9488),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2E),
    secondary = Color(0xFF4F46E5),
    onSecondary = Color.White,
    tertiary = Color(0xFFE11D48),
    background = Color(0xFFF4F8F9),
    onBackground = Color(0xFF0F1D24),
    surface = Color.White,
    onSurface = Color(0xFF0F1D24),
    surfaceVariant = Color(0xFFE8F0F2),
    onSurfaceVariant = Color(0xFF4E6570),
    outline = Color(0xFFC5D5DB)
)

@Composable
fun OpenGymHealthTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
