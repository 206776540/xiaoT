package com.xiaot.jizhang.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 记账页保存校验测试（纯逻辑，不需要 Android 环境）。
 * 对应 PRD 5.1「校验规则」。
 */
class TxValidatorTest {

    @Test
    fun `没选分类提示先选一个分类吧`() {
        val e = TxValidator.validate(null, 2800L)
        assertEquals(TxError.NoCategory, e)
        assertEquals("先选一个分类吧", e!!.message)
    }

    @Test
    fun `分类id为0也算没选`() {
        assertEquals(TxError.NoCategory, TxValidator.validate(0L, 2800L))
    }

    @Test
    fun `没输金额提示请输入金额`() {
        val e = TxValidator.validate(1L, 0L)
        assertEquals(TxError.NoAmount, e)
        assertEquals("请输入金额", e!!.message)
    }

    @Test
    fun `金额为负也算没输`() {
        assertEquals(TxError.NoAmount, TxValidator.validate(1L, -100L))
    }

    @Test
    fun `超过一亿提示金额太大`() {
        val e = TxValidator.validate(1L, TxValidator.MAX_AMOUNT_CENTS + 1)
        assertEquals(TxError.TooLarge, e)
        assertEquals("金额太大了", e!!.message)
    }

    @Test
    fun `正好一亿是允许的`() {
        assertNull(TxValidator.validate(1L, TxValidator.MAX_AMOUNT_CENTS))
    }

    @Test
    fun `正常一笔校验通过`() {
        assertNull(TxValidator.validate(1L, 2800L))
    }

    @Test
    fun `一分钱也是有效的`() {
        assertNull(TxValidator.validate(1L, 1L))
    }

    // ---------- 草稿上的金额计算 ----------

    @Test
    fun `草稿金额走计算器`() {
        val draft = TxDraft(expression = "21+35", dateEpochDay = 0L)
        assertEquals(5600L, draft.amountCents)
    }

    @Test
    fun `草稿空表达式算不出金额`() {
        val draft = TxDraft(expression = "", dateEpochDay = 0L)
        assertNull(draft.amountCents)
    }

    @Test
    fun `草稿结尾是运算符算不出金额`() {
        assertNull(TxDraft(expression = "21+", dateEpochDay = 0L).amountCents)
    }

    @Test
    fun `新草稿默认是支出且不是编辑`() {
        val draft = TxDraft(dateEpochDay = 0L)
        assertEquals(TxType.EXPENSE, draft.type)
        assertEquals(false, draft.isEditing)
    }

    @Test
    fun `带id的草稿是编辑态`() {
        assertNotNull(TxDraft(id = 5L, dateEpochDay = 0L).isEditing)
        assertEquals(true, TxDraft(id = 5L, dateEpochDay = 0L).isEditing)
    }

    // ---------- 内置分类定义 ----------

    @Test
    fun `内置分类支出12个收入6个`() {
        assertEquals(12, BuiltInCategories.EXPENSE.size)
        assertEquals(6, BuiltInCategories.INCOME.size)
        assertEquals(18, BuiltInCategories.ALL.size)
    }

    @Test
    fun `每种类型都有其他作为兜底`() {
        assertEquals(true, BuiltInCategories.EXPENSE.any { it.name == "其他" })
        assertEquals(true, BuiltInCategories.INCOME.any { it.name == "其他" })
    }

    @Test
    fun `内置分类名字不重复`() {
        val expenseNames = BuiltInCategories.EXPENSE.map { it.name }
        assertEquals(expenseNames.size, expenseNames.toSet().size)
        val incomeNames = BuiltInCategories.INCOME.map { it.name }
        assertEquals(incomeNames.size, incomeNames.toSet().size)
    }
}
