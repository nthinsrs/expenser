package app.expenser.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.expenser.domain.Tone

/** Brand palette: used where the phone has no dynamic colour. */
private val BrandLight = lightColorScheme(
    primary = Color(0xFF3550DC),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE1FF),
    onPrimaryContainer = Color(0xFF001257),
    secondary = Color(0xFF5A5D72),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDFE1F9),
    onSecondaryContainer = Color(0xFF171B2C),
    tertiary = Color(0xFF2E9E6B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFB4F1CF),
    onTertiaryContainer = Color(0xFF002113),
    background = Color(0xFFF7F7FC),
    onBackground = Color(0xFF1A1B21),
    surface = Color(0xFFF7F7FC),
    onSurface = Color(0xFF1A1B21),
    surfaceVariant = Color(0xFFE2E1EC),
    onSurfaceVariant = Color(0xFF45464F),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF1F1F8),
    surfaceContainer = Color(0xFFEBEBF3),
    surfaceContainerHigh = Color(0xFFE5E5EE),
    surfaceContainerHighest = Color(0xFFDFDFE8),
    outline = Color(0xFF767680),
    outlineVariant = Color(0xFFC6C5D0),
    error = Color(0xFFBA1A1A),
)

private val BrandDark = darkColorScheme(
    primary = Color(0xFFB9C3FF),
    onPrimary = Color(0xFF00228A),
    primaryContainer = Color(0xFF1A36C2),
    onPrimaryContainer = Color(0xFFDDE1FF),
    secondary = Color(0xFFC3C5DD),
    onSecondary = Color(0xFF2C2F42),
    secondaryContainer = Color(0xFF434659),
    onSecondaryContainer = Color(0xFFDFE1F9),
    tertiary = Color(0xFF7DD9A9),
    onTertiary = Color(0xFF003822),
    tertiaryContainer = Color(0xFF005234),
    onTertiaryContainer = Color(0xFFB4F1CF),
    background = Color(0xFF121318),
    onBackground = Color(0xFFE3E1E9),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFE3E1E9),
    surfaceVariant = Color(0xFF45464F),
    onSurfaceVariant = Color(0xFFC6C5D0),
    surfaceContainerLowest = Color(0xFF0D0E13),
    surfaceContainerLow = Color(0xFF1A1B21),
    surfaceContainer = Color(0xFF1E1F25),
    surfaceContainerHigh = Color(0xFF292A2F),
    surfaceContainerHighest = Color(0xFF34343A),
    outline = Color(0xFF90909A),
    outlineVariant = Color(0xFF45464F),
    error = Color(0xFFFFB4AB),
)

/** Semantic colours for budgets and the "Left" figure. */
@Immutable
data class StatusColors(val warning: Color, val danger: Color, val positive: Color)

// The light ones are dark enough to read as small text on a card.
private val LightStatus = StatusColors(warning = Color(0xFF9A5B00), danger = Color(0xFFC4281C), positive = Color(0xFF187A4C))
private val DarkStatus = StatusColors(warning = Color(0xFFFFB547), danger = Color(0xFFFF7A6E), positive = Color(0xFF6FD6A0))

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

@Composable
fun Tone.color(normal: Color): Color = when (this) {
    Tone.NORMAL -> normal
    Tone.WARNING -> LocalStatusColors.current.warning
    Tone.DANGER -> LocalStatusColors.current.danger
}

/** Tabular figures so amounts line up and do not jitter while animating. */
val Tabular = TextStyle(fontFeatureSettings = "tnum")

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
private fun appTypography(): Typography {
    val base = Typography()
    return base.copy(
        displayLarge = base.displayLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp).merge(Tabular),
        displayMedium = base.displayMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp).merge(Tabular),
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold).merge(Tabular),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Dynamic colour where the platform offers it (Android 12+), otherwise the brand palette. */
@Composable
expect fun platformColorScheme(dark: Boolean): ColorScheme?

@Composable
fun ExpenserTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = platformColorScheme(dark) ?: if (dark) BrandDark else BrandLight
    androidx.compose.runtime.CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = scheme, typography = appTypography(), shapes = AppShapes, content = content)
    }
}
