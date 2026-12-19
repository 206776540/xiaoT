package com.xiaot.jizhang.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 小T记账「晨雾青 · 柔光账本」设计令牌（v1.5 视觉重构）。
 *
 * 文件名和对象名沿用旧的 Nb*，是为了让 40 多个页面的调用点不用一次性改名；
 * 但里面的值已经全部换成新的语义化色板、字号和圆角：
 *   · 松石青是唯一主色，暖杏只做少量点缀；
 *   · 页面是中性的晨雾画布，卡片白底、圆角、细边、柔影；
 *   · 不再使用粗黑描边、硬阴影和按下位移。
 *
 * 颜色只在这里写死。页面里一律通过 `NbTheme.colors.xxx` 取色，深色模式会自动整套切换。
 */
object Nb {
    /** 卡片/输入框的细描边宽度（1dp） */
    val BorderWidth = 1.dp

    /** 保留旧名字：现在表示「普通卡片的柔和阴影档位」，不再参与位移计算 */
    val ShadowOffset = 4.dp
    val ShadowOffsetLight = 2.dp

    // ── 浅色 · 晨雾青（与设计规范一一对应） ──
    val Primary = Color(0xFF0F766E)
    val PrimaryDark = Color(0xFF115E59)
    val PrimaryDeep = Color(0xFF0B4F49)
    val PrimaryContainer = Color(0xFFE6F4F1)
    val Accent = Color(0xFFF2996B)
    val AccentContainer = Color(0xFFFFF1E8)
    val OnAccentContainer = Color(0xFF9A4A20)
    val Bg = Color(0xFFF6F8F7)
    val Card = Color(0xFFFFFFFF)
    val SurfaceVariant = Color(0xFFEEF4F2)
    val Ink = Color(0xFF17211F)
    val SubText = Color(0xFF5F6F6B)
    val Hint = Color(0xFF596B66)
    val Hairline = Color(0xFFE3ECE9)
    val Outline = Color(0xFF6F8A84)
    val Income = Color(0xFF15803D)
    val IncomeContainer = Color(0xFFE7F6EC)
    val OnIncomeContainer = Color(0xFF166534)
    val Danger = Color(0xFFB91C1C)
    val DangerContainer = Color(0xFFFEF2F2)
    val Warning = Color(0xFFB45309)
    val WarningContainer = Color(0xFFFEF3E2)
    val SoftBlue = Color(0xFF2F7E9E)

    // 旧名字保留为「新色」的别名，避免零散调用点引用到旧脏色
    val Black = Ink
    val Yellow = Accent
    val Green = Income
    val Red = Danger
    val Blue = SoftBlue
    val Pink = Accent
    val GrayText = SubText

    // ── 深色 · 墨青 ──
    val DarkBg = Color(0xFF0D1615)
    val DarkCard = Color(0xFF15221F)
    val DarkSurfaceVariant = Color(0xFF1B2C28)
    val DarkText = Color(0xFFEAF4F1)
    val DarkSubText = Color(0xFFA6BAB4)
}

/** 主题模式：浅色 / 深色 / 跟随系统（PRD 5.8） */
enum class ThemeMode { LIGHT, DARK, SYSTEM }

/**
 * 调色板。旧字段名（border/shadow/primary/text/income/...）仍然保留，
 * 新增的是新视觉需要的语义色（onPrimary、primaryContainer、warning 等）。
 */
data class NbPalette(
    val border: Color,
    val shadow: Color,
    val bg: Color,
    val card: Color,
    val primary: Color,
    val text: Color,
    val subText: Color,
    val income: Color,
    val expense: Color,
    val danger: Color,
    val blue: Color,
    val pink: Color,
    val isDark: Boolean,
    val onPrimary: Color,
    val primaryDark: Color,
    val primaryDeep: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val surfaceVariant: Color,
    val outline: Color,
    val hint: Color,
    val accent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val incomeContainer: Color,
    val onIncomeContainer: Color,
    val dangerContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val onHero: Color,
    val onHeroMuted: Color,
    val scrim: Color
)

val LightNbPalette = NbPalette(
    border = Nb.Hairline,
    shadow = Nb.Ink,
    bg = Nb.Bg,
    card = Nb.Card,
    primary = Nb.Primary,
    text = Nb.Ink,
    subText = Nb.SubText,
    income = Nb.Income,
    expense = Nb.Ink,
    danger = Nb.Danger,
    blue = Nb.SoftBlue,
    pink = Nb.Accent,
    isDark = false,
    onPrimary = Color.White,
    primaryDark = Nb.PrimaryDark,
    primaryDeep = Nb.PrimaryDeep,
    primaryContainer = Nb.PrimaryContainer,
    onPrimaryContainer = Nb.PrimaryDark,
    surfaceVariant = Nb.SurfaceVariant,
    outline = Nb.Outline,
    hint = Nb.Hint,
    accent = Nb.Accent,
    accentContainer = Nb.AccentContainer,
    onAccentContainer = Nb.OnAccentContainer,
    incomeContainer = Nb.IncomeContainer,
    onIncomeContainer = Nb.OnIncomeContainer,
    dangerContainer = Nb.DangerContainer,
    warning = Nb.Warning,
    warningContainer = Nb.WarningContainer,
    onWarningContainer = Nb.Warning,
    heroStart = Color(0xFF0B4F49),
    heroEnd = Color(0xFF0F766E),
    onHero = Color.White,
    onHeroMuted = Color(0xFFE0F8F3),
    scrim = Color(0xB317211F)
)

val DarkNbPalette = NbPalette(
    border = Color(0xFF2A3C39),
    shadow = Color.Black,
    bg = Nb.DarkBg,
    card = Nb.DarkCard,
    primary = Color(0xFF5EEAD4),
    text = Nb.DarkText,
    subText = Nb.DarkSubText,
    income = Color(0xFF4ADE80),
    expense = Nb.DarkText,
    danger = Color(0xFFF87171),
    blue = Color(0xFF7DD3FC),
    pink = Color(0xFFFDBA8C),
    isDark = true,
    onPrimary = Color(0xFF043F3A),
    primaryDark = Color(0xFF2DD4BF),
    primaryDeep = Color(0xFF134E4A),
    primaryContainer = Color(0xFF143B36),
    onPrimaryContainer = Color(0xFF99F6E4),
    surfaceVariant = Nb.DarkSurfaceVariant,
    outline = Color(0xFF6F8A84),
    hint = Color(0xFF92A8A2),
    accent = Color(0xFFFDBA8C),
    accentContainer = Color(0xFF3B2418),
    onAccentContainer = Color(0xFFFED7AA),
    incomeContainer = Color(0xFF123524),
    onIncomeContainer = Color(0xFF86EFAC),
    dangerContainer = Color(0xFF3B1D1D),
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0xFF3A2A10),
    onWarningContainer = Color(0xFFFDE68A),
    heroStart = Color(0xFF0B4F49),
    heroEnd = Color(0xFF0F766E),
    onHero = Color(0xFFFFFFFF),
    onHeroMuted = Color(0xFFE0F8F3),
    scrim = Color(0xB3000000)
)

val LocalNb = staticCompositionLocalOf { LightNbPalette }

/** 在 Composable 里取当前调色板：`val nb = NbTheme.colors` */
object NbTheme {
    val colors: NbPalette
        @Composable get() = LocalNb.current
}

/** 根据主题模式挑调色板（纯函数，方便测试） */
fun paletteFor(mode: ThemeMode, systemDark: Boolean): NbPalette = when (mode) {
    ThemeMode.LIGHT -> LightNbPalette
    ThemeMode.DARK -> DarkNbPalette
    ThemeMode.SYSTEM -> if (systemDark) DarkNbPalette else LightNbPalette
}

/**
 * 字体阶梯：中文走系统 Noto Sans CJK / 黑体，数字用等宽数字特性，
 * 四档字重 400 / 500 / 600 / 700 为主，不再用 800 特粗。
 */
val NbFont: FontFamily = FontFamily.SansSerif

object NbType {
    val hero = TextStyle(fontFamily = NbFont, fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, fontFeatureSettings = "tnum")
    val pageTitle = TextStyle(fontFamily = NbFont, fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
    val sectionTitle = TextStyle(fontFamily = NbFont, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val cardTitle = TextStyle(fontFamily = NbFont, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontFamily = NbFont, fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal)
    val bodyMedium = TextStyle(fontFamily = NbFont, fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    val sub = TextStyle(fontFamily = NbFont, fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal)
    val label = TextStyle(fontFamily = NbFont, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val nav = TextStyle(fontFamily = NbFont, fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val button = TextStyle(fontFamily = NbFont, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val amount = TextStyle(fontFamily = NbFont, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    val metric = TextStyle(fontFamily = NbFont, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
    val overline = TextStyle(fontFamily = NbFont, fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp)
}

private val NbTypography = Typography(
    displayLarge = NbType.hero,
    displayMedium = NbType.hero,
    displaySmall = NbType.pageTitle,
    headlineLarge = NbType.pageTitle,
    headlineMedium = NbType.pageTitle,
    headlineSmall = NbType.sectionTitle,
    titleLarge = NbType.sectionTitle,
    titleMedium = NbType.cardTitle,
    titleSmall = NbType.bodyMedium,
    bodyLarge = NbType.body,
    bodyMedium = NbType.sub,
    bodySmall = NbType.label,
    labelLarge = NbType.button,
    labelMedium = NbType.label,
    labelSmall = NbType.nav
)

/** 常用形状：普通卡片 20、紧凑卡片/图标格 16、按钮和输入 14、胶囊 50。 */
object NbShape {
    val card = RoundedCornerShape(20.dp)
    val compact = RoundedCornerShape(16.dp)
    val button = RoundedCornerShape(14.dp)
    val input = RoundedCornerShape(14.dp)
    val cell = RoundedCornerShape(16.dp)
    val pill = RoundedCornerShape(50)
    val hero = RoundedCornerShape(24.dp)
}

private val NbShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

/** 字号阶梯：保留旧字段名，数值更新为新视觉规范。 */
object NbTextSize {
    val hero = 40
    val title = 26
    val button = 15
    val body = 15
    val amount = 18
    val caption = 12
}

/**
 * 全 App 唯一主题入口。
 * 除了自己的 NbPalette，还把 Material3 的 ColorScheme / Typography / Shapes 一起接管，
 * 这样 AlertDialog、DatePickerDialog、TextButton 等系统组件也会呈现同一套松石青视觉，
 * 不会漏出默认的紫色 Material 皮肤。
 */
@Composable
fun XiaoTTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val c = paletteFor(mode, isSystemInDarkTheme())
    val scheme = if (c.isDark) {
        darkColorScheme(
            primary = c.primary, onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
            secondary = c.accent, onSecondary = c.onPrimary, secondaryContainer = c.accentContainer, onSecondaryContainer = c.onAccentContainer,
            tertiary = c.blue, onTertiary = c.onPrimary, tertiaryContainer = c.surfaceVariant, onTertiaryContainer = c.text,
            error = c.danger, onError = c.onPrimary, errorContainer = c.dangerContainer, onErrorContainer = c.text,
            background = c.bg, onBackground = c.text, surface = c.card, onSurface = c.text,
            surfaceVariant = c.surfaceVariant, onSurfaceVariant = c.subText,
            outline = c.outline, outlineVariant = c.border, scrim = c.scrim,
            surfaceContainerLowest = c.bg, surfaceContainerLow = c.card, surfaceContainer = c.card,
            surfaceContainerHigh = c.card, surfaceContainerHighest = c.surfaceVariant,
            inverseSurface = c.text, inverseOnSurface = c.bg, inversePrimary = c.primaryDark
        )
    } else {
        lightColorScheme(
            primary = c.primary, onPrimary = c.onPrimary,
            primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
            secondary = c.accent, onSecondary = c.text, secondaryContainer = c.accentContainer, onSecondaryContainer = c.onAccentContainer,
            tertiary = c.blue, onTertiary = c.onPrimary, tertiaryContainer = c.surfaceVariant, onTertiaryContainer = c.text,
            error = c.danger, onError = c.onPrimary, errorContainer = c.dangerContainer, onErrorContainer = c.text,
            background = c.bg, onBackground = c.text, surface = c.card, onSurface = c.text,
            surfaceVariant = c.surfaceVariant, onSurfaceVariant = c.subText,
            outline = c.outline, outlineVariant = c.border, scrim = c.scrim,
            surfaceContainerLowest = c.card, surfaceContainerLow = c.card, surfaceContainer = c.card,
            surfaceContainerHigh = c.card, surfaceContainerHighest = c.surfaceVariant,
            inverseSurface = c.text, inverseOnSurface = c.card, inversePrimary = c.primary
        )
    }
    CompositionLocalProvider(LocalNb provides c) {
        MaterialTheme(
            colorScheme = scheme,
            typography = NbTypography,
            shapes = NbShapes,
            content = content
        )
    }
}
