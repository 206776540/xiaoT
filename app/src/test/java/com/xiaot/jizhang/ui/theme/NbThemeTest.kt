package com.xiaot.jizhang.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「晨雾青 · 柔光账本」主题测试。
 *
 * 旧版是粗黑描边 + 硬阴影 + 按下位移；新版统一成松石青主色、细边柔和卡片。
 * 这些测试锁住三件事：两套调色板各自正确、深色模式不会退回刺眼旧配色、
 * 字体层级不超过四档字重（不再用 ExtraBold）。
 */
class NbThemeTest {

    @Test
    fun `浅色模式的主色是松石青`() {
        assertEquals(Color(0xFF0F766E), LightNbPalette.primary)
        assertEquals(Color(0xFF115E59), LightNbPalette.primaryDark)
        assertEquals(Color(0xFFE6F4F1), LightNbPalette.primaryContainer)
        assertFalse(LightNbPalette.isDark)
    }

    @Test
    fun `深色模式的描边和阴影不再是旧版的亮黄`() {
        // 旧版深色把描边/阴影换成亮黄；新版统一用墨青底 + 柔和深边，亮黄会刺眼。
        assertNotEquals(Nb.Yellow, DarkNbPalette.border)
        assertNotEquals(Nb.Yellow, DarkNbPalette.shadow)
        assertEquals(Color(0xFF2A3C39), DarkNbPalette.border)
        assertEquals(Color.Black, DarkNbPalette.shadow)
        assertTrue(DarkNbPalette.isDark)
    }

    @Test
    fun `主色在两种模式下亮度分开`() {
        // 浅色用深松石青压在白底上，深色用亮松石青压在墨青底上，两边都能读清。
        assertEquals(Color(0xFF0F766E), LightNbPalette.primary)
        assertEquals(Color(0xFF5EEAD4), DarkNbPalette.primary)
        assertNotEquals(LightNbPalette.primary, DarkNbPalette.primary)
    }

    @Test
    fun `收入在浅深两套都是绿色但深浅不同`() {
        assertEquals(Color(0xFF15803D), LightNbPalette.income)
        assertEquals(Color(0xFF4ADE80), DarkNbPalette.income)
    }

    @Test
    fun `选浅色模式时忽略系统深色`() {
        val p = paletteFor(ThemeMode.LIGHT, systemDark = true)
        assertFalse(p.isDark)
        assertEquals(Color(0xFF0F766E), p.primary)
        assertEquals(Nb.Hairline, p.border)
    }

    @Test
    fun `选深色模式时忽略系统浅色`() {
        val p = paletteFor(ThemeMode.DARK, systemDark = false)
        assertTrue(p.isDark)
        assertEquals(Color(0xFF5EEAD4), p.primary)
        assertEquals(Color(0xFF2A3C39), p.border)
    }

    @Test
    fun `跟随系统_系统深色时用深色`() {
        assertTrue(paletteFor(ThemeMode.SYSTEM, systemDark = true).isDark)
    }

    @Test
    fun `跟随系统_系统浅色时用浅色`() {
        assertFalse(paletteFor(ThemeMode.SYSTEM, systemDark = false).isDark)
    }

    @Test
    fun `主题模式有三种`() {
        assertEquals(3, ThemeMode.values().size)
    }

    @Test
    fun `三个核心参数符合新设计规范`() {
        // 新版：细边 1dp、普通阴影档位 4dp、轻阴影 2dp；不再用 3dp 粗黑线。
        assertEquals(1f, Nb.BorderWidth.value, 0.001f)
        assertEquals(4f, Nb.ShadowOffset.value, 0.001f)
        assertEquals(2f, Nb.ShadowOffsetLight.value, 0.001f)
    }

    @Test
    fun `深色模式背景不是纯黑也不是纯白`() {
        assertNotEquals(Color.Black, DarkNbPalette.bg)
        assertNotEquals(Color.White, DarkNbPalette.bg)
    }

    @Test
    fun `字体层级不再使用八百特粗`() {
        val weights = listOf(
            NbType.hero, NbType.pageTitle, NbType.sectionTitle, NbType.cardTitle,
            NbType.body, NbType.bodyMedium, NbType.sub, NbType.label, NbType.nav,
            NbType.button, NbType.amount, NbType.metric, NbType.overline
        ).mapNotNull { it.fontWeight }
        assertTrue(weights.isNotEmpty())
        assertTrue("全部字重必须在 400..700 之间", weights.all { it.weight in 400..700 })
        assertFalse(weights.contains(FontWeight.ExtraBold))
        assertFalse(weights.contains(FontWeight.Black))
    }

    @Test
    fun `主题源码已经接入柔和色板和形状不用旧硬阴影`() {
        val candidates = listOf(
            File("src/main/java/com/xiaot/jizhang/ui/theme/NbTheme.kt"),
            File("app/src/main/java/com/xiaot/jizhang/ui/theme/NbTheme.kt")
        )
        val src = candidates.firstOrNull { it.isFile }?.readText() ?: error("找不到 NbTheme.kt")
        assertTrue(src.contains("lightColorScheme("))
        assertTrue(src.contains("darkColorScheme("))
        assertTrue(src.contains("primary = c.primary"))
        assertTrue(src.contains("background = c.bg"))
        assertTrue(src.contains("surface = c.card"))
        assertFalse("主主题里不能再出现旧粗黑常量", src.contains("val BrutalBlack"))
    }
}
