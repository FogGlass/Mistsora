package com.ytdownloader.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.isSpecified
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.defaultTextStyles
import com.ytdownloader.desktop.model.AppSettings
import com.ytdownloader.desktop.model.AppearanceSettings

/** MiSans, bundled unmodified under the Xiaomi MiSans license. */
val MiSans: FontFamily = FontFamily(
    Font("fonts/MiSans-Regular.ttf", FontWeight.Normal),
    Font("fonts/MiSans-Medium.ttf", FontWeight.Medium),
    Font("fonts/MiSans-Semibold.ttf", FontWeight.SemiBold),
    Font("fonts/MiSans-Bold.ttf", FontWeight.Bold),
)

/**
 * Binds the MiSans faces and drops body copy to Regular (400).
 *
 * The previous build forced 500 on every body/footnote style. At 13–15 sp on a dark surface
 * the Medium cut reads as thicker and fuzzier than it really is, which is what made small
 * text look blurry and slightly ragged. Headings keep their own weight, so the hierarchy is
 * unchanged; buttons stay at Medium because they are short white-on-accent labels.
 */
private fun TextStyles.withFont(font: FontFamily): TextStyles = copy(
    main = main.copy(fontFamily = font, fontWeight = FontWeight.Normal),
    paragraph = paragraph.copy(fontFamily = font, fontWeight = FontWeight.Normal),
    body1 = body1.copy(fontFamily = font, fontWeight = FontWeight.Normal),
    body2 = body2.copy(fontFamily = font, fontWeight = FontWeight.Normal),
    button = button.copy(fontFamily = font, fontWeight = FontWeight.Medium),
    footnote1 = footnote1.copy(fontFamily = font, fontWeight = FontWeight.Normal),
    footnote2 = footnote2.copy(fontFamily = font, fontWeight = FontWeight.Normal),
    headline1 = headline1.copy(fontFamily = font),
    headline2 = headline2.copy(fontFamily = font),
    subtitle = subtitle.copy(fontFamily = font),
    title1 = title1.copy(fontFamily = font),
    title2 = title2.copy(fontFamily = font),
    title3 = title3.copy(fontFamily = font),
    title4 = title4.copy(fontFamily = font),
)

/**
 * Uniform text scaling. Unspecified metrics are left untouched because multiplying an
 * unspecified [androidx.compose.ui.unit.TextUnit] throws.
 */
private fun TextStyle.scale(factor: Float): TextStyle = copy(
    fontSize = if (fontSize.isSpecified) fontSize * factor else fontSize,
    lineHeight = if (lineHeight.isSpecified) lineHeight * factor else lineHeight,
    letterSpacing = if (letterSpacing.isSpecified) letterSpacing * factor else letterSpacing,
)

/** Body copy and headings grow at different rates, so the type hierarchy keeps its shape. */
fun TextStyles.withScale(body: Float, title: Float): TextStyles = copy(
    main = main.scale(body),
    paragraph = paragraph.scale(body),
    body1 = body1.scale(body),
    body2 = body2.scale(body),
    button = button.scale(body),
    footnote1 = footnote1.scale(body),
    footnote2 = footnote2.scale(body),
    headline1 = headline1.scale(title),
    headline2 = headline2.scale(title),
    subtitle = subtitle.scale(title),
    title1 = title1.scale(title),
    title2 = title2.scale(title),
    title3 = title3.scale(title),
    title4 = title4.scale(title),
)

/**
 * Base body size bump: 13–15 sp CJK read too small at this window size, so body copy grows
 * by 14% and headings by only 4% (they were already sized right).
 */
const val BODY_TEXT_SCALE = 1.14f
const val TITLE_TEXT_SCALE = 1.04f

/** Text scale used when 紧凑布局 is on; it trims a little but no longer cancels the bump. */
const val COMPACT_TEXT_SCALE = 0.95f

/** Page transition duration in ms for a motion setting; 0 means "switch instantly". */
fun motionDurationMillis(motion: String): Int = when (motion) {
    "reduced" -> 0
    // "system" currently behaves like "full": reading the Windows animation preference
    // would need a JNI/JNA bridge, which this build does not ship yet.
    else -> 180
}

/**
 * Monet-style seed from the current desktop wallpaper. The dominant hue is computed in
 * [WallpaperSeed]; this wrapper only adapts the packed RGB value to a Compose [Color].
 */
fun wallpaperSeed(): Color? {
    val rgb = WallpaperSeed.load() ?: return null
    return Color(0xFF000000.toInt() or rgb)
}

fun accentColor(name: String): Color = when (name) {
    "azure" -> Color(0xFF2F7FF0)
    "emerald" -> Color(0xFF0F9D70)
    "rose" -> Color(0xFFE0476F)
    "amber" -> Color(0xFFD98324)
    "wallpaper" -> wallpaperSeed() ?: Color(0xFF6D5CF6)
    else -> Color(0xFF6D5CF6)
}

fun colorSchemeMode(theme: String): ColorSchemeMode = when (theme) {
    "light" -> ColorSchemeMode.Light
    "dark" -> ColorSchemeMode.Dark
    else -> ColorSchemeMode.System
}

/** Re-tints the neutral Miuix palette with [seed], keeping neutrals untouched. */
private fun Colors.tinted(seed: Color, dark: Boolean): Colors {
    val onSeed = if (seed.luminance() > 0.55f) Color(0xFF101216) else Color.White
    fun container(alpha: Float) = seed.copy(alpha = if (dark) alpha else alpha * 0.6f)
    return copy(
        primary = seed,
        onPrimary = onSeed,
        primaryVariant = seed,
        onPrimaryVariant = onSeed,
        primaryContainer = container(0.22f),
        onPrimaryContainer = if (dark) seed else onSeed,
        secondary = seed,
        onSecondary = onSeed,
        secondaryVariant = seed,
        onSecondaryVariant = onSeed,
        secondaryContainer = container(0.22f),
        onSecondaryContainer = if (dark) seed else onSeed,
        disabledPrimary = seed.copy(alpha = 0.38f),
        disabledOnPrimary = onSeed.copy(alpha = 0.6f),
        disabledPrimaryButton = seed.copy(alpha = 0.3f),
        disabledOnPrimaryButton = onSeed.copy(alpha = 0.6f),
        disabledPrimarySlider = seed.copy(alpha = 0.3f),
        disabledSecondary = seed.copy(alpha = 0.38f),
        disabledOnSecondary = onSeed.copy(alpha = 0.6f),
        disabledSecondaryVariant = seed.copy(alpha = 0.3f),
        disabledOnSecondaryVariant = onSeed.copy(alpha = 0.6f),
    )
}

@Composable
fun YtTheme(settings: AppSettings?, content: @Composable () -> Unit) {
    val appearance = settings?.appearance ?: AppearanceSettings()
    val mode = remember(appearance.theme) { colorSchemeMode(appearance.theme) }
    val accent = remember(appearance.accent) { accentColor(appearance.accent) }
    // Miuix only derives a palette from `keyColor` when a palette style is supplied, so the
    // accent has to be injected into the colour sets themselves.
    val base = remember { ThemeController() }
    val lightColors = remember(accent) { base.lightColors.tinted(accent, dark = false) }
    val darkColors = remember(accent) { base.darkColors.tinted(accent, dark = true) }
    val controller = remember(mode, lightColors, darkColors, accent) {
        ThemeController(
            colorSchemeMode = mode,
            lightColors = lightColors,
            darkColors = darkColors,
            keyColor = accent,
        )
    }
    val styles = remember(appearance.compact) {
        val compact = if (appearance.compact) COMPACT_TEXT_SCALE else 1f
        defaultTextStyles()
            .withFont(MiSans)
            .withScale(BODY_TEXT_SCALE * compact, TITLE_TEXT_SCALE * compact)
    }
    MiuixTheme(controller = controller, textStyles = styles, content = content)
}



