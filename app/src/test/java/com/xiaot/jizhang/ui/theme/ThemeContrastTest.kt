package com.xiaot.jizhang.ui.theme

import androidx.compose.ui.graphics.Color
import java.util.Locale
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 视觉规范里「可读性」不是形容词，而是可以算出来的数字。
 *
 * WCAG 2.x 相对亮度公式：
 *   1. 每个 sRGB 通道除以 255，小于等于 0.04045 时按 c/12.92 线性化，否则 ((c+0.055)/1.055)^2.4
 *   2. L = 0.2126 R + 0.7152 G + 0.0722 B
 *   3. 对比度 = (较亮 L + 0.05) / (较暗 L + 0.05)
 * 正文文字要求 ≥ 4.5:1；大号文字与图形边界要求 ≥ 3:1。
 */
class ThemeContrastTest {

    private fun linear(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(c: Color): Double =
        0.2126 * linear(c.red) + 0.7152 * linear(c.green) + 0.0722 * linear(c.blue)

    private fun ratio(fg: Color, bg: Color): Double {
        val a = luminance(fg)
        val b = luminance(bg)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun readable(scene: String, fg: Color, bg: Color, min: Double = 4.5) {
        val r = ratio(fg, bg)
        assertTrue(
            String.format(Locale.ROOT, "%s 对比度 %.2f < %.1f", scene, r, min),
            r >= min
        )
    }

    @Test
    fun `浅色模式所有正文和控件文字达到 AA`() {
        val p = LightNbPalette
        readable("正文/画布", p.text, p.bg)
        readable("正文/卡片", p.text, p.card)
        readable("次级文字/画布", p.subText, p.bg)
        readable("次级文字/卡片", p.subText, p.card)
        readable("次级文字/浅底", p.subText, p.surfaceVariant)
        readable("占位文字/卡片", p.hint, p.card)
        readable("占位文字/画布", p.hint, p.bg)
        readable("占位文字/输入框底", p.hint, p.surfaceVariant)
        readable("主色文字/画布", p.primary, p.bg)
        readable("主色文字/卡片", p.primary, p.card)
        readable("主色文字/浅青底", p.primary, p.primaryContainer)
        readable("主按钮白字/主色", p.onPrimary, p.primary)
        readable("浅青底文字", p.onPrimaryContainer, p.primaryContainer)
        readable("收入绿字/卡片", p.income, p.card)
        readable("收入绿字/画布", p.income, p.bg)
        readable("收入标签", p.onIncomeContainer, p.incomeContainer)
        readable("危险红字/卡片", p.danger, p.card)
        readable("危险红字/画布", p.danger, p.bg)
        readable("危险红字/浅红底", p.danger, p.dangerContainer)
        readable("危险红底白字", p.onPrimary, p.danger)
        readable("暖杏标签文字", p.onAccentContainer, p.accentContainer)
        readable("暖杏强调字/卡片", p.onAccentContainer, p.card)
        readable("提醒字/浅黄底", p.warning, p.warningContainer)
        readable("提醒字/卡片", p.warning, p.card)
        readable("深青卡白字/起点", p.onHero, p.heroStart)
        readable("深青卡白字/终点", p.onHero, p.heroEnd)
        readable("深青卡次文字/起点", p.onHeroMuted, p.heroStart)
        readable("深青卡次文字/终点", p.onHeroMuted, p.heroEnd)
        readable("蓝色数据/卡片", p.blue, p.card)
    }

    @Test
    fun `深色模式所有正文和控件文字达到 AA`() {
        val p = DarkNbPalette
        readable("正文/画布", p.text, p.bg)
        readable("正文/卡片", p.text, p.card)
        readable("次级文字/画布", p.subText, p.bg)
        readable("次级文字/卡片", p.subText, p.card)
        readable("次级文字/浅底", p.subText, p.surfaceVariant)
        readable("占位文字/卡片", p.hint, p.card)
        readable("占位文字/画布", p.hint, p.bg)
        readable("占位文字/输入框底", p.hint, p.surfaceVariant)
        readable("主色文字/画布", p.primary, p.bg)
        readable("主色文字/卡片", p.primary, p.card)
        readable("主色文字/浅青底", p.primary, p.primaryContainer)
        readable("主按钮深字/亮松石", p.onPrimary, p.primary)
        readable("浅青底文字", p.onPrimaryContainer, p.primaryContainer)
        readable("收入绿字/卡片", p.income, p.card)
        readable("收入绿字/画布", p.income, p.bg)
        readable("收入标签", p.onIncomeContainer, p.incomeContainer)
        readable("危险红字/卡片", p.danger, p.card)
        readable("危险红字/画布", p.danger, p.bg)
        readable("危险红字/浅红底", p.danger, p.dangerContainer)
        readable("暖杏标签文字", p.onAccentContainer, p.accentContainer)
        readable("暖杏强调字/卡片", p.onAccentContainer, p.card)
        readable("提醒字/浅黄底", p.warning, p.warningContainer)
        readable("提醒字/卡片", p.warning, p.card)
        readable("深青卡白字/起点", p.onHero, p.heroStart)
        readable("深青卡白字/终点", p.onHero, p.heroEnd)
        readable("深青卡次文字/起点", p.onHeroMuted, p.heroStart)
        readable("深青卡次文字/终点", p.onHeroMuted, p.heroEnd)
        readable("蓝色数据/卡片", p.blue, p.card)
        readable("暖杏图表色/卡片", p.accent, p.card, 3.0)
    }

    @Test
    fun `输入轮廓在两种模式下都达到图形对比度 3 比 1`() {
        val l = LightNbPalette
        val d = DarkNbPalette
        readable("浅色轮廓/卡片", l.outline, l.card, 3.0)
        readable("浅色轮廓/画布", l.outline, l.bg, 3.0)
        readable("浅色轮廓/浅底", l.outline, l.surfaceVariant, 3.0)
        readable("深色轮廓/卡片", d.outline, d.card, 3.0)
        readable("深色轮廓/画布", d.outline, d.bg, 3.0)
        readable("深色轮廓/浅底", d.outline, d.surfaceVariant, 3.0)
    }

    @Test
    fun `图表用的五个分类色在卡片上都看得清`() {
        val light = LightNbPalette
        listOf(light.primary, light.income, light.blue, light.onAccentContainer, light.danger).forEach {
            readable("浅色图表色/卡片", it, light.card, 3.0)
        }
        val dark = DarkNbPalette
        listOf(dark.primary, dark.income, dark.blue, dark.onAccentContainer, dark.danger).forEach {
            readable("深色图表色/卡片", it, dark.card, 3.0)
        }
    }

    @Test
    fun `旧版两种不达标的组合已修正`() {
        // 回归锁：旧版浅色 danger #DC2626 在浅红底上只有 4.41；旧版 onHeroMuted 在 heroEnd 上只有 4.24。
        assertTrue(ratio(Color(0xFFB91C1C), Color(0xFFFEF2F2)) >= 4.5)
        assertTrue(ratio(Color(0xFFE0F8F3), Color(0xFF0F766E)) >= 4.5)
        assertTrue(ratio(LightNbPalette.danger, LightNbPalette.dangerContainer) >= 4.5)
        assertTrue(ratio(LightNbPalette.onHeroMuted, LightNbPalette.heroEnd) >= 4.5)
        assertTrue(ratio(DarkNbPalette.onHeroMuted, DarkNbPalette.heroEnd) >= 4.5)
    }
}
