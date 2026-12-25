package com.phonecleaner.ai.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonecleaner.ai.R

/** Colour means one of two things: this app, or a warning. Never decoration. */
@Immutable
data class Look(
    /** Behind everything. */
    val ground: Color,
    /** Fields and dialogs. */
    val field: Color,
    val text: Color,
    val muted: Color,
    /** Thin lines between rows. */
    val hairline: Color,
    /** The app's own colour, and what is written on it. */
    val line: Color,
    val onLine: Color,
    val warning: Color,
)

val LightLook = Look(
    ground = Color(0xFFE9EEF3), field = Color(0xFFFFFFFF), text = Color(0xFF13263A), muted = Color(0xFF4E6175),
    hairline = Color(0xFFC6D1DC), line = Color(0xFF3D55B5), onLine = Color.White, warning = Color(0xFFA14A00),
)
val DarkLook = Look(
    ground = Color(0xFF13263A), field = Color(0xFF1E3650), text = Color(0xFFF4F8FC), muted = Color(0xFFA9BDD1),
    hairline = Color(0xFF33506D), line = Color(0xFF9DB0FF), onLine = Color(0xFF0E1D2D), warning = Color(0xFFFFB454),
)

val LocalLook = staticCompositionLocalOf { LightLook }

// Barlow for everything one reads, the narrow cut for headings. Open Font License, see res/raw/barlow_license.txt.
private val Barlow = FontFamily(
    Font(R.font.barlow_regular), Font(R.font.barlow_medium, FontWeight.Medium), Font(R.font.barlow_semibold, FontWeight.SemiBold),
)
private val Narrow = FontFamily(Font(R.font.barlow_narrow_semibold, FontWeight.SemiBold))

// Without ligatures: the font would turn the two dashes in a command into one long dash.
private const val EXACT = "liga 0, calt 0, clig 0, dlig 0"
private fun narrow(size: Int, line: Int) = TextStyle(fontFamily = Narrow, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = line.sp, fontFeatureSettings = EXACT)
private fun barlow(size: Int, line: Int, weight: FontWeight) = TextStyle(fontFamily = Barlow, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, fontFeatureSettings = EXACT)

private val Heading = narrow(22, 26)
private val RowTitle = barlow(17, 22, FontWeight.SemiBold)
private val Body = barlow(16, 23, FontWeight.Normal)
private val Small = barlow(14, 19, FontWeight.Medium)

private val Type = Typography(
    displayLarge = narrow(32, 36), displayMedium = narrow(32, 36), displaySmall = narrow(32, 36),
    headlineLarge = narrow(32, 36), headlineMedium = narrow(32, 36), headlineSmall = Heading,
    titleLarge = Heading, titleMedium = RowTitle, titleSmall = RowTitle,
    bodyLarge = Body, bodyMedium = Body, bodySmall = Small,
    labelLarge = RowTitle, labelMedium = Small, labelSmall = Small,
)

private val Forms = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(14.dp), extraLarge = RoundedCornerShape(14.dp),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val c = if (dark) DarkLook else LightLook
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.line, onPrimary = c.onLine, primaryContainer = c.line, onPrimaryContainer = c.onLine,
        secondary = c.line, onSecondary = c.onLine, secondaryContainer = c.line, onSecondaryContainer = c.onLine,
        tertiary = c.line, onTertiary = c.onLine,
        background = c.ground, onBackground = c.text, surface = c.ground, onSurface = c.text, surfaceVariant = c.field, onSurfaceVariant = c.muted,
        surfaceContainerLowest = c.field, surfaceContainerLow = c.ground, surfaceContainer = c.ground, surfaceContainerHigh = c.field, surfaceContainerHighest = c.field,
        surfaceTint = c.line, outline = c.muted, outlineVariant = c.hairline, error = c.warning, onError = c.onLine,
    )
    CompositionLocalProvider(LocalLook provides c, LocalContentColor provides c.text) { MaterialTheme(colorScheme = scheme, typography = Type, shapes = Forms, content = content) }
}
