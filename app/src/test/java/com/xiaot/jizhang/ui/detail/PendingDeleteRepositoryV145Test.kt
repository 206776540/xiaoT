package com.xiaot.jizhang.ui.detail

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.data.TransactionEntity
import com.xiaot.jizhang.data.TxDraft
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.util.PhotoStore
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.4.5 · 真数据库 + 真 [PendingDeleteStore] 的联调回归（针对用户报告的那条路径）：
 *
 * 「手动记账里左滑删一笔 → 立刻切到 AI对话 → 再切回手动记账」。
 *
 * 界面层切走后计时器由 [PendingDeleteStore] 独立持有，到期调用真正的
 * Repository.deleteTransaction，所以最终状态必须是：数据库里没有了、再查也查不到。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PendingDeleteRepositoryV145Test {

    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var scope: CoroutineScope
    private val day = 20_735L // 2026-10-13，只为固定日期，和「今天」无关

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, PhotoStore(ctx)) { 1_700_000_000_000L }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        runBlocking { repo.ensureSeeded() }
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private suspend fun newTx(amount: String = "12.50", note: String = "测试"): TransactionEntity {
        val cat = repo.categories(TxType.EXPENSE).first { it.name == "餐饮" }
        val res = repo.saveTransactionDetailed(
            TxDraft(
                type = TxType.EXPENSE,
                expression = amount,
                categoryId = cat.id,
                note = note,
                dateEpochDay = day
            )
        )
        assertNull("测试数据要先记成功", res.error)
        return db.transactionDao().getById(res.id!!)!!
    }

    private suspend fun row(id: Long): TransactionEntity? = db.transactionDao().getById(id)

    private suspend fun await(what: String, timeoutMs: Long = 3000, cond: () -> Boolean) {
        try {
            withTimeout(timeoutMs) {
                while (!cond()) delay(5)
            }
        } catch (e: Exception) {
            throw AssertionError("等待超时：$what", e)
        }
    }

    private fun store(windowMs: Long) = PendingDeleteStore(scope, windowMs) { id -> repo.deleteTransaction(id) }

    @Test
    fun `切到AI对话不回来_窗口到期后账目从数据库真的删掉了`() = runBlocking {
        val history = CopyOnWriteArrayList<Long>()
        val pending = PendingDeleteStore(scope, 140L) { id ->
            repo.deleteTransaction(id)
            history.add(id)
        }
        val t = newTx()

        pending.schedule(t)
        // 此刻界面已经把这一笔藏起来（DetailGrouping 用 pendingDeleteId 过滤），但数据库还在撤销窗口里
        assertEquals(t.id, pending.pending.value?.id)
        assertNotNull("窗口内还没删，方便撤销", row(t.id))
        Thread.sleep(40)
        assertTrue("不能提前删", history.isEmpty())

        // 模拟用户立刻切到 AI对话、再也不切回来：这里没有任何 undo / 页面重建调用
        await("独立计时器到期并真正删除数据库行") { history.contains(t.id) }
        assertNull("数据库里这一笔必须已经不存在", row(t.id))
        assertEquals("账本里也不该再数到它", 0, repo.countInLedger(1L))
        await("撤销条收起") { pending.pending.value == null }
    }

    @Test
    fun `切回手动记账后撤销条还在_窗口内点撤销账目不删`() = runBlocking {
        val pending = store(windowMs = 260L)
        val t = newTx()
        pending.schedule(t)
        Thread.sleep(50)
        // 切去 AI对话再切回来：控制器是 App 级的同一个实例，pending 仍然指向这一笔
        assertEquals(t.id, pending.pending.value?.id)
        pending.undo()
        assertNull(pending.pending.value)
        Thread.sleep(380)
        assertNotNull("撤销后即使超过原窗口，账也要还在", row(t.id))
        assertEquals(1, repo.countInLedger(1L))
    }

    @Test
    fun `撤销窗口内又滑了第二笔_第一笔不丢、第二笔到期也删掉_最后数据库清零`() = runBlocking {
        val history = CopyOnWriteArrayList<Long>()
        val pending = PendingDeleteStore(scope, 260L) { id ->
            repo.deleteTransaction(id)
            history.add(id)
        }
        val a = newTx(amount = "11", note = "第一笔")
        val b = newTx(amount = "22", note = "第二笔")
        pending.schedule(a)
        Thread.sleep(40)
        pending.schedule(b)
        assertEquals("界面现在只显示第二笔的撤销条", b.id, pending.pending.value?.id)

        await("第一笔立即真正删除") { history.contains(a.id) }
        assertNull(row(a.id))
        assertNotNull("第二笔此刻还在撤销窗口里", row(b.id))
        assertTrue("新的一笔不能提前删", !history.contains(b.id))

        await("第二笔自己的窗口到期后删除") { history.contains(b.id) }
        assertNull(row(b.id))
        assertEquals("两笔都只删一次", listOf(a.id, b.id), history.toList())
        await("撤销条收起") { pending.pending.value == null }
        assertEquals(0, repo.countInLedger(1L))
    }

    @Test
    fun `清空全部数据前先丢弃待删除状态_不会在清空后又冒出来删一次`() = runBlocking {
        val history = CopyOnWriteArrayList<Long>()
        val pending = PendingDeleteStore(scope, 130L) { id ->
            repo.deleteTransaction(id)
            history.add(id)
        }
        val t = newTx()
        pending.schedule(t)
        // 设置页「清空全部数据」的顺序：先丢弃待删状态 → repo.clearAll()
        pending.discardPending()
        repo.clearAll()
        assertNull(pending.pending.value)
        Thread.sleep(260)
        assertTrue("已经丢弃的待删除任务不能再触发", history.isEmpty())
        assertNull("清空后这笔旧账自然也不存在", row(t.id))
        assertEquals(0, repo.countInLedger(1L))
    }
}
