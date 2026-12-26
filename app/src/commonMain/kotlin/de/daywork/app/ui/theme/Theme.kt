package de.daywork.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.daywork.app.generated.resources.Res
import de.daywork.app.generated.resources.inter_medium
import de.daywork.app.generated.resources.inter_regular
import de.daywork.app.generated.resources.inter_semibold
import de.daywork.app.generated.resources.serif_display
import de.daywork.app.settings.Appearance
import org.jetbrains.compose.resources.Font

val LocalDayWorkColors: ProvidableCompositionLocal<DayWorkColors> = staticCompositionLocalOf { DarkColors }
val LocalReduceMotion: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }
val LocalAppearance: ProvidableCompositionLocal<Appearance> = staticCompositionLocalOf { Appearance.WEICH }

/** Shortcut inside composables: the device's card style. */
val appearance: Appearance @Composable get() = LocalAppearance.current

/** Shortcut inside composables: `colors.ink2`. */
val colors: DayWorkColors @Composable get() = LocalDayWorkColors.current

@Composable
fun interFamily(): FontFamily = FontFamily(
    Font(Res.font.inter_regular, FontWeight.Normal),
    Font(Res.font.inter_medium, FontWeight.Medium),
    Font(Res.font.inter_semibold, FontWeight.SemiBold),
)

@Composable
fun serifFamily(): FontFamily = FontFamily(Font(Res.font.serif_display, FontWeight.Medium))

/** The big work-time number: serif in RUHIG, the sans headline in WEICH. */
@Composable
fun bigNumberStyle(a: Appearance): TextStyle {
    val base = MaterialTheme.typography.headlineLarge
    return if (a == Appearance.RUHIG) base.copy(fontFamily = serifFamily(), fontWeight = FontWeight.Medium, letterSpacing = 0.sp) else base
}

@Composable
fun DayWorkTheme(dark: Boolean, appearance: Appearance = Appearance.WEICH, reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accent, onPrimary = c.onAccent,
        secondary = c.ink2, onSecondary = c.bg,
        background = c.bg, onBackground = c.ink1,
        surface = c.surface, onSurface = c.ink1, onSurfaceVariant = c.ink2,
        surfaceVariant = c.elevated, surfaceContainer = c.surface, surfaceContainerHigh = c.overlay,
        surfaceContainerHighest = c.overlay, surfaceContainerLow = c.surface, surfaceContainerLowest = c.bg,
        outline = c.lineStrong, outlineVariant = c.line,
        error = c.negative, onError = c.bg, scrim = c.scrim,
        secondaryContainer = c.elevated, onSecondaryContainer = c.ink1,
    )
    val inter = interFamily()
    fun style(size: Int, line: Double, weight: FontWeight = FontWeight.Normal, spacing: Double = 0.0) =
        TextStyle(fontFamily = inter, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp)
    val typography = Typography(
        headlineLarge = style(31, 38.0, FontWeight.Medium, -0.4),
        headlineMedium = style(22, 28.0, FontWeight.Medium, -0.3),
        headlineSmall = style(19, 25.0, FontWeight.Medium, -0.3),
        titleLarge = style(19, 25.0, FontWeight.Medium),
        titleMedium = style(15, 22.5, FontWeight.Medium),
        titleSmall = style(13, 18.0, FontWeight.Medium),
        bodyLarge = style(15, 22.5),
        bodyMedium = style(13, 19.5),
        bodySmall = style(12, 17.0),
        labelLarge = style(13, 18.0, FontWeight.Medium),
        labelMedium = style(12, 16.0, FontWeight.Medium),
        labelSmall = style(11, 14.0, FontWeight.Medium, 0.6),
    )
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(8.dp),
        large = RoundedCornerShape(10.dp), extraLarge = RoundedCornerShape(14.dp),
    )
    CompositionLocalProvider(LocalDayWorkColors provides c, LocalReduceMotion provides reduceMotion, LocalAppearance provides appearance) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes) {
            // Text without explicit color uses ink1 (not Material's default black outside a Surface).
            CompositionLocalProvider(LocalContentColor provides c.ink1, LocalTextStyle provides typography.bodyLarge, content = content)
        }
    }
}
