package com.xiaot.jizhang.ui.record

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 记账键盘输入逻辑测试。
 * 这些规则直接决定「3 秒记一笔」好不好用，所以逐条覆盖。
 */
class KeypadLogicTest {

    // ---------- 数字 ----------

    @Test
    fun `输入数字累加`() {
        var e = ""
        e = KeypadLogic.pressDigit(e, '2')
        e = KeypadLogic.pressDigit(e, '8')
        assertEquals("28", e)
    }

    @Test
    fun `前导零会被替换掉`() {
        var e = KeypadLogic.pressDigit("", '0')
        assertEquals("0", e)
        e = KeypadLogic.pressDigit(e, '5')
        assertEquals("5", e)
    }

    @Test
    fun `一直按0还是0`() {
        var e = ""
        repeat(3) { e = KeypadLogic.pressDigit(e, '0') }
        assertEquals("0", e)
    }

    // ---------- 小数点 ----------

    @Test
    fun `小数点只能有一个`() {
        var e = KeypadLogic.pressDigit("", '2')
        e = KeypadLogic.pressDot(e)
        e = KeypadLogic.pressDigit(e, '5')
        assertEquals("2.5", e)
        e = KeypadLogic.pressDot(e)
        assertEquals("2.5", e)   // 第二个小数点无效
    }

    @Test
    fun `最多两位小数`() {
        var e = "2."
        e = KeypadLogic.pressDigit(e, '5')
        e = KeypadLogic.pressDigit(e, '5')
        assertEquals("2.55", e)
        e = KeypadLogic.pressDigit(e, '5')   // 第三位无效
        assertEquals("2.55", e)
    }

    @Test
    fun `空的时候按小数点会补0`() {
        assertEquals("0.", KeypadLogic.pressDot(""))
    }

    @Test
    fun `整数位数有上限`() {
        var e = ""
        repeat(12) { e = KeypadLogic.pressDigit(e, '9') }
        assertEquals("999999999", e)   // 只留 9 位
    }

    // ---------- 运算符 ----------

    @Test
    fun `点加号`() {
        assertEquals("21+", KeypadLogic.pressOperator("21", '+'))
    }

    @Test
    fun `连续点运算符会替换掉上一个`() {
        var e = KeypadLogic.pressOperator("21", '+')
        e = KeypadLogic.pressOperator(e, '-')
        assertEquals("21-", e)
    }

    @Test
    fun `空的时候点加号无效`() {
        assertEquals("", KeypadLogic.pressOperator("", '+'))
    }

    @Test
    fun `空的时候点减号当作负号`() {
        assertEquals("-", KeypadLogic.pressOperator("", '-'))
    }

    @Test
    fun `负号后面再点加号无效`() {
        assertEquals("-", KeypadLogic.pressOperator("-", '+'))
    }

    @Test
    fun `小数点结尾时点运算符会去掉小数点`() {
        assertEquals("21+", KeypadLogic.pressOperator("21.", '+'))
    }

    // ---------- 退格 ----------

    @Test
    fun `退格删掉最后一位`() {
        assertEquals("2", KeypadLogic.backspace("28"))
    }

    @Test
    fun `空表达式退格还是空`() {
        assertEquals("", KeypadLogic.backspace(""))
    }

    @Test
    fun `退格能删掉运算符`() {
        assertEquals("21", KeypadLogic.backspace("21+"))
    }

    // ---------- 显示 ----------

    @Test
    fun `空表达式显示0`() {
        assertEquals("0", KeypadLogic.display(""))
    }

    @Test
    fun `表达式原样显示`() {
        assertEquals("21+35", KeypadLogic.display("21+35"))
    }

    @Test
    fun `清空`() {
        assertEquals("", KeypadLogic.clear())
    }

    // ---------- 组合场景（真实使用路径）----------

    @Test
    fun `场景_记28元`() {
        var e = ""
        e = KeypadLogic.pressDigit(e, '2')
        e = KeypadLogic.pressDigit(e, '8')
        assertEquals(2800L, com.xiaot.jizhang.util.Calculator.evaluateCents(e))
    }

    @Test
    fun `场景_先算21加35再记账`() {
        var e = ""
        e = KeypadLogic.pressDigit(e, '2')
        e = KeypadLogic.pressDigit(e, '1')
        e = KeypadLogic.pressOperator(e, '+')
        e = KeypadLogic.pressDigit(e, '3')
        e = KeypadLogic.pressDigit(e, '5')
        assertEquals("21+35", e)
        assertEquals(5600L, com.xiaot.jizhang.util.Calculator.evaluateCents(e))
    }

    @Test
    fun `场景_打错了退格重来`() {
        var e = ""
        e = KeypadLogic.pressDigit(e, '2')
        e = KeypadLogic.pressDigit(e, '8')
        e = KeypadLogic.pressDigit(e, '9')
        e = KeypadLogic.backspace(e)
        assertEquals("28", e)
        assertEquals(2800L, com.xiaot.jizhang.util.Calculator.evaluateCents(e))
    }

    @Test
    fun `场景_记12元5角`() {
        var e = ""
        e = KeypadLogic.pressDigit(e, '1')
        e = KeypadLogic.pressDigit(e, '2')
        e = KeypadLogic.pressDot(e)
        e = KeypadLogic.pressDigit(e, '5')
        assertEquals("12.5", e)
        assertEquals(1250L, com.xiaot.jizhang.util.Calculator.evaluateCents(e))
    }
}
