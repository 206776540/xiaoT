package com.xiaot.jizhang.ui.detail

import com.xiaot.jizhang.data.TransactionEntity
import com.xiaot.jizhang.data.TxType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 明细页分组与合计测试。
 * 对应 PRD 3.4 / 5.2 / 验收 C1-C3、D6。
 */
class DetailGroupingTest {

    private fun tx(
        id: Long,
        day: LocalDate,
        cents: Long,
        type: TxType = TxType.EXPENSE,
        createdAt: Long = id * 1000L,
        categoryId: Long = 1L
    ) = TransactionEntity(
        id = id,
        type = type.name,
        amountCents = cents,
        categoryId = categoryId,
        note = "",
        dateEpochDay = day.toEpochDay(),
        photoName = null,
        createdAt = createdAt,
        updatedAt = createdAt
    )

    private val d26 = LocalDate.of(2026, 9, 26)
    private val d25 = LocalDate.of(2026, 9, 25)
    private val d24 = LocalDate.of(2026, 9, 24)

    // ---------- 分组 ----------

    @Test
    fun `空列表分成0组`() {
        assertEquals(0, DetailGrouping.group(emptyList()).size)
    }

    @Test
    fun `同一天的账目分到一组`() {
        val list = listOf(
            tx(1, d26, 2800),
            tx(2, d26, 10000)
        )
        val groups = DetailGrouping.group(list)
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].items.size)
    }

    @Test
    fun `不同天分成不同组`() {
        val list = listOf(tx(1, d26, 2800), tx(2, d25, 10000), tx(3, d24, 500))
        assertEquals(3, DetailGrouping.group(list).size)
    }

    /** PRD 3.4：日期倒序，最新的在最上面 */
    @Test
    fun `日期倒序_最新的在最上面`() {
        val list = listOf(tx(1, d24, 500), tx(2, d26, 2800), tx(3, d25, 10000))
        val groups = DetailGrouping.group(list)
        assertEquals(d26.toEpochDay(), groups[0].epochDay)
        assertEquals(d25.toEpochDay(), groups[1].epochDay)
        assertEquals(d24.toEpochDay(), groups[2].epochDay)
    }

    /** PRD 3.4：同一天内按 createdAt 倒序，后记的在上面 */
    @Test
    fun `组内按记账时间倒序_后记的在上面`() {
        val list = listOf(
            tx(1, d26, 100, createdAt = 1000),
            tx(2, d26, 200, createdAt = 3000),
            tx(3, d26, 300, createdAt = 2000)
        )
        val items = DetailGrouping.group(list)[0].items
        assertEquals(listOf(2L, 3L, 1L), items.map { it.id })
    }

    // ---------- 每日小计 ----------

    @Test
    fun `每天的收入和支出分别小计`() {
        val list = listOf(
            tx(1, d26, 2800, TxType.EXPENSE),
            tx(2, d26, 10000, TxType.EXPENSE),
            tx(3, d26, 5000, TxType.INCOME)
        )
        val g = DetailGrouping.group(list)[0]
        assertEquals(12800L, g.expenseCents)
        assertEquals(5000L, g.incomeCents)
        assertTrue(g.hasIncome)
        assertTrue(g.hasExpense)
    }

    @Test
    fun `只有支出的那天没有收入小计`() {
        val g = DetailGrouping.group(listOf(tx(1, d26, 2800)))[0]
        assertEquals(2800L, g.expenseCents)
        assertEquals(0L, g.incomeCents)
        assertEquals(false, g.hasIncome)
    }

    @Test
    fun `每天的小计加总等于月度合计`() {
        val list = listOf(
            tx(1, d26, 2800),
            tx(2, d26, 200),
            tx(3, d25, 10000),
            tx(4, d24, 500)
        )
        val groups = DetailGrouping.group(list)
        val sumOfDays = groups.sumOf { it.expenseCents }
        val month = DetailGrouping.monthTotal(list)
        assertEquals(month.expenseCents, sumOfDays)
        assertEquals(13500L, sumOfDays)
    }

    // ---------- 月度合计 ----------

    @Test
    fun `月度合计`() {
        val list = listOf(
            tx(1, d26, 2800, TxType.EXPENSE),
            tx(2, d25, 500000, TxType.INCOME),
            tx(3, d24, 500, TxType.EXPENSE)
        )
        val t = DetailGrouping.monthTotal(list)
        assertEquals(3300L, t.expenseCents)
        assertEquals(500000L, t.incomeCents)
        assertEquals(496700L, t.balanceCents)
    }

    @Test
    fun `空列表合计都是0`() {
        val t = DetailGrouping.monthTotal(emptyList())
        assertEquals(0L, t.incomeCents)
        assertEquals(0L, t.expenseCents)
        assertEquals(0L, t.balanceCents)
    }

    // ---------- 待删除（3 秒撤销窗口）----------

    @Test
    fun `待删除的那条不出现在列表里`() {
        val list = listOf(tx(1, d26, 2800), tx(2, d26, 100))
        val groups = DetailGrouping.group(list, pendingDeleteId = 1L)
        assertEquals(1, groups.size)
        assertEquals(listOf(2L), groups[0].items.map { it.id })
    }

    @Test
    fun `待删除的那条不计入每日小计`() {
        val list = listOf(tx(1, d26, 2800), tx(2, d26, 100))
        val g = DetailGrouping.group(list, pendingDeleteId = 1L)[0]
        assertEquals(100L, g.expenseCents)
    }

    /** 这条很关键：界面上的大数字必须和列表对得上（验收 D6） */
    @Test
    fun `待删除的那条不计入月度合计`() {
        val list = listOf(tx(1, d26, 2800), tx(2, d25, 10000))
        val t = DetailGrouping.monthTotal(list, pendingDeleteId = 1L)
        assertEquals(10000L, t.expenseCents)
    }

    @Test
    fun `删掉当天唯一一笔后这一天整组消失`() {
        val list = listOf(tx(1, d26, 2800), tx(2, d25, 100))
        val groups = DetailGrouping.group(list, pendingDeleteId = 1L)
        assertEquals(1, groups.size)
        assertEquals(d25.toEpochDay(), groups[0].epochDay)
    }

    @Test
    fun `待删除id为空时全部显示`() {
        val list = listOf(tx(1, d26, 2800), tx(2, d25, 100))
        assertEquals(2, DetailGrouping.group(list, null).size)
    }

    @Test
    fun `撤销后那条又回来了`() {
        val list = listOf(tx(1, d26, 2800), tx(2, d26, 100))
        // 撤销 = 把 pendingDeleteId 清掉
        val afterUndo = DetailGrouping.group(list, pendingDeleteId = null)
        assertEquals(2, afterUndo[0].items.size)
        assertEquals(2900L, afterUndo[0].expenseCents)
    }
}
