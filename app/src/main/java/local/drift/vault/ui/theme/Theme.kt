package local.drift.vault.ui.theme

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.drift.vault.R

/**
 * Full design system mode — switchable live in Settings without removing anything!
 */
enum class DesignStyle(val label: String, val subtitle: String) {
    ONE_UI("One UI 8.5 / 9", "Frosted glass pills & tonal focus blocks"),
    NOTHING_OS("Nothing OS", "Dot-matrix fonts, monochrome & Nothing Red")
}

/**
 * Selectable accent colors for Nothing OS mode (classic Nothing Red by default).
 */
enum class NothingAccent(
    val label: String,
    val accent: Color,
    val accentContainer: Color,
    val onAccent: Color
) {
    NOTHING_RED(
        label = "Nothing Red",
        accent = Color(0xFFD71921),
        accentContainer = Color(0xFF2B0E10),
        onAccent = Color(0xFFFFFFFF)
    ),
    MONOCHROME(
        label = "Mono White",
        accent = Color(0xFFFFFFFF),
        accentContainer = Color(0xFF26262A),
        onAccent = Color(0xFF000000)
    ),
    SIGNAL_AMBER(
        label = "Signal Amber",
        accent = Color(0xFFFF9F0A),
        accentContainer = Color(0xFF2E1E06),
        onAccent = Color(0xFF1A1000)
    ),
    ELECTRIC_CYAN(
        label = "Electric Cyan",
        accent = Color(0xFF2CE5F5),
        accentContainer = Color(0xFF0E2F36),
        onAccent = Color(0xFF002026)
    ),
    MATRIX_GREEN(
        label = "Matrix Green",
        accent = Color(0xFF3CE38E),
        accentContainer = Color(0xFF0F2E1E),
        onAccent = Color(0xFF032112)
    ),
    ULTRAVIOLET(
        label = "Ultraviolet",
        accent = Color(0xFFA682FF),
        accentContainer = Color(0xFF261B44),
        onAccent = Color(0xFF160B33)
    )
}

/**
 * Global UI scale presets applied via LocalDensity across the entire app.
 */
enum class UiScale(val label: String, val factor: Float) {
    XS("XS", 0.85f),
    SMALL("Small", 0.92f),
    NORMAL("Default", 1.0f),
    LARGE("Large", 1.08f),
    XL("XL", 1.16f)
}

/**
 * Selectable One UI AMOLED accent themes (preserved 100%).
 */
enum class AccentTheme(
    val label: String,
    val accent: Color,
    val accentContainer: Color,
    val secondary: Color,
    val onAccent: Color
) {
    GALAXY_BLUE(
        label = "Galaxy Blue",
        accent = Color(0xFF3E8BFF),
        accentContainer = Color(0xFF132645),
        secondary = Color(0xFF7AB3FF),
        onAccent = Color(0xFF041126)
    ),
    ELECTRIC_CYAN(
        label = "Electric Cyan",
        accent = Color(0xFF2CE5F5),
        accentContainer = Color(0xFF0E2F36),
        secondary = Color(0xFF8FF5FF),
        onAccent = Color(0xFF002026)
    ),
    VIOLET_AURA(
        label = "Violet Aura",
        accent = Color(0xFFA682FF),
        accentContainer = Color(0xFF261B44),
        secondary = Color(0xFFCFB8FF),
        onAccent = Color(0xFF160B33)
    ),
    EMERALD_LEAF(
        label = "Emerald Leaf",
        accent = Color(0xFF3CE38E),
        accentContainer = Color(0xFF0F2E1E),
        secondary = Color(0xFF92F4C1),
        onAccent = Color(0xFF032112)
    ),
    AMBER_SUNSET(
        label = "Amber Sunset",
        accent = Color(0xFFFFAD33),
        accentContainer = Color(0xFF382408),
        secondary = Color(0xFFFFD285),
        onAccent = Color(0xFF241500)
    ),
    CORAL_ROSE(
        label = "Coral Rose",
        accent = Color(0xFFFF6B8A),
        accentContainer = Color(0xFF38141E),
        secondary = Color(0xFFFFB0C1),
        onAccent = Color(0xFF29060E)
    );

    companion object {
        private const val PREFS_NAME = "drift_vault_theme"
        private const val KEY_ACCENT = "accent_theme"
        private const val KEY_STYLE = "design_style"
        private const val KEY_NOTHING_ACCENT = "nothing_accent"
        private const val KEY_UI_SCALE = "ui_scale"

        fun load(context: Context): AccentTheme {
            val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ACCENT, GALAXY_BLUE.name)
            return entries.firstOrNull { it.name == saved } ?: GALAXY_BLUE
        }

        fun save(context: Context, theme: AccentTheme) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACCENT, theme.name)
                .apply()
        }

        fun loadStyle(context: Context): DesignStyle {
            val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_STYLE, DesignStyle.ONE_UI.name)
            return DesignStyle.entries.firstOrNull { it.name == saved } ?: DesignStyle.ONE_UI
        }

        fun saveStyle(context: Context, style: DesignStyle) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_STYLE, style.name)
                .apply()
        }

        fun loadNothingAccent(context: Context): NothingAccent {
            val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_NOTHING_ACCENT, NothingAccent.NOTHING_RED.name)
            return NothingAccent.entries.firstOrNull { it.name == saved } ?: NothingAccent.NOTHING_RED
        }

        fun saveNothingAccent(context: Context, accent: NothingAccent) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_NOTHING_ACCENT, accent.name)
                .apply()
        }

        fun loadUiScale(context: Context): UiScale {
            val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_UI_SCALE, UiScale.NORMAL.name)
            return UiScale.entries.firstOrNull { it.name == saved } ?: UiScale.NORMAL
        }

        fun saveUiScale(context: Context, scale: UiScale) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_UI_SCALE, scale.name)
                .apply()
        }
    }
}

/**
 * Bundled SIL Open Font License Nothing-style typefaces:
 * - Doto (rounded 6×10 dot matrix, matching Nothing OS Ndot)
 * - Space Mono (utilitarian mono, matching NType 82 Mono)
 */
@OptIn(ExperimentalTextApi::class)
object NothingFonts {
    val DotMatrix: FontFamily = FontFamily(
        Font(
            resId = R.font.doto,
            weight = FontWeight.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(550),
                FontVariation.Setting("ROND", 100f)
            )
        ),
        Font(
            resId = R.font.doto,
            weight = FontWeight.SemiBold,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(700),
                FontVariation.Setting("ROND", 100f)
            )
        ),
        Font(
            resId = R.font.doto,
            weight = FontWeight.Bold,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(850),
                FontVariation.Setting("ROND", 100f)
            )
        )
    )

    val Mono: FontFamily = FontFamily(
        Font(resId = R.font.space_mono_regular, weight = FontWeight.Normal),
        Font(resId = R.font.space_mono_regular, weight = FontWeight.Medium),
        Font(resId = R.font.space_mono_bold, weight = FontWeight.SemiBold),
        Font(resId = R.font.space_mono_bold, weight = FontWeight.Bold)
    )
}

/**
 * Dynamic shape tokens adapting cleanly between One UI 8.5/9 and Nothing OS.
 */
data class DriftShapeTokens(
    val FocusBlock: Dp = 26.dp,
    val Sheet: Dp = 28.dp,
    val Dialog: Dp = 28.dp,
    val MediaTile: Dp = 16.dp,
    val NestedCard: Dp = 20.dp,
    val CardBorderWidth: Dp = 0.dp
)

private val OneUiShapeTokens = DriftShapeTokens(
    FocusBlock = 26.dp,
    Sheet = 28.dp,
    Dialog = 28.dp,
    MediaTile = 16.dp,
    NestedCard = 20.dp,
    CardBorderWidth = 0.dp
)

private val NothingShapeTokens = DriftShapeTokens(
    FocusBlock = 18.dp,
    Sheet = 22.dp,
    Dialog = 18.dp,
    MediaTile = 6.dp,
    NestedCard = 12.dp,
    CardBorderWidth = 1.dp
)

/**
 * Dynamic palette switching seamlessly between One UI 8.5/9 frosted glass AMOLED
 * and Nothing OS monochrome + dot-matrix + #D71921 Nothing Red.
 */
data class DriftPalette(
    val style: DesignStyle = DesignStyle.ONE_UI,
    val theme: AccentTheme = AccentTheme.GALAXY_BLUE,
    val nothingAccent: NothingAccent = NothingAccent.NOTHING_RED,
    val isNothing: Boolean = style == DesignStyle.NOTHING_OS,
    val Black: Color = Color(0xFF000000),
    val Surface: Color = if (isNothing) Color(0xFF0E0E10) else Color(0xFF15151A),
    val SurfaceElevated: Color = if (isNothing) Color(0xFF18181B) else Color(0xFF212128),
    val SurfaceHigh: Color = if (isNothing) Color(0xFF252529) else Color(0xFF2C2C35),
    val GlassBar: Color = if (isNothing) {
        Color(0xF00B0B0D)
    } else {
        lerp(Color(0xD618181F), theme.accentContainer.copy(alpha = 0.84f), 0.28f)
    },
    val PrivateGlassBar: Color = if (isNothing) Color(0xF0140A0B) else Color(0xDA1D162E),
    val Border: Color = if (isNothing) Color(0xFF2E2E33) else Color(0xFF2A2A34),
    val SubtleRim: Color = if (isNothing) {
        Color(0xFF3A3A40)
    } else {
        lerp(Color(0x28FFFFFF), theme.accent.copy(alpha = 0.30f), 0.35f)
    },
    val Ink: Color = if (isNothing) Color(0xFFFFFFFF) else Color(0xFFF2F4F8),
    val Muted: Color = if (isNothing) Color(0xFF8E8E93) else Color(0xFF9C9FB0),
    val Accent: Color = if (isNothing) nothingAccent.accent else theme.accent,
    val AccentContainer: Color = if (isNothing) nothingAccent.accentContainer else theme.accentContainer,
    val OnAccent: Color = if (isNothing) nothingAccent.onAccent else theme.onAccent,
    val Cyan: Color = if (isNothing) nothingAccent.accent else theme.secondary,
    val Danger: Color = if (isNothing) Color(0xFFD71921) else Color(0xFFFF6B7A),
    val DangerContainer: Color = if (isNothing) Color(0xFF2B0E10) else Color(0xFF33151B),
    val Success: Color = if (isNothing) Color(0xFFFFFFFF) else Color(0xFF4ADE80),
    val Warning: Color = if (isNothing) nothingAccent.accent else Color(0xFFFBBF24),
    val DisplayFont: FontFamily = if (isNothing) NothingFonts.DotMatrix else FontFamily.Default,
    val BodyFont: FontFamily = if (isNothing) NothingFonts.Mono else FontFamily.Default
)

val LocalDriftColors = staticCompositionLocalOf { DriftPalette() }
val LocalDriftShapes = staticCompositionLocalOf { OneUiShapeTokens }

val DriftColors: DriftPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalDriftColors.current

val OneUiShapes: DriftShapeTokens
    @Composable
    @ReadOnlyComposable
    get() = LocalDriftShapes.current

private fun buildTypography(isNothing: Boolean): Typography = if (isNothing) {
    Typography(
        headlineLarge = TextStyle(
            fontFamily = NothingFonts.DotMatrix,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        ),
        headlineMedium = TextStyle(
            fontFamily = NothingFonts.DotMatrix,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        ),
        titleLarge = TextStyle(
            fontFamily = NothingFonts.DotMatrix,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp
        ),
        titleMedium = TextStyle(
            fontFamily = NothingFonts.Mono,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = NothingFonts.Mono,
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal
        ),
        bodyMedium = TextStyle(
            fontFamily = NothingFonts.Mono,
            fontSize = 13.sp,
            fontWeight = FontWeight.Normal
        ),
        bodySmall = TextStyle(
            fontFamily = NothingFonts.Mono,
            fontSize = 11.sp,
            fontWeight = FontWeight.Normal
        ),
        labelLarge = TextStyle(
            fontFamily = NothingFonts.Mono,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        ),
        labelMedium = TextStyle(
            fontFamily = NothingFonts.Mono,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.4.sp
        )
    )
} else {
    Typography(
        headlineLarge = TextStyle(
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.6).sp
        ),
        headlineMedium = TextStyle(
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.4).sp
        ),
        titleMedium = TextStyle(
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        ),
        bodyMedium = TextStyle(
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal
        ),
        bodySmall = TextStyle(
            fontSize = 12.sp,
            fontWeight = FontWeight.Normal
        ),
        labelMedium = TextStyle(
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    )
}

@Composable
fun DriftVaultTheme(
    designStyle: DesignStyle = DesignStyle.ONE_UI,
    accentTheme: AccentTheme = AccentTheme.GALAXY_BLUE,
    nothingAccent: NothingAccent = NothingAccent.NOTHING_RED,
    uiScale: UiScale = UiScale.NORMAL,
    content: @Composable () -> Unit
) {
    val palette = DriftPalette(
        style = designStyle,
        theme = accentTheme,
        nothingAccent = nothingAccent
    )
    val shapes = if (palette.isNothing) NothingShapeTokens else OneUiShapeTokens
    val typography = buildTypography(palette.isNothing)
    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density * uiScale.factor,
        fontScale = baseDensity.fontScale * uiScale.factor
    )

    val colorScheme = darkColorScheme(
        primary = palette.Accent,
        onPrimary = palette.OnAccent,
        primaryContainer = palette.AccentContainer,
        onPrimaryContainer = palette.Accent,
        secondary = palette.Cyan,
        onSecondary = if (palette.isNothing) palette.OnAccent else palette.OnAccent,
        background = palette.Black,
        onBackground = palette.Ink,
        surface = palette.Surface,
        onSurface = palette.Ink,
        surfaceVariant = palette.SurfaceElevated,
        onSurfaceVariant = palette.Muted,
        outline = palette.Border,
        error = palette.Danger,
        errorContainer = palette.DangerContainer,
        onErrorContainer = palette.Danger
    )

    CompositionLocalProvider(
        LocalDriftColors provides palette,
        LocalDriftShapes provides shapes,
        LocalDensity provides scaledDensity
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
