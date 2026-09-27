package com.xiaot.jizhang.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.util.MonthCycle
import com.xiaot.jizhang.util.PhotoStore
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 分类预算测试（需求 4）。
 *
 * 重点：
 *  - 额度和账目一样按「账本 + 周期」隔离
 *  - 额度设成 0 或负数 = 取消额度，不留 0 元记录
 *  - 删分类 / 删账本 / 清空数据时，额度不能变成指不到分类的孤儿
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RepositoryCategoryBudgetTest {

    private lateinit var db: AppDatabase
    private lateinit var photoStore: PhotoStore
    private lateinit var repo: Repository

    /** 2026 年 9 月，开始日为 1 号时的账期 */
    private val sep = MonthCycle.periodOfMonth(java.time.YearMonth.of(2026, 9), 1)
    private val oct = MonthCycle.periodOfMonth(java.time.YearMonth.of(2026, 10), 1)
    private val day15 = LocalDate.of(2026, 9, 15)

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        photoStore = PhotoStore(ctx)
        photoStore.deleteAll()
        repo = Repository(db, photoStore) { 1_700_000_000_000L }
    }

    @After
    fun tearDown() {
        db.close()
        photoStore.deleteAll()
    }

    private suspend fun catId(name: String): Long =
        repo.categories(TxType.EXPENSE).first { it.name == name }.id

    private fun centsToExpr(cents: Long): String {
        val yuan = cents / 100
        val fen = cents % 100
        return if (fen == 0L) "$yuan" else "$yuan." + fen.toString().padStart(2, '0')
    }

    private suspend fun add(cents: Long, categoryId: Long, ledgerId: Long = 1L, day: LocalDate = day15) {
        val err = repo.saveTransaction(
            TxDraft(
                type = TxType.EXPENSE,
                expression = centsToExpr(cents),
                categoryId = categoryId,
                dateEpochDay = day.toEpochDay()
            ),
            ledgerId = ledgerId
        )
        assertNull("保存不该失败：$err", err)
    }

    // ==================== 基本读写 ====================

    @Test
    fun `一开始没有任何分类额度`() = runTest {
        repo.ensureSeeded()
        assertTrue(repo.categoryBudgets(sep, 1L).isEmpty())
        assertEquals(0L, repo.assignedCategoryBudget(sep, 1L))
    }

    @Test
    fun `设置额度后能读回来`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        repo.setCategoryBudget(sep, food, 100000L, 1L)

        val map = repo.categoryBudgets(sep, 1L)
        assertEquals(1, map.size)
        assertEquals(100000L, map[food])
        assertEquals(100000L, repo.assignedCategoryBudget(sep, 1L))
    }

    @Test
    fun `同一个分类可以改额度`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        repo.setCategoryBudget(sep, food, 100000L, 1L)
        repo.setCategoryBudget(sep, food, 250000L, 1L)

        val map = repo.categoryBudgets(sep, 1L)
        assertEquals(1, map.size)
        assertEquals(250000L, map[food])
    }

    @Test
    fun `多个分类的额度互不覆盖`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        val shop = catId("购物")
        repo.setCategoryBudget(sep, food, 100000L, 1L)
        repo.setCategoryBudget(sep, shop, 50000L, 1L)

        val map = repo.categoryBudgets(sep, 1L)
        assertEquals(2, map.size)
        assertEquals(100000L, map[food])
        assertEquals(50000L, map[shop])
        assertEquals(150000L, repo.assignedCategoryBudget(sep, 1L))
    }

    // ---------- 0 / 负数 = 取消 ----------

    @Test
    fun `额度设成0等于取消额度`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        repo.setCategoryBudget(sep, food, 100000L, 1L)
        repo.setCategoryBudget(sep, food, 0L, 1L)

        assertTrue("0 元额度应该直接删掉记录，而不是留一条 0", repo.categoryBudgets(sep, 1L).isEmpty())
        assertEquals(0, db.categoryBudgetDao().count())
    }

    @Test
    fun `额度设成负数等于取消额度`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        repo.setCategoryBudget(sep, food, 100000L, 1L)
        repo.setCategoryBudget(sep, food, -1L, 1L)

        assertTrue(repo.categoryBudgets(sep, 1L).isEmpty())
    }

    @Test
    fun `取消一个不存在的额度不会崩`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        repo.removeCategoryBudget(sep, food, 1L)

        assertTrue(repo.categoryBudgets(sep, 1L).isEmpty())
    }

    // ==================== 隔离 ====================

    @Test
    fun `额度按周期隔离`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        repo.setCategoryBudget(sep, food, 100000L, 1L)

        assertEquals(100000L, repo.categoryBudgets(sep, 1L)[food])
        assertNull("10 月的额度不该被 9 月影响", repo.categoryBudgets(oct, 1L)[food])
    }

    @Test
    fun `额度按账本隔离`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        val other = repo.addLedger("装修", "🔨")

        repo.setCategoryBudget(sep, food, 100000L, 1L)
        repo.setCategoryBudget(sep, food, 88800L, other)

        assertEquals(100000L, repo.categoryBudgets(sep, 1L)[food])
        assertEquals(88800L, repo.categoryBudgets(sep, other)[food])
        assertEquals(100000L, repo.assignedCategoryBudget(sep, 1L))
        assertEquals(88800L, repo.assignedCategoryBudget(sep, other))
    }

    @Test
    fun `换了每月开始日就是另一个额度口径`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        // 开始日 1 号：9 月账期 key = 2026-09-01
        repo.setCategoryBudget(sep, food, 100000L, 1L)

        // 改成 5 号开始后，9 月 15 日属于 2026-09-05 账期
        repo.setMonthStartDay(5)
        val shifted = repo.periodOf(day15)
        assertEquals("2026-09-05", shifted.key)
        assertNull("不同开始日的额度互不干扰", repo.categoryBudgets(shifted, 1L)[food])

        repo.setCategoryBudget(shifted, food, 60000L, 1L)
        assertEquals(60000L, repo.categoryBudgets(shifted, 1L)[food])
        assertEquals("原来 9 月 1 号口径的还在", 100000L, repo.categoryBudgets(sep, 1L)[food])
    }

    // ==================== 和统计口径对得上 ====================

    @Test
    fun `分类额度能和该分类的实际支出对上`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        val shop = catId("购物")
        repo.setCategoryBudget(sep, food, 100000L, 1L)
        repo.setCategoryBudget(sep, shop, 50000L, 1L)

        add(30000L, food)
        add(20000L, food)
        add(60000L, shop)

        val spent = repo.sumByCategoryIn(TxType.EXPENSE, sep, 1L).associate { it.categoryId to it.total }
        assertEquals(50000L, spent[food])
        assertEquals(60000L, spent[shop])
        assertEquals(110000L, repo.periodSum(TxType.EXPENSE, sep, 1L))
        assertEquals(150000L, repo.assignedCategoryBudget(sep, 1L))
    }

    // ==================== 级联清理 ====================

    @Test
    fun `删分类会顺手删掉它的额度`() = runTest {
        repo.ensureSeeded()
        val custom = repo.addCategory("宠物", "🐱", TxType.EXPENSE)
        repo.setCategoryBudget(sep, custom, 30000L, 1L)
        assertEquals(30000L, repo.categoryBudgets(sep, 1L)[custom])

        repo.deleteCategory(custom)

        assertNull("分类都没了，额度不能留成孤儿", repo.categoryBudgets(sep, 1L)[custom])
        assertEquals(0L, repo.assignedCategoryBudget(sep, 1L))
    }

    @Test
    fun `删分类不会动别的分类的额度`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        val custom = repo.addCategory("宠物", "🐱", TxType.EXPENSE)
        repo.setCategoryBudget(sep, food, 100000L, 1L)
        repo.setCategoryBudget(sep, custom, 30000L, 1L)

        repo.deleteCategory(custom)

        assertEquals(100000L, repo.categoryBudgets(sep, 1L)[food])
    }

    @Test
    fun `删账本会清掉这个账本的分类额度`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        val other = repo.addLedger("装修", "🔨")
        repo.setCategoryBudget(sep, food, 100000L, 1L)
        repo.setCategoryBudget(sep, food, 88800L, other)

        repo.deleteLedger(other)

        assertEquals(100000L, repo.categoryBudgets(sep, 1L)[food])
        assertNull(repo.categoryBudgets(sep, other)[food])
    }

    @Test
    fun `清空全部数据会清掉分类额度`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        repo.setCategoryBudget(sep, food, 100000L, 1L)

        repo.clearAll()

        assertEquals(0, db.categoryBudgetDao().count())
    }

    // ==================== 响应式 ====================

    /**
     * 预算页要能在改完额度之后立刻刷新。
     * 用 take(2) + 在收集过程中写库的方式验证真的会重新推一次。
     */
    @Test
    fun `额度变化会推到界面上`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")

        val seen = mutableListOf<Int>()
        repo.observeCategoryBudgets(sep, 1L).take(2).collect { map ->
            seen.add(map.size)
            if (seen.size == 1) repo.setCategoryBudget(sep, food, 123400L, 1L)
        }

        assertEquals(listOf(0, 1), seen)
    }

    @Test
    fun `取消额度也会推到界面上`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        repo.setCategoryBudget(sep, food, 123400L, 1L)

        val seen = mutableListOf<Int>()
        repo.observeCategoryBudgets(sep, 1L).take(2).collect { map ->
            seen.add(map.size)
            if (seen.size == 1) repo.removeCategoryBudget(sep, food, 1L)
        }

        assertEquals(listOf(1, 0), seen)
    }

    // ==================== 数据库结构 ====================

    @Test
    fun `分类额度表的主键是账本加周期加分类`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")

        // 同一账本 + 同一周期 + 同一分类，写两次只会有一条
        repo.setCategoryBudget(sep, food, 1000L, 1L)
        repo.setCategoryBudget(sep, food, 2000L, 1L)
        assertEquals(1, db.categoryBudgetDao().count())

        // 换个账本就有了第二条
        val other = repo.addLedger("旅行", "✈️")
        repo.setCategoryBudget(sep, food, 3000L, other)
        assertEquals(2, db.categoryBudgetDao().count())
    }

    @Test
    fun `额度存的是正数分`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        repo.setCategoryBudget(sep, food, 123456L, 1L)

        val row = db.categoryBudgetDao().list(1L, sep.key).single()
        assertEquals(123456L, row.amountCents)
        assertEquals("2026-09-01", row.monthKey)
        assertEquals(food, row.categoryId)
        assertEquals(1L, row.ledgerId)
    }

    @Test
    fun `删账本后不会留下孤儿额度行`() = runTest {
        repo.ensureSeeded()
        val food = catId("餐饮")
        val a = repo.addLedger("A", "🅰")
        val b = repo.addLedger("B", "🅱")
        repo.setCategoryBudget(sep, food, 1000L, a)
        repo.setCategoryBudget(sep, food, 2000L, b)

        repo.deleteLedger(a)

        val rows = db.categoryBudgetDao().list(a, sep.key)
        assertTrue("A 的额度行应该被删干净", rows.isEmpty())
        assertFalse(db.categoryBudgetDao().list(b, sep.key).isEmpty())
    }
}
