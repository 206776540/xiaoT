package com.xiaot.jizhang.ui.detail

import com.xiaot.jizhang.data.TransactionEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 「手动记账」左滑 / 长按删除后的 3 秒撤销窗口（v1.4.5 修复）。
 *
 * 【以前为什么会「删了又回来」】
 * 老的计时器写在明细页的手动层里（LaunchedEffect）。左滑后计时器开始倒数 3 秒，
 * 可用户一点「AI对话」切过去，Compose 就会把手动层整个拆掉，连同里面的计时器一起取消；
 * 待删除的那一笔又只存在界面内存里，回来时已经忘了。结果：账没删，撤销条也没了。
 *
 * 【现在的做法】
 * 把「哪一笔在等删除」和「3 秒计时」挪到这个 App 全程活着的对象里（放在 [com.xiaot.jizhang.di.Graph]）：
 *  - 切到 AI 对话、切到底部别的页、甚至转屏，手动层被拆掉，这里的计时器照样走完并真正删除；
 *  - 回来时手动层重新订阅 [pending]，3 秒还没到就继续显示撤销条，账目也仍然藏着；
 *  - 3 秒内又滑了另一笔：上一笔的撤销机会立即结束并马上删掉，不会因为「换了待删对象」而漏删；
 *  - 点「撤销」或者清空全部数据时调用 [undo] / [discardPending] 取消这一次删除。
 *
 * 注意：这里仍然只延迟 3 秒（保留原来的撤销交互）；如果 App 进程在这 3 秒内被系统杀掉，
 * 这次还没落库的删除会丢失——这是「先隐藏、到期再删」这种交互本身的边界，不是本次用户遇到的现象。
 */
class PendingDeleteStore(
    private val scope: CoroutineScope,
    private val windowMs: Long = UNDO_WINDOW_MS,
    private val onDelete: suspend (Long) -> Unit
) {

    private val _pending = MutableStateFlow<TransactionEntity?>(null)

    /** 当前正在等 3 秒到期的那一笔；null 表示没有待删除的账目。 */
    val pending: StateFlow<TransactionEntity?> = _pending.asStateFlow()

    private var timer: Job? = null

    /** 每换一次待删对象 / 撤销一次就加一，用来让已经过期的旧计时器闭嘴 */
    private var generation = 0L

    /** 用户左滑或确认长按删除某一笔：先藏起来，给 3 秒撤销机会，到期后真正调用 [onDelete]。 */
    fun schedule(tx: TransactionEntity) {
        val previous = _pending.value
        val gen = ++generation
        timer?.cancel()
        timer = null
        _pending.value = tx

        // 上一笔还没到期就又删了另一笔：上一笔不再等，立刻真正删除，避免两笔都丢。
        if (previous != null && previous.id != tx.id) {
            scope.launch { commitQuietly(previous.id) }
        }

        timer = scope.launch {
            try {
                if (windowMs > 0L) delay(windowMs)
                if (generation != gen || _pending.value?.id != tx.id) return@launch
                commitQuietly(tx.id)
            } finally {
                // 只有自己还是当前这一轮时才清空；被新的一笔替换或被撤销时不能误清新状态
                if (generation == gen) _pending.value = null
            }
        }
    }

    /** 点「撤销」：取消这一轮还没到期的删除，账目原样保留。 */
    fun undo() {
        if (_pending.value == null) return
        generation++
        timer?.cancel()
        timer = null
        _pending.value = null
    }

    /**
     * 不要删了，只是把界面上的「待删除」状态忘掉（例如「清空全部数据」时数据库已经整体清空）。
     * 和 [undo] 的区别只是语义，行为都是取消计时器并且不调用 [onDelete]。
     */
    fun discardPending() = undo()

    private suspend fun commitQuietly(id: Long) {
        try {
            onDelete(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 删除失败就保持原样：计时器的 finally 会把 pending 清掉，账目重新显示，不会假装已删除。
        }
    }

    companion object {
        const val UNDO_WINDOW_MS = 3000L
    }
}
