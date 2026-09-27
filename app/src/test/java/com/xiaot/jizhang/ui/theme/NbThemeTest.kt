package com.xiaot.jizhang.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新粗野风主题测试。
 *
 * 重点验证 PRD 附录 A.3 那条「深色模式的坑」：
 * 粗野风在深色下黑描边会消失，所以描边和硬阴影必须一起换成亮黄。
 */
class NbThemeTest {

    @Test
    fun `浅色模式的描边和阴影都是砖块黑`() {
        assertEquals(Nb.Black, LightNbPalette.border)
        assertEquals(Nb.Black, LightNbPalette.shadow)
        assertFalse(LightNbPalette.isDark)
    }

    @Test
    fun `深色模式的描边和阴影必须换成亮黄`() {
        // 这条就是那个「坑」：不能还是黑色，否则边框在深色背景上看不见
        assertEquals(Nb.Yellow, DarkNbPalette.border)
        assertEquals(Nb.Yellow, DarkNbPalette.shadow)
        assertNotEquals(Nb.Black, DarkNbPalette.border)
        assertTrue(DarkNbPalette.isDark)
    }

    @Test
    fun `主色在两种模式下都是亮黄`() {
        assertEquals(Nb.Yellow, LightNbPalette.primary)
        assertEquals(Nb.Yellow, DarkNbPalette.primary)
    }

    @Test
    fun `收入在两种模式下都是绿色`() {
        assertEquals(Nb.Green, LightNbPalette.income)
        assertEquals(Nb.Green, DarkNbPalette.income)
    }

    @Test
    fun `选浅色模式时忽略系统深色`() {
        val p = paletteFor(ThemeMode.LIGHT, systemDark = true)
        assertFalse(p.isDark)
        assertEquals(Nb.Black, p.border)
    }

    @Test
    fun `选深色模式时忽略系统浅色`() {
        val p = paletteFor(ThemeMode.DARK, systemDark = false)
        assertTrue(p.isDark)
        assertEquals(Nb.Yellow, p.border)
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
    fun `三个核心参数符合设计规范`() {
        // PRD 附录 A.2：描边 3、硬阴影偏移 4
        assertEquals(3f, Nb.BorderWidth.value, 0.001f)
        assertEquals(4f, Nb.ShadowOffset.value, 0.001f)
    }

    @Test
    fun `深色模式背景不是纯黑也不是纯白`() {
        assertNotEquals(androidx.compose.ui.graphics.Color.Black, DarkNbPalette.bg)
        assertNotEquals(androidx.compose.ui.graphics.Color.White, DarkNbPalette.bg)
    }
}
