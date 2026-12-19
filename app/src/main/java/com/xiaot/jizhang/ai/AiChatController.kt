package com.xiaot.jizhang.ai

import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.data.TxValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** 对话气泡是谁说的 */
enum class AiChatRole { USER, AI, ERROR }

/**
 * 对话里的一条气泡。
 * @param batchId 只有 AI 气泡可能带：它识别出来的那批草稿放在 state.batches[batchId] 里
 * @param retryText 失败气泡专用：有值表示可以「重试」，值是当时用户说的那句话
 * @param needsSettings 失败气泡专用：是配置问题（没填 Key 等），引导去 AI 设置
 * @param imageName 用户气泡专用：这条消息一起发出去的图片文件名（在 ChatImageStore 里）
 */
data class AiChatMessage(
    val id: Long,
    val role: AiChatRole,
    val text: String,
    val batchId: Long? = null,
    val retryText: String? = null,
    val needsSettings: Boolean = false,
    val imageName: String? = null
)

/**
 * 一次 AI 回复带回来的那批草稿。
 *
 * v1.4.3 多了两个字段：
 * @param imageName 这一轮用户一起发来的图片（聊天图片目录里的文件名）；纯文字对话为 null
 * @param imageKind AI 对这张图片的判断（美食照 / 人文风景照 / 支付账单 / 其他）；
 *   只有「美食照」「人文风景照」在入账时会把图片存进「记录」。纯文字或模型没给 → null（不存图）
 */
data class AiBatch(
    val id: Long,
    val items: List<DraftItem>,
    val imageName: String? = null,
    val imageKind: AiImageKind? = null
) {
    val pendingItems: List<DraftItem> get() = items.filter { it.status == DraftStatus.PENDING }
    val pendingCompleteCount: Int get() = items.count { it.status == DraftStatus.PENDING && it.isComplete }
    val pendingIncompleteCount: Int get() = items.count { it.status == DraftStatus.PENDING && !it.isComplete }

    /** 能不能点「确认记账」：至少有一笔待确认，而且待确认的每一笔都填齐了 */
    val canConfirm: Boolean get() = pendingItems.isNotEmpty() && pendingIncompleteCount == 0
}

/**
 * 「AI对话」这一页的状态。
 *
 * 其中 messages / batches / retryText / retryImageName 会被 [AiChatStore] 持久化（v1.4.2 起聊天记录不丢了）；
 * thinking / confirmingBatchId 只是临时状态，autoRecord 存在设置表里。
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
    val retryText: String? = null,
    /** 最近一次可重试的失败对应的图片；没有就是 null */
    val retryImageName: String? = null
)

/**
 * AI 记账的「大脑」（需求 19）。
 *
 * 它只做三件事：
 * 1. 把用户的话（以及可选的一起发来的图片）发给 AI，把结果变成草稿（**不写数据库**）
 * 2. 用户点「确认记账」（或自动记账开着）时，才用原来手动记账的 [Repository.saveTransactionDetailed] 落库
 * 3. 「撤销」时删掉刚刚记进去的那一笔
 *
 * v1.4.2 起多了两件小事：
 * - 聊天记录交给 [chatStore] 持久化（默认不存，正式 App 传 FileAiChatStore）；每次状态变化后按顺序保存
 * - 图片交给 [chatImages] 读取/编码；图片文件不存在时给一条不能重试的错误气泡
 *
 * 所有状态变化都在 [_state] 里，界面只管画；这样不依赖界面也能写单元测试。
 */
class AiChatController(
    private val gateway: AiGateway,
    private val repo: Repository,
    private val store: AiSettingsStore,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val chatStore: AiChatStore = NoAiChatStore,
    private val chatImages: ChatImageStore? = null
) {
    private val _state = MutableStateFlow(AiChatState())
    val state: StateFlow<AiChatState> = _state.asStateFlow()

    /**
     * 气泡 / 批次 / 草稿的编号起点。
     * 用「当前时间 × 1000」而不是从 1 开始：这样 App 重启后新消息的编号也不会和聊天记录里已有的撞上。
     * （显示时 id 只当 key 用，不影响用户。）
     */
    private val messageIds = AtomicLong(seed())
    private val batchIds = AtomicLong(seed())
    private val itemIds = AtomicLong(seed())

    /**
     * 用户有没有亲手拨过「自动记账」开关。
     * 启动时读设置是异步的：如果读的时候用户已经拨过了，就不能再拿旧值把用户的选择盖回去。
     */
    private val autoTouched = AtomicBoolean(false)

    /** 每次 clear() 加一：清空之前发出去的请求，就算迟到了也不能再往空白的对话里加东西 */
    private val generation = AtomicLong(0L)

    /** 保存请求排队：发一个信号，由唯一一个协程按顺序处理，保证「先清空后保存」不会倒过来 */
    private enum class StoreOp { SAVE, CLEAR }
    private val saveSignals = Channel<StoreOp>(Channel.UNLIMITED)

    init {
        // 启动时读一次「自动记账」开关（默认关）
        scope.launch {
            val auto = runCatching { store.autoRecord() }.getOrDefault(false)
            if (!autoTouched.get()) {
                _state.update { if (autoTouched.get()) it else it.copy(autoRecord = auto) }
            }
        }
        // v1.4.2：先把上次的聊天记录读回来，然后一条一条处理保存/清空
        if (chatStore !== NoAiChatStore) {
            scope.launch {
                restore()
                for (op in saveSignals) {
                    when (op) {
                        StoreOp.SAVE -> runCatching { chatStore.save(currentSnapshot()) }
                        StoreOp.CLEAR -> runCatching { chatStore.clear() }
                    }
                }
            }
        }
    }

    // ==================== 聊天记录持久化 ====================

    /** 把磁盘上的聊天记录合并进当前状态（必须在开始处理保存信号之前调用） */
    private suspend fun restore() {
        val snap = runCatching { chatStore.load() }.getOrNull() ?: return
        if (snap.messages.isEmpty() && snap.batches.isEmpty()) return
        // 气泡、批次、草稿三种编号共用同一个起点（取历史里出现过的最大编号 + 1），保证新编号不会和旧记录撞上
        val maxId = maxOf(
            snap.messages.maxOfOrNull { m -> m.id } ?: 0L,
            snap.batches.maxOfOrNull { b -> b.id } ?: 0L,
            snap.batches.flatMap { b -> b.items }.maxOfOrNull { i -> i.id } ?: 0L
        )
        messageIds.updateAndGet { maxOf(it, maxId + 1L) }
        batchIds.updateAndGet { maxOf(it, maxId + 1L) }
        itemIds.updateAndGet { maxOf(it, maxId + 1L) }
        _state.update { cur ->
            if (cur.messages.isEmpty()) {
                cur.copy(
                    messages = snap.messages,
                    batches = snap.batches.associateBy { it.id },
                    retryText = snap.retryText,
                    retryImageName = snap.retryImageName
                )
            } else {
                // 极少见：历史记录还没读完用户就已经开始新对话了。历史放前面，新的接在后面
                cur.copy(
                    messages = snap.messages + cur.messages,
                    batches = snap.batches.associateBy { it.id } + cur.batches
                )
            }
        }
    }

    private fun currentSnapshot(): AiChatSnapshot {
        val st = _state.value
        return AiChatSnapshot(
            messages = st.messages,
            batches = st.batches.values.toList(),
            retryText = st.retryText,
            retryImageName = st.retryImageName
        )
    }

    /** 排队保存一次「此刻的最新状态」；没有接存储时什么都不做 */
    private fun signalSave() {
        if (chatStore !== NoAiChatStore) saveSignals.trySend(StoreOp.SAVE)
    }

    /** 改状态 + 顺手排一次保存。所有会改到气泡/草稿的操作都走这里 */
    private fun mutate(transform: (AiChatState) -> AiChatState) {
        _state.update(transform)
        signalSave()
    }

    // ==================== 发消息 / 重试 ====================

    /**
     * 用户点了发送（或说完语音直接发送 / 点了图片的发送）：把这句话和图片发出去。
     * @param imageName 一起发送的图片文件名（只在 ChatImageStore 里找）；没有图片传 null
     */
    fun send(raw: String, imageName: String? = null) {
        val text = raw.trim()
        val img = imageName?.takeIf { it.isNotBlank() }
        if ((text.isEmpty() && img == null) || _state.value.thinking) return
        val uid = messageIds.getAndIncrement()
        mutate {
            it.copy(
                messages = it.messages + AiChatMessage(uid, AiChatRole.USER, text, imageName = img),
                thinking = true,
                retryText = null,
                retryImageName = null
            )
        }
        launchRequest(text, img)
    }

    /** 用户点了失败气泡下面的「重试」：把当时那句原话（和图片）再发一次（不重复加用户气泡） */
    fun retry() {
        if (_state.value.thinking) return
        val st = _state.value
        val text = st.retryText
        val img = st.retryImageName
        if (text == null && img == null) return
        mutate { s ->
            val msgs = s.messages.toMutableList()
            if (msgs.lastOrNull()?.role == AiChatRole.ERROR) msgs.removeAt(msgs.size - 1)
            s.copy(messages = msgs, thinking = true, retryText = null, retryImageName = null)
        }
        launchRequest(text ?: "", img)
    }

    private fun launchRequest(text: String, imageName: String? = null) {
        val gen = generation.get()
        scope.launch {
            try {
                val config = store.load()
                val problem = config.problem()
                if (problem != null) {
                    // 配置问题：重试没用，引导去设置页
                    fail(problem, text, imageName, retryable = false, needsSettings = true, gen = gen)
                    return@launch
                }
                var images: List<AiImage> = emptyList()
                if (imageName != null) {
                    val img = try {
                        chatImages?.toAiImage(imageName)
                    } catch (e: Exception) {
                        null
                    }
                    if (img == null) {
                        // 图片文件没了/坏了：再重试也一样，提示用户重新选一张
                        fail(MSG_IMAGE_GONE, text, imageName, retryable = false, gen = gen)
                        return@launch
                    }
                    images = listOf(img)
                }
                val expense = repo.categories(TxType.EXPENSE)
                val income = repo.categories(TxType.INCOME)
                val day = today()
                val systemPrompt = AiPrompt.buildSystemPrompt(day, expense.map { it.name }, income.map { it.name })
                val content = gateway.complete(config, systemPrompt, text, images)
                val result = AiResponseParser.parseContent(content)
                if (generation.get() != gen) return@launch
                onResult(result, expense, income, day, imageName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiFailure) {
                fail(e.message ?: "出了点问题，稍后再试", text, imageName, gen = gen)
            } catch (e: AiParseException) {
                fail(e.message ?: AiResponseParser.MSG, text, imageName, gen = gen)
            } catch (e: Exception) {
                fail("出了点问题，稍后再试", text, imageName, gen = gen)
            }
        }
    }

    private suspend fun onResult(
        result: AiResult,
        expense: List<CategoryEntity>,
        income: List<CategoryEntity>,
        day: LocalDate,
        imageName: String? = null
    ) {
        val msgId = messageIds.getAndIncrement()
        var batch: AiBatch? = null
        // 只有这一轮真的发了图片，才采信模型给的图片类型；纯文字对话里模型多写的 image_kind 一律忽略
        val kind = if (imageName != null) result.imageKind else null
        // v1.4.3：美食照 / 人文风景照却一笔账都没拆出来（比如照片里看不出金额）→ 补一张「只差金额」的草稿。
        // 用户补全金额并确认后，照片才会和手动记账一样存进「记录」；支付账单 / 其他图片 / 拿不准 不补。
        val raws = if (result.items.isEmpty() && kind?.savedToRecords == true) {
            listOf(DraftFactory.recordDraftFallback(kind, day))
        } else {
            result.items
        }
        if (raws.isNotEmpty()) {
            val bid = batchIds.getAndIncrement()
            val items = raws.map { raw ->
                DraftFactory.from(raw, bid, itemIds.getAndIncrement(), expense, income, day)
            }
            batch = AiBatch(
                id = bid,
                items = items,
                imageName = imageName,
                imageKind = kind
            )
        }
        mutate { st ->
            st.copy(
                messages = st.messages + AiChatMessage(msgId, AiChatRole.AI, result.reply, batchId = batch?.id),
                batches = if (batch != null) st.batches + (batch.id to batch) else st.batches,
                thinking = false,
                retryText = null,
                retryImageName = null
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

    private fun fail(
        message: String,
        text: String,
        imageName: String? = null,
        retryable: Boolean = true,
        needsSettings: Boolean = false,
        gen: Long = generation.get()
    ) {
        if (generation.get() != gen) return
        val eid = messageIds.getAndIncrement()
        mutate { st ->
            st.copy(
                messages = st.messages + AiChatMessage(
                    id = eid,
                    role = AiChatRole.ERROR,
                    text = message,
                    retryText = if (retryable) text else null,
                    needsSettings = needsSettings
                ),
                thinking = false,
                retryText = if (retryable) text else null,
                retryImageName = if (retryable) imageName else null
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
        // v1.4.3：这一批的图片要不要存进「记录」（只有美食照 / 人文风景照才存）
        var photoTried = false
        var photoFailed = false
        var photoName: String? = null
        // v1.4.5：同一批可能分几次入账（自动记账先记信息齐的，用户随后补全另一笔再确认）。
        // 这张照片是否已经挂在本批某笔「仍存在且带照」的已入账账目上，要按当前状态判断，
        // 不能只看本次调用有没有挂上，否则每次补记都会再复制一份照片挂到新账上。
        var photoAttached = false
        for (done in _state.value.batches[batchId]?.items.orEmpty()) {
            val txId = done.txId ?: continue
            val savedPhoto = done.recordPhotoName ?: continue
            if (done.status != DraftStatus.POSTED) continue
            val stillAttached = try {
                repo.getTransaction(txId)?.photoName == savedPhoto
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (stillAttached) {
                photoAttached = true
                break
            }
        }
        try {
            for (id in ids) {
                val batch = _state.value.batches[batchId] ?: break
                val item = batch.items.firstOrNull { it.id == id } ?: continue
                if (item.status != DraftStatus.PENDING || !item.isComplete) continue
                // 一张图片只对应「记录」里的一条账目：挂到本批第一笔成功入账的账上（和手动记账一样存进 photos 目录）。
                // 支付账单 / 其他 / 拿不准 → attachName 始终为 null → 只识别记账，不保存图片。
                var attachName: String? = null
                if (batch.imageKind?.savedToRecords == true && batch.imageName != null && !photoAttached) {
                    if (photoName == null && !photoTried) {
                        photoTried = true
                        photoName = copyImageToRecords(batch.imageName)
                        if (photoName == null) photoFailed = true
                    }
                    attachName = photoName
                }
                val draft = item.toTxDraft(attachName) ?: continue
                try {
                    val res = repo.saveTransactionDetailed(draft, ledgerId)
                    if (res.error == null && res.id != null) {
                        if (attachName != null) photoAttached = true
                        updateItem(batchId, id) {
                            it.copy(status = DraftStatus.POSTED, txId = res.id, recordPhotoName = attachName)
                        }
                    } else {
                        failed++
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                }
            }
        } finally {
            // 照片复制过来了却没挂到任何一笔账上（比如这一笔入账失败）：删掉，不留没用的文件
            if (!photoAttached) photoName?.let { repo.deleteRecordPhoto(it) }
        }
        // 账照记，不因为一张照片卡住；但要如实告诉用户照片没存进去
        if (photoFailed && !photoAttached) appendNotice(MSG_RECORD_PHOTO_FAILED)
        if (failed > 0) appendError("有 $failed 笔没记上，请再试一次")
    }

    /**
     * 把对话里的那张图片（读取原始字节）交给 [Repository.saveRecordPhoto] 存成「记录」用的账目照片。
     * 和手动记账拍照存的是同一个 photos 目录、同一套命名；失败返回 null。
     */
    private fun copyImageToRecords(imageName: String?): String? {
        if (imageName.isNullOrBlank()) return null
        return try {
            val bytes = chatImages?.read(imageName) ?: return null
            repo.saveRecordPhoto(bytes)
        } catch (e: Exception) {
            null
        }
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
        mutate { cur ->
            val batch = cur.batches[batchId] ?: return@mutate cur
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

    /**
     * 清空这一页的所有对话和草稿（「自动记账」开关状态保留）。不碰账本数据库。
     * v1.4.2：连持久化的聊天记录文件、聊天图片一起清掉。
     */
    fun clear() {
        generation.incrementAndGet()
        _state.update { AiChatState(autoRecord = it.autoRecord) }
        if (chatStore !== NoAiChatStore) saveSignals.trySend(StoreOp.CLEAR)
    }

    /**
     * 「设置 → 清空全部数据」专用（v1.4.5）：
     * 那时数据库和设置表都被清空、重新灌了种子，AI 对话也必须一起清掉，
     * 「自动记账」开关要回到默认的关闭状态；否则聊天里还留着指向已删账目的旧卡片，
     * 内存里的开关也还是清空前的 true，和设置表对不上。
     *
     * 普通的「清空 AI 聊天记录」仍走 [clear]（保留自动记账开关）。
     */
    fun resetAfterClearAll() {
        autoTouched.set(true)
        generation.incrementAndGet()
        _state.value = AiChatState(autoRecord = false)
        if (chatStore !== NoAiChatStore) saveSignals.trySend(StoreOp.CLEAR)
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
        mutate { st ->
            val batch = st.batches[batchId] ?: return@mutate st
            val items = batch.items.map { if (it.id == itemId) transform(it) else it }
            st.copy(batches = st.batches + (batchId to batch.copy(items = items)))
        }
    }

    private fun appendError(text: String) {
        val eid = messageIds.getAndIncrement()
        mutate { st ->
            st.copy(messages = st.messages + AiChatMessage(eid, AiChatRole.ERROR, text))
        }
    }

    /** 不是失败、但需要告诉用户的一件事（比如账记上了但照片没存成）：用 AI 的普通气泡展示 */
    private fun appendNotice(text: String) {
        val nid = messageIds.getAndIncrement()
        mutate { st ->
            st.copy(messages = st.messages + AiChatMessage(nid, AiChatRole.AI, text))
        }
    }

    companion object {
        /** 聊天里的图片文件找不到了/不是图片 */
        const val MSG_IMAGE_GONE = "图片读不到了，请重新选一张图片"

        /** 美食照/风景照要存进「记录」但没存成：账照记，图片不存，告诉用户一句 */
        const val MSG_RECORD_PHOTO_FAILED = "账已经记上了，但图片没能存进「记录」。想保存这张照片，可以到「手动记账」里带上它再记一次。"

        private fun seed(): Long = System.currentTimeMillis() * 1000L
    }
}
