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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 自定义记账周期的数据层测试（需求 6）。
 *
 * 重点验证：改了「每月开始日」之后，账目归属和预算真的跟着变。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RepositoryPeriodTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private var fakeNow = 1_700_000_000_000L

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, PhotoStore(ctx)) { fakeNow }
    }

    @After
    fun tearDown() = db.close()

    private fun centsToExpr(cents: Long): String {
        val yuan = cents / 100
        val fen = cents % 100
        return if (fen == 0L) "$yuan" else "$yuan." + fen.toString().padStart(2, '0')
    }

    private suspend fun add(cents: Long, date: LocalDate, catId: Long) {
        val err = repo.saveTransaction(
            TxDraft(
                type = TxType.EXPENSE,
                expression = centsToExpr(cents),
                categoryId = catId,
                dateEpochDay = date.toEpochDay()
            )
        )
        assertNull("保存不该失败：$err", err)
    }

    private suspend fun foodId(): Long =
        repo.categories(TxType.EXPENSE).first { it.name == "餐饮" }.id

    // ---------- 开始日的读写 ----------

    @Test
    fun `默认开始日是1号`() = runTest {
        repo.ensureSeeded()
        assertEquals(1, repo.monthStartDay())
    }

    @Test
    fun `设置开始日并读回`() = runTest {
        repo.ensureSeeded()
        repo.setMonthStartDay(5)
        assertEquals(5, repo.monthStartDay())
    }

    @Test
    fun `非法开始日会被夹到合法区间`() = runTest {
        repo.ensureSeeded()
        repo.setMonthStartDay(0)
        assertEquals(1, repo.monthStartDay())
        repo.setMonthStartDay(31)
        assertEquals(28, repo.monthStartDay())
    }

    @Test
    fun `设置里存了脏数据也退回1号`() = runTest {
        repo.ensureSeeded()
        repo.putSetting(SettingsKeys.MONTH_START_DAY, "abc")
        assertEquals(1, repo.monthStartDay())
    }

    // ---------- 账目归属 ----------

    /** 这一条是需求 6 的核心：改了开始日，同一笔账会落到不同周期 */
    @Test
    fun `改开始日后账目归属真的变了`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        // 9月3日记一笔
        add(1000L, LocalDate.of(2026, 9, 3), cid)

        // 开始日 = 1：9月3日属于「9月」
        val naturalSep = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)
        assertEquals(1, repo.periodList(naturalSep).size)

        // 开始日 = 5：9月3日属于「8月5日~9月4日」那个周期，不属于「9月5日起」
        val customSep = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertEquals("9月5日开始的周期不该含 9月3日", 0, repo.periodList(customSep).size)

        val customAug = MonthCycle.periodOfMonth(YearMonth.of(2026, 8), 5)
        assertEquals("9月3日应该落到 8月5日 那个周期", 1, repo.periodList(customAug).size)
    }

    @Test
    fun `周期查询不会查到区间外的账`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        add(100L, LocalDate.of(2026, 9, 4), cid)    // 周期外
        add(200L, LocalDate.of(2026, 9, 5), cid)    // 周期第一天
        add(300L, LocalDate.of(2026, 10, 4), cid)   // 周期最后一天
        add(400L, LocalDate.of(2026, 10, 5), cid)   // 周期外

        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        val list = repo.periodList(p)
        assertEquals(2, list.size)
        assertEquals(500L, repo.periodSum(TxType.EXPENSE, p))
    }

    @Test
    fun `周期汇总与逐条相加一致`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        add(1000L, LocalDate.of(2026, 9, 10), cid)
        add(2000L, LocalDate.of(2026, 9, 20), cid)
        add(3000L, LocalDate.of(2026, 10, 1), cid)

        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        val list = repo.periodList(p)
        assertEquals(6000L, repo.periodSum(TxType.EXPENSE, p))
        assertEquals(6000L, list.sumOf { it.amountCents })
    }

    @Test
    fun `按天聚合也在周期范围内`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        add(100L, LocalDate.of(2026, 9, 4), cid)
        add(200L, LocalDate.of(2026, 9, 5), cid)

        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        val days = repo.sumByDayIn(TxType.EXPENSE, p)
        assertEquals(1, days.size)
        assertEquals(200L, days[0].total)
    }

    @Test
    fun `按分类聚合也在周期范围内`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        val shop = repo.categories(TxType.EXPENSE).first { it.name == "购物" }.id
        add(1000L, LocalDate.of(2026, 9, 10), cid)
        add(500L, LocalDate.of(2026, 10, 1), shop)
        add(9999L, LocalDate.of(2026, 10, 5), cid)   // 周期外

        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        val sums = repo.sumByCategoryIn(TxType.EXPENSE, p)
        assertEquals(2, sums.size)
        assertEquals(1500L, sums.sumOf { it.total })
    }

    // ---------- 预算按周期走 ----------

    @Test
    fun `预算主键用周期起始日`() = runTest {
        repo.ensureSeeded()
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        repo.setBudgetForPeriod(p, 300000L)
        val b = repo.budgetOfPeriod(p)
        assertNotNull(b)
        assertEquals("2026-09-05", b!!.monthKey)
        assertEquals(300000L, b.amountCents)
    }

    /** 改了开始日，预算不会串到另一个周期上 */
    @Test
    fun `不同开始日的预算互不干扰`() = runTest {
        repo.ensureSeeded()
        val natural = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)
        val custom = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)

        repo.setBudgetForPeriod(natural, 300000L)
        assertNull("还没给自定义周期设预算", repo.budgetOfPeriod(custom))

        repo.setBudgetForPeriod(custom, 500000L)
        assertEquals(300000L, repo.budgetOfPeriod(natural)!!.amountCents)
        assertEquals(500000L, repo.budgetOfPeriod(custom)!!.amountCents)
    }

    @Test
    fun `今日可花按周期剩余天数算`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        repo.setBudgetForPeriod(p, 300000L)
        // 在周期内花 1800 元
        add(180000L, LocalDate.of(2026, 9, 10), cid)

        // 9月27日：周期 9/5~10/4，剩 8 天；剩 1200 元 / 8 = 150 元
        assertEquals(15000L, repo.todaySpendableIn(p, LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `没设预算时今日可花为null`() = runTest {
        repo.ensureSeeded()
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertNull(repo.todaySpendableIn(p, LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `超支后今日可花为0`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        repo.setBudgetForPeriod(p, 100000L)
        add(150000L, LocalDate.of(2026, 9, 10), cid)
        assertEquals(0L, repo.todaySpendableIn(p, LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `预算开关也按周期存`() = runTest {
        repo.ensureSeeded()
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        repo.setBudgetForPeriod(p, 300000L, overspendAlert = true, dailyReminder = false)
        repo.setBudgetFlagsForPeriod(p, overspendAlert = false, dailyReminder = true)
        val b = repo.budgetOfPeriod(p)!!
        assertFalse(b.overspendAlert)
        assertTrue(b.dailyReminder)
    }

    // ---------- currentPeriod ----------

    @Test
    fun `currentPeriod跟着设置变`() = runTest {
        repo.ensureSeeded()
        val today = LocalDate.of(2026, 9, 27)

        repo.setMonthStartDay(1)
        assertEquals(LocalDate.of(2026, 9, 1), repo.currentPeriod(today).start)

        repo.setMonthStartDay(5)
        assertEquals(LocalDate.of(2026, 9, 5), repo.currentPeriod(today).start)
        assertEquals(LocalDate.of(2026, 10, 4), repo.currentPeriod(today).end)
    }

    @Test
    fun `periodOf按当前设置解析日期`() = runTest {
        repo.ensureSeeded()
        repo.setMonthStartDay(5)
        val p = repo.periodOf(LocalDate.of(2026, 9, 3))
        assertEquals(LocalDate.of(2026, 8, 5), p.start)
    }

    // ---------- 需求 16：统计 ----------

    @Test
    fun `统计_连续打卡与总天数总笔数`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        // 9/25、9/26、9/27 各记一笔 = 连续 3 天、3 笔
        add(100L, LocalDate.of(2026, 9, 25), cid)
        add(200L, LocalDate.of(2026, 9, 26), cid)
        add(300L, LocalDate.of(2026, 9, 27), cid)

        val s = repo.stats(LocalDate.of(2026, 9, 27))
        assertEquals(3, s.totalCount)
        assertEquals(3, s.totalDays)
        assertEquals(3, s.currentStreak)
        assertEquals(3, s.longestStreak)
    }

    @Test
    fun `统计_同一天多笔只算一天`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        add(100L, LocalDate.of(2026, 9, 27), cid)
        add(200L, LocalDate.of(2026, 9, 27), cid)
        add(300L, LocalDate.of(2026, 9, 27), cid)

        val s = repo.stats(LocalDate.of(2026, 9, 27))
        assertEquals(3, s.totalCount)
        assertEquals(1, s.totalDays)
        assertEquals(1, s.currentStreak)
    }

    @Test
    fun `统计_断签后当前连续归零`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        add(100L, LocalDate.of(2026, 9, 10), cid)

        val s = repo.stats(LocalDate.of(2026, 9, 27))
        assertEquals(1, s.totalCount)
        assertEquals(1, s.totalDays)
        assertEquals(0, s.currentStreak)
        assertEquals(1, s.longestStreak)
    }

    @Test
    fun `统计_没有账目时全是0`() = runTest {
        repo.ensureSeeded()
        val s = repo.stats(LocalDate.of(2026, 9, 27))
        assertEquals(0, s.totalCount)
        assertEquals(0, s.totalDays)
        assertEquals(0, s.currentStreak)
    }

    @Test
    fun `已用天数从第一笔账算起`() = runTest {
        repo.ensureSeeded()
        val cid = foodId()
        add(100L, LocalDate.of(2026, 9, 25), cid)
        assertEquals(3, repo.usedDays(LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `没有账目时已用天数为0`() = runTest {
        repo.ensureSeeded()
        assertEquals(0, repo.usedDays(LocalDate.of(2026, 9, 27)))
    }
}
