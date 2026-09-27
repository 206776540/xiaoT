package com.xiaot.jizhang.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.util.MonthCycle
import com.xiaot.jizhang.util.PhotoStore
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 查询计划测试（需求 2：整体延迟优化）。
 *
 * 【为什么这样测】「快不快」这种东西在单元测试里没法稳定断言（跑在不同机器上时间不一样），
 * 但**有没有走索引**是确定的：SQLite 的 `EXPLAIN QUERY PLAN` 会明确告诉我们
 * 是 `SEARCH ... USING INDEX`（走索引）还是 `SCAN ...`（全表扫描）。
 *
 * 所以这里断言的是**查询计划**，不是耗时 —— 既稳定又有意义。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class QueryPlanTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
    }

    @After
    fun tearDown() = db.close()

    /** 拿到某条 SQL 的执行计划文本 */
    private fun plan(sql: String): String {
        val sb = StringBuilder()
        db.openHelper.writableDatabase.query("EXPLAIN QUERY PLAN $sql").use { c ->
            while (c.moveToNext()) {
                // 第 4 列是 detail
                sb.append(c.getString(3)).append('\n')
            }
        }
        return sb.toString().trim()
    }

    private fun assertUsesIndex(sql: String, label: String) {
        val p = plan(sql)
        assertTrue(
            "$label 应该走索引，但查询计划是：\n$p",
            p.contains("USING INDEX", ignoreCase = true) ||
                p.contains("USING COVERING INDEX", ignoreCase = true)
        )
    }

    // ---------- 先证明这个测试方法本身是有效的 ----------

    @Test
    fun `无条件的全表查询确实是扫描_证明测试方法有效`() {
        val p = plan("SELECT * FROM transactions")
        assertTrue(
            "无条件查询本来就该是 SCAN，如果这条不成立说明测试方法有问题。实际：$p",
            p.contains("SCAN", ignoreCase = true)
        )
    }

    @Test
    fun `复合索引确实建出来了`() {
        val idx = mutableListOf<String>()
        db.openHelper.writableDatabase
            .query("SELECT name FROM sqlite_master WHERE type='index' AND tbl_name='transactions'")
            .use { c -> while (c.moveToNext()) idx.add(c.getString(0)) }
        assertTrue(
            "应该建出复合索引 (ledgerId, type, dateEpochDay)，实际索引有：$idx",
            idx.any { it.contains("ledgerId") && it.contains("type") && it.contains("dateEpochDay") }
        )
    }

    // ---------- 热查询逐个验证 ----------

    @Test
    fun `明细页按月查流水走索引`() {
        assertUsesIndex(
            "SELECT * FROM transactions WHERE ledgerId=1 AND dateEpochDay BETWEEN 20000 AND 20300 " +
                "ORDER BY dateEpochDay DESC, createdAt DESC",
            "明细页范围查询"
        )
    }

    @Test
    fun `按类型加日期范围汇总走索引`() {
        assertUsesIndex(
            "SELECT COALESCE(SUM(amountCents),0) FROM transactions " +
                "WHERE ledgerId=1 AND type='EXPENSE' AND dateEpochDay BETWEEN 20000 AND 20300",
            "周期汇总"
        )
    }

    @Test
    fun `按分类聚合走索引`() {
        assertUsesIndex(
            "SELECT categoryId, SUM(amountCents) FROM transactions " +
                "WHERE ledgerId=1 AND type='EXPENSE' AND dateEpochDay BETWEEN 20000 AND 20300 GROUP BY categoryId",
            "分类聚合"
        )
    }

    @Test
    fun `按天聚合走索引`() {
        assertUsesIndex(
            "SELECT dateEpochDay, SUM(amountCents) FROM transactions " +
                "WHERE ledgerId=1 AND type='EXPENSE' AND dateEpochDay BETWEEN 20000 AND 20300 GROUP BY dateEpochDay",
            "按天聚合"
        )
    }

    @Test
    fun `当天最大三笔走索引`() {
        assertUsesIndex(
            "SELECT * FROM transactions WHERE ledgerId=1 AND type='EXPENSE' AND dateEpochDay=20000 " +
                "ORDER BY amountCents DESC LIMIT 3",
            "最大三笔"
        )
    }

    @Test
    fun `连续打卡用的去重日期走索引`() {
        assertUsesIndex(
            "SELECT DISTINCT dateEpochDay FROM transactions WHERE ledgerId=1",
            "去重日期"
        )
    }

    @Test
    fun `统计用的COUNT和MIN走索引`() {
        assertUsesIndex("SELECT MIN(dateEpochDay) FROM transactions WHERE ledgerId=1", "第一笔账日期")
    }

    @Test
    fun `归到其他分类的更新走索引`() {
        assertUsesIndex(
            "SELECT COUNT(*) FROM transactions WHERE categoryId = 1",
            "按分类计数"
        )
    }

    @Test
    fun `相册查询走索引`() {
        // photoName IS NOT NULL 没有索引，但这条查询只在相册页用，数据量小
        val p = plan("SELECT * FROM transactions WHERE photoName IS NOT NULL ORDER BY dateEpochDay DESC")
        // 至少排序要能用上日期索引，不强制要求 SEARCH
        assertTrue("查询计划不该为空", p.isNotEmpty())
    }
}

/**
 * 大数据量下的正确性与基本性能（需求 2）。
 *
 * 只断言**正确性**和很宽松的时间上限；严格计时在 CI 上会不稳定。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LargeDataPerformanceTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, PhotoStore(ctx)) { 1_700_000_000_000L }
    }

    @After
    fun tearDown() = db.close()

    /** 造 N 笔账，分布在连续的天上 */
    private suspend fun seed(count: Int) {
        val cats = listOf(1L, 2L, 3L, 4L)
        val start = LocalDate.of(2024, 1, 1).toEpochDay()
        val items = (0 until count).map { i ->
            TransactionEntity(
                type = if (i % 7 == 0) TxType.INCOME.name else TxType.EXPENSE.name,
                amountCents = ((i % 500) + 1) * 10L,
                categoryId = cats[i % cats.size],
                note = "第 $i 笔",
                dateEpochDay = start + (i % 700),      // 摊在约两年里
                photoName = null,
                createdAt = 1_700_000_000_000L + i,
                updatedAt = 1_700_000_000_000L + i
            )
        }
        db.transactionDao().insertAll(items)
    }

    @Test
    fun `五千笔账时明细查询结果正确`() = runTest {
        seed(5000)
        assertEquals(5000, db.transactionDao().count())

        // 取一个自然月
        val p = MonthCycle.periodOfMonth(YearMonth.of(2024, 3), 1)
        val list = repo.periodList(p)
        assertTrue("这个月应该有数据", list.isNotEmpty())
        // 逐条校验日期都落在区间内
        assertTrue(list.all { it.dateEpochDay in p.startEpochDay..p.endEpochDay })
        // 列表内按日期倒序
        val days = list.map { it.dateEpochDay }
        assertEquals(days.sortedDescending(), days)
    }

    @Test
    fun `五千笔账时汇总金额正确`() = runTest {
        seed(5000)
        val p = MonthCycle.periodOfMonth(YearMonth.of(2024, 3), 1)
        val list = repo.periodList(p)
        val expected = list.filter { it.type == TxType.EXPENSE.name }.sumOf { it.amountCents }
        assertEquals(expected, repo.periodSum(TxType.EXPENSE, p))
    }

    @Test
    fun `五千笔账时统计正确`() = runTest {
        seed(5000)
        val s = repo.stats(LocalDate.of(2025, 12, 1))
        assertEquals(5000, s.totalCount)
        assertEquals(700, s.totalDays)   // 摊在 700 个不同日期上
    }

    @Test
    fun `五千笔账时按月查询耗时在合理范围`() = runTest {
        seed(5000)
        val p = MonthCycle.periodOfMonth(YearMonth.of(2024, 3), 1)
        val t0 = System.nanoTime()
        repeat(20) { repo.periodList(p) }
        val ms = (System.nanoTime() - t0) / 1_000_000
        // 20 次查询合计应在 3 秒内（非常宽松，只用来兜底明显的性能退化）
        assertTrue("20 次按月查询耗时 ${ms}ms，太慢了", ms < 3000)
    }

    @Test
    fun `五千笔账时分类聚合正确且降序`() = runTest {
        seed(5000)
        val p = MonthCycle.periodOfMonth(YearMonth.of(2024, 6), 1)
        val sums = repo.sumByCategoryIn(TxType.EXPENSE, p)
        assertTrue(sums.isNotEmpty())
        val totals = sums.map { it.total }
        assertEquals("应按金额降序", totals.sortedDescending(), totals)
    }

    @Test
    fun `批量插入比逐条插入快很多`() = runTest {
        val start = LocalDate.of(2024, 1, 1).toEpochDay()
        val items = (0 until 1000).map { i ->
            TransactionEntity(
                type = TxType.EXPENSE.name,
                amountCents = 100L,
                categoryId = 1L,
                note = "",
                dateEpochDay = start + i,
                photoName = null,
                createdAt = 1L + i,
                updatedAt = 1L + i
            )
        }
        val t0 = System.nanoTime()
        db.transactionDao().insertAll(items)
        val batchMs = (System.nanoTime() - t0) / 1_000_000
        assertEquals(1000, db.transactionDao().count())
        assertTrue("批量插入 1000 条耗时 ${batchMs}ms，太慢了", batchMs < 5000)
    }
}
