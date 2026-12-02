package com.canonlibrary.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.canonlibrary.app.R
import com.canonlibrary.app.data.HighlightColor
import com.canonlibrary.app.data.ReadingFont
import com.canonlibrary.app.data.ThemeMode

/*
 * A quiet reading-room palette: warm off-white parchment, charcoal ink,
 * muted brown accents and subdued olive. No bright colours, no gradients.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF6E5238),          // muted brown
    onPrimary = Color(0xFFFFFBF5),
    primaryContainer = Color(0xFFE9DCC7),
    onPrimaryContainer = Color(0xFF2E2216),
    secondary = Color(0xFF66693F),        // subdued olive
    onSecondary = Color(0xFFFFFBF5),
    secondaryContainer = Color(0xFFE3E2C8),
    onSecondaryContainer = Color(0xFF26281A),
    tertiary = Color(0xFF8A6D4A),
    background = Color(0xFFF4EDE1),       // parchment
    onBackground = Color(0xFF2B2622),     // charcoal ink
    surface = Color(0xFFF4EDE1),
    onSurface = Color(0xFF2B2622),
    surfaceVariant = Color(0xFFEAE0CF),
    onSurfaceVariant = Color(0xFF6A5D4F),
    surfaceContainerLowest = Color(0xFFFBF7F0),
    surfaceContainerLow = Color(0xFFF8F2E8),
    surfaceContainer = Color(0xFFF1E8DA),
    surfaceContainerHigh = Color(0xFFEDE3D3),
    surfaceContainerHighest = Color(0xFFE8DDCB),
    outline = Color(0xFFB9A88F),
    outlineVariant = Color(0xFFDDD0BC),
    error = Color(0xFF8C3B2E),
    onError = Color(0xFFFFFBF5),
    errorContainer = Color(0xFFF2DAD2),
    onErrorContainer = Color(0xFF3B1009),
    inverseSurface = Color(0xFF34302B),
    inverseOnSurface = Color(0xFFF4EDE1),
    scrim = Color(0xFF000000),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFCDAE88),
    onPrimary = Color(0xFF2E2216),
    primaryContainer = Color(0xFF4A3826),
    onPrimaryContainer = Color(0xFFF1E3CD),
    secondary = Color(0xFFB9BB8E),
    onSecondary = Color(0xFF26281A),
    secondaryContainer = Color(0xFF41432C),
    onSecondaryContainer = Color(0xFFE4E3C6),
    tertiary = Color(0xFFD4B994),
    background = Color(0xFF1B1916),
    onBackground = Color(0xFFE8E0D2),
    surface = Color(0xFF1B1916),
    onSurface = Color(0xFFE8E0D2),
    surfaceVariant = Color(0xFF35302A),
    onSurfaceVariant = Color(0xFFBFB2A0),
    surfaceContainerLowest = Color(0xFF151311),
    surfaceContainerLow = Color(0xFF201D1A),
    surfaceContainer = Color(0xFF25221E),
    surfaceContainerHigh = Color(0xFF2B2824),
    surfaceContainerHighest = Color(0xFF34302B),
    outline = Color(0xFF7D7062),
    outlineVariant = Color(0xFF4A433B),
    error = Color(0xFFE2A193),
    onError = Color(0xFF3B1009),
    errorContainer = Color(0xFF5C2A20),
    onErrorContainer = Color(0xFFF7DCD4),
    inverseSurface = Color(0xFFE8E0D2),
    inverseOnSurface = Color(0xFF2B2622),
    scrim = Color(0xFF000000),
)

val Garamond = FontFamily(
    Font(R.font.eb_garamond_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.eb_garamond_italic, FontWeight.Normal, FontStyle.Italic),
)

/** Hebrew and Aramaic in the Study texts (Noto Serif Hebrew, SIL Open Font License 1.1). */
val HebrewSerif = FontFamily(Font(R.font.noto_serif_hebrew_regular, FontWeight.Normal, FontStyle.Normal))

fun readingFontFamily(font: ReadingFont): FontFamily = when (font) {
    ReadingFont.SERIF -> FontFamily.Serif
    ReadingFont.GARAMOND -> Garamond
    ReadingFont.SANS -> FontFamily.SansSerif
}

@Immutable
data class CanonExtraColors(
    val highlight: Map<HighlightColor, Color>,
    val highlightSwatch: Map<HighlightColor, Color>,
    val verseNumber: Color,
    val muted: Color,
    val selected: Color,
)

private val LightExtras = CanonExtraColors(
    highlight = mapOf(
        HighlightColor.OLIVE to Color(0xFFDFE0BE),
        HighlightColor.AMBER to Color(0xFFF1DDB0),
        HighlightColor.BROWN to Color(0xFFE6D2BD),
        HighlightColor.BLUE to Color(0xFFD3DDE2),
    ),
    highlightSwatch = mapOf(
        HighlightColor.OLIVE to Color(0xFF9EA06A),
        HighlightColor.AMBER to Color(0xFFD9AE5E),
        HighlightColor.BROWN to Color(0xFFA9845E),
        HighlightColor.BLUE to Color(0xFF7F98A6),
    ),
    verseNumber = Color(0xFF8A6A4A),
    muted = Color(0xFF7D6F60),
    selected = Color(0xFFE7DCC9),
)

private val DarkExtras = CanonExtraColors(
    highlight = mapOf(
        HighlightColor.OLIVE to Color(0xFF3E4029),
        HighlightColor.AMBER to Color(0xFF4F4024),
        HighlightColor.BROWN to Color(0xFF473829),
        HighlightColor.BLUE to Color(0xFF2E3A41),
    ),
    highlightSwatch = mapOf(
        HighlightColor.OLIVE to Color(0xFF8E9061),
        HighlightColor.AMBER to Color(0xFFC09A55),
        HighlightColor.BROWN to Color(0xFF9C7B59),
        HighlightColor.BLUE to Color(0xFF768E9B),
    ),
    verseNumber = Color(0xFFC0A07C),
    muted = Color(0xFFA6998A),
    selected = Color(0xFF2F2B26),
)

val LocalCanonColors = staticCompositionLocalOf { LightExtras }

private val UiSerif = FontFamily.Serif

private val CanonTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontFamily = UiSerif),
        headlineLarge = t.headlineLarge.copy(fontFamily = UiSerif),
        headlineMedium = t.headlineMedium.copy(fontFamily = UiSerif),
        headlineSmall = t.headlineSmall.copy(fontFamily = UiSerif),
        titleLarge = t.titleLarge.copy(fontFamily = UiSerif, fontWeight = FontWeight.Normal),
        titleMedium = t.titleMedium.copy(fontFamily = UiSerif),
        bodyLarge = t.bodyLarge.copy(fontFamily = UiSerif),
        bodyMedium = t.bodyMedium.copy(fontFamily = UiSerif),
    )
}

val SmallCapsLabel = TextStyle(fontSize = 11.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Medium)

@Composable
fun CanonTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val scheme: ColorScheme = if (dark) DarkColors else LightColors
    androidx.compose.runtime.CompositionLocalProvider(LocalCanonColors provides if (dark) DarkExtras else LightExtras) {
        MaterialTheme(colorScheme = scheme, typography = CanonTypography, content = content)
    }
}

fun isDarkTheme(themeMode: ThemeMode, systemDark: Boolean) = when (themeMode) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}
