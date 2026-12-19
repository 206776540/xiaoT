package com.xiaot.jizhang.ai

import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 需求 19 · 草稿清洗：AI 给的东西不可全信，金额/日期/分类都要过一遍「验收」。
 */
class AiDraftTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 19)

    private fun cat(id: Long, name: String, emoji: String, type: TxType) = CategoryEntity(
        id = id, name = name, emoji = emoji, type = type.name, sortOrder = id.toInt(),
        isBuiltIn = true, createdAt = 0L, updatedAt = 0L
    )

    private val expense = listOf(
        cat(1, "餐饮", "🍚", TxType.EXPENSE),
        cat(2, "服饰", "👕", TxType.EXPENSE),
        cat(3, "其他", "📦", TxType.EXPENSE)
    )
    private val income = listOf(
        cat(11, "工资", "💰", TxType.INCOME),
        cat(12, "其他", "📦", TxType.INCOME)
    )

    private fun raw(
        type: String? = "expense",
        amount: String? = "437.4",
        category: String? = "餐饮",
        note: String? = "请朋友吃饭",
        date: String? = "2026-12-13"
    ) = AiItem(type, amount, category, note, date)

    private fun draft(item: AiItem = raw()) =
        DraftFactory.from(item, batchId = 7L, id = 3L, expense, income, today)

    // ---------- 正常路径 ----------

    @Test
    fun `完整的一笔支出变成可入账的草稿`() {
        val d = draft()
        assertEquals(7L, d.batchId)
        assertEquals(3L, d.id)
        assertEquals(TxType.EXPENSE, d.type)
        assertEquals(43740L, d.amountCents)
        assertEquals(1L, d.categoryId)
        assertEquals("餐饮", d.categoryName)
        assertEquals("🍚", d.categoryEmoji)
        assertFalse(d.categoryGuessed)
        assertEquals("请朋友吃饭", d.note)
        assertEquals(LocalDate.of(2026, 12, 13).toEpochDay(), d.dateEpochDay)
        assertNull(d.dateIssue)
        assertTrue(d.isComplete)
        assertEquals(DraftStatus.PENDING, d.status)
        assertNull(d.txId)
    }

    @Test
    fun `收入去收入分类里找`() {
        val d = draft(raw(type = "income", amount = "8000", category = "工资", note = "发工资"))
        assertEquals(TxType.INCOME, d.type)
        assertEquals(11L, d.categoryId)
        assertEquals("工资", d.categoryName)
        assertTrue(d.isComplete)
    }

    @Test
    fun `类型的大小写和空格都能容忍`() {
        assertEquals(TxType.EXPENSE, draft(raw(type = " Expense ")).type)
        assertEquals(TxType.INCOME, draft(raw(type = "INCOME", category = "工资")).type)
    }

    @Test
    fun `草稿转成记账草稿后金额和内容一致`() {
        val d = draft()
        val tx = d.toTxDraft()
        assertNotNull(tx)
        assertEquals(TxType.EXPENSE, tx!!.type)
        assertEquals("437.4", tx.expression)
        assertEquals(43740L, tx.amountCents)
        assertEquals(1L, tx.categoryId)
        assertEquals("请朋友吃饭", tx.note)
        assertEquals(LocalDate.of(2026, 12, 13).toEpochDay(), tx.dateEpochDay)
        assertFalse(tx.isEditing)
        assertNull(tx.photoName)
    }

    @Test
    fun `备注会去掉首尾空白并截断到 200 字`() {
        assertEquals("午饭", draft(raw(note = "  午饭  ")).note)
        val long = "字".repeat(250)
        assertEquals(200, draft(raw(note = long)).note.length)
        assertEquals("", draft(raw(note = null)).note)
    }

    // ---------- 分类 ----------

    @Test
    fun `不认识的分类落到其他并标记为猜测`() {
        val d = draft(raw(category = "宠物"))
        assertEquals(3L, d.categoryId)
        assertEquals("其他", d.categoryName)
        assertTrue(d.categoryGuessed)
        assertTrue(d.isComplete)
    }

    @Test
    fun `AI 给了空分类也会落到其他并标记为猜测`() {
        val d = draft(raw(category = null))
        assertEquals("其他", d.categoryName)
        assertTrue(d.categoryGuessed)
        assertTrue(d.isComplete)
    }

    @Test
    fun `支出分类不能拿去当收入分类`() {
        // "餐饮" 是支出分类，收入里没有 → 只能落到收入的「其他」
        val d = draft(raw(type = "income", category = "餐饮"))
        assertEquals(12L, d.categoryId)
        assertEquals("其他", d.categoryName)
        assertTrue(d.categoryGuessed)
    }

    @Test
    fun `分类列表里没有其他时用第一个兜底`() {
        val onlyFood = listOf(cat(1, "餐饮", "🍚", TxType.EXPENSE))
        val d = DraftFactory.from(raw(category = "不存在"), 1L, 1L, onlyFood, emptyList(), today)
        assertEquals(1L, d.categoryId)
        assertEquals("餐饮", d.categoryName)
        assertTrue(d.categoryGuessed)
    }

    @Test
    fun `分类列表为空时分类标红`() {
        val d = DraftFactory.from(raw(), 1L, 1L, emptyList(), emptyList(), today)
        assertNull(d.categoryId)
        assertTrue(d.categoryMissing)
        assertFalse(d.isComplete)
        assertNull(d.toTxDraft())
    }

    @Test
    fun `类型认不出来时整笔草稿不完整`() {
        val d = draft(raw(type = "transfer"))
        assertNull(d.type)
        assertTrue(d.typeMissing)
        assertNull(d.categoryId)
        assertTrue(d.categoryMissing)
        assertFalse(d.isComplete)
        assertNull(d.toTxDraft())
    }

    // ---------- 金额 ----------

    @Test
    fun `金额缺失时标红且绝不编造`() {
        for (bad in listOf(null, "", "   ", "不知道", "null", "0", "-5", "1.234", "1e3", "NaN", "一千")) {
            val d = draft(raw(amount = bad))
            assertNull("金额 '$bad' 应该当作缺失", d.amountCents)
            assertTrue(d.amountMissing)
            assertFalse(d.isComplete)
            assertNull(d.toTxDraft())
        }
    }

    @Test
    fun `金额字符串正常换算成分`() {
        assertEquals(43740L, DraftFactory.parseAmount("437.4"))
        assertEquals(2800L, DraftFactory.parseAmount("28"))
        assertEquals(5L, DraftFactory.parseAmount("0.05"))
        assertEquals(50L, DraftFactory.parseAmount(".5"))
        assertEquals(1250L, DraftFactory.parseAmount("+12.5"))
        assertEquals(1250L, DraftFactory.parseAmount(" 12.50 "))
        assertEquals(100L, DraftFactory.parseAmount("1.0"))
    }

    @Test
    fun `一万亿元以内的一亿元边界`() {
        // 恰好 1 亿元 = 10_000_000_000 分，允许
        assertEquals(10_000_000_000L, DraftFactory.parseAmount("100000000"))
        // 多一分就超
        assertNull(DraftFactory.parseAmount("100000000.01"))
        // 位数特别多的直接拒绝（防溢出）
        assertNull(DraftFactory.parseAmount("99999999999999999999"))
    }

    @Test
    fun `金额换算成记账键盘的算式且能原样算回来`() {
        assertEquals("437.4", DraftFactory.moneyExpression(43740))
        assertEquals("1", DraftFactory.moneyExpression(100))
        assertEquals("0.05", DraftFactory.moneyExpression(5))
        assertEquals("0.5", DraftFactory.moneyExpression(50))
        assertEquals("1234.56", DraftFactory.moneyExpression(123456))
        for (cents in listOf(1L, 5L, 50L, 99L, 100L, 2800L, 43740L, 123456789L, 10_000_000_000L)) {
            val expr = DraftFactory.moneyExpression(cents)
            assertEquals("分 $cents 往返不一致", cents, DraftFactory.parseAmount(expr))
        }
    }

    // ---------- 日期 ----------

    @Test
    fun `日期为空时提示请填写日期`() {
        for (bad in listOf(null, "", "   ")) {
            val d = draft(raw(date = bad))
            assertNull(d.dateEpochDay)
            assertEquals(DateIssue.MISSING, d.dateIssue)
            assertFalse(d.isComplete)
        }
    }

    @Test
    fun `日期格式不对时提示格式`() {
        for (bad in listOf("2026/12/13", "12-13", "12月13日", "2026-12-13T00:00", "2026-2-3", "昨天")) {
            val d = draft(raw(date = bad))
            assertNull("日期 '$bad' 应该解析失败", d.dateEpochDay)
            assertEquals("日期 '$bad' 的错误类型", DateIssue.FORMAT, d.dateIssue)
            assertFalse(d.isComplete)
        }
    }

    @Test
    fun `不存在的日期提示不存在`() {
        for (bad in listOf("2026-02-30", "2026-13-01", "2026-00-10", "2025-02-29")) {
            val d = draft(raw(date = bad))
            assertNull(d.dateEpochDay)
            assertEquals("日期 '$bad'", DateIssue.INVALID, d.dateIssue)
            assertFalse(d.isComplete)
        }
    }

    @Test
    fun `晚于今天的日期提示不能晚于今天`() {
        val d = draft(raw(date = "2026-12-20"))
        assertNull(d.dateEpochDay)
        assertEquals(DateIssue.FUTURE, d.dateIssue)
        assertFalse(d.isComplete)
        // 今天可以
        val ok = draft(raw(date = "2026-12-19"))
        assertTrue(ok.isComplete)
        assertEquals(today.toEpochDay(), ok.dateEpochDay)
    }

    @Test
    fun `历史日期能正确换算`() {
        val d = draft(raw(date = "2026-12-13"))
        assertEquals(LocalDate.of(2026, 12, 13).toEpochDay(), d.dateEpochDay)
        val leap = draft(raw(date = "2024-02-29"))
        assertEquals(LocalDate.of(2024, 2, 29).toEpochDay(), leap.dateEpochDay)
        assertTrue(leap.isComplete)
    }

    // ---------- 完整性 ----------

    @Test
    fun `缺任何一项都不算完整`() {
        assertFalse(draft(raw(amount = null)).isComplete)
        assertFalse(draft(raw(type = null)).isComplete)
        assertFalse(draft(raw(date = "bad")).isComplete)
        assertFalse(draft(raw(category = "餐饮")).copy(categoryId = null).isComplete)
        assertTrue(draft().isComplete)
    }
}
