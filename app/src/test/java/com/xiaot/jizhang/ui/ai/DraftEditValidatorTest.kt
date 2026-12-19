package com.xiaot.jizhang.ui.ai

import com.xiaot.jizhang.ai.DateIssue
import com.xiaot.jizhang.ai.DraftEdit
import com.xiaot.jizhang.ai.DraftItem
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 需求 19 ·「修改这一笔」弹窗的本地校验：
 * 金额 / 分类 / 日期 三处各自能挡下明显填错的值，也能一起报错；保存出来的 DraftEdit 字段准确。
 */
class DraftEditValidatorTest {

    private val today = LocalDate.of(2026, 12, 19)

    private fun cat(id: Long, name: String, type: TxType, emoji: String = "🍜") = CategoryEntity(
        id = id, name = name, emoji = emoji, type = type.name, sortOrder = id.toInt(),
        isBuiltIn = true, createdAt = 0L, updatedAt = 0L
    )

    private val expense = listOf(cat(3, "餐饮", TxType.EXPENSE), cat(4, "交通", TxType.EXPENSE, "🚕"))
    private val income = listOf(cat(7, "工资", TxType.INCOME, "💰"), cat(8, "红包", TxType.INCOME, "🧧"))

    private fun good() = DraftEditForm(
        type = TxType.EXPENSE, amountText = "437.4", categoryId = 3L, note = "请朋友吃饭", dateText = "2026-12-13"
    )

    private fun ok(form: DraftEditForm): DraftEdit {
        val result = DraftEditValidator.validate(form, expense, income, today)
        assertTrue("应该通过校验，实际是 $result", result is DraftEditResult.Ok)
        return (result as DraftEditResult.Ok).edit
    }

    private fun bad(form: DraftEditForm): DraftEditResult.Bad {
        val result = DraftEditValidator.validate(form, expense, income, today)
        assertTrue("应该校验失败，实际是 $result", result is DraftEditResult.Bad)
        return result as DraftEditResult.Bad
    }

    // ==================== 合法输入 ====================

    @Test
    fun `合法表单能保存并原样带出每个字段`() {
        val e = ok(good())
        assertEquals(TxType.EXPENSE, e.type)
        assertEquals(43740L, e.amountCents)
        assertEquals(3L, e.categoryId)
        assertEquals("请朋友吃饭", e.note)
        assertEquals(LocalDate.of(2026, 12, 13).toEpochDay(), e.dateEpochDay)
    }

    @Test
    fun `金额两位小数也能换算成分`() {
        assertEquals(43740L, ok(good().copy(amountText = "437.40")).amountCents)
        assertEquals(1L, ok(good().copy(amountText = "0.01")).amountCents)
        assertEquals(100L, ok(good().copy(amountText = "1")).amountCents)
    }

    @Test
    fun `金额两边的空格在保存前会被删掉`() {
        assertEquals(3200L, ok(good().copy(amountText = "  32  ")).amountCents)
    }

    @Test
    fun `金额前面带加号也能保存`() {
        assertEquals(3200L, ok(good().copy(amountText = "+32")).amountCents)
    }

    @Test
    fun `备注两边的空格会被删掉`() {
        assertEquals("请朋友吃饭", ok(good().copy(note = "  请朋友吃饭  ")).note)
    }

    @Test
    fun `备注超过两百个字会被截到两百`() {
        val longNote = "吃".repeat(250)
        assertEquals(200, ok(good().copy(note = longNote)).note.length)
    }

    @Test
    fun `空备注是允许的`() {
        assertEquals("", ok(good().copy(note = "")).note)
    }

    @Test
    fun `日期是今天可以保存`() {
        assertEquals(today.toEpochDay(), ok(good().copy(dateText = "2026-12-19")).dateEpochDay)
    }

    @Test
    fun `收入类型选收入分类可以保存`() {
        val e = ok(DraftEditForm(TxType.INCOME, "8000", 7L, "发工资", "2026-12-15"))
        assertEquals(TxType.INCOME, e.type)
        assertEquals(7L, e.categoryId)
        assertEquals(800000L, e.amountCents)
    }

    // ==================== 金额不合法 ====================

    @Test
    fun `空金额提示请填写金额`() {
        val r = bad(good().copy(amountText = ""))
        assertEquals(DraftEditValidator.MSG_AMOUNT_EMPTY, r.amountError)
        assertNull(r.categoryError)
        assertNull(r.dateError)
    }

    @Test
    fun `只有空格的金额也算没填`() {
        assertEquals(DraftEditValidator.MSG_AMOUNT_EMPTY, bad(good().copy(amountText = "   ")).amountError)
    }

    @Test
    fun `金额是零要被挡下`() {
        assertEquals(DraftEditValidator.MSG_AMOUNT_BAD, bad(good().copy(amountText = "0")).amountError)
        assertEquals(DraftEditValidator.MSG_AMOUNT_BAD, bad(good().copy(amountText = "0.00")).amountError)
    }

    @Test
    fun `负数金额要被挡下`() {
        assertEquals(DraftEditValidator.MSG_AMOUNT_BAD, bad(good().copy(amountText = "-5")).amountError)
    }

    @Test
    fun `超过两位小数要被挡下`() {
        assertEquals(DraftEditValidator.MSG_AMOUNT_BAD, bad(good().copy(amountText = "12.345")).amountError)
    }

    @Test
    fun `科学计数法或文字要被挡下`() {
        listOf("1e5", "abc", "12.3.4", "12元").forEach { s ->
            assertEquals("输入 $s 应该是金额不合法", DraftEditValidator.MSG_AMOUNT_BAD, bad(good().copy(amountText = s)).amountError)
        }
    }

    @Test
    fun `超过一亿要被挡下 正好一亿仍按手动记账的规则允许`() {
        assertEquals(DraftEditValidator.MSG_AMOUNT_BAD, bad(good().copy(amountText = "100000001")).amountError)
        // 和手动记账同一套上限：TxValidator.MAX_AMOUNT_CENTS = 10_000_000_000 分，正好一亿允许
        val oneYi = DraftEditValidator.validate(good().copy(amountText = "100000000"), expense, income, today)
        assertTrue(oneYi is DraftEditResult.Ok)
        assertEquals(10_000_000_000L, (oneYi as DraftEditResult.Ok).edit.amountCents)
    }

    @Test
    fun `特别长的数字不会把程序弄崩`() {
        val r = bad(good().copy(amountText = "9".repeat(40)))
        assertEquals(DraftEditValidator.MSG_AMOUNT_BAD, r.amountError)
    }

    // ==================== 分类不合法 ====================

    @Test
    fun `没选分类提示请选择分类`() {
        val r = bad(good().copy(categoryId = null))
        assertEquals(DraftEditValidator.MSG_CATEGORY_EMPTY, r.categoryError)
        assertNull(r.amountError)
        assertNull(r.dateError)
    }

    @Test
    fun `选了不存在的分类id要被挡下`() {
        assertEquals(DraftEditValidator.MSG_CATEGORY_EMPTY, bad(good().copy(categoryId = 999L)).categoryError)
    }

    @Test
    fun `支出类型不能选收入分类`() {
        assertEquals(DraftEditValidator.MSG_CATEGORY_EMPTY, bad(good().copy(type = TxType.EXPENSE, categoryId = 7L)).categoryError)
    }

    @Test
    fun `收入类型不能选支出分类`() {
        val r = bad(good().copy(type = TxType.INCOME, categoryId = 3L))
        assertEquals(DraftEditValidator.MSG_CATEGORY_EMPTY, r.categoryError)
    }

    @Test
    fun `从支出改成收入后原来选的支出分类失效`() {
        // 原草稿选的是支出分类「餐饮」，用户把类型改成收入但没重新选分类
        val r = bad(good().copy(type = TxType.INCOME))
        assertEquals(DraftEditValidator.MSG_CATEGORY_EMPTY, r.categoryError)
        assertNull(r.amountError)
    }

    // ==================== 日期不合法 ====================

    @Test
    fun `空日期提示请填写日期`() {
        val r = bad(good().copy(dateText = ""))
        assertEquals("请填写日期", r.dateError)
        assertEquals(DateIssue.MISSING.message, r.dateError)
        assertNull(r.amountError)
        assertNull(r.categoryError)
    }

    @Test
    fun `日期格式不对提示应该怎么写`() {
        listOf("2026/12/13", "12-13", "20261213", "2026-12-13x").forEach { s ->
            assertEquals("输入 $s", DateIssue.FORMAT.message, bad(good().copy(dateText = s)).dateError)
        }
    }

    @Test
    fun `日历上不存在的日期要被挡下`() {
        assertEquals(DateIssue.INVALID.message, bad(good().copy(dateText = "2026-02-30")).dateError)
        assertEquals(DateIssue.INVALID.message, bad(good().copy(dateText = "2026-13-01")).dateError)
        assertEquals(DateIssue.INVALID.message, bad(good().copy(dateText = "2026-04-31")).dateError)
    }

    @Test
    fun `闰年二月二十九是合法日期`() {
        assertEquals(LocalDate.of(2024, 2, 29).toEpochDay(), ok(good().copy(dateText = "2024-02-29")).dateEpochDay)
        assertEquals(DateIssue.INVALID.message, bad(good().copy(dateText = "2026-02-29")).dateError)
    }

    @Test
    fun `明天的日期不能保存`() {
        val r = bad(good().copy(dateText = "2026-12-20"))
        assertEquals("日期不能晚于今天", r.dateError)
        assertEquals(DateIssue.FUTURE.message, r.dateError)
    }

    @Test
    fun `日期两边的空格会被忽略`() {
        assertEquals(LocalDate.of(2026, 12, 13).toEpochDay(), ok(good().copy(dateText = " 2026-12-13 ")).dateEpochDay)
    }

    // ==================== 多处同时出错 ====================

    @Test
    fun `三处同时填错会一次把三条都报出来`() {
        val r = bad(DraftEditForm(TxType.EXPENSE, "", null, "", "2026-12-31"))
        assertEquals(DraftEditValidator.MSG_AMOUNT_EMPTY, r.amountError)
        assertEquals(DraftEditValidator.MSG_CATEGORY_EMPTY, r.categoryError)
        assertEquals(DateIssue.FUTURE.message, r.dateError)
        assertEquals(3, r.messages.size)
        assertTrue(r.messages.contains(DraftEditValidator.MSG_AMOUNT_EMPTY))
        assertTrue(r.messages.contains(DraftEditValidator.MSG_CATEGORY_EMPTY))
        assertTrue(r.messages.contains(DateIssue.FUTURE.message))
    }

    @Test
    fun `只有一处错时只报一条`() {
        val r = bad(good().copy(amountText = "abc"))
        assertEquals(listOf(DraftEditValidator.MSG_AMOUNT_BAD), r.messages)
    }

    @Test
    fun `全部正确时没有错误文案`() {
        // Ok 结果里根本没有 messages 字段，这里验证 Ok 分支不是 Bad
        val result = DraftEditValidator.validate(good(), expense, income, today)
        assertTrue(result is DraftEditResult.Ok)
        assertFalse(result is DraftEditResult.Bad)
    }

    // ==================== 从草稿填充表单 ====================

    private fun draft(
        type: TxType? = TxType.EXPENSE,
        amountCents: Long? = 43740L,
        categoryId: Long? = 3L,
        note: String = "请朋友吃饭",
        date: LocalDate? = LocalDate.of(2026, 12, 13)
    ) = DraftItem(
        id = 1L, batchId = 1L, type = type, amountCents = amountCents, categoryId = categoryId,
        categoryName = "餐饮", categoryEmoji = "🍜", categoryGuessed = false, note = note,
        dateEpochDay = date?.toEpochDay(), dateIssue = if (date == null) DateIssue.MISSING else null
    )

    @Test
    fun `完整草稿能原样填进表单`() {
        val f = DraftEditForm.from(draft())
        assertEquals(TxType.EXPENSE, f.type)
        assertEquals("437.4", f.amountText)
        assertEquals(3L, f.categoryId)
        assertEquals("请朋友吃饭", f.note)
        assertEquals("2026-12-13", f.dateText)
    }

    @Test
    fun `整数金额填进表单不带多余的小数零`() {
        assertEquals("32", DraftEditForm.from(draft(amountCents = 3200L)).amountText)
        assertEquals("0.05", DraftEditForm.from(draft(amountCents = 5L)).amountText)
        assertEquals("437.05", DraftEditForm.from(draft(amountCents = 43705L)).amountText)
    }

    @Test
    fun `缺的字段在表单里留空不替用户瞎填`() {
        val f = DraftEditForm.from(draft(amountCents = null, categoryId = null, date = null))
        assertEquals("", f.amountText)
        assertNull(f.categoryId)
        assertEquals("", f.dateText)
        assertEquals("请朋友吃饭", f.note)
    }

    @Test
    fun `草稿没判断出类型时表单默认支出`() {
        assertEquals(TxType.EXPENSE, DraftEditForm.from(draft(type = null)).type)
    }

    @Test
    fun `收入草稿填进表单仍是收入`() {
        val f = DraftEditForm.from(draft(type = TxType.INCOME, categoryId = 7L, amountCents = 800000L))
        assertEquals(TxType.INCOME, f.type)
        assertEquals("8000", f.amountText)
        assertEquals(7L, f.categoryId)
    }

    @Test
    fun `填好的表单不改直接保存能通过校验`() {
        val f = DraftEditForm.from(draft())
        val e = ok(f)
        assertEquals(43740L, e.amountCents)
        assertEquals(3L, e.categoryId)
        assertEquals(LocalDate.of(2026, 12, 13).toEpochDay(), e.dateEpochDay)
    }

    @Test
    fun `缺金额的草稿原样保存会被挡下`() {
        val f = DraftEditForm.from(draft(amountCents = null))
        assertEquals(DraftEditValidator.MSG_AMOUNT_EMPTY, bad(f).amountError)
    }

    // ==================== 输入框清洗 ====================

    @Test
    fun `金额输入框只留数字和小数点`() {
        assertEquals("12.5", DraftEditValidator.sanitizeAmountInput("abc12.5元"))
        assertEquals("", DraftEditValidator.sanitizeAmountInput("你好"))
        assertEquals("100", DraftEditValidator.sanitizeAmountInput("100"))
    }

    @Test
    fun `金额输入框最多十二个字符`() {
        assertEquals(12, DraftEditValidator.sanitizeAmountInput("9".repeat(30)).length)
        assertEquals(12, DraftEditValidator.MAX_AMOUNT_TEXT_LENGTH)
    }
}
