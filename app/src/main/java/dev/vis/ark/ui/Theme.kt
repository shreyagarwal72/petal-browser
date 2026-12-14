package dev.vis.ark.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vis.ark.data.Prefs

private val ArkLight = lightColorScheme(
    primary = Color(0xFF8E3F63), onPrimary = Color.White, primaryContainer = Color(0xFFFFD8E6), onPrimaryContainer = Color(0xFF3A0020),
    secondary = Color(0xFF735760), onSecondary = Color.White, secondaryContainer = Color(0xFFFFD9E2), onSecondaryContainer = Color(0xFF2A151D),
    tertiary = Color(0xFF7C5635), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFDCC2), onTertiaryContainer = Color(0xFF2E1500),
    background = Color(0xFFFFF8F8), onBackground = Color(0xFF22191C), surface = Color(0xFFFFF8F8), onSurface = Color(0xFF22191C),
    surfaceVariant = Color(0xFFF2DDE2), onSurfaceVariant = Color(0xFF514347), outline = Color(0xFF837377), outlineVariant = Color(0xFFD5C2C6),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFF0F3), surfaceContainer = Color(0xFFFAEAED),
    surfaceContainerHigh = Color(0xFFF4E4E7), surfaceContainerHighest = Color(0xFFEEDEE2),
)

private val ArkDark = darkColorScheme(
    primary = Color(0xFFFFB0CD), onPrimary = Color(0xFF561D3A), primaryContainer = Color(0xFF722751), onPrimaryContainer = Color(0xFFFFD8E6),
    secondary = Color(0xFFE2BDC7), onSecondary = Color(0xFF422931), secondaryContainer = Color(0xFF5A3F48), onSecondaryContainer = Color(0xFFFFD9E2),
    tertiary = Color(0xFFEFBD94), onTertiary = Color(0xFF48290B), tertiaryContainer = Color(0xFF623F20), onTertiaryContainer = Color(0xFFFFDCC2),
    background = Color(0xFF191114), onBackground = Color(0xFFEFDFE2), surface = Color(0xFF191114), onSurface = Color(0xFFEFDFE2),
    surfaceVariant = Color(0xFF514347), onSurfaceVariant = Color(0xFFD5C2C6), outline = Color(0xFF9E8C91), outlineVariant = Color(0xFF514347),
    surfaceContainerLowest = Color(0xFF130C0E), surfaceContainerLow = Color(0xFF22191C), surfaceContainer = Color(0xFF261D20),
    surfaceContainerHigh = Color(0xFF31282A), surfaceContainerHighest = Color(0xFF3C3235),
)

/** True-black variant for OLED screens. Keeps accents, flattens every surface to black/near-black. */
private fun ColorScheme.oled() = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF070707), surfaceContainer = Color(0xFF0E0E0E),
    surfaceContainerHigh = Color(0xFF161616), surfaceContainerHighest = Color(0xFF1F1F1F), surfaceBright = Color(0xFF262626),
    surfaceVariant = Color(0xFF1A1A1A),
)

@Composable
fun isAppDark(): Boolean = when {
    Prefs.themeMode == 1 -> false
    Prefs.themeMode == 2 -> true
    else -> isSystemInDarkTheme()
}

private val base = Typography()
private val ArkType = Typography(
    displayLarge = base.displayLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.5).sp),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp),
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge, bodyMedium = base.bodyMedium, bodySmall = base.bodySmall,
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = base.labelSmall,
)

/** Range of both interface sliders in Settings › Appearance. */
const val UI_SCALE_MIN = 0.75f
const val UI_SCALE_MAX = 1.25f

/** Apply Android's font scaling curve first, then compensate for Ark's layout density. */
internal class InterfaceDensity(private val system: Density, layout: Float, text: Float) : Density {
    private val scale = layout.coerceIn(UI_SCALE_MIN, UI_SCALE_MAX)
    private val ratio = text.coerceIn(UI_SCALE_MIN, UI_SCALE_MAX) / scale
    override val density = system.density * scale
    override val fontScale = system.fontScale * ratio
    override fun TextUnit.toDp(): Dp = with(system) { this@toDp.toDp() } * ratio
    override fun Dp.toSp(): TextUnit = with(system) { (this@toSp / ratio).toSp() }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArkTheme(content: @Composable () -> Unit) {
    val dark = isAppDark()
    val ctx = LocalContext.current
    var scheme = when {
        Prefs.accent != 0 -> seedScheme(Color(Prefs.accent), dark)
        Prefs.dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> ArkDark
        else -> ArkLight
    }
    if (dark && Prefs.oled) scheme = scheme.oled()
    val r = Prefs.roundness
    MaterialExpressiveTheme(
        colorScheme = scheme,
        shapes = androidx.compose.material3.Shapes(
            extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(4.dp * r),
            small = androidx.compose.foundation.shape.RoundedCornerShape(8.dp * r),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp * r),
            large = androidx.compose.foundation.shape.RoundedCornerShape(16.dp * r),
            extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp * r),
        ),
        motionScheme = MotionScheme.expressive(),
        typography = ArkType,
    ) {
        val base = LocalDensity.current
        val layout = Prefs.uiScale
        val text = Prefs.uiTextScale
        val density = remember(base, layout, text) { InterfaceDensity(base, layout, text) }
        // Always the same wrapper (even at 100%), so changing the size keeps open screens and their state.
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}

/** A corner radius scaled by Settings › Appearance › Corners. */
fun rd(v: Dp): Dp = v * Prefs.roundness

/** Accent presets for Settings › Appearance › Colour (ARGB). */
val ACCENTS = listOf(0xFF3F6FD8.toInt(), 0xFF00897B.toInt(), 0xFF43A047.toInt(), 0xFFF9A825.toInt(), 0xFFEF6C00.toInt(), 0xFFE53935.toInt(), 0xFF8E24AA.toInt())

/**
 * A full Material colour scheme from one colour: the accent at Material's usual tones, quieter versions of it
 * for secondary colours, a neighbouring hue for tertiary, and surfaces faintly tinted with it.
 */
fun seedScheme(seed: Color, dark: Boolean): ColorScheme {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(seed.toArgb(), hsl)
    val h = hsl[0]; val s = hsl[1].coerceIn(0.35f, 0.85f)
    fun c(hue: Float, sat: Float, l: Float) = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf((hue + 360f) % 360f, sat.coerceIn(0f, 1f), l.coerceIn(0f, 1f))))
    val t = h + 50f
    return if (!dark) lightColorScheme(
        primary = c(h, s, 0.40f), onPrimary = Color.White, primaryContainer = c(h, s, 0.90f), onPrimaryContainer = c(h, s, 0.14f),
        secondary = c(h, s * 0.35f, 0.42f), onSecondary = Color.White, secondaryContainer = c(h, s * 0.45f, 0.90f), onSecondaryContainer = c(h, s * 0.4f, 0.14f),
        tertiary = c(t, s * 0.6f, 0.40f), onTertiary = Color.White, tertiaryContainer = c(t, s * 0.6f, 0.90f), onTertiaryContainer = c(t, s * 0.6f, 0.14f),
        background = c(h, 0.3f, 0.985f), onBackground = c(h, 0.08f, 0.11f), surface = c(h, 0.3f, 0.985f), onSurface = c(h, 0.08f, 0.11f),
        surfaceVariant = c(h, 0.15f, 0.90f), onSurfaceVariant = c(h, 0.08f, 0.30f), outline = c(h, 0.06f, 0.50f), outlineVariant = c(h, 0.10f, 0.80f),
        surfaceContainerLowest = Color.White, surfaceContainerLow = c(h, 0.30f, 0.965f), surfaceContainer = c(h, 0.25f, 0.945f),
        surfaceContainerHigh = c(h, 0.22f, 0.925f), surfaceContainerHighest = c(h, 0.20f, 0.905f),
        inversePrimary = c(h, s, 0.80f),
    ) else darkColorScheme(
        primary = c(h, s, 0.80f), onPrimary = c(h, s, 0.20f), primaryContainer = c(h, s * 0.8f, 0.30f), onPrimaryContainer = c(h, s, 0.90f),
        secondary = c(h, s * 0.35f, 0.78f), onSecondary = c(h, s * 0.35f, 0.20f), secondaryContainer = c(h, s * 0.3f, 0.30f), onSecondaryContainer = c(h, s * 0.4f, 0.90f),
        tertiary = c(t, s * 0.6f, 0.78f), onTertiary = c(t, s * 0.6f, 0.20f), tertiaryContainer = c(t, s * 0.5f, 0.30f), onTertiaryContainer = c(t, s * 0.6f, 0.90f),
        background = c(h, 0.12f, 0.07f), onBackground = c(h, 0.10f, 0.90f), surface = c(h, 0.12f, 0.07f), onSurface = c(h, 0.10f, 0.90f),
        surfaceVariant = c(h, 0.10f, 0.28f), onSurfaceVariant = c(h, 0.10f, 0.80f), outline = c(h, 0.06f, 0.58f), outlineVariant = c(h, 0.08f, 0.28f),
        surfaceContainerLowest = c(h, 0.12f, 0.05f), surfaceContainerLow = c(h, 0.12f, 0.10f), surfaceContainer = c(h, 0.12f, 0.12f),
        surfaceContainerHigh = c(h, 0.10f, 0.16f), surfaceContainerHighest = c(h, 0.09f, 0.20f),
        inversePrimary = c(h, s, 0.40f),
    )
}
