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
 * 数据库与仓库的真实测试（Robolectric 在电脑上跑，不需要插手机）。
 *
 * 重点验证 PRD 7.2 那几条「硬性规定」：
 *   第 4 条 删除账目时要同时删掉照片文件
 *   第 5 条 删除分类要改归属，绝不能丢账目
 *   第 3 条 金额用整数分存储
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var photoStore: PhotoStore
    private lateinit var repo: Repository
    private var fakeNow = 1_700_000_000_000L

    private val sep2026 = YearMonth.of(2026, 9)
    private val day15 = LocalDate.of(2026, 9, 15).toEpochDay()

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        photoStore = PhotoStore(ctx)
        repo = Repository(db, photoStore) { fakeNow }
    }

    @After
    fun tearDown() {
        db.close()
        photoStore.deleteAll()
    }

    private suspend fun expenseCategoryId(name: String = "餐饮"): Long =
        repo.categories(TxType.EXPENSE).first { it.name == name }.id

    /** 把「分」拼成键盘上的表达式，避免用 Double 引入误差 */
    private fun centsToExpr(cents: Long): String {
        val yuan = cents / 100
        val fen = cents % 100
        return if (fen == 0L) "$yuan" else "$yuan." + fen.toString().padStart(2, '0')
    }

    /** 记一笔的快捷方法 */
    private suspend fun addExpense(cents: Long, categoryId: Long, note: String = "", day: Long = day15, photo: String? = null): Long {
        val err = repo.saveTransaction(
            TxDraft(
                type = TxType.EXPENSE,
                expression = centsToExpr(cents),
                categoryId = categoryId,
                note = note,
                dateEpochDay = day,
                photoName = photo
            )
        )
        assertNull("保存不该失败，但返回了 $err", err)
        return db.transactionDao().getByDayRange(1L, day, day).first { it.amountCents == cents }.id
    }

    // ==================== 初始化 ====================

    @Test
    fun `首次启动灌入18个内置分类`() = runTest {
        val seeded = repo.ensureSeeded()
        assertTrue(seeded)
        assertEquals(12, repo.categories(TxType.EXPENSE).size)
        assertEquals(6, repo.categories(TxType.INCOME).size)
    }

    @Test
    fun `重复调用ensureSeeded不会重复灌`() = runTest {
        repo.ensureSeeded()
        val again = repo.ensureSeeded()
        assertFalse(again)
        assertEquals(18, repo.categories(TxType.EXPENSE).size + repo.categories(TxType.INCOME).size)
    }

    @Test
    fun `内置分类全部标记为内置`() = runTest {
        repo.ensureSeeded()
        assertTrue(repo.categories(TxType.EXPENSE).all { it.isBuiltIn })
    }

    // ==================== 保存校验 ====================

    @Test
    fun `没选分类保存失败`() = runTest {
        repo.ensureSeeded()
        val err = repo.saveTransaction(TxDraft(expression = "28", dateEpochDay = day15))
        assertEquals(TxError.NoCategory, err)
    }

    @Test
    fun `金额为0保存失败`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val err = repo.saveTransaction(TxDraft(expression = "0", categoryId = cid, dateEpochDay = day15))
        assertEquals(TxError.NoAmount, err)
    }

    @Test
    fun `表达式非法保存失败`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val err = repo.saveTransaction(TxDraft(expression = "28+", categoryId = cid, dateEpochDay = day15))
        assertEquals(TxError.NoAmount, err)
    }

    @Test
    fun `保存成功并且金额是整数分`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val id = addExpense(2855L, cid, note = "午餐")
        val tx = repo.getTransaction(id)
        assertNotNull(tx)
        assertEquals(2855L, tx!!.amountCents)
        assertEquals("EXPENSE", tx.type)
        assertEquals("午餐", tx.note)
        assertEquals(day15, tx.dateEpochDay)
    }

    @Test
    fun `编辑一笔账`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val id = addExpense(2855L, cid)
        val old = repo.getTransaction(id)!!
        repo.saveTransaction(
            TxDraft(
                id = id,
                type = TxType.EXPENSE,
                expression = "82",
                categoryId = cid,
                dateEpochDay = old.dateEpochDay
            )
        )
        assertEquals(8200L, repo.getTransaction(id)!!.amountCents)
    }

    @Test
    fun `编辑时把旧照片删掉`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val oldPhoto = "old.jpg"
        File(photoStore.dir, oldPhoto).writeText("x")
        val id = addExpense(1000L, cid, photo = oldPhoto)
        assertTrue(photoStore.exists(oldPhoto))

        val old = repo.getTransaction(id)!!
        repo.saveTransaction(
            TxDraft(id = id, expression = "10", categoryId = cid, dateEpochDay = old.dateEpochDay, photoName = null)
        )
        assertFalse("旧照片应该被删掉", photoStore.exists(oldPhoto))
    }

    // ==================== 删除账目要删照片 ====================

    @Test
    fun `删除账目时照片文件一起删掉`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val photoName = photoStore.newFileName()
        File(photoStore.dir, photoName).writeText("fake image")
        val id = addExpense(1000L, cid, photo = photoName)

        assertTrue(photoStore.exists(photoName))
        repo.deleteTransaction(id)
        assertNull(repo.getTransaction(id))
        assertFalse("账目删了，照片也必须删掉", photoStore.exists(photoName))
    }

    // ==================== 删除分类改归属（最关键的一条）====================

    @Test
    fun `删除有账目的分类时账目必须还在只是改成其他`() = runTest {
        repo.ensureSeeded()
        val petId = repo.addCategory("宠物", "🐶", TxType.EXPENSE)
        addExpense(1000L, petId, note = "猫粮")
        addExpense(2000L, petId, note = "狗粮")
        addExpense(3000L, petId, note = "玩具")

        assertEquals(3, repo.countByCategory(petId))
        val beforeTotal = repo.monthSum(TxType.EXPENSE, sep2026)
        assertEquals(6000L, beforeTotal)

        val affected = repo.deleteCategory(petId)

        assertEquals(3, affected)
        val after = repo.monthList(sep2026)
        assertEquals("账目条数不能变", 3, after.size)
        assertEquals("金额不能变", 6000L, repo.monthSum(TxType.EXPENSE, sep2026))

        val fallback = repo.categories(TxType.EXPENSE).first { it.name == "其他" }
        assertTrue("全部账目应改归到「其他」", after.all { it.categoryId == fallback.id })
        assertTrue("分类本身应已删除", repo.categories(TxType.EXPENSE).none { it.id == petId })
    }

    @Test
    fun `内置分类不允许删除`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId("餐饮")
        addExpense(1000L, cid)
        val affected = repo.deleteCategory(cid)
        assertEquals(0, affected)
        assertNotNull("内置分类还在", repo.categories(TxType.EXPENSE).firstOrNull { it.id == cid })
    }

    @Test
    fun `删空的分类不影响别的账目`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        addExpense(1000L, cid)
        val tempId = repo.addCategory("临时", "❓", TxType.EXPENSE)
        repo.deleteCategory(tempId)
        assertEquals(1, repo.monthList(sep2026).size)
    }

    @Test
    fun `拖拽排序会改变九宫格顺序`() = runTest {
        repo.ensureSeeded()
        val before = repo.categories(TxType.EXPENSE).map { it.name }
        assertEquals("餐饮", before.first())

        val entertainment = repo.categories(TxType.EXPENSE).first { it.name == "娱乐" }
        repo.moveCategory(entertainment.id, 0)

        val after = repo.categories(TxType.EXPENSE).map { it.name }
        assertEquals("娱乐", after.first())
        assertEquals(before.size, after.size)
        assertEquals(before.toSet(), after.toSet())
    }

    @Test
    fun `改名后能被查到`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId("餐饮")
        repo.renameCategory(cid, "吃饭", "🍜")
        val c = repo.categories(TxType.EXPENSE).first { it.id == cid }
        assertEquals("吃饭", c.name)
        assertEquals("🍜", c.emoji)
    }

    // ==================== 备注智能提示 ====================

    @Test
    fun `记录过的备注能被提示出来`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        addExpense(1000L, cid, note = "早餐")
        addExpense(2000L, cid, note = "早餐")
        addExpense(1500L, cid, note = "午餐")

        val s = repo.suggestNotes("早")
        assertEquals(listOf("早餐"), s)
    }

    @Test
    fun `没匹配的备注不提示`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        addExpense(1000L, cid, note = "早餐")
        assertEquals(emptyList<String>(), repo.suggestNotes("晚"))
    }

    @Test
    fun `空白的备注不记进历史`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        addExpense(1000L, cid, note = "   ")
        assertEquals(0, db.noteHistoryDao().count())
    }

    @Test
    fun `用得多排前面`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        addExpense(100L, cid, note = "早餐A")
        addExpense(100L, cid, note = "早餐B")
        fakeNow += 1000
        addExpense(100L, cid, note = "早餐B")
        fakeNow += 1000
        addExpense(100L, cid, note = "早餐B")

        val s = repo.suggestNotes("早餐")
        assertEquals("早餐B", s.first())
    }

    // ==================== 合计与聚合 ====================

    @Test
    fun `月度收支合计`() = runTest {
        repo.ensureSeeded()
        val expense = expenseCategoryId()
        val salary = repo.categories(TxType.INCOME).first { it.name == "工资" }.id
        addExpense(2855L, expense)
        addExpense(1000L, expense)
        repo.saveTransaction(
            TxDraft(type = TxType.INCOME, expression = "5000", categoryId = salary, dateEpochDay = day15)
        )
        assertEquals(3855L, repo.monthSum(TxType.EXPENSE, sep2026))
        assertEquals(500000L, repo.monthSum(TxType.INCOME, sep2026))
    }

    @Test
    fun `按分类聚合且金额从大到小`() = runTest {
        repo.ensureSeeded()
        val food = expenseCategoryId("餐饮")
        val shop = expenseCategoryId("购物")
        addExpense(1000L, food)
        addExpense(5000L, shop)
        addExpense(2000L, food)

        val sums = repo.sumByCategory(TxType.EXPENSE, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30)).first()
        assertEquals(2, sums.size)
        // 购物 5000 > 餐饮 3000，必须购物在前
        assertEquals(shop, sums[0].categoryId)
        assertEquals(5000L, sums[0].total)
        assertEquals(food, sums[1].categoryId)
        assertEquals(3000L, sums[1].total)
    }

    @Test
    fun `按天聚合`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        addExpense(1000L, cid, day = day15)
        addExpense(2000L, cid, day = day15)
        addExpense(500L, cid, day = day15 + 1)

        val sums = repo.sumByDay(TxType.EXPENSE, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))
        assertEquals(2, sums.size)
        assertEquals(3000L, sums[0].total)
    }

    @Test
    fun `当天最大三笔`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        listOf(100L, 900L, 500L, 300L).forEach { addExpense(it, cid, day = day15) }
        val top = repo.topThreeOfDay(TxType.EXPENSE, LocalDate.of(2026, 9, 15))
        assertEquals(3, top.size)
        assertEquals(900L, top[0].amountCents)
        assertEquals(500L, top[1].amountCents)
        assertEquals(300L, top[2].amountCents)
    }

    // ==================== 相册 ====================

    @Test
    fun `只有带照片的账目进相册`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val photo = photoStore.newFileName()
        File(photoStore.dir, photo).writeText("x")
        addExpense(1000L, cid, photo = photo)
        addExpense(2000L, cid)
        val withPhoto = repo.observeWithPhoto(1L).first()
        assertEquals(1, withPhoto.size)
        assertEquals(photo, withPhoto[0].photoName)
    }

    // ==================== 预算 ====================

    @Test
    fun `设置和读取预算`() = runTest {
        repo.ensureSeeded()
        repo.setBudget(sep2026, 300000L)
        val b = repo.budgetOf(sep2026)
        assertNotNull(b)
        assertEquals(300000L, b!!.amountCents)
        assertEquals("2026-09-01", b.monthKey)   // 周期主键带开始日
    }

    @Test
    fun `没设预算时今日可花返回null`() = runTest {
        repo.ensureSeeded()
        assertNull(repo.todaySpendable(sep2026, LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `今日可花跟着账目实时变`() = runTest {
        repo.ensureSeeded()
        repo.setBudget(sep2026, 300000L)
        val cid = expenseCategoryId()
        addExpense(180000L, cid, day = LocalDate.of(2026, 9, 10).toEpochDay())

        // 9月27日：剩余预算 120000 分，剩余 4 天 -> 30000
        assertEquals(30000L, repo.todaySpendable(sep2026, LocalDate.of(2026, 9, 27)))

        // 再花 100 元 -> 剩余 110000 / 4 = 27500
        addExpense(10000L, cid, day = LocalDate.of(2026, 9, 20).toEpochDay())
        assertEquals(27500L, repo.todaySpendable(sep2026, LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `超支后今日可花是0`() = runTest {
        repo.ensureSeeded()
        repo.setBudget(sep2026, 100000L)
        addExpense(150000L, expenseCategoryId())
        assertEquals(0L, repo.todaySpendable(sep2026, LocalDate.of(2026, 9, 27)))
    }

    // ==================== 设置 ====================

    @Test
    fun `设置的读写`() = runTest {
        repo.putSetting(SettingsKeys.THEME_MODE, "DARK")
        assertEquals("DARK", repo.getSetting(SettingsKeys.THEME_MODE))
        assertNull(repo.getSetting("不存在的键"))
    }

    @Test
    fun `布尔设置带默认值`() = runTest {
        assertTrue(repo.getBoolSetting(SettingsKeys.SOUND_ENABLED, true))
        repo.putSetting(SettingsKeys.SOUND_ENABLED, "false")
        assertFalse(repo.getBoolSetting(SettingsKeys.SOUND_ENABLED, true))
    }

    // ==================== 清空全部数据 ====================

    @Test
    fun `清空数据后账目照片都没了但内置分类会回来`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val photo = photoStore.newFileName()
        File(photoStore.dir, photo).writeText("x")
        addExpense(1000L, cid, photo = photo)
        repo.setBudget(sep2026, 300000L)

        repo.clearAll()

        assertEquals(0, repo.monthList(sep2026).size)
        assertNull(repo.budgetOf(sep2026))
        assertFalse("照片文件也要清掉", photoStore.exists(photo))
        assertEquals("内置分类要重新灌回来", 12, repo.categories(TxType.EXPENSE).size)
        assertEquals(6, repo.categories(TxType.INCOME).size)
    }

    // ==================== 孤儿照片清理 ====================

    @Test
    fun `清理没有对应账目的孤儿照片`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val used = photoStore.newFileName()
        val orphan = photoStore.newFileName()
        File(photoStore.dir, used).writeText("x")
        File(photoStore.dir, orphan).writeText("x")
        addExpense(1000L, cid, photo = used)

        val removed = repo.cleanOrphanPhotos()
        assertEquals(1, removed)
        assertTrue(photoStore.exists(used))
        assertFalse(photoStore.exists(orphan))
    }

    // ==================== 使用天数 ====================

    @Test
    fun `没有账目时使用天数为0`() = runTest {
        repo.ensureSeeded()
        assertEquals(0, repo.usedDays(LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `使用天数从第一笔账算起`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        addExpense(100L, cid, day = LocalDate.of(2026, 9, 25).toEpochDay())
        assertEquals(3, repo.usedDays(LocalDate.of(2026, 9, 27)))
    }
}
