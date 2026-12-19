package com.xiaot.jizhang.ui.detail

import com.xiaot.jizhang.data.TransactionEntity
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.4.5 · 「左滑删除 → 3 秒撤销」的待删除队列。
 *
 * 用户报告的 bug：手动记账里左滑删一笔，马上切到「AI对话」再切回来，账还在。
 * 根因是老计时器长在手动记账页面里，页面一被切走就跟着被取消。
 * 这里验证新的 [PendingDeleteStore] 是独立计时、独立于页面的：
 * 就算「页面」再也没回来，时间一到也会真正删除。
 */
class PendingDeleteStoreTest {

    private fun tx(id: Long) = TransactionEntity(
        id = id,
        type = "EXPENSE",
        amountCents = 1200,
        categoryId = 1L,
        note = "第 $id 笔",
        dateEpochDay = 20_000L,
        createdAt = 1L,
        updatedAt = 1L
    )

    private fun scope() = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun waitUntil(what: String, timeoutMs: Long = 3000, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("等待超时：$what")
            Thread.sleep(5)
        }
    }

    @Test
    fun `撤销窗口默认还是3秒`() {
        assertEquals(3000L, PendingDeleteStore.UNDO_WINDOW_MS)
    }

    @Test
    fun `左滑后先进入待删除_窗口内不删_到期才真正删除一次`() {
        val scope = scope()
        val deleted = CopyOnWriteArrayList<Long>()
        val store = PendingDeleteStore(scope, windowMs = 160L) { id -> deleted.add(id) }
        val t = tx(7L)

        store.schedule(t)
        assertSame("窗口期间界面要能看到这一笔正在等撤销", t, store.pending.value)
        Thread.sleep(60)
        assertTrue("还没到 3 秒（测试里缩短成 160ms）不能提前删", deleted.isEmpty())

        waitUntil("到期后真正删除") { deleted.contains(7L) }
        waitUntil("删除后收起撤销条") { store.pending.value == null }
        assertEquals("只能删一次", listOf(7L), deleted.toList())
        scope.cancel()
    }

    @Test
    fun `页面切走不再调用它_计时器照样到期删除`() {
        val scope = scope()
        val deleted = CopyOnWriteArrayList<Long>()
        val store = PendingDeleteStore(scope, windowMs = 120L) { id -> deleted.add(id) }
        // 模拟手动记账层被切走：schedule 之后再没有任何界面回调（不 undo、不重建、不轮询）
        store.schedule(tx(1L))
        waitUntil("独立计时器删除") { deleted.contains(1L) }
        assertNull("回来后不应再显示已过期的撤销条", store.pending.value)
        scope.cancel()
    }

    @Test
    fun `窗口内点撤销_账不删_撤销条收起_过了原窗口也不会秋后算账`() {
        val scope = scope()
        val deleted = CopyOnWriteArrayList<Long>()
        val store = PendingDeleteStore(scope, windowMs = 250L) { id -> deleted.add(id) }
        store.schedule(tx(3L))
        Thread.sleep(40)
        store.undo()
        assertNull(store.pending.value)
        Thread.sleep(420)
        assertTrue("撤销后即使超过原窗口也不能再删", deleted.isEmpty())
        scope.cancel()
    }

    @Test
    fun `撤销后还能继续删下一笔`() {
        val scope = scope()
        val deleted = CopyOnWriteArrayList<Long>()
        val store = PendingDeleteStore(scope, windowMs = 100L) { id -> deleted.add(id) }
        store.schedule(tx(1L))
        store.undo()
        store.schedule(tx(2L))
        waitUntil("第二笔到期删除") { deleted.contains(2L) }
        Thread.sleep(180)
        assertEquals("第一笔已撤销、第二笔删掉", listOf(2L), deleted.toList())
        scope.cancel()
    }

    @Test
    fun `窗口内又滑了另一笔_上一笔立即删除_新的一笔等自己的窗口`() {
        val scope = scope()
        val deleted = CopyOnWriteArrayList<Long>()
        val store = PendingDeleteStore(scope, windowMs = 300L) { id -> deleted.add(id) }
        store.schedule(tx(1L))
        Thread.sleep(50)
        store.schedule(tx(2L))

        // 换待删对象不能把上一笔的删除弄丢：上一笔的撤销机会立即结束，马上删掉
        assertEquals(2L, store.pending.value?.id)
        waitUntil("上一笔马上删", timeoutMs = 250) { deleted.contains(1L) }
        assertTrue("新的一笔还在等自己的撤销窗口", !deleted.contains(2L))

        waitUntil("新的一笔到期删") { deleted.contains(2L) }
        waitUntil("最后清空待删状态") { store.pending.value == null }
        assertEquals("两笔都只删一次", listOf(1L, 2L), deleted.toList())
        scope.cancel()
    }

    @Test
    fun `清空全部数据时丢弃待删除状态_不删旧账也不再显示撤销条`() {
        val scope = scope()
        val deleted = CopyOnWriteArrayList<Long>()
        val store = PendingDeleteStore(scope, windowMs = 120L) { id -> deleted.add(id) }
        store.schedule(tx(9L))
        store.discardPending()
        assertNull(store.pending.value)
        Thread.sleep(240)
        assertTrue("丢弃状态不能顺手把（已经被统一清空的）旧账再删一次", deleted.isEmpty())
        scope.cancel()
    }

    @Test
    fun `删除失败不会假装成功_撤销条收起让账目重新出现`() {
        val scope = scope()
        val store = PendingDeleteStore(scope, windowMs = 60L) { throw IllegalStateException("模拟数据库失败") }
        store.schedule(tx(5L))
        waitUntil("失败后收起待删状态") { store.pending.value == null }
        assertNull(store.pending.value)
        scope.cancel()
    }

    @Test
    fun `重复对同一笔发起待删除_只会真正删一次`() {
        val scope = scope()
        val deleted = CopyOnWriteArrayList<Long>()
        val store = PendingDeleteStore(scope, windowMs = 120L) { id -> deleted.add(id) }
        val t = tx(8L)
        store.schedule(t)
        Thread.sleep(30)
        store.schedule(t)
        waitUntil("到期删除") { deleted.contains(8L) }
        Thread.sleep(180)
        assertEquals("同一笔重复排队不应删两次", listOf(8L), deleted.toList())
        scope.cancel()
    }
}
