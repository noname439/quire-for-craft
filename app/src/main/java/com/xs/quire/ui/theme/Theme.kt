package com.xs.quire.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Colours modelled on Craft's iOS app: white pages, grey grouped lists, a blue accent. */
@Immutable
data class QColors(
    val dark: Boolean,
    val page: Color,
    val grouped: Color,
    val card: Color,
    val text: Color,
    val secondary: Color,
    val tertiary: Color,
    val separator: Color,
    val accent: Color,
    val accentSoft: Color,
    val callout: Color,
    val code: Color,
    val warning: Color,
    val highlight: Color,
)

private val Light = QColors(
    dark = false,
    page = Color(0xFFFFFFFF),
    grouped = Color(0xFFF4F5F9),
    card = Color(0xFFFFFFFF),
    text = Color(0xFF1B1C22),
    secondary = Color(0xFF8E9099),
    tertiary = Color(0xFFC3C5CC),
    separator = Color(0xFFE9EAEF),
    // Craft's brand blue: a slightly violet "velvet" blue.
    accent = Color(0xFF3555FF),
    accentSoft = Color(0xFFEEF1FF),
    callout = Color(0xFFF3F4F8),
    code = Color(0xFFF4F5F8),
    warning = Color(0xFFE5872B),
    highlight = Color(0xFFFFF0A8),
)

private val Dark = QColors(
    dark = true,
    page = Color(0xFF17181C),
    grouped = Color(0xFF0E0F12),
    card = Color(0xFF1E1F24),
    text = Color(0xFFEFF0F4),
    secondary = Color(0xFF9A9CA6),
    tertiary = Color(0xFF555761),
    separator = Color(0xFF2C2D33),
    accent = Color(0xFF7088FF),
    accentSoft = Color(0xFF222A4D),
    callout = Color(0xFF24252B),
    code = Color(0xFF22232A),
    warning = Color(0xFFF0A050),
    highlight = Color(0xFF6B5A12),
)

val LocalQ = staticCompositionLocalOf { Light }

/** Lavender-blue fill for a chosen option (Craft's selected style button). */
val QColors.chosen: Color get() = if (dark) Color(0xFF2E3866) else Color(0xFFD9E0FF)
/** Light grey-blue toolbar background. */
val QColors.bar: Color get() = if (dark) page else Color(0xFFFBFCFF)
val LocalSerif = staticCompositionLocalOf { false }
/** Document text size multiplier from Settings (Small 0.9 / Default 1 / Large 1.12). */
val LocalTextScale = staticCompositionLocalOf { 1f }

/** Document font size that follows the Text size setting. */
@Composable
fun dsp(v: Float): androidx.compose.ui.unit.TextUnit = (v * LocalTextScale.current).sp

object Q {
    val c: QColors @Composable get() = LocalQ.current
    val body: FontFamily @Composable get() = if (LocalSerif.current) FontFamily.Serif else FontFamily.Default
}

@Composable
fun QuireTheme(serif: Boolean = false, textScale: Float = 1f, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val q = if (dark) Dark else Light
    val scheme = if (dark) darkColorScheme(
        primary = q.accent, background = q.page, surface = q.page, onBackground = q.text, onSurface = q.text,
        surfaceVariant = q.grouped, onSurfaceVariant = q.secondary, outline = q.separator,
    ) else lightColorScheme(
        primary = q.accent, background = q.page, surface = q.page, onBackground = q.text, onSurface = q.text,
        surfaceVariant = q.grouped, onSurfaceVariant = q.secondary, outline = q.separator,
    )
    val type = Typography(
        bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
        titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    )
    CompositionLocalProvider(LocalQ provides q, LocalSerif provides serif, LocalTextScale provides textScale) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}

/** Parses Craft's "#rrggbb" colours. */
fun craftColor(hex: String?): Color? {
    if (hex == null || !hex.startsWith("#") || (hex.length != 7 && hex.length != 9)) return null
    return runCatching {
        val v = hex.substring(1).toLong(16)
        if (hex.length == 7) Color(0xFF000000 or v) else Color(v)
    }.getOrNull()
}

fun highlightColor(name: String?, dark: Boolean): Color {
    val base = when (name) {
        "green" -> Color(0xFFB8F0B0); "mint" -> Color(0xFFB2F2DD); "cyan" -> Color(0xFFB3ECF7)
        "blue" -> Color(0xFFC4DAFF); "purple" -> Color(0xFFDCCBFF); "pink" -> Color(0xFFFFCCE6)
        "red" -> Color(0xFFFFC6C2); "gray" -> Color(0xFFE0E0E4)
        else -> craftColor(name) ?: Color(0xFFFFF0A0)
    }
    return if (dark) base.copy(alpha = 0.35f) else base
}
