package com.montagai.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * iOS design tokens (Dark appearance) taken from the Apple HIG values in the apple-design skill:
 *  - system colours (systemBlue/indigo/green/red/orange/pink/teal, systemGray scale)
 *  - semantic labels & fills (label, secondaryLabel, separator, fill, fill-2)
 *  - Liquid Glass values (glass fill, hairline border, top highlight)
 * Contrast checked: white on AccentFill 5.28:1, Accent on Bg2 4.84:1, Label2 on Bg2 5.94:1.
 */
object Ios {
    /* Content layer — backgrounds & grouped surfaces (never glass) */
    val Bg = Color(0xFF000000)            // systemBackground
    val Bg2 = Color(0xFF1C1C1E)           // secondarySystemBackground / grouped cell
    val Bg3 = Color(0xFF2C2C2E)           // tertiarySystemBackground
    val Bg4 = Color(0xFF3A3A3C)           // systemGray4

    /* Labels */
    val Label = Color(0xFFFFFFFF)
    val Label2 = Color(0x99EBEBF5)        // secondaryLabel (60% of #EBEBF5) — 5.94:1 on Bg2
    val Label3 = Color(0x4DEBEBF5)        // tertiaryLabel — decoration only
    val Label4 = Color(0x29EBEBF5)        // quaternaryLabel — grabber

    /* Separators & fills */
    val Separator = Color(0x99545458)
    val Hairline = Color(0x14FFFFFF)
    val Fill = Color(0x5C787880)          // fill (36%)
    val Fill2 = Color(0x3D787880)         // fill-2 (24%)
    val SwitchOff = Color(0xFF39393D)
    val SegmentSelected = Color(0xFF636366)

    /* System colours (dark) */
    val Accent = Color(0xFF6D7CFF)        // iOS indigo — tint, icons, links (4.84:1 on Bg2)
    val AccentFill = Color(0xFF5A5AE0)    // filled prominent button, white text 5.28:1
    val AccentText = Color(0xFFA6AEFF)    // accent text on tinted fills
    val Blue = Color(0xFF0A84FF)
    val Green = Color(0xFF30D158)
    val Red = Color(0xFFFF4245)
    val RedFill = Color(0xFFD83B31)       // destructive button, white text 4.58:1
    val Orange = Color(0xFFFF9230)
    val Yellow = Color(0xFFFFD600)
    val Pink = Color(0xFFFF375F)
    val Teal = Color(0xFF00D2E0)
    val Purple = Color(0xFFDB34F2)

    /* Liquid Glass (functional layer only: bars, floating buttons, sheets) */
    val GlassFill = Color(0xB81C1C1E)     // 72% — regular variant
    val GlassFillStrong = Color(0xE01C1C1E) // 88% — text-heavy sheets
    val GlassBorder = Color(0x24FFFFFF)
    val GlassHighlight = Color(0x47FFFFFF)
}

private val IosColorScheme = darkColorScheme(
    primary = Ios.Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2B2E5A),
    onPrimaryContainer = Ios.AccentText,
    secondary = Ios.Teal,
    onSecondary = Color.Black,
    tertiary = Ios.Pink,
    background = Ios.Bg,
    onBackground = Ios.Label,
    surface = Ios.Bg2,
    onSurface = Ios.Label,
    surfaceVariant = Ios.Bg3,
    onSurfaceVariant = Ios.Label2,
    surfaceContainer = Ios.Bg2,
    surfaceContainerHigh = Ios.Bg3,
    outline = Ios.Separator,
    outlineVariant = Ios.Hairline,
    error = Ios.Red,
    onError = Color.White,
    scrim = Color.Black,
)

/** iOS type scale (pt → sp): Large Title 34, Title 22/20, Headline 17, Body 17, Subhead 15, Footnote 13, Caption 11. */
private fun iosStyle(size: Int, weight: FontWeight, lineHeight: Int) = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
)

val IosTypography = Typography(
    displayLarge = iosStyle(34, FontWeight.Bold, 41),
    displayMedium = iosStyle(28, FontWeight.Bold, 34),
    displaySmall = iosStyle(22, FontWeight.Bold, 28),
    headlineLarge = iosStyle(34, FontWeight.Bold, 41),
    headlineMedium = iosStyle(28, FontWeight.Bold, 34),
    headlineSmall = iosStyle(22, FontWeight.Bold, 28),
    titleLarge = iosStyle(22, FontWeight.SemiBold, 28),
    titleMedium = iosStyle(17, FontWeight.SemiBold, 23),
    titleSmall = iosStyle(15, FontWeight.SemiBold, 20),
    bodyLarge = iosStyle(17, FontWeight.Normal, 24),
    bodyMedium = iosStyle(15, FontWeight.Normal, 21),
    bodySmall = iosStyle(13, FontWeight.Normal, 18),
    labelLarge = iosStyle(17, FontWeight.SemiBold, 22),
    labelMedium = iosStyle(13, FontWeight.Medium, 18),
    labelSmall = iosStyle(11, FontWeight.Medium, 13),
)

val IosShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MontageTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = IosColorScheme,
        typography = IosTypography,
        shapes = IosShapes,
        content = content,
    )
}
