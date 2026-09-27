package com.xiaot.jizhang.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 金额与计算器测试。
 *
 * 重点验证 PRD 7.2 第 3 条：金额全程用「分」的整数运算，
 * 绝不出现浮点误差（0.1 + 0.2 必须正好是 0.30）。
 */
class MoneyTest {

    // ---------- 格式化 ----------

    @Test
    fun `0分格式化为0点00`() {
        assertEquals("0.00", Money.formatCents(0))
    }

    @Test
    fun `5600分格式化为56点00`() {
        assertEquals("56.00", Money.formatCents(5600))
    }

    @Test
    fun `5分格式化为0点05`() {
        assertEquals("0.05", Money.formatCents(5))
    }

    @Test
    fun `50分格式化为0点50`() {
        assertEquals("0.50", Money.formatCents(50))
    }

    @Test
    fun `100000分带千分位`() {
        assertEquals("1,000.00", Money.formatCents(100000))
    }

    @Test
    fun `大额带千分位`() {
        assertEquals("1,234,567.89", Money.formatCents(123456789))
    }

    @Test
    fun `负数金额`() {
        assertEquals("-28.00", Money.formatCents(-2800))
    }

    @Test
    fun `负数带千分位`() {
        assertEquals("-1,234,567.89", Money.formatCents(-123456789))
    }

    @Test
    fun `带符号的收入显示加号`() {
        assertEquals("+56.00", Money.formatSigned(5600, isIncome = true))
    }

    @Test
    fun `带符号的支出显示减号`() {
        assertEquals("-56.00", Money.formatSigned(5600, isIncome = false))
    }

    @Test
    fun `带货币符号`() {
        assertEquals("¥128.00", Money.formatWithSymbol(12800))
    }

    // ---------- 解析 ----------

    @Test
    fun `解析整数金额`() {
        assertEquals(5600L, Money.parseToCents("56"))
    }

    @Test
    fun `解析一位小数`() {
        assertEquals(5650L, Money.parseToCents("56.5"))
    }

    @Test
    fun `解析两位小数`() {
        assertEquals(5655L, Money.parseToCents("56.55"))
    }

    @Test
    fun `解析负数`() {
        assertEquals(-5600L, Money.parseToCents("-56"))
    }

    @Test
    fun `解析空串返回null`() {
        assertNull(Money.parseToCents(""))
    }

    @Test
    fun `解析超过两位小数返回null`() {
        assertNull(Money.parseToCents("56.555"))
    }

    // ---------- 计算器 ----------

    @Test
    fun `加法`() {
        assertEquals(5600L, Calculator.evaluateCents("21+35"))
    }

    @Test
    fun `减法`() {
        assertEquals(7000L, Calculator.evaluateCents("100-30"))
    }

    @Test
    fun `连续加减`() {
        assertEquals(6000L, Calculator.evaluateCents("100-30-10"))
    }

    @Test
    fun `单个负数`() {
        assertEquals(-500L, Calculator.evaluateCents("-5"))
    }

    @Test
    fun `带小数点的加法`() {
        assertEquals(5655L, Calculator.evaluateCents("21.55+35"))
    }

    /** 这条最重要：证明不会出现 0.1 + 0.2 = 0.30000000000000004 */
    @Test
    fun `浮点陷阱_0点1加0点2必须正好等于0点30`() {
        val cents = Calculator.evaluateCents("0.1+0.2")
        assertEquals(30L, cents)
        assertEquals("0.30", Money.formatCents(cents!!))
    }

    @Test
    fun `结尾是运算符返回null`() {
        assertNull(Calculator.evaluateCents("21+"))
    }

    @Test
    fun `连续运算符返回null`() {
        assertNull(Calculator.evaluateCents("21++35"))
    }

    @Test
    fun `只有运算符返回null`() {
        assertNull(Calculator.evaluateCents("+"))
    }

    @Test
    fun `空表达式返回null`() {
        assertNull(Calculator.evaluateCents(""))
    }

    @Test
    fun `三位小数返回null`() {
        assertNull(Calculator.evaluateCents("1.234"))
    }

    @Test
    fun `非法字符返回null`() {
        assertNull(Calculator.evaluateCents("abc"))
    }

    @Test
    fun `前后空格会被忽略`() {
        assertEquals(5600L, Calculator.evaluateCents("  21+35  "))
    }

    @Test
    fun `纯数字转分`() {
        assertEquals(5600L, Calculator.centsOfNumber("56"))
        assertEquals(5650L, Calculator.centsOfNumber("56.5"))
        assertEquals(5655L, Calculator.centsOfNumber("56.55"))
        assertEquals(0L, Calculator.centsOfNumber("0"))
    }

    @Test
    fun `省略整数部分的写法也认`() {
        // ".5" 当作 0.5 元 = 50 分
        assertEquals(50L, Calculator.centsOfNumber(".5"))
    }

    @Test
    fun `非法数字串转分返回null`() {
        assertNull(Calculator.centsOfNumber(""))
        assertNull(Calculator.centsOfNumber("."))
        assertNull(Calculator.centsOfNumber("1.2.3"))
        assertNull(Calculator.centsOfNumber("5a"))
        assertNull(Calculator.centsOfNumber("1.234"))
    }
}
