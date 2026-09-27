package com.xiaot.jizhang.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.util.PhotoStore
import com.xiaot.jizhang.util.SearchQueryParser
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 搜索测试（需求 9）。
 *
 * 能搜：备注、分类名、金额；搜的是整个账本的历史，不只是当前账期。
 *
 * 这里有一类特别重要的回归测试：**用户输入里的 % 和 _ 不能被当成通配符**。
 * 搜 "50%" 的时候如果没转义，LIKE 会变成 "%50%%"，
 * 结果把 "50元午餐"、"500块" 全都捞出来，用户会以为搜索坏了。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RepositorySearchTest {

    private lateinit var db: AppDatabase
    private lateinit var photoStore: PhotoStore
    private lateinit var repo: Repository

    private val day = LocalDate.of(2026, 9, 15)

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

    private suspend fun catId(name: String, type: TxType = TxType.EXPENSE): Long =
        repo.categories(type).first { it.name == name }.id

    private fun centsToExpr(cents: Long): String {
        val yuan = cents / 100
        val fen = cents % 100
        return if (fen == 0L) "$yuan" else "$yuan." + fen.toString().padStart(2, '0')
    }

    private suspend fun add(
        cents: Long,
        note: String = "",
        categoryId: Long? = null,
        type: TxType = TxType.EXPENSE,
        date: LocalDate = day,
        ledgerId: Long? = null
    ): Long {
        val cid = categoryId ?: catId(if (type == TxType.EXPENSE) "餐饮" else "工资", type)
        val err = repo.saveTransaction(
            TxDraft(
                type = type,
                expression = centsToExpr(cents),
                categoryId = cid,
                note = note,
                dateEpochDay = date.toEpochDay()
            ),
            ledgerId = ledgerId
        )
        assertNull("保存不该失败：$err", err)
        return db.transactionDao()
            .getByDayRange(ledgerId ?: 1L, date.toEpochDay(), date.toEpochDay())
            .first { it.amountCents == cents && it.note == note }.id
    }

    private suspend fun search(text: String, type: TxType? = null, limit: Int = Repository.SEARCH_LIMIT) =
        repo.search(SearchQueryParser.parse(text), type, 1L, limit)

    private suspend fun searchNotes(text: String, type: TxType? = null): List<String> =
        search(text, type).map { it.note }

    // ==================== 基本匹配 ====================

    @Test
    fun `空查询返回空`() = runTest {
        repo.ensureSeeded()
        add(2800L, note = "午饭")
        assertTrue(repo.search(SearchQueryParser.parse("")).isEmpty())
        assertTrue(repo.search(SearchQueryParser.parse("   ")).isEmpty())
        assertEquals(0, repo.searchCount(SearchQueryParser.parse(""), null, 1L))
    }

    @Test
    fun `按备注搜得到`() = runTest {
        repo.ensureSeeded()
        add(2800L, note = "午饭")
        add(5000L, note = "打车")
        assertEquals(listOf("午饭"), searchNotes("午饭"))
    }

    @Test
    fun `备注是模糊匹配`() = runTest {
        repo.ensureSeeded()
        add(2800L, note = "公司楼下午饭")
        assertEquals(listOf("公司楼下午饭"), searchNotes("午饭"))
        assertEquals(listOf("公司楼下午饭"), searchNotes("楼下"))
    }

    @Test
    fun `搜不到就是空`() = runTest {
        repo.ensureSeeded()
        add(2800L, note = "午饭")
        assertTrue(search("不存在的词").isEmpty())
    }

    @Test
    fun `按分类名搜得到`() = runTest {
        repo.ensureSeeded()
        add(2800L, note = "随便写")
        add(5000L, note = "也随便", categoryId = catId("购物"))
        assertEquals(listOf("随便写"), searchNotes("餐饮"))
    }

    /** 分类改名之后要按新名字能搜到 */
    @Test
    fun `分类改名后按新名字搜得到`() = runTest {
        repo.ensureSeeded()
        val cid = repo.addCategory("宠物", "🐱", TxType.EXPENSE)
        add(9900L, note = "猫粮", categoryId = cid)

        assertEquals(listOf("猫粮"), searchNotes("宠物"))

        repo.renameCategory(cid, "毛孩子", "🐱")
        assertEquals(listOf("猫粮"), searchNotes("毛孩子"))
        assertTrue("旧名字不该再搜得到", search("宠物").isEmpty())
    }

    // ==================== 金额 ====================

    @Test
    fun `按金额搜得到`() = runTest {
        repo.ensureSeeded()
        add(2800L, note = "这笔正好 28")
        add(3000L, note = "这是 30")
        assertEquals(listOf("这笔正好 28"), searchNotes("28"))
    }

    @Test
    fun `金额按分精确匹配`() = runTest {
        repo.ensureSeeded()
        add(2850L, note = "甲")
        add(2800L, note = "乙")
        // 28.5 元只该命中 2850 那一笔（两条备注里都没有 "28.5" 这几个字符）
        assertEquals(listOf("甲"), searchNotes("28.5"))
        assertEquals(listOf("甲"), searchNotes("28.50"))
        assertEquals(listOf("甲"), searchNotes("¥28.5"))
    }

    @Test
    fun `带货币符号也能搜`() = runTest {
        repo.ensureSeeded()
        add(2800L, note = "午饭")
        assertEquals(listOf("午饭"), searchNotes("¥28"))
    }

    @Test
    fun `金额搜的是数字也搜的是备注`() = runTest {
        repo.ensureSeeded()
        // 一条金额正好 28 元，一条备注里写了 28 号
        add(2800L, note = "不算备注")
        add(9999L, note = "28号交房租")
        val notes = searchNotes("28").sorted()
        assertEquals(listOf("28号交房租", "不算备注"), notes)
    }

    @Test
    fun `搜金额也能按类型过滤`() = runTest {
        repo.ensureSeeded()
        add(2800L, note = "支出 28")
        add(2800L, note = "收入 28", type = TxType.INCOME)
        assertEquals(listOf("支出 28"), searchNotes("28", TxType.EXPENSE))
        assertEquals(listOf("收入 28"), searchNotes("28", TxType.INCOME))
    }

    // ==================== 通配符转义（关键回归）====================

    @Test
    fun `百分号当普通字符`() = runTest {
        repo.ensureSeeded()
        add(1000L, note = "50%折扣")
        add(2000L, note = "50元午餐")
        add(3000L, note = "500块")

        assertEquals(
            "没转义的话这三条都会被捞出来",
            listOf("50%折扣"),
            searchNotes("50%")
        )
    }

    @Test
    fun `下划线当普通字符`() = runTest {
        repo.ensureSeeded()
        add(1000L, note = "a_b")
        add(2000L, note = "axb")

        assertEquals(listOf("a_b"), searchNotes("a_b"))
    }

    @Test
    fun `反斜杠当普通字符`() = runTest {
        repo.ensureSeeded()
        add(1000L, note = "C:\\temp")
        add(2000L, note = "C:temp")
        assertEquals(listOf("C:\\temp"), searchNotes("C:\\"))
    }

    // ==================== 大小写 ====================

    @Test
    fun `英文大小写不敏感`() = runTest {
        repo.ensureSeeded()
        add(3500L, note = "Coffee")
        assertEquals(listOf("Coffee"), searchNotes("coffee"))
        assertEquals(listOf("Coffee"), searchNotes("COFFEE"))
    }

    // ==================== 类型过滤 ====================

    @Test
    fun `只看支出`() = runTest {
        repo.ensureSeeded()
        add(1000L, note = "同样的备注")
        add(2000L, note = "同样的备注", type = TxType.INCOME)

        assertEquals(2, search("同样的备注").size)
        val onlyExpense = search("同样的备注", TxType.EXPENSE)
        assertEquals(1, onlyExpense.size)
        assertEquals(TxType.EXPENSE.name, onlyExpense[0].type)
    }

    @Test
    fun `只看收入`() = runTest {
        repo.ensureSeeded()
        add(1000L, note = "同样的备注")
        add(2000L, note = "同样的备注", type = TxType.INCOME)

        val onlyIncome = search("同样的备注", TxType.INCOME)
        assertEquals(1, onlyIncome.size)
        assertEquals(TxType.INCOME.name, onlyIncome[0].type)
        assertEquals(2000L, onlyIncome[0].amountCents)
    }

    // ==================== 范围与顺序 ====================

    @Test
    fun `搜索跨整个历史不只当前账期`() = runTest {
        repo.ensureSeeded()
        add(1000L, note = "很久以前聚餐", date = LocalDate.of(2020, 1, 1))
        add(2000L, note = "上个月聚餐", date = LocalDate.of(2026, 8, 20))
        add(3000L, note = "今天聚餐", date = LocalDate.of(2026, 9, 15))

        // 三笔分别落在 2020 年、上个月、今天，用一个词全都得搜出来
        assertEquals(3, search("聚餐").size)
        assertEquals(listOf("很久以前聚餐"), searchNotes("很久以前"))
        assertEquals(listOf("上个月聚餐"), searchNotes("上个月"))
        assertEquals(listOf("今天聚餐"), searchNotes("今天"))
    }

    @Test
    fun `结果按日期倒序`() = runTest {
        repo.ensureSeeded()
        add(1000L, note = "打车", date = LocalDate.of(2026, 9, 1))
        add(2000L, note = "打车", date = LocalDate.of(2026, 9, 20))
        add(3000L, note = "打车", date = LocalDate.of(2026, 9, 10))

        val dates = search("打车").map { it.dateEpochDay }
        assertEquals(dates.sortedDescending(), dates)
    }

    @Test
    fun `limit 会截断结果`() = runTest {
        repo.ensureSeeded()
        repeat(5) { i -> add(1000L + i, note = "午饭", date = day.minusDays(i.toLong())) }

        assertEquals(5, search("午饭").size)
        assertEquals(2, search("午饭", limit = 2).size)
    }

    @Test
    fun `命中总数不受 limit 影响`() = runTest {
        repo.ensureSeeded()
        repeat(5) { i -> add(1000L + i, note = "午饭", date = day.minusDays(i.toLong())) }

        val q = SearchQueryParser.parse("午饭")
        assertEquals(5, repo.searchCount(q, null, 1L))
        assertEquals(2, repo.search(q, null, 1L, limit = 2).size)
    }

    // ==================== 隔离 ====================

    @Test
    fun `搜索按账本隔离`() = runTest {
        repo.ensureSeeded()
        val other = repo.addLedger("装修", "🔨")
        add(1000L, note = "瓷砖")
        add(2000L, note = "瓷砖", ledgerId = other)

        val q = SearchQueryParser.parse("瓷砖")
        assertEquals(1, repo.search(q, null, 1L).size)
        assertEquals(1, repo.search(q, null, other).size)
        assertEquals(1000L, repo.search(q, null, 1L)[0].amountCents)
        assertEquals(2000L, repo.search(q, null, other)[0].amountCents)
    }

    // ==================== 删除之后 ====================

    @Test
    fun `删掉的账目搜不到`() = runTest {
        repo.ensureSeeded()
        val id = add(2800L, note = "午饭")
        add(5000L, note = "午饭")

        assertEquals(2, search("午饭").size)
        repo.deleteTransaction(id)
        assertEquals(1, search("午饭").size)
        assertEquals(5000L, search("午饭")[0].amountCents)
    }

    // ==================== 和明细 / 相册不冲突 ====================

    @Test
    fun `带照片的账目也能搜到`() = runTest {
        repo.ensureSeeded()
        val photo = photoStore.newFileName()
        java.io.File(photoStore.dir, photo).writeText("x")
        val err = repo.saveTransaction(
            TxDraft(
                type = TxType.EXPENSE,
                expression = "28",
                categoryId = catId("餐饮"),
                note = "拍照的午饭",
                dateEpochDay = day.toEpochDay(),
                photoName = photo
            )
        )
        assertNull(err)

        val hit = search("拍照")
        assertEquals(1, hit.size)
        assertEquals(photo, hit[0].photoName)
    }

    @Test
    fun `搜索不会动数据`() = runTest {
        repo.ensureSeeded()
        add(2800L, note = "午饭")
        search("午饭")
        search("28")
        search("餐饮")
        assertEquals(1, db.transactionDao().count())
    }
}
