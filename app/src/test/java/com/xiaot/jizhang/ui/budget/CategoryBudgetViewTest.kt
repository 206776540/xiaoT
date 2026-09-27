package com.xiaot.jizhang.ui.budget

import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分类预算计算测试（需求 4）。
 *
 * 这里只测「算」，不碰界面 —— 和 [BudgetViewTest] 一个路子。
 */
class CategoryBudgetViewTest {

    private fun cat(id: Long, name: String, emoji: String = "🍚", order: Int = 0) =
        CategoryEntity(
            id = id,
            name = name,
            emoji = emoji,
            type = TxType.EXPENSE.name,
            sortOrder = order,
            isBuiltIn = true,
            createdAt = 0,
            updatedAt = 0
        )

    private val food = cat(1, "餐饮", "🍚", 0)
    private val shop = cat(2, "购物", "🛍", 1)
    private val traffic = cat(3, "交通", "🚌", 2)
    private val fun_ = cat(4, "娱乐", "🎮", 3)

    private val cats = listOf(food, shop, traffic, fun_)

    private fun build(
        limits: Map<Long, Long> = emptyMap(),
        spent: Map<Long, Long> = emptyMap(),
        total: Long? = null
    ) = CategoryBudgetCalculator.build(cats, limits, spent, total)

    // ==================== 单行计算 ====================

    @Test
    fun `没设额度时 hasLimit 是 false`() {
        val r = build(spent = mapOf(1L to 5000L)).rows.first { it.categoryId == 1L }
        assertFalse(r.hasLimit)
        assertEquals(0f, r.progress, 0.0001f)
        assertEquals(0f, r.barFraction, 0.0001f)
        assertEquals("", r.percentText)
        assertNull(r.limitCents)
        assertEquals(0L, r.remainCents)
        assertEquals(0L, r.overspentCents)
        assertFalse(r.isOverspent)
    }

    @Test
    fun `没设额度但花过钱_右侧显示已花多少`() {
        val r = build(spent = mapOf(1L to 12345L)).rows.first { it.categoryId == 1L }
        assertEquals("已花 123.45", r.statusText)
        assertEquals("123.45", r.amountText)
    }

    @Test
    fun `没设额度也没花过钱_显示未设额度`() {
        val r = build().rows.first { it.categoryId == 1L }
        assertEquals("未设额度", r.statusText)
    }

    @Test
    fun `设了额度还没花_剩余等于额度`() {
        val r = build(limits = mapOf(1L to 100000L)).rows.first { it.categoryId == 1L }
        assertTrue(r.hasLimit)
        assertEquals(100000L, r.remainCents)
        assertEquals(0f, r.progress, 0.0001f)
        assertEquals("0%", r.percentText)
        assertEquals("还剩 1,000.00", r.statusText)
        assertEquals("0.00 / 1,000.00", r.amountText)
    }

    @Test
    fun `花了一半_比例是百分之五十`() {
        val r = build(limits = mapOf(1L to 100000L), spent = mapOf(1L to 50000L))
            .rows.first { it.categoryId == 1L }
        assertEquals(0.5f, r.progress, 0.0001f)
        assertEquals(0.5f, r.barFraction, 0.0001f)
        assertEquals("50%", r.percentText)
        assertEquals(50000L, r.remainCents)
        assertFalse(r.isOverspent)
    }

    @Test
    fun `刚好花完不算超支`() {
        val r = build(limits = mapOf(1L to 100000L), spent = mapOf(1L to 100000L))
            .rows.first { it.categoryId == 1L }
        assertFalse("花完不等于花超", r.isOverspent)
        assertEquals(0L, r.overspentCents)
        assertEquals(0L, r.remainCents)
        assertEquals(1f, r.barFraction, 0.0001f)
        assertEquals("100%", r.percentText)
        assertEquals("还剩 0.00", r.statusText)
    }

    @Test
    fun `多花一分就算超支`() {
        val r = build(limits = mapOf(1L to 100000L), spent = mapOf(1L to 100001L))
            .rows.first { it.categoryId == 1L }
        assertTrue(r.isOverspent)
        assertEquals(1L, r.overspentCents)
        assertEquals("超支 0.01", r.statusText)
    }

    @Test
    fun `超支时进度条仍然封顶在1`() {
        val r = build(limits = mapOf(1L to 10000L), spent = mapOf(1L to 50000L))
            .rows.first { it.categoryId == 1L }
        assertEquals(5f, r.progress, 0.0001f)
        assertEquals("进度条只能画到 100%", 1f, r.barFraction, 0.0001f)
        assertEquals("500%", r.percentText)
        assertEquals("超支 400.00", r.statusText)
    }

    // ---------- 额度的脏数据 ----------

    @Test
    fun `额度是0当成没设额度`() {
        val r = build(limits = mapOf(1L to 0L)).rows.first { it.categoryId == 1L }
        assertFalse("0 元额度会让进度条永远是红的，所以当成没设", r.hasLimit)
        assertNull(r.limitCents)
    }

    @Test
    fun `额度是负数当成没设额度`() {
        val r = build(limits = mapOf(1L to -500L)).rows.first { it.categoryId == 1L }
        assertFalse(r.hasLimit)
    }

    // ---------- 快满了 ----------

    @Test
    fun `用掉八成就算快满了`() {
        val r = build(limits = mapOf(1L to 10000L), spent = mapOf(1L to 8000L))
            .rows.first { it.categoryId == 1L }
        assertTrue(r.isNearLimit)
        assertFalse(r.isOverspent)
    }

    @Test
    fun `七成九还不算快满`() {
        val r = build(limits = mapOf(1L to 10000L), spent = mapOf(1L to 7999L))
            .rows.first { it.categoryId == 1L }
        assertFalse(r.isNearLimit)
    }

    @Test
    fun `已经超支就不再是快满`() {
        val r = build(limits = mapOf(1L to 10000L), spent = mapOf(1L to 20000L))
            .rows.first { it.categoryId == 1L }
        assertFalse("超支是比快满更严重的状态，不该同时成立", r.isNearLimit)
    }

    // ==================== 整体汇总 ====================

    @Test
    fun `已分配等于所有额度之和`() {
        val v = build(limits = mapOf(1L to 100000L, 2L to 50000L, 3L to 30000L))
        assertEquals(180000L, v.assignedCents)
        assertEquals(3, v.limitCount)
        assertTrue(v.hasAnyLimit)
    }

    @Test
    fun `一个额度都没设时 hasAnyLimit 是 false`() {
        val v = build()
        assertFalse(v.hasAnyLimit)
        assertEquals(0, v.limitCount)
        assertEquals(0L, v.assignedCents)
        assertEquals("还没给分类设额度", v.summaryText)
    }

    @Test
    fun `额度算进已分配但没设额度的分类不算`() {
        val v = build(limits = mapOf(1L to 100000L), spent = mapOf(2L to 999999L))
        assertEquals(100000L, v.assignedCents)
    }

    @Test
    fun `超支的分类数量与列表`() {
        val v = build(
            limits = mapOf(1L to 10000L, 2L to 10000L, 3L to 10000L),
            spent = mapOf(1L to 20000L, 2L to 30000L, 3L to 5000L)
        )
        assertEquals(2, v.overspentCount)
        assertEquals(setOf(1L, 2L), v.overspentRows.map { it.categoryId }.toSet())
        assertEquals("2 个分类超支了", v.summaryText)
    }

    @Test
    fun `设了额度没超支时的总结`() {
        val v = build(limits = mapOf(1L to 10000L, 2L to 20000L))
        assertEquals("2 个分类设了额度", v.summaryText)
    }

    // ---------- 分配超过总预算 ----------

    @Test
    fun `分类额度之和超过总预算会被标出来`() {
        val v = build(limits = mapOf(1L to 100000L, 2L to 150000L), total = 200000L)
        assertEquals(50000L, v.overAssignedCents)
        assertTrue(v.isOverAssigned)
    }

    @Test
    fun `刚好等于总预算不算超分配`() {
        val v = build(limits = mapOf(1L to 100000L, 2L to 100000L), total = 200000L)
        assertEquals(0L, v.overAssignedCents)
        assertFalse(v.isOverAssigned)
    }

    @Test
    fun `没设总预算时不存在超分配`() {
        val v = build(limits = mapOf(1L to 999999L), total = null)
        assertEquals(0L, v.overAssignedCents)
        assertFalse(v.isOverAssigned)
    }

    @Test
    fun `总预算为0时不存在超分配`() {
        val v = build(limits = mapOf(1L to 999999L), total = 0L)
        assertEquals(0L, v.overAssignedCents)
    }

    @Test
    fun `分配文案_设了总预算`() {
        val v = build(limits = mapOf(1L to 100000L), total = 300000L)
        assertEquals("已分配 1,000.00 / 3,000.00", v.assignedText)
    }

    @Test
    fun `分配文案_没设总预算`() {
        val v = build(limits = mapOf(1L to 100000L))
        assertEquals("已分配 1,000.00", v.assignedText)
    }

    // ==================== 排序 ====================

    @Test
    fun `超支的排最前面_超出越多越靠前`() {
        val v = build(
            limits = mapOf(1L to 10000L, 2L to 10000L),
            spent = mapOf(1L to 15000L, 2L to 40000L, 3L to 999999L)
        )
        assertEquals(2L, v.rows[0].categoryId)   // 超 300 元
        assertEquals(1L, v.rows[1].categoryId)   // 超 50 元
        // 交通没设额度，花了 9999.99，排在超支的后面
        assertEquals(3L, v.rows[2].categoryId)
    }

    @Test
    fun `设了额度花过钱的排在没设额度的前面`() {
        val v = build(limits = mapOf(1L to 100000L), spent = mapOf(1L to 1000L, 2L to 999999L))
        assertEquals(1L, v.rows[0].categoryId)
        assertEquals(2L, v.rows[1].categoryId)
    }

    @Test
    fun `都设了额度_用掉比例高的排前面`() {
        val v = build(
            limits = mapOf(1L to 100000L, 2L to 100000L, 3L to 100000L),
            spent = mapOf(1L to 20000L, 2L to 90000L, 3L to 50000L)
        )
        // 娱乐没额度也没花钱，排在最后
        assertEquals(listOf(2L, 3L, 1L, 4L), v.rows.map { it.categoryId })
    }

    @Test
    fun `没额度也没花过的排最后且保持原顺序`() {
        val v = build(limits = mapOf(3L to 10000L), spent = mapOf(3L to 1000L))
        val tail = v.rows.drop(1).map { it.categoryId }
        assertEquals("剩下三个按分类原本的顺序", listOf(1L, 2L, 4L), tail)
    }

    // ==================== 显示哪些行 ====================

    @Test
    fun `默认只显示设了额度或者花过钱的行`() {
        val v = build(limits = mapOf(1L to 10000L), spent = mapOf(2L to 3000L))
        val visible = v.visibleRows(showAll = false).map { it.categoryId }
        assertEquals(setOf(1L, 2L), visible.toSet())
        assertEquals(2, visible.size)
    }

    @Test
    fun `展开后显示全部分类`() {
        val v = build()
        assertEquals(4, v.visibleRows(showAll = true).size)
        assertEquals(0, v.visibleRows(showAll = false).size)
    }

    // ==================== 边界 ====================

    @Test
    fun `没有分类时不会崩`() {
        val v = CategoryBudgetCalculator.build(emptyList(), mapOf(1L to 100L), mapOf(1L to 50L))
        assertTrue(v.rows.isEmpty())
        assertEquals(0L, v.assignedCents)
        assertFalse(v.hasAnyLimit)
    }

    @Test
    fun `花在列表外分类上的钱不会凭空造出一行`() {
        val v = CategoryBudgetCalculator.build(
            categories = listOf(food),
            limits = mapOf(1L to 10000L),
            spentByCategory = mapOf(1L to 1000L, 999L to 123456L)
        )
        assertEquals(1, v.rows.size)
        assertEquals(10000L, v.assignedCents)
        assertEquals(1000L, v.rows[0].spentCents)
    }

    @Test
    fun `分类的图标和名字原样带到行上`() {
        val r = build().rows.first { it.categoryId == 1L }
        assertEquals("餐饮", r.name)
        assertEquals("🍚", r.emoji)
    }
}
