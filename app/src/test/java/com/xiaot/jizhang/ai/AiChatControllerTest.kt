package com.xiaot.jizhang.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.util.PhotoStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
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
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 需求 19 · AI 记账「大脑」：识别 → 草稿 → 确认 → 入账 → 撤销 的完整流程。
 * 用假的 AI 网关 + 真的内存数据库，不需要联网也不需要手机。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiChatControllerTest {

    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var store: AiSettingsStore
    private lateinit var scope: CoroutineScope
    private val day: LocalDate = LocalDate.of(2026, 12, 19)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, PhotoStore(ctx)) { 1_700_000_000_000L }
        runBlocking { repo.ensureSeeded() }
        store = AiSettingsStore(repo)
        runBlocking { store.save(TEST_CONFIG) }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    // ==================== 测试工具 ====================

    private data class Call(val config: AiConfig, val systemPrompt: String, val userText: String)

    private class FakeGateway(
        @Volatile var responder: suspend (AiConfig, String, String) -> String = { _, _, _ -> "" }
    ) : AiGateway {
        val calls = CopyOnWriteArrayList<Call>()
        val imagesCalls = CopyOnWriteArrayList<List<AiImage>>()
        override suspend fun complete(
            config: AiConfig,
            systemPrompt: String,
            userText: String,
            images: List<AiImage>
        ): String {
            calls.add(Call(config, systemPrompt, userText))
            imagesCalls.add(images)
            return responder(config, systemPrompt, userText)
        }

        override suspend fun ping(config: AiConfig): String = "pong"
    }

    private fun newController(gateway: AiGateway): AiChatController {
        val c = AiChatController(gateway, repo, store, { day }, scope)
        return c
    }

    private fun waitFor(what: String, timeoutMs: Long = 5000, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("等待超时：$what")
            Thread.sleep(5)
        }
    }

    private fun idle(c: AiChatController) {
        waitFor("控制器空闲") { val s = c.state.value; !s.thinking && s.confirmingBatchId == null }
    }

    private fun firstBatch(c: AiChatController) = c.state.value.batches.values.first()

    private fun firstItem(c: AiChatController) = firstBatch(c).items.first()

    private fun count(ledgerId: Long = 1L): Int = runBlocking { repo.countInLedger(ledgerId) }

    private fun categoryId(name: String, type: TxType): Long =
        runBlocking { repo.categories(type).first { it.name == name }.id }

    private fun nullText(v: String?): String = if (v == null) "null" else "\"$v\""

    private fun itemJson(
        type: String? = "expense",
        amount: String? = "437.4",
        category: String? = "餐饮",
        note: String? = "请朋友吃饭",
        date: String? = "2026-12-13"
    ): String = """{"type":${nullText(type)},"amount":${if (amount == null) "null" else "\"$amount\""},"category":${nullText(category)},"note":${nullText(note)},"date":${nullText(date)}}"""

    private fun resp(vararg items: String, reply: String = "好嘞，你看看对不对"): String =
        """{"reply":"$reply","items":[${items.joinToString(",")}]}"""

    /** 发一句话并等 AI 回复、草稿准备好 */
    private fun say(c: AiChatController, text: String): AiBatch {
        c.send(text)
        waitFor("AI 回复") { !c.state.value.thinking && c.state.value.messages.lastOrNull()?.role != AiChatRole.USER }
        return firstBatch(c)
    }

    /** 点确认并等所有待确认草稿都处理完、控制器恢复空闲 */
    private fun confirmAndWait(c: AiChatController, batchId: Long) {
        c.confirm(batchId)
        waitFor("入账结束") {
            val s = c.state.value
            s.confirmingBatchId == null && !s.thinking && s.batches[batchId]?.pendingItems?.isEmpty() == true
        }
        idle(c)
    }

    // ==================== 识别：只出草稿，不写库 ====================

    @Test
    fun `识别后只生成待确认草稿_数据库一笔没多`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        val batch = say(c, "我12月13日请朋友吃饭花了437.4")

        val s = c.state.value
        assertEquals(2, s.messages.size)
        assertEquals(AiChatRole.USER, s.messages[0].role)
        assertEquals("我12月13日请朋友吃饭花了437.4", s.messages[0].text)
        assertEquals(AiChatRole.AI, s.messages[1].role)
        assertEquals("好嘞，你看看对不对", s.messages[1].text)
        assertEquals(batch.id, s.messages[1].batchId)
        assertFalse(s.thinking)
        assertNull(s.retryText)

        val item = batch.items.single()
        assertEquals(DraftStatus.PENDING, item.status)
        assertNull(item.txId)
        assertEquals(TxType.EXPENSE, item.type)
        assertEquals(43740L, item.amountCents)
        assertEquals("餐饮", item.categoryName)
        assertEquals("请朋友吃饭", item.note)
        assertEquals("2026-12-13", LocalDate.ofEpochDay(item.dateEpochDay!!).toString())
        assertTrue(item.isComplete)
        assertTrue(batch.canConfirm)

        // 最关键的一条：没点确认之前，数据库里什么都没有
        assertEquals(0, count())
    }

    @Test
    fun `发给AI的是原话_系统提示词带当天日期和分类表_用的是已保存配置`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson(), reply = "好") }
        val c = newController(gw)
        say(c, "  午饭 25  ")

        val call = gw.calls.single()
        assertEquals(TEST_CONFIG, call.config)
        assertEquals("午饭 25", call.userText)
        assertTrue(call.systemPrompt.contains("2026-12-19"))
        assertTrue(call.systemPrompt.contains(AiPrompt.weekdayZh(day)))
        assertTrue(call.systemPrompt.contains("餐饮"))
        assertTrue(call.systemPrompt.contains("工资"))
        assertTrue(call.systemPrompt.contains("expense"))
        assertTrue(call.systemPrompt.contains("income"))
    }

    @Test
    fun `闲聊没有账目时只回复不加卡片`() {
        val gw = FakeGateway { _, _, _ -> """{"reply":"你好呀，我是记账小助手","items":[]}""" }
        val c = newController(gw)
        c.send("你好")
        waitFor("回复") { !c.state.value.thinking && c.state.value.messages.size == 2 }
        val s = c.state.value
        assertEquals(AiChatRole.AI, s.messages[1].role)
        assertEquals("你好呀，我是记账小助手", s.messages[1].text)
        assertNull(s.messages[1].batchId)
        assertTrue(s.batches.isEmpty())
        assertEquals(0, count())
        assertFalse(s.thinking)
    }

    @Test
    fun `AI返回多笔时一次确认全部入账`() {
        val gw = FakeGateway { _, _, _ ->
            resp(
                itemJson(amount = "35", note = "午饭", date = "2026-12-19"),
                itemJson(amount = "8", category = "交通", note = "地铁", date = "2026-12-19"),
                itemJson(amount = "100", category = "工资", note = "发工资", date = "2026-12-15", type = "income")
            )
        }
        val c = newController(gw)
        val batch = say(c, "今天午饭35地铁8，还发了100工资")
        assertEquals(3, batch.items.size)
        assertEquals(3, batch.pendingCompleteCount)
        assertEquals(0, count())

        confirmAndWait(c, batch.id)

        assertEquals(DraftStatus.POSTED, firstItem(c).status)
        assertTrue(firstBatch(c).items.all { it.status == DraftStatus.POSTED })
        assertEquals(3, count())
        val list = runBlocking { repo.ledgers() }
        assertEquals(1, list.size)
    }

    // ==================== 确认入账 ====================

    @Test
    fun `确认后按草稿原样写入当前账本`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        val batch = say(c, "我12月13日请朋友吃饭花了437.4")
        val before = firstItem(c)

        confirmAndWait(c, batch.id)

        val after = firstItem(c)
        assertEquals(DraftStatus.POSTED, after.status)
        assertNotNull(after.txId)
        assertEquals(1, count())

        val tx = runBlocking { repo.getTransaction(after.txId!!) }
        assertNotNull(tx)
        assertEquals(1L, tx!!.ledgerId)
        assertEquals("EXPENSE", tx.type)
        assertEquals(43740L, tx.amountCents)
        assertEquals(categoryId("餐饮", TxType.EXPENSE), tx.categoryId)
        assertEquals("请朋友吃饭", tx.note)
        assertEquals(LocalDate.of(2026, 12, 13).toEpochDay(), tx.dateEpochDay)
        assertNull(tx.photoName)
        // 草稿上的金额/日期/分类跟真正记进去的完全一致
        assertEquals(before.amountCents, tx.amountCents)
        assertEquals(before.categoryId, tx.categoryId)
        assertEquals(before.dateEpochDay, tx.dateEpochDay)
    }

    @Test
    fun `收入草稿也能确认入账`() {
        val gw = FakeGateway { _, _, _ ->
            resp(itemJson(type = "income", amount = "8000", category = "工资", note = "发工资", date = "2026-12-15"))
        }
        val c = newController(gw)
        val batch = say(c, "12月15日发工资8000")
        assertEquals(TxType.INCOME, firstItem(c).type)
        confirmAndWait(c, batch.id)

        assertEquals(1, count())
        val tx = runBlocking { repo.getTransaction(firstItem(c).txId!!) }!!
        assertEquals("INCOME", tx.type)
        assertEquals(800000L, tx.amountCents)
        assertEquals(categoryId("工资", TxType.INCOME), tx.categoryId)
        assertEquals("发工资", tx.note)
    }

    @Test
    fun `切换账本后确认_记到新的当前账本里`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        val lid2 = runBlocking { repo.addLedger("旅行", "✈️") }
        runBlocking { repo.setCurrentLedger(lid2) }
        assertTrue(lid2 != 1L)

        val batch = say(c, "请朋友吃饭437.4")
        confirmAndWait(c, batch.id)

        assertEquals(0, count(1L))
        assertEquals(1, count(lid2))
        val tx = runBlocking { repo.getTransaction(firstItem(c).txId!!) }!!
        assertEquals(lid2, tx.ledgerId)
    }

    @Test
    fun `重复点确认不会重复记账`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        val batch = say(c, "请朋友吃饭437.4")
        val itemId = firstItem(c).id

        // 连着点两次：第二次应该被忽略
        c.confirm(batch.id)
        c.confirm(batch.id)
        waitFor("入账结束") { firstItem(c).status == DraftStatus.POSTED && c.state.value.confirmingBatchId == null }
        idle(c)
        assertEquals(1, count())
        val firstTxId = firstItem(c).txId

        // 已经全部入账了再点：没有待确认项，也不会重复
        c.confirm(batch.id)
        Thread.sleep(200)
        idle(c)
        assertEquals(1, count())
        assertEquals(firstTxId, firstItem(c).txId)
        assertEquals(1, c.state.value.messages.count { it.role == AiChatRole.AI })
        assertEquals(itemId, firstItem(c).id)
    }

    @Test
    fun `确认按钮只对信息齐全的批次有效_缺金额不能确认`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson(amount = null)) }
        val c = newController(gw)
        val batch = say(c, "今天吃饭花了多少钱忘了")
        val item = firstItem(c)
        assertTrue(item.amountMissing)
        assertFalse(item.isComplete)
        assertFalse(batch.canConfirm)
        assertEquals(0, batch.pendingCompleteCount)
        assertEquals(1, batch.pendingIncompleteCount)

        // 点确认没反应
        c.confirm(batch.id)
        Thread.sleep(150)
        idle(c)
        assertEquals(DraftStatus.PENDING, firstItem(c).status)
        assertEquals(0, count())

        // 补上金额之后才能确认
        val foodId = categoryId("餐饮", TxType.EXPENSE)
        val ok = runBlocking {
            c.editItem(item.id, DraftEdit(TxType.EXPENSE, 2800L, foodId, "补的午饭", day.toEpochDay()))
        }
        assertTrue(ok)
        val fixed = firstItem(c)
        assertFalse(fixed.amountMissing)
        assertTrue(fixed.isComplete)
        assertTrue(firstBatch(c).canConfirm)

        confirmAndWait(c, batch.id)
        assertEquals(DraftStatus.POSTED, firstItem(c).status)
        assertEquals(1, count())
        assertEquals(2800L, runBlocking { repo.getTransaction(firstItem(c).txId!!) }!!.amountCents)
    }

    // ==================== 分类兜底 & 修改草稿 ====================

    @Test
    fun `不认识的分类落到其他并标记为猜测_确认后记到其他`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson(category = "宠物星球")) }
        val c = newController(gw)
        val batch = say(c, "给猫买粮 437.4")
        val item = firstItem(c)
        assertEquals("其他", item.categoryName)
        assertTrue(item.categoryGuessed)
        assertTrue(item.isComplete)

        confirmAndWait(c, batch.id)
        val tx = runBlocking { repo.getTransaction(firstItem(c).txId!!) }!!
        assertEquals(categoryId("其他", TxType.EXPENSE), tx.categoryId)
    }

    @Test
    fun `改过的金额分类日期备注按新值入账_并清掉猜测标记`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson(category = "宠物星球", amount = "437.4")) }
        val c = newController(gw)
        val batch = say(c, "给猫买粮 437.4")
        val item = firstItem(c)
        assertTrue(item.categoryGuessed)

        val foodId = categoryId("餐饮", TxType.EXPENSE)
        val ok = runBlocking {
            c.editItem(item.id, DraftEdit(TxType.EXPENSE, 12345L, foodId, "  改过的备注  ", day.toEpochDay()))
        }
        assertTrue(ok)
        val edited = firstItem(c)
        assertEquals(12345L, edited.amountCents)
        assertEquals(foodId, edited.categoryId)
        assertEquals("餐饮", edited.categoryName)
        assertEquals("改过的备注", edited.note)
        assertEquals(day.toEpochDay(), edited.dateEpochDay)
        assertFalse(edited.categoryGuessed)
        assertNull(edited.dateIssue)
        assertEquals(0, count())

        confirmAndWait(c, batch.id)
        val tx = runBlocking { repo.getTransaction(firstItem(c).txId!!) }!!
        assertEquals(12345L, tx.amountCents)
        assertEquals(foodId, tx.categoryId)
        assertEquals("改过的备注", tx.note)
        assertEquals(day.toEpochDay(), tx.dateEpochDay)
    }

    @Test
    fun `修改草稿时非法内容全部拒绝_原值不变`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        val batch = say(c, "请朋友吃饭437.4")
        val item = firstItem(c)
        val foodId = categoryId("餐饮", TxType.EXPENSE)
        val salaryId = categoryId("工资", TxType.INCOME)
        val before = item

        suspend fun tryEdit(edit: DraftEdit) = c.editItem(item.id, edit)
        val tomorrow = day.plusDays(1).toEpochDay()

        assertFalse(runBlocking { tryEdit(DraftEdit(TxType.EXPENSE, 0L, foodId, "", day.toEpochDay())) })
        assertFalse(runBlocking { tryEdit(DraftEdit(TxType.EXPENSE, -100L, foodId, "", day.toEpochDay())) })
        assertFalse(runBlocking { tryEdit(DraftEdit(TxType.EXPENSE, 10_000_000_001L, foodId, "", day.toEpochDay())) })
        assertFalse(runBlocking { tryEdit(DraftEdit(TxType.EXPENSE, 100L, foodId, "", tomorrow)) })
        // 收入的分类不能当支出用
        assertFalse(runBlocking { tryEdit(DraftEdit(TxType.EXPENSE, 100L, salaryId, "", day.toEpochDay())) })
        // 支出的分类不能当收入用
        assertFalse(runBlocking { tryEdit(DraftEdit(TxType.INCOME, 100L, foodId, "", day.toEpochDay())) })
        // 不存在的分类
        assertFalse(runBlocking { tryEdit(DraftEdit(TxType.EXPENSE, 100L, 999_999L, "", day.toEpochDay())) })
        // 不存在的草稿
        assertFalse(runBlocking { c.editItem(999_999L, DraftEdit(TxType.EXPENSE, 100L, foodId, "", day.toEpochDay())) })

        // 上面全都失败，原值一点没变
        assertEquals(before, firstItem(c))
        assertEquals(0, count())
        assertTrue(batch.canConfirm)

        // 边界值可以通过：最大金额、今天
        val maxOk = runBlocking { tryEdit(DraftEdit(TxType.INCOME, 10_000_000_000L, salaryId, "", day.toEpochDay())) }
        assertTrue(maxOk)
        assertEquals(TxType.INCOME, firstItem(c).type)
        assertEquals(10_000_000_000L, firstItem(c).amountCents)
        assertEquals("工资", firstItem(c).categoryName)
        // 改回支出、今天
        assertTrue(runBlocking { tryEdit(DraftEdit(TxType.EXPENSE, 1L, foodId, "", day.toEpochDay())) })
        assertEquals(1L, firstItem(c).amountCents)
        assertEquals(day.toEpochDay(), firstItem(c).dateEpochDay)
    }

    // ==================== 自动记账开关 ====================

    @Test
    fun `自动记账默认关闭_识别后只出草稿`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        idle(c)
        assertFalse(c.state.value.autoRecord)

        val batch = say(c, "请朋友吃饭437.4")
        Thread.sleep(100)
        idle(c)
        assertEquals(DraftStatus.PENDING, firstItem(c).status)
        assertEquals(0, count())
        assertTrue(batch.canConfirm)
    }

    @Test
    fun `自动记账打开时完整的那笔直接入账_不用点确认`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        c.setAuto(true)
        waitFor("开关写进数据库") { runBlocking { store.autoRecord() } }
        assertTrue(c.state.value.autoRecord)

        c.send("请朋友吃饭437.4")
        waitFor("自动入账") { c.state.value.batches.values.firstOrNull()?.items?.firstOrNull()?.status == DraftStatus.POSTED }
        idle(c)

        assertEquals(1, count())
        val item = firstItem(c)
        assertNotNull(item.txId)
        assertEquals(DraftStatus.POSTED, item.status)
        val tx = runBlocking { repo.getTransaction(item.txId!!) }!!
        assertEquals(43740L, tx.amountCents)
        assertEquals(1, c.state.value.messages.count { it.role == AiChatRole.AI })
    }

    @Test
    fun `自动记账时缺信息的留待确认_完整的先入账_补全后再确认`() {
        val gw = FakeGateway { _, _, _ ->
            resp(itemJson(amount = "35", note = "午饭", date = "2026-12-19"), itemJson(amount = null, note = "打车", date = "2026-12-19"))
        }
        val c = newController(gw)
        c.setAuto(true)
        waitFor("开关") { runBlocking { store.autoRecord() } }

        c.send("午饭35，打车花了多少来着")
        waitFor("部分自动入账") {
            val b = c.state.value.batches.values.firstOrNull()
            b?.items?.getOrNull(0)?.status == DraftStatus.POSTED && c.state.value.confirmingBatchId == null
        }
        idle(c)

        val batch = firstBatch(c)
        assertEquals(1, count())
        assertEquals(DraftStatus.POSTED, batch.items[0].status)
        assertEquals(DraftStatus.PENDING, batch.items[1].status)
        assertTrue(batch.items[1].amountMissing)
        assertFalse(batch.canConfirm)
        assertEquals(1, batch.pendingIncompleteCount)

        // 没补全时点确认无效
        c.confirm(batch.id)
        Thread.sleep(150)
        idle(c)
        assertEquals(DraftStatus.PENDING, batch.items[1].status)
        assertEquals(1, count())

        // 补全后，点确认只把剩下那笔记进去，已入账的不重复
        val transportId = categoryId("交通", TxType.EXPENSE)
        val ok = runBlocking { c.editItem(batch.items[1].id, DraftEdit(TxType.EXPENSE, 1800L, transportId, "打车", day.toEpochDay())) }
        assertTrue(ok)
        assertTrue(firstBatch(c).canConfirm)

        confirmAndWait(c, batch.id)
        assertEquals(DraftStatus.POSTED, firstItem(c).status)
        assertEquals(2, count())
        // 两笔是不同的数据库记录
        val ids = firstBatch(c).items.map { it.txId }
        assertEquals(2, ids.filterNotNull().distinct().size)
        val firstTx = runBlocking { repo.getTransaction(ids[0]!!) }!!
        assertEquals(3500L, firstTx.amountCents)
        val secondTx = runBlocking { repo.getTransaction(ids[1]!!) }!!
        assertEquals(1800L, secondTx.amountCents)
    }

    @Test
    fun `自动记账开关会持久化_新开的控制器能读到`() {
        val gw = FakeGateway { _, _, _ -> resp() }
        val c1 = newController(gw)
        c1.setAuto(true)
        waitFor("写库") { runBlocking { store.autoRecord() } }

        val c2 = newController(gw)
        waitFor("新控制器读到开关") { c2.state.value.autoRecord }
        assertTrue(c2.state.value.autoRecord)

        c2.setAuto(false)
        waitFor("关闭写库") { runBlocking { !store.autoRecord() } }
        assertFalse(c2.state.value.autoRecord)
        // 原来的控制器状态不受影响（各自独立的内存状态）
        assertTrue(c1.state.value.autoRecord)
    }

    // ==================== 撤销 / 删除 ====================

    @Test
    fun `撤销会删掉刚记的账_另一笔不受影响`() {
        val gw = FakeGateway { _, _, _ ->
            resp(itemJson(amount = "35", note = "午饭", date = "2026-12-19"), itemJson(amount = "8", category = "交通", note = "地铁", date = "2026-12-19"))
        }
        val c = newController(gw)
        val batch = say(c, "午饭35地铁8")
        confirmAndWait(c, batch.id)
        assertEquals(2, count())
        val a = firstItem(c)
        val b = firstBatch(c).items[1]
        assertEquals(DraftStatus.POSTED, a.status)
        assertEquals(DraftStatus.POSTED, b.status)
        assertNotNull(a.txId)
        assertNotNull(b.txId)

        c.undo(a.id)
        // 状态先变，再异步删库
        assertEquals(DraftStatus.REVOKED, firstBatch(c).items.first { it.id == a.id }.status)
        waitFor("删除落库") { count() == 1 }
        idle(c)

        val all = firstBatch(c).items
        assertEquals(DraftStatus.REVOKED, all.first { it.id == a.id }.status)
        assertEquals(DraftStatus.POSTED, all.first { it.id == b.id }.status)
        // 数据库里只剩 b
        assertNull(runBlocking { repo.getTransaction(a.txId!!) })
        val left = runBlocking { repo.getTransaction(b.txId!!) }
        assertNotNull(left)
        assertEquals(800L, left!!.amountCents)
        assertEquals("地铁", left.note)

        // 已撤销的不能再撤销，也不会误删别的
        c.undo(a.id)
        Thread.sleep(100)
        idle(c)
        assertEquals(1, count())
    }

    @Test
    fun `已入账的草稿不能修改也不能删除_只能撤销`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        val batch = say(c, "请朋友吃饭437.4")
        val id = firstItem(c).id
        confirmAndWait(c, batch.id)
        val posted = firstItem(c)
        assertEquals(DraftStatus.POSTED, posted.status)

        val foodId = categoryId("餐饮", TxType.EXPENSE)
        assertFalse(runBlocking { c.editItem(id, DraftEdit(TxType.EXPENSE, 1L, foodId, "偷改", day.toEpochDay())) })
        c.deleteItem(id)
        Thread.sleep(150)
        idle(c)
        assertEquals(DraftStatus.POSTED, firstItem(c).status)
        assertEquals(1, count())
        assertEquals(43740L, runBlocking { repo.getTransaction(posted.txId!!) }!!.amountCents)

        // 撤销
        c.undo(id)
        waitFor("撤销落库") { count() == 0 }
        idle(c)
        assertEquals(DraftStatus.REVOKED, firstItem(c).status)

        // 已撤销之后既不能改也不能再删、再撤销
        assertFalse(runBlocking { c.editItem(id, DraftEdit(TxType.EXPENSE, 1L, foodId, "偷改", day.toEpochDay())) })
        c.deleteItem(id)
        c.undo(id)
        Thread.sleep(150)
        idle(c)
        assertEquals(DraftStatus.REVOKED, firstItem(c).status)
        assertEquals(1, c.state.value.batches.values.sumOf { it.items.size })
        assertEquals(0, count())
    }

    @Test
    fun `删除待确认草稿_删光后AI气泡一起收起`() {
        val gw = FakeGateway { _, _, _ ->
            resp(itemJson(amount = "35", note = "午饭"), itemJson(amount = "8", category = "交通", note = "地铁"))
        }
        val c = newController(gw)
        val batch = say(c, "午饭35地铁8")
        val (a, b) = firstBatch(c).items

        c.deleteItem(a.id)
        assertEquals(listOf(b.id), firstBatch(c).items.map { it.id })
        assertEquals(1, c.state.value.messages.count { it.batchId == batch.id })

        c.deleteItem(b.id)
        assertTrue(c.state.value.batches.isEmpty())
        assertTrue(c.state.value.messages.none { it.batchId == batch.id })
        // 用户气泡还在，AI 的卡片气泡收起了
        assertEquals(1, c.state.value.messages.size)
        assertEquals(AiChatRole.USER, c.state.value.messages.single().role)
        assertEquals(0, count())

        // 对着已经删掉的草稿再操作不会有任何事
        c.deleteItem(a.id)
        assertTrue(c.state.value.batches.isEmpty())
        assertFalse(runBlocking { c.editItem(a.id, DraftEdit(TxType.EXPENSE, 1L, categoryId("餐饮", TxType.EXPENSE), "", day.toEpochDay())) })
    }

    // ==================== 失败 / 重试 / 输入校验 ====================

    @Test
    fun `没填APIKey时给出引导_不调用AI也不写库`() {
        runBlocking { store.save(TEST_CONFIG.copy(apiKey = "")) }
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        c.send("午饭25")
        waitFor("错误气泡") { c.state.value.messages.any { it.role == AiChatRole.ERROR } }
        idle(c)

        val err = c.state.value.messages.last()
        assertEquals(AiChatRole.ERROR, err.role)
        assertTrue(err.text.contains("API Key"))
        assertTrue(err.needsSettings)
        assertNull(err.retryText)
        assertNull(c.state.value.retryText)
        assertTrue(gw.calls.isEmpty())
        assertTrue(c.state.value.batches.isEmpty())
        assertEquals(0, count())
        // 用户自己的那句话还在
        assertEquals(AiChatRole.USER, c.state.value.messages.first().role)
        assertEquals("午饭25", c.state.value.messages.first().text)
    }

    @Test
    fun `AI回复乱码时提示换个说法_重试复用原话且不重复加用户气泡`() {
        val n = AtomicInteger(0)
        val gw = FakeGateway { _, _, _ ->
            if (n.getAndIncrement() == 0) "今天天气不错，我不太明白你的意思" else resp(itemJson(amount = "25", note = "午饭", date = "2026-12-19"))
        }
        val c = newController(gw)
        c.send("午饭 25")
        waitFor("错误气泡") { c.state.value.messages.any { it.role == AiChatRole.ERROR } }
        idle(c)

        val err = c.state.value.messages.last()
        assertEquals(AiChatRole.ERROR, err.role)
        assertEquals("没听懂，换个说法再试一次", err.text)
        assertEquals("午饭 25", err.retryText)
        assertFalse(err.needsSettings)
        assertEquals("午饭 25", c.state.value.retryText)
        assertEquals(1, gw.calls.size)
        assertEquals(0, count())

        c.retry()
        waitFor("重试成功") { c.state.value.batches.isNotEmpty() && !c.state.value.thinking }
        idle(c)
        val s = c.state.value
        assertEquals(2, s.messages.size)
        assertEquals(listOf(AiChatRole.USER, AiChatRole.AI), s.messages.map { it.role })
        assertEquals("午饭 25", s.messages[0].text)
        assertEquals(s.messages[1].batchId, firstBatch(c).id)
        assertTrue(s.messages.none { it.role == AiChatRole.ERROR })
        assertNull(s.retryText)
        assertEquals(2, gw.calls.size)
        assertEquals(listOf("午饭 25", "午饭 25"), gw.calls.map { it.userText })
        // 仍然只是草稿
        assertEquals(DraftStatus.PENDING, firstItem(c).status)
        assertEquals(0, count())
    }

    @Test
    fun `网络失败时给出提示_重试成功后正常出草稿`() {
        val n = AtomicInteger(0)
        val gw = FakeGateway { _, _, _ ->
            if (n.getAndIncrement() == 0) throw AiFailure("网络连不上，检查一下网络") else resp(itemJson(amount = "25", note = "午饭", date = "2026-12-19"))
        }
        val c = newController(gw)
        c.send("午饭 25")
        waitFor("错误气泡") { c.state.value.messages.any { it.role == AiChatRole.ERROR } }
        idle(c)
        val err = c.state.value.messages.last()
        assertEquals("网络连不上，检查一下网络", err.text)
        assertEquals("午饭 25", err.retryText)
        assertEquals("午饭 25", c.state.value.retryText)

        c.retry()
        waitFor("重试成功") { c.state.value.batches.isNotEmpty() && !c.state.value.thinking }
        idle(c)
        assertEquals(listOf(AiChatRole.USER, AiChatRole.AI), c.state.value.messages.map { it.role })
        assertEquals(2, gw.calls.size)
        assertNull(c.state.value.retryText)
        assertEquals(0, count())
        assertTrue(firstBatch(c).canConfirm)
    }

    @Test
    fun `没有失败时点重试没有任何效果`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        idle(c)
        c.retry()
        Thread.sleep(100)
        idle(c)
        assertTrue(gw.calls.isEmpty())
        assertTrue(c.state.value.messages.isEmpty())
    }

    @Test
    fun `正在等AI回复时不能重复发送_空白内容直接忽略`() {
        val gate = CompletableDeferred<Unit>()
        val gw = FakeGateway { _, _, _ ->
            gate.await()
            resp(itemJson(amount = "25", note = "午饭", date = "2026-12-19"))
        }
        val c = newController(gw)
        c.send("   ")
        Thread.sleep(80)
        assertTrue(gw.calls.isEmpty())
        assertTrue(c.state.value.messages.isEmpty())

        c.send("午饭 25")
        waitFor("进入等待") { c.state.value.thinking && gw.calls.size == 1 }
        // 等回复期间再发：忽略
        c.send("晚饭 30")
        c.send("夜宵 10")
        Thread.sleep(80)
        assertEquals(1, gw.calls.size)
        assertEquals(1, c.state.value.messages.count { it.role == AiChatRole.USER })
        assertEquals("午饭 25", c.state.value.messages.first().text)
        assertTrue(c.state.value.thinking)

        gate.complete(Unit)
        waitFor("回复到达") { c.state.value.batches.isNotEmpty() && !c.state.value.thinking }
        idle(c)
        assertEquals(1, gw.calls.size)
        assertEquals(2, c.state.value.messages.size)
        assertEquals(2500L, firstItem(c).amountCents)
        assertEquals("午饭", firstItem(c).note)
        assertEquals(0, count())
    }

    // ==================== 清空 ====================

    @Test
    fun `清空对话只清聊天和草稿_不动已入账数据_保留自动记账开关`() {
        val gw = FakeGateway { _, _, _ -> resp(itemJson()) }
        val c = newController(gw)
        c.setAuto(true)
        waitFor("开关") { runBlocking { store.autoRecord() } }
        c.send("请朋友吃饭437.4")
        waitFor("自动入账") { c.state.value.batches.values.firstOrNull()?.items?.firstOrNull()?.status == DraftStatus.POSTED }
        idle(c)
        assertEquals(1, count())
        val txId = firstItem(c).txId!!

        c.clear()
        val s = c.state.value
        assertTrue(s.messages.isEmpty())
        assertTrue(s.batches.isEmpty())
        assertFalse(s.thinking)
        assertNull(s.retryText)
        assertNull(s.confirmingBatchId)
        assertTrue(s.autoRecord)
        // 已经记进数据库的还在
        assertEquals(1, count())
        assertNotNull(runBlocking { repo.getTransaction(txId) })
        // 自动记账的持久化设置也还在
        assertTrue(runBlocking { store.autoRecord() })

        // 清空后还能继续用。注意「自动记账」开关还开着，所以新的一笔同样会直接入账。
        // （v1.4.0 时这里等的是「AI 刚回复、还没开始自动入账」的中间状态，属于碰巧通过；现在把结果等到底。）
        say(c, "晚饭 30 请朋友吃饭437.4")
        waitFor("继续用 · 自动入账") {
            c.state.value.batches.values.singleOrNull()?.items?.singleOrNull()?.status == DraftStatus.POSTED
        }
        idle(c)
        val after = firstItem(c)
        assertTrue(after.isComplete)
        assertNotNull(after.txId)
        assertEquals(2, count())
        // 清空之前记下的那笔没有被影响
        assertNotNull(runBlocking { repo.getTransaction(txId) })
    }

    companion object {
        private val TEST_CONFIG = AiConfig(
            providerId = "custom",
            baseUrl = "https://example.com/v1",
            model = "test-model",
            apiKey = "sk-test-123"
        )
    }
}
