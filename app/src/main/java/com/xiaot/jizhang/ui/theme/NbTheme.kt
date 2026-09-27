package com.xiaot.jizhang.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 新粗野风（Neubrutalism）设计令牌。
 *
 * 四个特征（PRD 附录 A）：
 *   1. 粗黑描边      2. 硬阴影（实心、不模糊）   3. 高饱和纯色、拒绝渐变   4. 按下会位移
 */
object Nb {
    /** 三个核心参数（PRD 附录 A.2） */
    val BorderWidth: Dp = 3.dp
    val ShadowOffset: Dp = 4.dp

    /** 「中等粗野」用细一档的阴影，给相册照片、图表容器 */
    val ShadowOffsetLight: Dp = 2.dp

    val Black = Color(0xFF111111)
    val Yellow = Color(0xFFFFD93D)
    val Bg = Color(0xFFFFFBF0)
    val Card = Color(0xFFFFFFFF)
    val Green = Color(0xFF6BCB77)
    val Red = Color(0xFFFF5252)
    val Blue = Color(0xFF4D96FF)
    val Pink = Color(0xFFFF8FB1)
    val GrayText = Color(0xFF6B6B6B)

    val DarkBg = Color(0xFF1A1A1A)
    val DarkCard = Color(0xFF262626)
    val DarkText = Color(0xFFF5F5F5)
    val DarkSubText = Color(0xFFAAAAAA)
}

/** 主题模式：浅色 / 深色 / 跟随系统（PRD 5.8） */
enum class ThemeMode { LIGHT, DARK, SYSTEM }

/**
 * 调色板。
 *
 * 【关键】深色模式下，粗野风的黑描边会消失，所以描边和硬阴影要一起换成亮黄
 * （PRD 附录 A.3 明确要求）。这是深色模式的坑，已在测试里覆盖。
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
    val isDark: Boolean
)

val LightNbPalette = NbPalette(
    border = Nb.Black,
    shadow = Nb.Black,
    bg = Nb.Bg,
    card = Nb.Card,
    primary = Nb.Yellow,
    text = Nb.Black,
    subText = Nb.GrayText,
    income = Nb.Green,
    expense = Nb.Black,
    danger = Nb.Red,
    blue = Nb.Blue,
    pink = Nb.Pink,
    isDark = false
)

val DarkNbPalette = NbPalette(
    border = Nb.Yellow,
    shadow = Nb.Yellow,
    bg = Nb.DarkBg,
    card = Nb.DarkCard,
    primary = Nb.Yellow,
    text = Nb.DarkText,
    subText = Nb.DarkSubText,
    income = Nb.Green,
    expense = Nb.DarkText,
    danger = Nb.Red,
    blue = Nb.Blue,
    pink = Nb.Pink,
    isDark = true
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

@Composable
fun XiaoTTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val palette = paletteFor(mode, isSystemInDarkTheme())
    CompositionLocalProvider(LocalNb provides palette) {
        MaterialTheme(
            colorScheme = if (palette.isDark) darkColorScheme() else lightColorScheme(),
            content = content
        )
    }
}

/** 常用形状 */
object NbShape {
    val card = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    val button = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    val cell = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    val pill = androidx.compose.foundation.shape.RoundedCornerShape(50)
}

/** 字号阶梯（PRD 附录 A.4） */
object NbTextSize {
    val hero = 32
    val title = 22
    val button = 18
    val body = 16
    val amount = 18
    val caption = 13
}
