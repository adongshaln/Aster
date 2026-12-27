package com.adong.adchat.ui.theme

import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.data.THEME_FAMILY_LIQUID
import com.adong.adchat.data.THEME_FAMILY_PAPER
import com.adong.adchat.data.THEME_MODE_ASTER
import com.adong.adchat.data.THEME_MODE_DARK
import com.adong.adchat.data.THEME_MODE_SYSTEM
import com.adong.adchat.ui.components.READING_BODY_FONT_SP
import com.adong.adchat.ui.components.READING_BODY_LETTER_SPACING_SP
import com.adong.adchat.ui.components.READING_BODY_LINE_SP

/** Serif display titles on paper, clear sans-serif body text and controls. */
@Immutable
data class AsterPalette(
    val canvas: Color,
    val surface: Color,
    val ink: Color,
    val mutedInk: Color,
    val hairline: Color,
    val accent: Color,
    val accentInk: Color,
    val accentSoft: Color,
    val sage: Color,
    val sageSoft: Color,
    val surfaceInset: Color,
    val warmWhite: Color,
    val danger: Color,
    val dangerSoft: Color,
    val night: Color,
    val quoteAmber: Color,
    val bracketBlue: Color,
    val nameInk: Color,
    val amberSoft: Color
)

/** 纸墨 · 柔和的纸白底、墨色文字与陶土色强调。 */
val AsterPaletteLight = AsterPalette(
    canvas = Color(0xFFF9F8F5),
    surface = Color(0xFFFFFEFC),
    ink = Color(0xFF191917),
    mutedInk = Color(0xFF53514C),
    hairline = Color(0xFFE1DED6),
    accent = Color(0xFFD67351),
    accentInk = Color(0xFF99432C),
    accentSoft = Color(0xFFF8EAE3),
    sage = Color(0xFF2E6F4E),
    sageSoft = Color(0xFFE5F1EB),
    surfaceInset = Color(0xFFF0EEE9),
    warmWhite = Color(0xFFFDFCF9),
    danger = Color(0xFFB73636),
    dangerSoft = Color(0xFFFCE8E6),
    night = Color(0xFF191816),
    quoteAmber = Color(0xFFC88A2B),
    bracketBlue = Color(0xFF3B6EA5),
    nameInk = Color(0xFF2D527C),
    amberSoft = Color(0xFFFFF3DC)
)

/** 墨黑 · 保留纸张的暖色调，用明度区分底层和浮层。 */
val AsterPaletteDark = AsterPalette(
    canvas = Color(0xFF121211),
    surface = Color(0xFF1E1E1C),
    ink = Color(0xFFF2F1ED),
    mutedInk = Color(0xFFB5B3AC),
    hairline = Color(0xFF363532),
    accent = Color(0xFFE49375),
    accentInk = Color(0xFFEBA88E),
    accentSoft = Color(0xFF38241E),
    sage = Color(0xFF52B788),
    sageSoft = Color(0xFF1D3328),
    surfaceInset = Color(0xFF272725),
    warmWhite = Color(0xFF171716),
    danger = Color(0xFFFF8A8E),
    dangerSoft = Color(0xFF442220),
    night = Color(0xFF0D0D0C),
    quoteAmber = Color(0xFFE0A449),
    bracketBlue = Color(0xFF7AA8D6),
    nameInk = Color(0xFFA5C4E8),
    amberSoft = Color(0xFF3E2D19)
)

/** Cool neutrals keep text readable over the shifting blue and apricot wallpaper. */
val AsterPaletteLiquidLight = AsterPalette(
    canvas = Color(0xFFEDF4FC),
    surface = Color(0xFFF8FBFF),
    ink = Color(0xFF101D36),
    mutedInk = Color(0xFF384B66),
    hairline = Color(0xFFD4E1EF),
    accent = Color(0xFF0657CE),
    accentInk = Color(0xFF0845A0),
    accentSoft = Color(0xFFDCEAFF),
    sage = Color(0xFF066355),
    sageSoft = Color(0xFFD4F6EE),
    surfaceInset = Color(0xFFE5EEF9),
    warmWhite = Color(0xFFF3F9FF),
    danger = Color(0xFFB02546),
    dangerSoft = Color(0xFFFDE2E6),
    night = Color(0xFF081227),
    quoteAmber = Color(0xFFAC560B),
    bracketBlue = Color(0xFF2861B0),
    nameInk = Color(0xFF143E80),
    amberSoft = Color(0xFFFFECD8)
)

val AsterPaletteLiquidDark = AsterPalette(
    canvas = Color(0xFF0C1528),
    surface = Color(0xFF17243B),
    ink = Color(0xFFF5F9FF),
    mutedInk = Color(0xFFC1D3EB),
    hairline = Color(0xFF354661),
    accent = Color(0xFF83BDFF),
    accentInk = Color(0xFFA5D3FF),
    accentSoft = Color(0xFF173663),
    sage = Color(0xFF79F0D6),
    sageSoft = Color(0xFF113E3F),
    surfaceInset = Color(0xFF1E2F49),
    warmWhite = Color(0xFF1B2B42),
    danger = Color(0xFFFF95A3),
    dangerSoft = Color(0xFF4D2133),
    night = Color(0xFF030818),
    quoteAmber = Color(0xFFFFC17A),
    bracketBlue = Color(0xFF93BFFF),
    nameInk = Color(0xFF9AD7FC),
    amberSoft = Color(0xFF442F19)
)

/** 主题家族：与明暗（`themeMode`）正交。 */
enum class ThemeFamily { Paper, Liquid }

/** 未知取值一律回到纸墨，与持久化解码规则一致。 */
fun themeFamilyOf(raw: String): ThemeFamily =
    if (raw == THEME_FAMILY_LIQUID) ThemeFamily.Liquid else ThemeFamily.Paper

fun asterPaletteFor(family: ThemeFamily, dark: Boolean): AsterPalette = when (family) {
    ThemeFamily.Paper -> if (dark) AsterPaletteDark else AsterPaletteLight
    ThemeFamily.Liquid -> if (dark) AsterPaletteLiquidDark else AsterPaletteLiquidLight
}

/** Warm ivory knob/glyph used on terracotta accents (e.g. checked AsterSwitch thumb & check marks). */
val AsterIvoryThumb = Color(0xFFFFFEFC)
val AsterDarkIdleThumb = Color(0xFFD6D3CC)

val LocalAsterPalette = compositionLocalOf { AsterPaletteLight }
val LocalThemeMode = staticCompositionLocalOf { THEME_MODE_ASTER }
val LocalThemeDark = staticCompositionLocalOf { false }
val LocalThemeFamily = staticCompositionLocalOf { ThemeFamily.Paper }
private val LocalAsterFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.SansSerif }

/**
 * Explicitly disables Android 15/16 and OEM contextual/proportional/half-width punctuation
 * compression (`chws`, `palt`, `halt`) that can shift fullwidth CJK punctuation left onto
 * preceding characters across mixed scripts and Compose SpanStyle boundaries.
 */
internal const val CJK_SAFE_FONT_FEATURES = "'chws' 0, 'palt' 0, 'halt' 0"

/** Prefer Simplified Chinese GB glyph metrics (`，。、“”……——`) with clean Latin fallback. */
internal val AsterReadingLocaleList = LocaleList("zh-Hans-CN,en-US")

internal val AsterFontFamily: FontFamily
    @Composable get() = LocalAsterFontFamily.current

@Composable
fun themeIsDark(themeMode: String): Boolean = when (themeMode) {
    THEME_MODE_DARK -> true
    THEME_MODE_SYSTEM -> isSystemInDarkTheme()
    else -> false
}

// 兼容层：100% 保留全部 18 个历史顶层属性名
val Canvas @Composable get() = LocalAsterPalette.current.canvas
val Surface @Composable get() = LocalAsterPalette.current.surface
val Ink @Composable get() = LocalAsterPalette.current.ink
val MutedInk @Composable get() = LocalAsterPalette.current.mutedInk
val Hairline @Composable get() = LocalAsterPalette.current.hairline
val Accent @Composable get() = LocalAsterPalette.current.accent
val AccentInk @Composable get() = LocalAsterPalette.current.accentInk
val AccentSoft @Composable get() = LocalAsterPalette.current.accentSoft
val Sage @Composable get() = LocalAsterPalette.current.sage
val SageSoft @Composable get() = LocalAsterPalette.current.sageSoft
val SurfaceInset @Composable get() = LocalAsterPalette.current.surfaceInset
val WarmWhite @Composable get() = LocalAsterPalette.current.warmWhite
val Danger @Composable get() = LocalAsterPalette.current.danger
val DangerSoft @Composable get() = LocalAsterPalette.current.dangerSoft
val Night @Composable get() = LocalAsterPalette.current.night
val QuoteAmber @Composable get() = LocalAsterPalette.current.quoteAmber
val BracketBlue @Composable get() = LocalAsterPalette.current.bracketBlue
val NameInk @Composable get() = LocalAsterPalette.current.nameInk
val AmberSoft @Composable get() = LocalAsterPalette.current.amberSoft

// Filled controls need the foreground paired with their fill, not the page's text colour.
val OnInk @Composable get() = MaterialTheme.colorScheme.onPrimary
val OnAccent @Composable get() = MaterialTheme.colorScheme.onSecondary
val OnAccentSoft @Composable get() = MaterialTheme.colorScheme.onSecondaryContainer
val OnSage @Composable get() = MaterialTheme.colorScheme.onTertiary
val OnSageSoft @Composable get() = MaterialTheme.colorScheme.onTertiaryContainer
val OnDanger @Composable get() = MaterialTheme.colorScheme.onError
val OnDangerSoft @Composable get() = MaterialTheme.colorScheme.onErrorContainer

/** Apple 流体阻尼缓出曲线 */
val AsterEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

private val LightControlInk = Color(0xFFFFFFFF)
private val DarkControlInk = Color(0xFF191917)

/** Choose the readable side of a changing fill, including during a light/dark transition. */
internal fun contrastingContent(
    background: Color,
    dark: Color = DarkControlInk,
    light: Color = LightControlInk
): Color {
    val luminance = background.luminance()
    fun contrast(foreground: Color): Float {
        val inkLuminance = foreground.luminance()
        return (maxOf(luminance, inkLuminance) + 0.05f) / (minOf(luminance, inkLuminance) + 0.05f)
    }
    return if (contrast(dark) >= contrast(light)) dark else light
}

/** 纸墨家族在容器上的深/浅前景提示；Liquid 家族改用自身色板推导。 */
private val PaperAccentDeep = Color(0xFF8E3D25)

internal fun AsterPalette.toColorScheme(dark: Boolean, family: ThemeFamily = ThemeFamily.Paper) =
    (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = ink,
        onPrimary = contrastingContent(ink),
        primaryContainer = accentSoft,
        onPrimaryContainer = ink,
        secondary = accent,
        onSecondary = contrastingContent(accent),
        secondaryContainer = accentSoft,
        onSecondaryContainer = if (family == ThemeFamily.Paper) {
            contrastingContent(accentSoft, PaperAccentDeep, AsterPaletteDark.accent)
        } else {
            contrastingContent(accentSoft, accentInk, lerp(accent, Color.White, 0.35f))
        },
        tertiary = sage,
        onTertiary = contrastingContent(sage),
        tertiaryContainer = sageSoft,
        onTertiaryContainer = if (family == ThemeFamily.Paper) {
            contrastingContent(sageSoft, AsterPaletteLight.sage, AsterPaletteDark.sage)
        } else {
            contrastingContent(sageSoft, sage, lerp(sage, Color.White, 0.45f))
        },
        background = canvas,
        onBackground = ink,
        surface = surface,
        onSurface = ink,
        surfaceVariant = surfaceInset,
        onSurfaceVariant = mutedInk,
        outline = mutedInk,
        outlineVariant = hairline,
        surfaceTint = Color.Transparent,
        inverseSurface = ink,
        inverseOnSurface = contrastingContent(ink),
        inversePrimary = if (family == ThemeFamily.Paper) {
            contrastingContent(ink, PaperAccentDeep, AsterPaletteDark.accent)
        } else {
            contrastingContent(ink, accentInk, lerp(accent, Color.White, 0.35f))
        },
        surfaceDim = if (dark) canvas else surfaceInset,
        surfaceBright = if (dark) surfaceInset else warmWhite,
        surfaceContainerLowest = if (dark) night else warmWhite,
        surfaceContainer = surface,
        surfaceContainerLow = surface,
        surfaceContainerHigh = surfaceInset,
        surfaceContainerHighest = lerp(surfaceInset, ink, 0.04f),
        error = danger,
        onError = contrastingContent(danger),
        errorContainer = dangerSoft,
        onErrorContainer = contrastingContent(dangerSoft, Color(0xFF9E3038), Color(0xFFFFB4AB)),
        scrim = Color.Black
    )

/** Serif headings and sans-serif prose with zero tracking and CJK punctuation shaping. */
internal fun asterTypography(family: ThemeFamily): Typography {
    // Liquid 家族标题改无衬线，并提一档字重补偿视觉重量；字号与行高保持不变。
    val headingFamily = if (family == ThemeFamily.Liquid) FontFamily.SansSerif else FontFamily.Serif
    val headingRegular = FontWeight.Medium
    val headingStrong = if (family == ThemeFamily.Liquid) FontWeight.SemiBold else FontWeight.Medium
    return Typography(
        displaySmall = TextStyle(
            fontFamily = headingFamily,
            fontWeight = headingRegular,
            fontSize = 29.sp,
            lineHeight = 38.sp,
            letterSpacing = 0.sp,
            localeList = AsterReadingLocaleList,
            fontFeatureSettings = CJK_SAFE_FONT_FEATURES,
            lineBreak = LineBreak.Heading
        ),
        headlineMedium = TextStyle(
            fontFamily = headingFamily,
            fontWeight = headingRegular,
            fontSize = 25.sp,
            lineHeight = 34.sp,
            letterSpacing = 0.sp,
            localeList = AsterReadingLocaleList,
            fontFeatureSettings = CJK_SAFE_FONT_FEATURES,
            lineBreak = LineBreak.Heading
        ),
        headlineSmall = TextStyle(
            fontFamily = headingFamily,
            fontWeight = headingStrong,
            fontSize = 20.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.sp,
            localeList = AsterReadingLocaleList,
            fontFeatureSettings = CJK_SAFE_FONT_FEATURES,
            lineBreak = LineBreak.Heading
        ),
        titleLarge = TextStyle(
            fontFamily = headingFamily,
            fontWeight = headingStrong,
            fontSize = 20.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.sp,
            localeList = AsterReadingLocaleList,
            fontFeatureSettings = CJK_SAFE_FONT_FEATURES,
            lineBreak = LineBreak.Heading
        ),
        titleMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.sp,
            localeList = AsterReadingLocaleList,
            fontFeatureSettings = CJK_SAFE_FONT_FEATURES,
            lineBreak = LineBreak.Heading
        ),
        titleSmall = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            localeList = AsterReadingLocaleList,
            fontFeatureSettings = CJK_SAFE_FONT_FEATURES
        ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = READING_BODY_FONT_SP.sp,
        lineHeight = READING_BODY_LINE_SP.sp,
        letterSpacing = READING_BODY_LETTER_SPACING_SP.sp,
        localeList = AsterReadingLocaleList,
        fontFeatureSettings = CJK_SAFE_FONT_FEATURES,
        lineBreak = LineBreak.Paragraph,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
        letterSpacing = 0.sp,
        localeList = AsterReadingLocaleList,
        fontFeatureSettings = CJK_SAFE_FONT_FEATURES,
        lineBreak = LineBreak.Paragraph,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
        localeList = AsterReadingLocaleList,
        fontFeatureSettings = CJK_SAFE_FONT_FEATURES,
        lineBreak = LineBreak.Paragraph,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
        localeList = AsterReadingLocaleList,
        fontFeatureSettings = CJK_SAFE_FONT_FEATURES
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
        localeList = AsterReadingLocaleList,
        fontFeatureSettings = CJK_SAFE_FONT_FEATURES
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.sp,
        localeList = AsterReadingLocaleList,
        fontFeatureSettings = CJK_SAFE_FONT_FEATURES
    )
    )
}

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun AsterTheme(
    themeMode: String = THEME_MODE_ASTER,
    themeFamily: String = THEME_FAMILY_PAPER,
    content: @Composable () -> Unit
) {
    val dark = themeIsDark(themeMode)
    val family = themeFamilyOf(themeFamily)
    val fontFamily = FontFamily.SansSerif
    val typography = remember(family) { asterTypography(family) }
    // Switch the page and foreground as one unit. Interpolating both makes them pass
    // through the same luminance in the middle of every light/dark transition.
    val palette = asterPaletteFor(family, dark)
    val colorScheme = remember(palette, dark, family) { palette.toColorScheme(dark, family) }
    val frost = if (family == ThemeFamily.Liquid) rememberFrostPreference() else null
    val glassStyle = asterGlassStyleFor(family, dark)?.copy(frost = frost?.value ?: GlassFrost.Balanced)
    val backdropState = remember(family, dark) { AsterBackdropState() }
    val glassBlurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    CompositionLocalProvider(
        // Transparent Liquid surfaces inherit their foreground instead of using a Material container.
        LocalContentColor provides palette.ink,
        LocalAsterPalette provides palette,
        LocalThemeMode provides themeMode,
        LocalThemeDark provides dark,
        LocalThemeFamily provides family,
        LocalAsterGlass provides glassStyle,
        LocalFrostPreference provides frost,
        LocalAsterGlassBlurEnabled provides glassBlurEnabled,
        LocalAsterBackdropState provides backdropState,
        LocalAsterFontFamily provides fontFamily
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content
        )
    }
}
