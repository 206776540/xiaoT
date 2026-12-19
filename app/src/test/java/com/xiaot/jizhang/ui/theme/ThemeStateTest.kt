package com.xiaot.jizhang.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 主题设置的读写转换测试。
 * 对应 PRD 5.8 / 验收 I1、I2。
 */
class ThemeStateTest {

    @Test
    fun `保存成字符串再读回来不丢`() {
        ThemeMode.values().forEach { m ->
            val s = ThemeState.toStringValue(m)
            assertEquals(m, ThemeState.fromString(s))
        }
    }

    @Test
    fun `存的是枚举名`() {
        assertEquals("LIGHT", ThemeState.toStringValue(ThemeMode.LIGHT))
        assertEquals("DARK", ThemeState.toStringValue(ThemeMode.DARK))
        assertEquals("SYSTEM", ThemeState.toStringValue(ThemeMode.SYSTEM))
    }

    @Test
    fun `小写也能认`() {
        assertEquals(ThemeMode.DARK, ThemeState.fromString("dark"))
    }

    @Test
    fun `没存过时默认跟随系统`() {
        assertEquals(ThemeMode.SYSTEM, ThemeState.fromString(null))
    }

    @Test
    fun `存了脏数据也退回跟随系统而不是崩溃`() {
        assertEquals(ThemeMode.SYSTEM, ThemeState.fromString("随便什么"))
        assertEquals(ThemeMode.SYSTEM, ThemeState.fromString(""))
    }

    @Test
    fun `设置主题会影响调色板`() {
        ThemeState.set(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, ThemeState.mode)
        // 深色模式用亮松石青主色 + 墨青细边，不再沿用旧版亮黄描边
        assertEquals(DarkNbPalette.primary, paletteFor(ThemeState.mode, systemDark = false).primary)
        assertEquals(DarkNbPalette.border, paletteFor(ThemeState.mode, systemDark = false).border)

        ThemeState.set(ThemeMode.LIGHT)
        assertEquals(LightNbPalette.primary, paletteFor(ThemeState.mode, systemDark = true).primary)
        assertEquals(LightNbPalette.border, paletteFor(ThemeState.mode, systemDark = true).border)
    }
}
