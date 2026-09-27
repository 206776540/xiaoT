package com.xiaot.jizhang.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索条件解析测试（需求 9）。
 *
 * 两件事最容易出错，这里重点盯：
 *  1. 什么样的输入算"金额"（搜 "28" 应该能找到 28 元的账）
 *  2. LIKE 的通配符必须转义（搜 "50%" 不能被当成"以 50 开头"）
 */
class SearchQueryTest {

    private fun parse(s: String) = SearchQueryParser.parse(s)

    // ==================== 文本 ====================

    @Test
    fun `普通文字按原样保留`() {
        val q = parse("午饭")
        assertEquals("午饭", q.text)
        assertNull(q.amountCents)
        assertFalse(q.isEmpty)
    }

    @Test
    fun `首尾空格被去掉`() {
        assertEquals("午饭", parse("  午饭  ").text)
    }

    @Test
    fun `原始输入也留着`() {
        assertEquals("  午饭  ", parse("  午饭  ").raw)
    }

    @Test
    fun `空输入算空查询`() {
        assertTrue(parse("").isEmpty)
        assertTrue(parse("   ").isEmpty)
        assertTrue(parse("\n\t").isEmpty)
    }

    @Test
    fun `只有货币符号也算空查询`() {
        assertTrue(parse("¥").isEmpty)
        assertTrue(parse("￥  ").isEmpty)
    }

    @Test
    fun `英文原样保留`() {
        assertEquals("Coffee", parse("Coffee").text)
    }

    // ---------- 金额识别 ----------

    @Test
    fun `纯整数当成金额`() {
        val q = parse("28")
        assertEquals(2800L, q.amountCents)
        assertEquals("28", q.text)
    }

    @Test
    fun `一位小数当成金额`() {
        assertEquals(2850L, parse("28.5").amountCents)
    }

    @Test
    fun `两位小数当成金额`() {
        assertEquals(2850L, parse("28.50").amountCents)
    }

    @Test
    fun `三分钱也能当金额`() {
        assertEquals(3L, parse("0.03").amountCents)
    }

    @Test
    fun `带货币符号的数字也认`() {
        assertEquals(2800L, parse("¥28").amountCents)
        assertEquals(2800L, parse("￥28").amountCents)
        assertEquals(2800L, parse("$28").amountCents)
    }

    @Test
    fun `数字两边有空格也认`() {
        assertEquals(2800L, parse("  ¥ 28  ").amountCents)
    }

    /** 超过两位小数就不是金额了，可能是备注里的一段数字 */
    @Test
    fun `三位小数不算金额`() {
        assertNull(parse("28.567").amountCents)
        assertEquals("28.567", parse("28.567").text)
    }

    @Test
    fun `数字里混了别的字符不算金额`() {
        assertNull(parse("28元").amountCents)
        assertNull(parse("午饭28").amountCents)
        assertNull(parse("2a8").amountCents)
        assertNull(parse("28-3").amountCents)
        assertNull(parse("-28").amountCents)
    }

    @Test
    fun `只有一个点不算金额`() {
        assertNull(parse(".").amountCents)
        assertNull(parse("28.").amountCents)
    }

    /** 金额为 0 的账目不可能存在（保存时会拦掉），所以 0 只当文本搜 */
    @Test
    fun `零不算金额但仍然是文本`() {
        val q = parse("0")
        assertNull(q.amountCents)
        assertEquals("0", q.text)
        assertFalse(q.isEmpty)
    }

    @Test
    fun `超长数字不会炸`() {
        val q = parse("99999999999999999999")
        assertNull(q.amountCents)
        assertEquals("99999999999999999999", q.text)
    }

    // ==================== LIKE 模式 ====================

    @Test
    fun `模式串两头加百分号`() {
        assertEquals("%午饭%", parse("午饭").likePattern)
    }

    /** 关键：用户打的 % 是普通字符，不能当通配符 */
    @Test
    fun `百分号被转义`() {
        assertEquals("50\\%", SearchQueryParser.escapeLike("50%"))
        assertEquals("%50\\%%", parse("50%").likePattern)
    }

    @Test
    fun `下划线被转义`() {
        assertEquals("a\\_b", SearchQueryParser.escapeLike("a_b"))
    }

    @Test
    fun `反斜杠本身被转义`() {
        assertEquals("a\\\\b", SearchQueryParser.escapeLike("a\\b"))
    }

    /** 顺序很重要：反斜杠必须先换，否则会把后面加的转义符再转一遍 */
    @Test
    fun `反斜杠和通配符混在一起也不会转乱`() {
        // 输入： \%  （一个反斜杠 + 一个百分号）
        // 期望： \\\%（反斜杠转成两个，百分号前面加一个）
        assertEquals("\\\\\\%", SearchQueryParser.escapeLike("\\%"))
    }

    @Test
    fun `普通文字不会被转义`() {
        assertEquals("午饭 12.5", SearchQueryParser.escapeLike("午饭 12.5"))
        assertEquals("abc", SearchQueryParser.escapeLike("abc"))
    }

    @Test
    fun `中文和表情不会被动`() {
        assertEquals("🍚午饭", SearchQueryParser.escapeLike("🍚午饭"))
    }

    @Test
    fun `转义符是反斜杠`() {
        assertEquals('\\', SearchQueryParser.ESCAPE_CHAR)
    }

    @Test
    fun `空文本的模式串是两个百分号`() {
        assertEquals("%%", SearchQueryParser.escapeLike("").let { "%" + it + "%" })
    }

    // ==================== 组合 ====================

    @Test
    fun `金额查询的文本和金额都有`() {
        val q = parse("¥ 88.80")
        assertEquals(8880L, q.amountCents)
        assertEquals("88.80", q.text)
    }

    @Test
    fun `数字模式串也能正常拼`() {
        assertEquals("%28%", parse("28").likePattern)
    }

    @Test
    fun `大额金额`() {
        assertEquals(123456789L, parse("1234567.89").amountCents)
    }
}
