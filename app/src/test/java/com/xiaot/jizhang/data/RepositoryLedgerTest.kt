package com.xiaot.jizhang.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.util.PhotoStore
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.first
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
 * 分账本测试（需求 5）。
 *
 * 核心要验证的是**隔离**：账本 A 的账目、预算、统计、相册，绝不出现在账本 B 里。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RepositoryLedgerTest {

    private lateinit var db: AppDatabase
    private lateinit var photoStore: PhotoStore
    private lateinit var repo: Repository
    private var fakeNow = 1_700_000_000_000L

    private val sep = YearMonth.of(2026, 9)
    private val day15 = LocalDate.of(2026, 9, 15)

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        photoStore = PhotoStore(ctx)
        photoStore.deleteAll()
        repo = Repository(db, photoStore) { fakeNow }
    }

    @After
    fun tearDown() {
        db.close()
        photoStore.deleteAll()
    }

    private fun centsToExpr(cents: Long): String {
        val yuan = cents / 100
        val fen = cents % 100
        return if (fen == 0L) "$yuan" else "$yuan." + fen.toString().padStart(2, '0')
    }

    private suspend fun foodId(): Long =
        repo.categories(TxType.EXPENSE).first { it.name == "餐饮" }.id

    private suspend fun add(cents: Long, ledgerId: Long, day: LocalDate = day15, photo: String? = null): Long {
        val err = repo.saveTransaction(
            TxDraft(
                type = TxType.EXPENSE,
                expression = centsToExpr(cents),
                categoryId = foodId(),
                dateEpochDay = day.toEpochDay(),
                photoName = photo
            ),
            ledgerId = ledgerId
        )
        assertNull("保存不该失败：$err", err)
        return db.transactionDao().getByDayRange(ledgerId, day.toEpochDay(), day.toEpochDay())
            .first { it.amountCents == cents }.id
    }

    // ---------- 默认账本 ----------

    @Test
    fun `首次启动会建一个默认账本`() = runTest {
        repo.ensureSeeded()
        val list = repo.ledgers()
        assertEquals(1, list.size)
        assertEquals("日常", list[0].name)
        assertTrue(list[0].isDefault)
        assertEquals(1L, list[0].id)
    }

    @Test
    fun `默认账本就是当前账本`() = runTest {
        repo.ensureSeeded()
        assertEquals(1L, repo.currentLedgerId())
    }

    @Test
    fun `重复ensureSeeded不会建出多个默认账本`() = runTest {
        repo.ensureSeeded()
        repo.ensureSeeded()
        assertEquals(1, repo.ledgers().size)
    }

    // ---------- 增删改查 ----------

    @Test
    fun `新增账本`() = runTest {
        repo.ensureSeeded()
        val id = repo.addLedger("装修", "🔨")
        assertTrue(id > 1L)
        val list = repo.ledgers()
        assertEquals(2, list.size)
        assertEquals("装修", list.first { it.id == id }.name)
        assertFalse(list.first { it.id == id }.isDefault)
    }

    @Test
    fun `切换当前账本`() = runTest {
        repo.ensureSeeded()
        val id = repo.addLedger("旅行", "✈️")
        repo.setCurrentLedger(id)
        assertEquals(id, repo.currentLedgerId())
        assertEquals("旅行", repo.currentLedger()!!.name)
    }

    @Test
    fun `切换到不存在的账本无效`() = runTest {
        repo.ensureSeeded()
        repo.setCurrentLedger(999L)
        assertEquals(1L, repo.currentLedgerId())
    }

    @Test
    fun `改账本名字和图标`() = runTest {
        repo.ensureSeeded()
        val id = repo.addLedger("临时", "📒")
        repo.renameLedger(id, "旅行", "✈️")
        val l = repo.ledgers().first { it.id == id }
        assertEquals("旅行", l.name)
        assertEquals("✈️", l.emoji)
    }

    // ---------- 隔离（最重要）----------

    /** 这一条是需求 5 的核心 */
    @Test
    fun `账本之间的账目完全隔离`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")

        add(1000L, ledgerId = 1L)     // 日常记 10 元
        add(2000L, ledgerId = trip)   // 旅行记 20 元
        add(3000L, ledgerId = trip)   // 旅行再记 30 元

        val p = repo.currentPeriod(day15)
        assertEquals("日常只该看到自己那 1 笔", 1, repo.periodList(p, 1L).size)
        assertEquals(1000L, repo.periodSum(TxType.EXPENSE, p, 1L))

        assertEquals("旅行只该看到自己那 2 笔", 2, repo.periodList(p, trip).size)
        assertEquals(5000L, repo.periodSum(TxType.EXPENSE, p, trip))
    }

    @Test
    fun `统计数字按账本隔离`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")

        add(1000L, ledgerId = 1L, day = LocalDate.of(2026, 9, 14))
        add(1000L, ledgerId = 1L, day = LocalDate.of(2026, 9, 15))
        add(1000L, ledgerId = trip, day = LocalDate.of(2026, 9, 15))
        add(1000L, ledgerId = trip, day = LocalDate.of(2026, 9, 16))
        add(1000L, ledgerId = trip, day = LocalDate.of(2026, 9, 17))

        val today = LocalDate.of(2026, 9, 17)
        val s1 = repo.stats(today, ledgerId = 1L)
        assertEquals(2, s1.totalCount)
        assertEquals(2, s1.totalDays)
        assertEquals(0, s1.currentStreak)   // 9/17 没记，9/16 也没记

        val s2 = repo.stats(today, ledgerId = trip)
        assertEquals(3, s2.totalCount)
        assertEquals(3, s2.totalDays)
        assertEquals(3, s2.currentStreak)   // 15、16、17 连续
    }

    @Test
    fun `使用天数按账本隔离`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")
        add(100L, ledgerId = 1L, day = LocalDate.of(2026, 9, 25))
        add(100L, ledgerId = trip, day = LocalDate.of(2026, 9, 10))

        val today = LocalDate.of(2026, 9, 27)
        assertEquals(3, repo.usedDays(today, ledgerId = 1L))
        assertEquals(18, repo.usedDays(today, ledgerId = trip))
    }

    @Test
    fun `相册按账本隔离`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")

        val photo1 = photoStore.newFileName()
        val photo2 = photoStore.newFileName()
        File(photoStore.dir, photo1).writeText("x")
        File(photoStore.dir, photo2).writeText("x")

        add(100L, ledgerId = 1L, photo = photo1)
        add(200L, ledgerId = trip, photo = photo2)

        assertEquals(1, repo.observeWithPhoto(1L).first().size)
        assertEquals(photo1, repo.observeWithPhoto(1L).first()[0].photoName)
        assertEquals(1, repo.observeWithPhoto(trip).first().size)
        assertEquals(photo2, repo.observeWithPhoto(trip).first()[0].photoName)
    }

    @Test
    fun `预算按账本隔离`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")
        val p = repo.currentPeriod(day15)

        repo.setBudgetForPeriod(p, 300000L, ledgerId = 1L)
        repo.setBudgetForPeriod(p, 800000L, ledgerId = trip)

        assertEquals(300000L, repo.budgetOfPeriod(p, 1L)!!.amountCents)
        assertEquals(800000L, repo.budgetOfPeriod(p, trip)!!.amountCents)
    }

    @Test
    fun `今日可花按账本隔离`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")
        val p = repo.currentPeriod(day15)

        repo.setBudgetForPeriod(p, 300000L, ledgerId = 1L)
        repo.setBudgetForPeriod(p, 300000L, ledgerId = trip)
        add(180000L, ledgerId = 1L)
        // 旅行账本一分没花

        val today = day15
        val s1 = repo.todaySpendableIn(p, today, ledgerId = 1L)!!
        val s2 = repo.todaySpendableIn(p, today, ledgerId = trip)!!
        assertTrue("日常花过钱，今日可花应该更少", s1 < s2)
        assertEquals(
            300000L / com.xiaot.jizhang.util.MonthCycle.remainingDays(p, today),
            s2
        )
    }

    // ---------- 删除账本 ----------

    @Test
    fun `默认账本不能删`() = runTest {
        repo.ensureSeeded()
        assertEquals(-1, repo.deleteLedger(1L))
        assertEquals(1, repo.ledgers().size)
    }

    @Test
    fun `删空账本直接删掉`() = runTest {
        repo.ensureSeeded()
        val id = repo.addLedger("临时", "📒")
        assertEquals(0, repo.deleteLedger(id))
        assertEquals(1, repo.ledgers().size)
    }

    /** 关键：删账本不能丢账目 */
    @Test
    fun `删有账目的账本时账目搬到默认账本一条不丢`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")
        add(1000L, ledgerId = trip)
        add(2000L, ledgerId = trip)
        add(3000L, ledgerId = trip)

        assertEquals(3, repo.countInLedger(trip))
        val moved = repo.deleteLedger(trip)

        assertEquals(3, moved)
        assertEquals(1, repo.ledgers().size)
        assertEquals("账目总条数不能变", 3, db.transactionDao().count())
        val p = repo.currentPeriod(day15)
        assertEquals("全都归到日常账本了", 3, repo.periodList(p, 1L).size)
        assertEquals(6000L, repo.periodSum(TxType.EXPENSE, p, 1L))
    }

    @Test
    fun `删掉当前账本后自动切回默认账本`() = runTest {
        repo.ensureSeeded()
        val id = repo.addLedger("旅行", "✈️")
        repo.setCurrentLedger(id)
        assertEquals(id, repo.currentLedgerId())

        repo.deleteLedger(id)
        assertEquals(1L, repo.currentLedgerId())
    }

    @Test
    fun `删不存在的账本返回-1`() = runTest {
        repo.ensureSeeded()
        assertEquals(-1, repo.deleteLedger(999L))
    }

    @Test
    fun `删除账本不会动别的账本的账目`() = runTest {
        repo.ensureSeeded()
        val a = repo.addLedger("装修", "🔨")
        val b = repo.addLedger("旅行", "✈️")
        add(100L, ledgerId = 1L)
        add(200L, ledgerId = a)
        add(400L, ledgerId = b)

        repo.deleteLedger(a)

        // 日常本来 1 笔，加上从「装修」搬过来的 1 笔 = 2 笔
        assertEquals(2, repo.countInLedger(1L))
        assertEquals(1, repo.countInLedger(b))
        assertEquals(300L, repo.periodSum(TxType.EXPENSE, repo.currentPeriod(day15), 1L))
    }

    // ---------- 清空数据 ----------

    @Test
    fun `清空数据后会重新建默认账本`() = runTest {
        repo.ensureSeeded()
        repo.addLedger("旅行", "✈️")
        repo.clearAll()

        assertEquals(1, repo.ledgers().size)
        assertTrue(repo.ledgers()[0].isDefault)
        assertEquals(1L, repo.currentLedgerId())
    }

    @Test
    fun `清空数据会删掉所有账本的账目`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")
        add(100L, ledgerId = 1L)
        add(200L, ledgerId = trip)
        repo.clearAll()
        assertEquals(0, db.transactionDao().count())
    }

    // ---------- 缓存一致性 ----------

    @Test
    fun `切换账本后默认参数取到的是新账本`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")
        repo.setCurrentLedger(trip)
        add(500L, ledgerId = trip)

        // 不传 ledgerId 时应落到当前账本（旅行）
        val p = repo.currentPeriod(day15)
        assertEquals(1, repo.periodList(p).size)
        assertEquals(500L, repo.periodSum(TxType.EXPENSE, p))
    }

    @Test
    fun `账本被删后当前账本缓存会失效并回退`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")
        repo.setCurrentLedger(trip)
        repo.deleteLedger(trip)
        // 直接读数据库也算得出来（设置里那个 id 已经不存在了）
        assertEquals(1L, repo.currentLedgerId())
        assertNotNull(repo.currentLedger())
    }

    @Test
    fun `统计数量按账本隔离`() = runTest {
        repo.ensureSeeded()
        val trip = repo.addLedger("旅行", "✈️")
        add(100L, ledgerId = 1L)
        add(200L, ledgerId = trip)
        add(300L, ledgerId = trip)

        assertEquals(1, repo.observeTxCount(1L).first())
        assertEquals(2, repo.observeTxCount(trip).first())
        assertEquals(0, repo.observePhotoCount(1L).first())
    }
}
