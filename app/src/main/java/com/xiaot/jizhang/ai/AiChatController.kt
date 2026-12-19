package com.xiaot.jizhang.ai

import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.data.TxValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

/** 对话气泡是谁说的 */
enum class AiChatRole { USER, AI, ERROR }

/**
 * 对话里的一条气泡。
 * @param batchId 只有 AI 气泡可能带：它识别出来的那批草稿放在 state.batches[batchId] 里
 * @param retryText 失败气泡专用：有值表示可以「重试」，值是当时用户说的那句话
 * @param needsSettings 失败气泡专用：是配置问题（没填 Key 等），引导去 AI 设置
 */
data class AiChatMessage(
    val id: Long,
    val role: AiChatRole,
    val text: String,
    val batchId: Long? = null,
    val retryText: String? = null,
    val needsSettings: Boolean = false
)

/** 一次 AI 回复带回来的那批草稿 */
data class AiBatch(val id: Long, val items: List<DraftItem>) {
    val pendingItems: List<DraftItem> get() = items.filter { it.status == DraftStatus.PENDING }
    val pendingCompleteCount: Int get() = items.count { it.status == DraftStatus.PENDING && it.isComplete }
    val pendingIncompleteCount: Int get() = items.count { it.status == DraftStatus.PENDING && !it.isComplete }

    /** 能不能点「确认记账」：至少有一笔待确认，而且待确认的每一笔都填齐了 */
    val canConfirm: Boolean get() = pendingItems.isNotEmpty() && pendingIncompleteCount == 0
}

/**
 * 「AI对话」这一页的全部状态。只放在内存里：退出 App 就没了，不写数据库。
 */
data class AiChatState(
    val messages: List<AiChatMessage> = emptyList(),
    val batches: Map<Long, AiBatch> = emptyMap(),
    /** 正在等 AI 回复 */
    val thinking: Boolean = false,
    /** 底部「自动记账」开关的状态（要记住，所以存设置表） */
    val autoRecord: Boolean = false,
    /** 正在入账的那一批（入账期间不让重复点确认） */
    val confirmingBatchId: Long? = null,
    /** 最近一次可重试的失败对应的原话；没有失败就是 null */
    val retryText: String? = null
)

/**
 * AI 记账的「大脑」（需求 19）。
 *
 * 它只做三件事：
 * 1. 把用户的话发给 AI，把结果变成草稿（**不写数据库**）
 * 2. 用户点「确认记账」（或自动记账开着）时，才用原来手动记账的 [Repository.saveTransactionDetailed] 落库
 * 3. 「撤销」时删掉刚刚记进去的那一笔
 *
 * 所有状态变化都在 [_state] 里，界面只管画；这样不依赖界面也能写单元测试。
 */
class AiChatController(
    private val gateway: AiGateway,
    private val repo: Repository,
    private val store: AiSettingsStore,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val _state = MutableStateFlow(AiChatState())
    val state: StateFlow<AiChatState> = _state.asStateFlow()

    private val messageIds = AtomicLong(1L)
    private val batchIds = AtomicLong(1L)
    private val itemIds = AtomicLong(1L)

    /**
     * 用户有没有亲手拨过「自动记账」开关。
     * 启动时读设置是异步的：如果读的时候用户已经拨过了，就不能再拿旧值把用户的选择盖回去。
     */
    private val autoTouched = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        // 启动时读一次「自动记账」开关（默认关）
        scope.launch {
            val auto = runCatching { store.autoRecord() }.getOrDefault(false)
            if (!autoTouched.get()) {
                _state.update { if (autoTouched.get()) it else it.copy(autoRecord = auto) }
            }
        }
    }

    // ==================== 发消息 / 重试 ====================

    /** 用户点了发送（或说完语音转成了文字）：把这句话发出去 */
    fun send(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || _state.value.thinking) return
        val uid = messageIds.getAndIncrement()
        _state.update {
            it.copy(
                messages = it.messages + AiChatMessage(uid, AiChatRole.USER, text),
                thinking = true,
                retryText = null
            )
        }
        launchRequest(text)
    }

    /** 用户点了失败气泡下面的「重试」：把当时那句原话再发一次（不重复加用户气泡） */
    fun retry() {
        if (_state.value.thinking) return
        val text = _state.value.retryText ?: return
        _state.update { st ->
            val msgs = st.messages.toMutableList()
            if (msgs.lastOrNull()?.role == AiChatRole.ERROR) msgs.removeAt(msgs.size - 1)
            st.copy(messages = msgs, thinking = true, retryText = null)
        }
        launchRequest(text)
    }

    private fun launchRequest(text: String) {
        scope.launch {
            try {
                val config = store.load()
                val problem = config.problem()
                if (problem != null) {
                    // 配置问题：重试没用，引导去设置页
                    fail(problem, text, retryable = false, needsSettings = true)
                    return@launch
                }
                val expense = repo.categories(TxType.EXPENSE)
                val income = repo.categories(TxType.INCOME)
                val day = today()
                val systemPrompt = AiPrompt.buildSystemPrompt(day, expense.map { it.name }, income.map { it.name })
                val content = gateway.complete(config, systemPrompt, text)
                val result = AiResponseParser.parseContent(content)
                onResult(result, expense, income, day)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiFailure) {
                fail(e.message ?: "出了点问题，稍后再试", text)
            } catch (e: AiParseException) {
                fail(e.message ?: AiResponseParser.MSG, text)
            } catch (e: Exception) {
                fail("出了点问题，稍后再试", text)
            }
        }
    }

    private suspend fun onResult(
        result: AiResult,
        expense: List<CategoryEntity>,
        income: List<CategoryEntity>,
        day: LocalDate
    ) {
        val msgId = messageIds.getAndIncrement()
        var batch: AiBatch? = null
        if (result.items.isNotEmpty()) {
            val bid = batchIds.getAndIncrement()
            val items = result.items.map { raw ->
                DraftFactory.from(raw, bid, itemIds.getAndIncrement(), expense, income, day)
            }
            batch = AiBatch(bid, items)
        }
        _state.update { st ->
            st.copy(
                messages = st.messages + AiChatMessage(msgId, AiChatRole.AI, result.reply, batchId = batch?.id),
                batches = if (batch != null) st.batches + (batch.id to batch) else st.batches,
                thinking = false,
                retryText = null
            )
        }
        // 自动记账：只把「信息齐全」的那些直接记进去；缺信息的留在清单里等用户补
        val created = batch
        if (created != null && _state.value.autoRecord) {
            val completeIds = created.items.filter { it.isComplete }.map { it.id }
            if (completeIds.isNotEmpty()) {
                _state.update { it.copy(confirmingBatchId = created.id) }
                try {
                    postItems(created.id, completeIds)
                } finally {
                    _state.update { it.copy(confirmingBatchId = null) }
                }
            }
        }
    }

    private fun fail(message: String, text: String, retryable: Boolean = true, needsSettings: Boolean = false) {
        val eid = messageIds.getAndIncrement()
        _state.update { st ->
            st.copy(
                messages = st.messages + AiChatMessage(
                    id = eid,
                    role = AiChatRole.ERROR,
                    text = message,
                    retryText = if (retryable) text else null,
                    needsSettings = needsSettings
                ),
                thinking = false,
                retryText = if (retryable) text else null
            )
        }
    }

    // ==================== 自动记账开关 ====================

    fun setAuto(on: Boolean) {
        autoTouched.set(true)
        _state.update { it.copy(autoRecord = on) }
        scope.launch { runCatching { store.setAutoRecord(on) } }
    }

    // ==================== 确认入账 ====================

    /**
     * 用户点了某一批的「确认记账」：把这一批里所有「待确认」的草稿记进当前账本。
     * 正在等 AI 回复、或者正在入账时忽略这次点击，防止重复记账。
     */
    fun confirm(batchId: Long) {
        val st = _state.value
        if (st.thinking || st.confirmingBatchId != null) return
        val batch = st.batches[batchId] ?: return
        if (!batch.canConfirm) return
        val ids = batch.pendingItems.map { it.id }
        _state.update { it.copy(confirmingBatchId = batchId) }
        scope.launch {
            try {
                postItems(batchId, ids)
            } finally {
                _state.update { it.copy(confirmingBatchId = null) }
            }
        }
    }

    /**
     * 逐笔入账。每一笔都走原来的保存逻辑（校验 + 写库 + 记备注历史）。
     * 单笔失败不会影响别的笔：失败的那笔保持「待确认」，最后给一条错误提示。
     */
    private suspend fun postItems(batchId: Long, ids: List<Long>) {
        val ledgerId = try {
            repo.currentLedgerId()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            appendError("账本读不到了，稍后再试")
            return
        }
        var failed = 0
        for (id in ids) {
            val batch = _state.value.batches[batchId] ?: break
            val item = batch.items.firstOrNull { it.id == id } ?: continue
            if (item.status != DraftStatus.PENDING || !item.isComplete) continue
            val draft = item.toTxDraft() ?: continue
            try {
                val res = repo.saveTransactionDetailed(draft, ledgerId)
                if (res.error == null && res.id != null) {
                    updateItem(batchId, id) { it.copy(status = DraftStatus.POSTED, txId = res.id) }
                } else {
                    failed++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            }
        }
        if (failed > 0) appendError("有 $failed 笔没记上，请再试一次")
    }

    // ==================== 撤销 / 删除 / 修改 ====================

    /**
     * 撤销一笔「已入账」的草稿：把数据库里对应的那笔账删掉，卡片标成「已撤销」。
     * 只有确认入账或自动入账产生（txId 不为 null）的草稿才能撤销。
     * 删除失败（极少见）会把卡片恢复成「已入账」并提示用户。
     */
    fun undo(itemId: Long) {
        val found = find(itemId) ?: return
        val (batchId, item) = found
        if (item.status != DraftStatus.POSTED || item.txId == null) return
        updateItem(batchId, itemId) { it.copy(status = DraftStatus.REVOKED) }
        scope.launch {
            try {
                repo.deleteTransaction(item.txId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateItem(batchId, itemId) {
                    if (it.status == DraftStatus.REVOKED) it.copy(status = DraftStatus.POSTED) else it
                }
                appendError("撤销没成功，请再试一次")
            }
        }
    }

    /**
     * 删除一笔「待确认」的草稿。这一批删光了，AI 那条气泡也一起收起（不留空卡片）。
     * 已入账 / 已撤销的不能删（已入账的请用撤销）。
     */
    fun deleteItem(itemId: Long) {
        val st = _state.value
        val batchId = st.batches.entries.firstOrNull { (_, b) -> b.items.any { it.id == itemId } }?.key ?: return
        if (st.confirmingBatchId == batchId) return
        val item = st.batches[batchId]?.items?.firstOrNull { it.id == itemId } ?: return
        if (item.status != DraftStatus.PENDING) return
        _state.update { cur ->
            val batch = cur.batches[batchId] ?: return@update cur
            val remaining = batch.items.filterNot { it.id == itemId }
            if (remaining.isEmpty()) {
                cur.copy(
                    batches = cur.batches - batchId,
                    messages = cur.messages.filterNot { it.batchId == batchId }
                )
            } else {
                cur.copy(batches = cur.batches + (batchId to batch.copy(items = remaining)))
            }
        }
    }

    /**
     * 修改一笔「待确认」的草稿（金额 / 分类 / 备注 / 日期 / 类型）。
     * 校验规则跟手动记账一样：金额 0~1 亿、分类必须属于对应类型、日期不能晚于今天。
     * @return true 表示改成功；false 表示没改（草稿已入账/已删除、正在入账、或填写的内容不合法）
     */
    suspend fun editItem(itemId: Long, edit: DraftEdit): Boolean {
        val st = _state.value
        val batchId = st.batches.entries.firstOrNull { (_, b) -> b.items.any { it.id == itemId } }?.key ?: return false
        if (st.confirmingBatchId == batchId) return false
        val item = st.batches[batchId]?.items?.firstOrNull { it.id == itemId } ?: return false
        if (item.status != DraftStatus.PENDING) return false
        if (edit.amountCents <= 0L || edit.amountCents > TxValidator.MAX_AMOUNT_CENTS) return false
        val day = today()
        if (edit.dateEpochDay > day.toEpochDay()) return false
        val date = try {
            LocalDate.ofEpochDay(edit.dateEpochDay)
        } catch (e: Exception) {
            return false
        }
        val pool = repo.categories(edit.type)
        val category = pool.firstOrNull { it.id == edit.categoryId } ?: return false
        // 读分类期间状态可能变了：再确认一次
        val cur = _state.value
        if (cur.confirmingBatchId == batchId) return false
        val current = cur.batches[batchId]?.items?.firstOrNull { it.id == itemId } ?: return false
        if (current.status != DraftStatus.PENDING) return false
        updateItem(batchId, itemId) {
            it.copy(
                type = edit.type,
                amountCents = edit.amountCents,
                categoryId = category.id,
                categoryName = category.name,
                categoryEmoji = category.emoji,
                categoryGuessed = false,
                note = edit.note.trim().take(DraftFactory.MAX_NOTE_LENGTH),
                dateEpochDay = date.toEpochDay(),
                dateIssue = null
            )
        }
        return true
    }

    /** 清空这一页的所有对话和草稿（「自动记账」开关状态保留）。不碰数据库。 */
    fun clear() {
        _state.update { AiChatState(autoRecord = it.autoRecord) }
    }

    /**
     * 设置页的「测试连接」：用表单里正在填的内容（不要求先保存）发一句问候给 AI，
     * 能收到回应就算成功。不改任何状态，也不影响正在进行的对话。
     * @return null 表示成功；否则是给人看的中文失败原因
     */
    suspend fun testConnection(config: AiConfig): String? {
        val c = config.normalized()
        c.problem()?.let { return it }
        return try {
            gateway.ping(c)
            null
        } catch (e: AiFailure) {
            e.message ?: "连接失败，请稍后再试"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "连接失败，请稍后再试"
        }
    }

    // ==================== 小工具 ====================

    private fun find(itemId: Long): Pair<Long, DraftItem>? {
        for ((batchId, batch) in _state.value.batches) {
            val item = batch.items.firstOrNull { it.id == itemId }
            if (item != null) return batchId to item
        }
        return null
    }

    private fun updateItem(batchId: Long, itemId: Long, transform: (DraftItem) -> DraftItem) {
        _state.update { st ->
            val batch = st.batches[batchId] ?: return@update st
            val items = batch.items.map { if (it.id == itemId) transform(it) else it }
            st.copy(batches = st.batches + (batchId to batch.copy(items = items)))
        }
    }

    private fun appendError(text: String) {
        val eid = messageIds.getAndIncrement()
        _state.update { st ->
            st.copy(messages = st.messages + AiChatMessage(eid, AiChatRole.ERROR, text))
        }
    }
}
