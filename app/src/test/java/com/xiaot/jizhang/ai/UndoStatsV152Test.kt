package com.xiaot.jizhang.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.data.TxDraft
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.util.LedgerStats
import com.xiaot.jizhang.util.PhotoStore
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
 * v1.5.2 回归：撤销一笔账以后，「我的」页的「记账总笔数」必须跟着减一。
 * 用真的内存数据库 + 假 AI 网关复现，不碰真机。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UndoStatsV152Test {

    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var store: AiSettingsStore
    private lateinit var scope: CoroutineScope
    private val day: LocalDate = LocalDate.of(2026, 12, 19)
    private val ledgerId = 1L
    private val testConfig = AiConfig(
        providerId = "custom",
        baseUrl = "https://example.com/v1",
        model = "test-model",
        apiKey = "sk-test-123"
    )

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, PhotoStore(ctx)) { 1_700_000_000_000L }
        runBlocking { repo.ensureSeeded() }
        store = AiSettingsStore(repo)
        runBlocking { store.save(testConfig) }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private fun waitFor(what: String, timeoutMs: Long = 5000, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("等待超时：$what")
            Thread.sleep(5)
        }
    }

    private suspend fun expenseDraft(cents: Long, dayEpoch: Long = day.toEpochDay()): TxDraft {
        val cid = repo.categories(TxType.EXPENSE).first { it.name == "餐饮" }.id
        val expression = if (cents % 100 == 0L) "${cents / 100}" else "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
        return TxDraft(type = TxType.EXPENSE, expression = expression, categoryId = cid, note = "", dateEpochDay = dayEpoch)
    }

    @Test
    fun `同一天两笔_删除一笔后观察到的总笔数减一_总天数不变`() = runBlocking {
        val first = repo.saveTransactionDetailed(expenseDraft(1000L))
        val second = repo.saveTransactionDetailed(expenseDraft(2000L))
        assertNull(first.error)
        assertNull(second.error)

        val seen = CopyOnWriteArrayList<LedgerStats>()
        val job = scope.launch {
            repo.observeStats(today = day, ledgerId = ledgerId).collect { seen.add(it) }
        }
        waitFor("第一笔推送两笔") { seen.lastOrNull()?.totalCount == 2 }
        assertEquals(1, seen.last().totalDays)

        repo.deleteTransaction(first.id!!)
        waitFor("删除后总笔数应变成 1") { seen.lastOrNull()?.totalCount == 1 }
        assertEquals("同一天还剩一笔，总天数仍为 1", 1, seen.last().totalDays)

        repo.deleteTransaction(second.id!!)
        waitFor("删除后总笔数应变成 0") { seen.lastOrNull()?.totalCount == 0 }
        assertEquals(0, seen.last().totalDays)
        job.cancel()
    }

    @Test
    fun `ai撤销已入账草稿后_总笔数自动从一变成零`() = runBlocking {
        val gw = object : AiGateway {
            override suspend fun complete(config: AiConfig, systemPrompt: String, userText: String, images: List<AiImage>): String =
                """{"reply":"记好啦","items":[{"type":"expense","amount":"12.5","category":"餐饮","note":"午饭","date":"2026-12-19"}]}"""
            override suspend fun ping(config: AiConfig): String = "pong"
        }
        val c = AiChatController(gw, repo, store, { day }, scope)
        val seen = CopyOnWriteArrayList<LedgerStats>()
        val statsJob = scope.launch {
            repo.observeStats(today = day, ledgerId = ledgerId).collect { seen.add(it) }
        }
        waitFor("初始统计") { seen.isNotEmpty() }
        assertEquals(0, seen.last().totalCount)

        c.send("午饭12.5")
        waitFor("草稿生成") { !c.state.value.thinking && c.state.value.batches.isNotEmpty() }
        val batch = c.state.value.batches.values.first()
        val itemId = batch.items.single().id
        c.confirm(batch.id)
        waitFor("已入账") {
            c.state.value.confirmingBatchId == null && c.state.value.batches[batch.id]?.items?.single()?.status == DraftStatus.POSTED
        }
        waitFor("总笔数变 1") { seen.last().totalCount == 1 }

        c.undo(itemId)
        waitFor("卡片变已撤销") { c.state.value.batches[batch.id]?.items?.single()?.status == DraftStatus.REVOKED }
        waitFor("撤销落库") { runBlocking { repo.countInLedger(ledgerId) } == 0 }
        waitFor("撤销后总笔数应变成 0") { seen.last().totalCount == 0 }
        assertTrue("撤销后不应再有记录", seen.last().totalCount == 0)
        statsJob.cancel()
    }
}
