package com.xiaot.jizhang.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.dao.CategorySum
import com.xiaot.jizhang.data.dao.DaySum
import com.xiaot.jizhang.util.PhotoStore
import java.util.concurrent.CopyOnWriteArrayList
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * v1.4.5 回归 · 图表页不能只查一次数据。
 *
 * 以前图表页进入时查一次就定住：停在图表页时如果有账目在后台变化
 * （AI 自动记账稍后到账、手输页的 3 秒待删除到期、撤销），柱子和分类占比不会跟着变；
 * 而且分类表如果比账目晚读完，分类名字会一直显示成「未知」。
 * 这里用真实 Room 内存库验证两个聚合 Flow 会随增/删自动推送新值。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChartReactiveV145Test {

    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val day: LocalDate = LocalDate.of(2026, 12, 19)

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, PhotoStore(ctx)) { 1_700_000_000_000L }
        runBlocking { repo.ensureSeeded() }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!condition()) delay(10)
        }
    }

    @Test
    fun `停在图表页时_新增账目自动推送到柱子与分类占比_删除后也自动回落`() = runBlocking {
        val cats = repo.categories(TxType.EXPENSE)
        val foodId = cats.find { it.name == "餐饮" }!!.id
        val otherId = cats.find { it.name == "其他" }!!.id

        val firstSave = repo.saveTransactionDetailed(
            TxDraft(type = TxType.EXPENSE, expression = "30", categoryId = foodId, note = "午饭", dateEpochDay = day.toEpochDay())
        )
        assertNull(firstSave.error)
        val firstId = firstSave.id!!

        val emissions = CopyOnWriteArrayList<Pair<List<DaySum>, List<CategorySum>>>()
        val job = launch(Dispatchers.Default) {
            combine(
                repo.observeSumByDay(TxType.EXPENSE, day, day, 1L),
                repo.observeSumByCategory(TxType.EXPENSE, day, day, 1L)
            ) { daySums, catSums -> daySums to catSums }.collect { emissions += it }
        }
        try {
            waitFor { emissions.isNotEmpty() }
            assertEquals(listOf(DaySum(day.toEpochDay(), 3000L)), emissions.last().first)
            assertEquals(mapOf(foodId to 3000L), emissions.last().second.associate { it.categoryId to it.total })

            // 模拟用户停在图表页时，另一个入口（比如 AI 自动记账）又记了一笔
            val secondSave = repo.saveTransactionDetailed(
                TxDraft(type = TxType.EXPENSE, expression = "20", categoryId = otherId, note = "停车", dateEpochDay = day.toEpochDay())
            )
            assertNull(secondSave.error)
            waitFor { emissions.any { it.first.sumOf { d -> d.total } == 5000L } }
            val afterAdd = emissions.last()
            assertEquals(5000L, afterAdd.first.sumOf { it.total })
            assertEquals(
                "分类占比也要跟着变，不能还停在旧数据",
                mapOf(foodId to 3000L, otherId to 2000L),
                afterAdd.second.associate { it.categoryId to it.total }
            )

            // 在别处（或待删除计时到期）真的删掉一笔，图表应自动回落
            repo.deleteTransaction(firstId)
            waitFor { emissions.lastOrNull()?.first?.sumOf { it.total } == 2000L }
            assertEquals(listOf(DaySum(day.toEpochDay(), 2000L)), emissions.last().first)
            assertEquals(mapOf(otherId to 2000L), emissions.last().second.associate { it.categoryId to it.total })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `图表页源码接线_两个数据流都用observe版本且分类加载完成会重算`() {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".")
        while (dir != null && !java.io.File(dir, "src/main/java/com/xiaot/jizhang").isDirectory) dir = dir.parentFile
        val root = java.io.File(dir ?: error("找不到 app 模块目录"), "src/main/java/com/xiaot/jizhang")
        val chart = java.io.File(root, "ui/chart/ChartScreen.kt").readText()
        assertTrue(chart.contains("repo.observeSumByDay(type, period.start, period.end, ledgerId)"))
        assertTrue(chart.contains("repo.observeSumByCategory(type, period.start, period.end, ledgerId)"))
        assertTrue(chart.contains("LaunchedEffect(period, isIncome, ledgerId, categories)"))
        assertTrue(chart.contains(".collect { built ->"))
        assertFalse("不能再退回一次性查询", chart.contains("repo.sumByDay("))
        assertFalse("不能再退回 .first() 快照", chart.contains("repo.sumByCategory("))
        val daos = java.io.File(root, "data/dao/Daos.kt").readText()
        assertTrue(daos.contains("fun observeSumByDay(ledgerId: Long, type: String, startDay: Long, endDay: Long): Flow<List<DaySum>>"))
    }
}
