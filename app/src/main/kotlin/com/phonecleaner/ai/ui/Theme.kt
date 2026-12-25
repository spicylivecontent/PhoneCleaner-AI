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

/** Colour means something: this app, all is well, look out, or danger. Never decoration, and always together with a word or an icon. */
@Immutable
data class Look(
    /** Behind everything. */
    val ground: Color,
    /** Rows, fields and dialogs. */
    val field: Color,
    /** Buttons that are not the main one, and tracks. */
    val high: Color,
    val text: Color,
    val muted: Color,
    val hairline: Color,
    /** The app's own colour, and what is written on it. */
    val line: Color,
    val onLine: Color,
    /** The sign and the main button go from the first to the second. White is written on both. */
    val signTop: Color,
    val signBottom: Color,
    val good: Color,
    val warning: Color,
    val danger: Color,
    val dark: Boolean,
    /** True for what stands on a [Sign], where everything is drawn in white. */
    val onSign: Boolean = false,
)

val LightLook = Look(
    ground = Color(0xFFF1F4F8), field = Color.White, high = Color(0xFFE4EAF3), text = Color(0xFF0E1C2B), muted = Color(0xFF506377), hairline = Color(0xFFD0DAE4),
    line = Color(0xFF3D55B5), onLine = Color.White, signTop = Color(0xFF5263C8), signBottom = Color(0xFF252F98),
    good = Color(0xFF1B7A43), warning = Color(0xFFA14A00), danger = Color(0xFFB3261E), dark = false,
)
val DarkLook = Look(
    ground = Color(0xFF0B1520), field = Color(0xFF162534), high = Color(0xFF213448), text = Color(0xFFF2F6FA), muted = Color(0xFFA6B8CA), hairline = Color(0xFF2B4056),
    line = Color(0xFF9DB0FF), onLine = Color(0xFF0B1520), signTop = Color(0xFF5263C8), signBottom = Color(0xFF252F98),
    good = Color(0xFF6FD69A), warning = Color(0xFFFFB454), danger = Color(0xFFFF9A90), dark = true,
)

/** The same look for what stands on a [Sign]. */
fun Look.sign() = copy(
    field = Color.White.copy(alpha = .16f), high = Color.White.copy(alpha = .18f), text = Color.White, muted = Color.White.copy(alpha = .86f), hairline = Color.White.copy(alpha = .3f),
    line = Color.White, onLine = signBottom, good = Color.White, warning = Color.White, danger = Color.White, onSign = true,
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

private val Heading = narrow(21, 26)
private val RowTitle = barlow(17, 22, FontWeight.SemiBold)
private val Body = barlow(16, 23, FontWeight.Normal)
private val Small = barlow(14, 19, FontWeight.Medium)

private val Type = Typography(
    displayLarge = narrow(46, 50), displayMedium = narrow(38, 42), displaySmall = narrow(32, 36),
    headlineLarge = narrow(27, 32), headlineMedium = narrow(27, 32), headlineSmall = Heading,
    titleLarge = Heading, titleMedium = RowTitle, titleSmall = RowTitle,
    bodyLarge = Body, bodyMedium = Body, bodySmall = Small,
    labelLarge = RowTitle, labelMedium = Small, labelSmall = Small,
)

private val Forms = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(24.dp),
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
        surfaceContainerLowest = c.field, surfaceContainerLow = c.ground, surfaceContainer = c.ground, surfaceContainerHigh = c.field, surfaceContainerHighest = c.high,
        surfaceTint = c.line, outline = c.muted, outlineVariant = c.hairline, error = c.warning, onError = c.onLine,
    )
    CompositionLocalProvider(LocalLook provides c, LocalContentColor provides c.text) { MaterialTheme(colorScheme = scheme, typography = Type, shapes = Forms, content = content) }
}
