package com.xiaot.jizhang.ai

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.util.PhotoStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * v1.4.2 · AI 对话控制器的新能力：
 * - 聊天记录持久化（切页 / 杀 App 再打开还在；确认入账结果也记得；清空就真删掉）
 * - 图文一起发送 / 只发图片 / 图片丢了给不能重试的提示 / 重试时把原图一起再发
 * - 清空后迟到的回复不会「诈尸」；读取历史出错不影响继续记账
 *
 * 用假的 AI 网关 + 真的内存数据库 + 临时目录里的真文件，不需要联网也不需要手机。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiChatControllerV142Test {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var store: AiSettingsStore
    private lateinit var scope: CoroutineScope
    private lateinit var file: File
    private lateinit var images: ChatImageStore
    private val day: LocalDate = LocalDate.of(2026, 12, 19)
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, PhotoStore(ctx)) { 1_700_000_000_000L }
        runBlocking { repo.ensureSeeded() }
        store = AiSettingsStore(repo)
        runBlocking { store.save(TEST_CONFIG) }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val dir = tmp.newFolder("ai_chat")
        file = File(dir, "chat.json")
        images = ChatImageStore(File(dir, "images"))
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    // ==================== 测试工具 ====================

    private data class Call(val text: String, val images: List<AiImage>)

    private class FakeGateway : AiGateway {
        val calls = CopyOnWriteArrayList<Call>()

        @Volatile
        var responder: suspend (String, List<AiImage>) -> String = { _, _ -> "" }

        override suspend fun complete(
            config: AiConfig,
            systemPrompt: String,
            userText: String,
            images: List<AiImage>
        ): String {
            calls.add(Call(userText, images))
            return responder(userText, images)
        }

        override suspend fun ping(config: AiConfig): String = "pong"
    }

    private fun newController(gw: AiGateway): AiChatController =
        AiChatController(gw, repo, store, { day }, scope, FileAiChatStore(file, images), images)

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

    private fun count(): Int = runBlocking { repo.countInLedger(1L) }

    private fun resp(vararg items: String, reply: String = "好嘞，你看看对不对"): String =
        """{"reply":"$reply","items":[${items.joinToString(",")}]}"""

    private fun itemJson(
        amount: String = "437.4",
        category: String = "餐饮",
        note: String = "请朋友吃饭",
        date: String = "2026-12-13",
        type: String = "expense"
    ): String = """{"type":"$type","amount":"$amount","category":"$category","note":"$note","date":"$date"}"""

    /** 发一句话并等 AI 回复、草稿准备好 */
    private fun say(c: AiChatController, text: String, imageName: String? = null): AiBatch {
        c.send(text, imageName)
        waitFor("AI 回复") { !c.state.value.thinking && c.state.value.messages.lastOrNull()?.role != AiChatRole.USER }
        waitFor("草稿就绪") { c.state.value.batches.isNotEmpty() && c.state.value.confirmingBatchId == null }
        return c.state.value.batches.values.last()
    }

    private fun confirmAndWait(c: AiChatController, batchId: Long) {
        c.confirm(batchId)
        waitFor("入账结束") {
            val s = c.state.value
            s.confirmingBatchId == null && !s.thinking && s.batches[batchId]?.pendingItems?.isEmpty() == true
        }
        idle(c)
    }

    private fun disk(): AiChatSnapshot = runBlocking { FileAiChatStore(file, images).load() }

    // ==================== 聊天记录持久化 ====================

    @Test
    fun `发消息和草稿会写到文件_新建控制器能原样读回来`() {
        val gw = FakeGateway().apply {
            responder = { _, _ ->
                resp(
                    itemJson(amount = "32", category = "交通", note = "打车"),
                    itemJson(amount = "28", category = "餐饮", note = "午饭")
                )
            }
        }
        val c1 = newController(gw)
        c1.send("昨天打车 32，午饭 28")
        waitFor("AI 回复") { c1.state.value.messages.size == 2 && !c1.state.value.thinking }
        val expected = c1.state.value
        assertEquals(1, expected.batches.size)
        assertTrue(expected.batches.values.single().items.size == 2)

        // 聊天记录写到本机文件（不需要等用户确认）
        waitFor("落盘") {
            val snap = disk()
            snap.messages == expected.messages && snap.batches == expected.batches.values.toList()
        }
        // 还没点确认：数据库一笔没多
        assertEquals(0, count())

        // 模拟杀掉 App 再打开：新控制器 + 同一个文件
        val gw2 = FakeGateway().apply { responder = { _, _ -> error("重启后不应该自动再问一次 AI") } }
        val c2 = newController(gw2)
        waitFor("恢复聊天记录") { c2.state.value.messages.size == 2 && c2.state.value.batches.size == 1 }
        val s2 = c2.state.value
        assertEquals(expected.messages, s2.messages)
        assertEquals(expected.batches, s2.batches)
        assertTrue(s2.batches.values.single().canConfirm)
        assertFalse(s2.thinking)
        assertTrue(gw2.calls.isEmpty())
        assertEquals(0, count())
    }

    @Test
    fun `确认入账的结果重启后还在_不能再确认一次`() {
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } }
        val c1 = newController(gw)
        val batch = say(c1, "我12月13日请朋友吃饭花了437.4")
        confirmAndWait(c1, batch.id)
        assertEquals(1, count())
        val txId = c1.state.value.batches.values.single().items.single().txId
        assertNotNull(txId)

        waitFor("入账状态落盘") { disk().batches.singleOrNull()?.items?.singleOrNull()?.status == DraftStatus.POSTED }

        val c2 = newController(FakeGateway().apply { responder = { _, _ -> error("不该再问 AI") } })
        waitFor("恢复") { c2.state.value.batches.isNotEmpty() }
        val restored = c2.state.value.batches.values.single()
        val item = restored.items.single()
        assertEquals(DraftStatus.POSTED, item.status)
        assertEquals(txId, item.txId)
        assertFalse(restored.canConfirm)
        assertTrue(restored.pendingItems.isEmpty())

        // 再点一次确认也不会重复记账
        c2.confirm(restored.id)
        Thread.sleep(150)
        idle(c2)
        assertEquals(1, count())
    }

    @Test
    fun `恢复出来的待确认草稿可以继续确认入账`() {
        val catId = runBlocking { repo.categories(TxType.EXPENSE).first { it.name == "餐饮" }.id }
        val item = DraftItem(
            id = 31L, batchId = 500L, type = TxType.EXPENSE, amountCents = 43740L,
            categoryId = catId, categoryName = "餐饮", categoryEmoji = "🍜", categoryGuessed = false,
            note = "请朋友吃饭", dateEpochDay = day.toEpochDay() - 6, dateIssue = null,
            status = DraftStatus.PENDING, txId = null
        )
        runBlocking {
            FileAiChatStore(file, images).save(
                AiChatSnapshot(
                    messages = listOf(
                        AiChatMessage(11L, AiChatRole.USER, "我12月13日请朋友吃饭花了437.4"),
                        AiChatMessage(12L, AiChatRole.AI, "好嘞，你看看对不对", batchId = 500L)
                    ),
                    batches = listOf(AiBatch(500L, listOf(item)))
                )
            )
        }
        val gw = FakeGateway().apply { responder = { _, _ -> error("恢复草稿不该请求 AI") } }
        val c = newController(gw)
        waitFor("恢复") { c.state.value.batches.isNotEmpty() }
        val restored = c.state.value.batches.values.single()
        assertTrue(restored.canConfirm)
        assertEquals(DraftStatus.PENDING, restored.items.single().status)
        confirmAndWait(c, restored.id)
        assertEquals(1, count())
        val saved = runBlocking { repo.getTransaction(c.state.value.batches.values.single().items.single().txId!!) }
        assertEquals(43740L, saved!!.amountCents)
        // 恢复不是重新识别：没有调 AI，也没有多出用户气泡
        assertTrue(gw.calls.isEmpty())
        assertEquals(2, c.state.value.messages.size)
    }

    @Test
    fun `清空后磁盘记录和聊天图片都没了_自动记账开关保留`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } }
        val c = newController(gw)
        c.send("看这张，请朋友吃饭 437.4", name)
        waitFor("AI 回复") { c.state.value.messages.size == 2 && !c.state.value.thinking }
        c.setAuto(true)
        waitFor("落盘") { file.isFile && disk().messages.size == 2 }
        waitFor("草稿落盘") { disk().batches.size == 1 }
        assertTrue(images.exists(name))

        c.clear()

        waitFor("清空聊天文件与图片") { !file.exists() && images.allNames().isEmpty() }
        val s = c.state.value
        assertTrue(s.messages.isEmpty())
        assertTrue(s.batches.isEmpty())
        assertTrue("自动记账开关不该被清空", s.autoRecord)
        assertFalse(s.thinking)
        assertEquals(0, count())

        // 重新打开也是空的
        val c2 = newController(FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } })
        Thread.sleep(200)
        idle(c2)
        assertTrue(c2.state.value.messages.isEmpty())
        assertTrue(c2.state.value.batches.isEmpty())
        assertTrue("自动记账开关存在设置表里，重启后仍然记得", c2.state.value.autoRecord)
    }

    @Test
    fun `清空之后迟到的AI回复不会重新出现也不会写进文件`() {
        val gate = kotlinx.coroutines.CompletableDeferred<String>()
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val gw = FakeGateway().apply {
            responder = { _, _ ->
                entered.complete(Unit)
                gate.await()
            }
        }
        val c = newController(gw)
        c.send("晚饭 30")
        runBlocking { withTimeout(5000) { entered.await() } }
        assertEquals(1, c.state.value.messages.size)

        c.clear()
        gate.complete(resp(itemJson(amount = "30", category = "餐饮", note = "晚饭")))
        Thread.sleep(350)
        idle(c)

        assertTrue(c.state.value.messages.isEmpty())
        assertTrue(c.state.value.batches.isEmpty())
        assertFalse("清空之后旧请求的迟到回复不能把文件再写回来", file.exists())
        assertEquals(0, count())

        // 清空后还能照常继续用
        gw.responder = { _, _ -> resp(itemJson(amount = "18", category = "餐饮", note = "早饭")) }
        val batch = say(c, "早饭 18")
        assertTrue(batch.canConfirm)
        confirmAndWait(c, batch.id)
        assertEquals(1, count())
        waitFor("新对话落盘") { disk().messages.size == 2 && disk().batches.size == 1 }
    }

    @Test
    fun `新消息的编号不会和恢复出来的旧消息撞上`() {
        val oldId = 9_000_000_000_000_000L
        runBlocking {
            FileAiChatStore(file, images).save(
                AiChatSnapshot(messages = listOf(AiChatMessage(id = oldId, role = AiChatRole.USER, text = "很旧的消息")))
            )
        }
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } }
        val c = newController(gw)
        waitFor("恢复") { c.state.value.messages.size == 1 }
        c.send("新消息")
        waitFor("回复") { c.state.value.messages.size == 3 && !c.state.value.thinking }
        val ids = c.state.value.messages.map { it.id }
        assertEquals(3, ids.distinct().size)
        assertEquals(oldId, ids[0])
        assertTrue(ids[1] > oldId)
        assertTrue(ids[2] > ids[1])
        // 草稿编号也不能和旧消息撞
        assertTrue(c.state.value.batches.keys.single() > oldId)
    }

    @Test
    fun `读取聊天记录出错也不影响继续聊天和记账`() {
        val broken = object : AiChatStore {
            override suspend fun load(): AiChatSnapshot = throw RuntimeException("磁盘坏了")
            override suspend fun save(snapshot: AiChatSnapshot) { throw RuntimeException("写不进去") }
            override suspend fun clear() {}
        }
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } }
        val c = AiChatController(gw, repo, store, { day }, scope, broken, images)
        Thread.sleep(100)
        val batch = say(c, "我12月13日请朋友吃饭花了437.4")
        assertTrue(batch.canConfirm)
        confirmAndWait(c, batch.id)
        assertEquals(1, count())
    }

    // ==================== 图文消息 ====================

    @Test
    fun `带图片发消息_网关收到文字和图片_气泡记住图片来源_确认后才入账`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson(amount = "32", category = "交通", note = "打车")) } }
        val c = newController(gw)
        c.send("这是昨晚的打车费", name)
        waitFor("AI 回复") { c.state.value.messages.size == 2 && !c.state.value.thinking }
        waitFor("草稿就绪") { c.state.value.batches.isNotEmpty() }

        val call = gw.calls.single()
        assertEquals("这是昨晚的打车费", call.text)
        assertEquals(1, call.images.size)
        assertEquals("image/jpeg", call.images.single().mimeType)
        assertArrayEquals(jpeg, Base64.decode(call.images.single().base64, Base64.DEFAULT))

        val user = c.state.value.messages.first()
        assertEquals(AiChatRole.USER, user.role)
        assertEquals("这是昨晚的打车费", user.text)
        assertEquals(name, user.imageName)

        // 只出草稿、不写库
        val batch = c.state.value.batches.values.single()
        assertTrue(batch.canConfirm)
        assertEquals(DraftStatus.PENDING, batch.items.single().status)
        assertEquals(0, count())

        confirmAndWait(c, batch.id)
        assertEquals(1, count())
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }
        assertEquals(3200L, saved!!.amountCents)
        // 聊天图片还在（只有清空聊天记录才会删）
        assertTrue(images.exists(name))
    }

    @Test
    fun `只发图片不打字也能发_确认后账目记进账本`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } }
        val c = newController(gw)
        c.send("", name)
        waitFor("AI 回复") { c.state.value.messages.size == 2 && !c.state.value.thinking }
        waitFor("草稿就绪") { c.state.value.batches.isNotEmpty() }

        val call = gw.calls.single()
        assertEquals("", call.text)
        assertEquals(1, call.images.size)
        val user = c.state.value.messages.first()
        assertEquals("", user.text)
        assertEquals(name, user.imageName)

        val batch = c.state.value.batches.values.single()
        assertEquals(43740L, batch.items.single().amountCents)
        assertEquals(0, count())
        confirmAndWait(c, batch.id)
        assertEquals(1, count())
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }
        assertEquals(43740L, saved!!.amountCents)
    }

    @Test
    fun `既没有文字也没有图片_点了也不会发`() {
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } }
        val c = newController(gw)
        c.send("")
        c.send("   ")
        c.send("", null)
        c.send("  ", " ")
        Thread.sleep(150)
        assertTrue(gw.calls.isEmpty())
        assertTrue(c.state.value.messages.isEmpty())
        assertFalse(c.state.value.thinking)
    }

    @Test
    fun `纯文字消息不会附带图片`() {
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson(amount = "32", category = "交通", note = "打车")) } }
        val c = newController(gw)
        c.send("打车 32")
        waitFor("AI 回复") { c.state.value.messages.size == 2 && !c.state.value.thinking }
        assertTrue(gw.calls.single().images.isEmpty())
        assertNull(c.state.value.messages.first().imageName)
        assertTrue(c.state.value.batches.values.single().canConfirm)
    }

    @Test
    fun `图片文件不见了_给不能重试的提示_也不去调AI`() {
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } }
        val c = newController(gw)
        c.send("看这张", "img_没有这个文件.jpg")
        waitFor("错误提示") { c.state.value.messages.size == 2 && !c.state.value.thinking }

        val s = c.state.value
        assertTrue(gw.calls.isEmpty())
        assertEquals(AiChatRole.ERROR, s.messages[1].role)
        assertEquals(AiChatController.MSG_IMAGE_GONE, s.messages[1].text)
        assertNull("图片都没了，重试也没用", s.messages[1].retryText)
        assertNull(s.retryText)
        assertNull(s.retryImageName)
        assertFalse(s.thinking)
        // 用户气泡里还保留着当时那句话和图片文件名（界面会显示「图片已不在了」）
        assertEquals("看这张", s.messages[0].text)
        assertEquals("img_没有这个文件.jpg", s.messages[0].imageName)
        assertTrue(s.batches.isEmpty())

        c.retry()
        Thread.sleep(150)
        assertTrue(gw.calls.isEmpty())
        assertEquals(2, c.state.value.messages.size)
    }

    @Test
    fun `文件不是图片或名字想跳出目录_同样提示图片读不到`() {
        val bad = images.save("这不是图片".toByteArray())!!
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } }

        val c1 = newController(gw)
        c1.send("看这张", bad)
        waitFor("错误提示") { c1.state.value.messages.size == 2 && !c1.state.value.thinking }
        assertEquals(AiChatController.MSG_IMAGE_GONE, c1.state.value.messages[1].text)

        val c2 = AiChatController(gw, repo, store, { day }, scope, NoAiChatStore, images)
        c2.send("看这张", "../img_x.jpg")
        waitFor("错误提示") { c2.state.value.messages.size == 2 && !c2.state.value.thinking }
        assertEquals(AiChatController.MSG_IMAGE_GONE, c2.state.value.messages[1].text)

        assertTrue(gw.calls.isEmpty())
        assertEquals(0, count())
    }

    @Test
    fun `发送失败后重试_把原来那张图一起再发一次_成功后错误气泡消失`() {
        val name = images.save(jpeg)!!
        val attempt = AtomicInteger(0)
        val gw = FakeGateway().apply {
            responder = { _, _ ->
                if (attempt.getAndIncrement() == 0) throw AiFailure(HttpAiGateway.MSG_NETWORK)
                resp(itemJson(amount = "32", category = "交通", note = "打车"))
            }
        }
        val c = newController(gw)
        c.send("打车 32", name)
        waitFor("失败气泡") { c.state.value.messages.size == 2 && !c.state.value.thinking }

        val s1 = c.state.value
        assertEquals(AiChatRole.ERROR, s1.messages[1].role)
        assertEquals(HttpAiGateway.MSG_NETWORK, s1.messages[1].text)
        assertEquals("打车 32", s1.messages[1].retryText)
        assertEquals("打车 32", s1.retryText)
        assertEquals(name, s1.retryImageName)
        assertEquals(1, gw.calls.size)

        c.retry()
        waitFor("重试成功") { c.state.value.messages.size == 2 && c.state.value.messages[1].role == AiChatRole.AI }
        waitFor("草稿就绪") { c.state.value.batches.isNotEmpty() && !c.state.value.thinking && c.state.value.confirmingBatchId == null }

        val s2 = c.state.value
        assertEquals(1, s2.messages.count { it.role == AiChatRole.USER })
        assertEquals(0, s2.messages.count { it.role == AiChatRole.ERROR })
        assertNull(s2.retryText)
        assertNull(s2.retryImageName)
        assertEquals(2, gw.calls.size)
        for (call in gw.calls) {
            assertEquals("打车 32", call.text)
            assertEquals(1, call.images.size)
            assertArrayEquals(jpeg, Base64.decode(call.images.single().base64, Base64.DEFAULT))
        }
        assertTrue(s2.batches.values.single().canConfirm)
        assertEquals(0, count())

        // 重试成功后落盘的记录里不该再有旧错误
        waitFor("重试结果落盘") {
            val snap = disk()
            snap.messages.size == 2 && snap.batches.size == 1 && snap.retryText == null && snap.retryImageName == null
        }
    }

    @Test
    fun `纯文字失败后重试_不会带图片`() {
        val attempt = AtomicInteger(0)
        val gw = FakeGateway().apply {
            responder = { _, _ ->
                if (attempt.getAndIncrement() == 0) throw AiFailure(HttpAiGateway.MSG_BUSY)
                resp(itemJson())
            }
        }
        val c = newController(gw)
        c.send("请朋友吃饭 437.4")
        waitFor("失败提示") { !c.state.value.thinking && c.state.value.messages.size == 2 }
        assertNull(c.state.value.retryImageName)
        assertEquals("请朋友吃饭 437.4", c.state.value.retryText)

        c.retry()
        waitFor("重试成功") { c.state.value.messages.lastOrNull()?.role == AiChatRole.AI && c.state.value.batches.isNotEmpty() }
        assertEquals(2, gw.calls.size)
        assertTrue(gw.calls.all { it.images.isEmpty() })
        assertEquals(1, c.state.value.messages.count { it.role == AiChatRole.AI })
    }

    @Test
    fun `AI设置没填好时_带图也直接提示去设置_不调AI`() {
        runBlocking { store.save(TEST_CONFIG.copy(apiKey = "")) }
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply { responder = { _, _ -> resp(itemJson()) } }
        val c = newController(gw)
        c.send("看这张", name)
        waitFor("错误提示") { c.state.value.messages.size == 2 && !c.state.value.thinking }

        val err = c.state.value.messages[1]
        assertEquals(AiChatRole.ERROR, err.role)
        assertTrue(err.needsSettings)
        assertNull(err.retryText)
        assertNull(c.state.value.retryText)
        assertNull(c.state.value.retryImageName)
        assertTrue(gw.calls.isEmpty())
        assertTrue(images.exists(name))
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
