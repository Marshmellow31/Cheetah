package org.opensense.app.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

/** The colours agreed in the mockups. [ink] on [ground]; [ice] for what can be tapped, [amber] for what needs attention. */
@Immutable data class Tokens(val dark: Boolean, val ground: Color, val card: Color, val raised: Color, val line: Color, val ink: Color, val muted: Color, val faint: Color,
    val ice: Color, val amber: Color, val onAmber: Color, val red: Color, val alarm: Color)
private val Night = Tokens(true, Color(0xFF0F1214), Color(0xFF191D20), Color(0xFF23292D), Color(0xFF2E353A), Color(0xFFF1F3F4), Color(0xFFA5AEB4), Color(0xFF87929A),
    Color(0xFF9CCBEA), Color(0xFFF2B25C), Color(0xFF1A1408), Color(0xFFFF7A70), Color(0xFFC9372C))
private val Day = Tokens(false, Color(0xFFF1F3F4), Color(0xFFFFFFFF), Color(0xFFE2E7EA), Color(0xFFD2D9DD), Color(0xFF14181A), Color(0xFF566067), Color(0xFF5F6A71),
    Color(0xFF1F6590), Color(0xFF8F5600), Color(0xFFFFFFFF), Color(0xFFB3261E), Color(0xFFC9372C))
val LocalTokens = staticCompositionLocalOf { Night }
val C: Tokens @Composable @ReadOnlyComposable get() = LocalTokens.current

/** One place to change the typeface. The phone's own sans is used until the design's font is added to the app. */
val AppFont = FontFamily(Font(DeviceFontFamilyName("sans-serif-light"), FontWeight.Light), Font(DeviceFontFamilyName("sans-serif"), FontWeight.Normal),
    Font(DeviceFontFamilyName("sans-serif-medium"), FontWeight.Medium), Font(DeviceFontFamilyName("sans-serif-medium"), FontWeight.SemiBold))

@Composable fun XuvTheme(dark: Boolean, content: @Composable () -> Unit) {
    val t = if (dark) Night else Day
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(primary = t.ice, onPrimary = t.ground, background = t.ground, onBackground = t.ink, surface = t.card, onSurface = t.ink,
        surfaceVariant = t.raised, onSurfaceVariant = t.muted, surfaceContainer = t.card, surfaceContainerHigh = t.card, surfaceContainerHighest = t.raised, surfaceContainerLow = t.card,
        outline = t.line, outlineVariant = t.line, error = t.red, secondaryContainer = t.raised, onSecondaryContainer = t.ink)
    CompositionLocalProvider(LocalTokens provides t, LocalTextSelectionColors provides TextSelectionColors(t.ice, t.ice.copy(alpha = .35f))) {
        MaterialTheme(scheme, typography = Typography().let { it.copy(bodyLarge = it.bodyLarge.copy(fontFamily = AppFont), bodyMedium = it.bodyMedium.copy(fontFamily = AppFont),
            labelLarge = it.labelLarge.copy(fontFamily = AppFont), titleLarge = it.titleLarge.copy(fontFamily = AppFont), headlineSmall = it.headlineSmall.copy(fontFamily = AppFont)) }, content = content)
    }
}

/** Follows the phone's text size, but numbers that are already huge grow only a little, so they still fit. */
@Composable fun textSize(size: Int): TextUnit {
    val scale = LocalDensity.current.fontScale
    val most = when { size >= 90 -> 1f; size >= 40 -> 1.15f; size >= 24 -> 1.4f; else -> 2f }
    return (size * minOf(scale, most) / scale).sp
}
@Composable fun textStyle(size: Int = 16, weight: FontWeight = FontWeight.Normal, color: Color = C.ink, spacing: Float = 0f, line: Float = 1.3f, align: TextAlign = TextAlign.Start) = TextStyle(
    color = color, fontSize = textSize(size), fontWeight = weight, fontFamily = AppFont, letterSpacing = spacing.em, lineHeight = textSize(size) * line, textAlign = align,
    fontFeatureSettings = "tnum", lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, if (line < 1.05f) LineHeightStyle.Trim.None else LineHeightStyle.Trim.None))
@Composable fun Txt(text: String, modifier: Modifier = Modifier, size: Int = 16, weight: FontWeight = FontWeight.Normal, color: Color = C.ink, spacing: Float = 0f, line: Float = 1.3f,
    align: TextAlign = TextAlign.Start, max: Int = Int.MAX_VALUE) = Txt(AnnotatedString(text), modifier, size, weight, color, spacing, line, align, max)
@Composable fun Txt(text: AnnotatedString, modifier: Modifier = Modifier, size: Int = 16, weight: FontWeight = FontWeight.Normal, color: Color = C.ink, spacing: Float = 0f, line: Float = 1.3f,
    align: TextAlign = TextAlign.Start, max: Int = Int.MAX_VALUE) = BasicText(text, modifier, textStyle(size, weight, color, spacing, line, align), overflow = TextOverflow.Ellipsis, maxLines = max)
/** The large, light numbers and headlines of this app. */
@Composable fun Big(text: String, size: Int, modifier: Modifier = Modifier, color: Color = C.ink, line: Float = 1f, align: TextAlign = TextAlign.Start, max: Int = Int.MAX_VALUE) =
    Txt(text, modifier, size, FontWeight.Light, color, if (size >= 100) -.06f else if (size >= 60) -.045f else -.03f, line, align, max)
val Medium = FontWeight.Medium
val Bold = FontWeight.SemiBold
