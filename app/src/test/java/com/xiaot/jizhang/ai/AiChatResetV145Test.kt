package com.xiaot.jizhang.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.util.PhotoStore
import java.io.File
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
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

/**
 * v1.4.5 · 「设置 → 清空全部数据」必须把 AI 对话也复位。
 *
 * 排查发现的真实问题：v1.4.2 把聊天记录和开关搬进本机文件/设置表以后，
 * 清空数据只清了数据库，内存里的旧聊天气泡、草稿卡片和「自动记账=开」还留着；
 * 杀 App 重开可能又把旧状态读回来。这里用真的内存数据库 + 真的文件存储验证 [AiChatController.resetAfterClearAll]。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiChatResetV145Test {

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
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46)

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

    private class FakeGateway : AiGateway {
        val calls = CopyOnWriteArrayList<String>()

        @Volatile
        var responder: suspend (String) -> String = { "" }

        override suspend fun complete(
            config: AiConfig,
            systemPrompt: String,
            userText: String,
            images: List<AiImage>
        ): String {
            calls.add(userText)
            return responder(userText)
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

    private fun disk(): AiChatSnapshot = runBlocking { FileAiChatStore(file, images).load() }

    private fun resp(amount: String = "437.4", note: String = "请朋友吃饭"): String =
        """{"reply":"好嘞，你看看对不对","items":[{"type":"expense","amount":"$amount","category":"餐饮","note":"$note","date":"2026-12-13"}]}"""

    private fun prepareRichChat(c: AiChatController, gw: FakeGateway): String {
        val name = images.save(jpeg)!!
        gw.responder = { resp() }
        c.send("看这张小票，请朋友吃饭 437.4", name)
        waitFor("AI 回复") { c.state.value.messages.size == 2 && !c.state.value.thinking }
        waitFor("草稿落盘") { disk().messages.size == 2 && disk().batches.size == 1 }
        c.setAuto(true)
        waitFor("自动记账开关写入设置表") { runBlocking { store.autoRecord() } }
        assertTrue(images.exists(name))
        assertTrue(file.isFile)
        return name
    }

    @Test
    fun `清空全部数据后_旧对话旧草稿旧图片和自动记账开关都复位_重启也不会复活`() {
        val gw = FakeGateway()
        val c = newController(gw)
        val name = prepareRichChat(c, gw)
        assertTrue(c.state.value.autoRecord)
        assertTrue(c.state.value.batches.isNotEmpty())

        // 与「设置 → 清空全部数据」相同的顺序
        runBlocking { repo.clearAll() }
        c.resetAfterClearAll()

        waitFor("聊天文件与聊天图片清空") { !file.exists() && images.allNames().isEmpty() }
        val s = c.state.value
        assertTrue("内存里的旧聊天气泡必须清掉", s.messages.isEmpty())
        assertTrue("指向已删账目的旧草稿卡片必须清掉", s.batches.isEmpty())
        assertEquals("草稿编号表也要清空", emptyMap<Long, AiBatch>(), s.batches)
        assertFalse("自动记账开关回到默认的关闭", s.autoRecord)
        assertFalse(s.thinking)
        assertNull(s.confirmingBatchId)
        assertNull(s.retryText)
        assertNull(s.retryImageName)
        assertFalse(images.exists(name))
        assertEquals(0, runBlocking { repo.countInLedger(1L) })
        assertFalse("设置表里也不能留下开着的自动记账", runBlocking { store.autoRecord() })

        // 模拟杀掉 App 再打开：同一个文件、新建控制器，读不到任何旧对话，开关也是关
        val c2 = newController(FakeGateway().apply { responder = { error("重启只读空记录，不该请求 AI") } })
        Thread.sleep(250)
        idle(c2)
        assertTrue(c2.state.value.messages.isEmpty())
        assertTrue(c2.state.value.batches.isEmpty())
        assertFalse(c2.state.value.autoRecord)
        assertEquals(0, runBlocking { repo.countInLedger(1L) })
    }

    @Test
    fun `复位之后还能正常继续聊天和记账_不会把旧记录又写回来`() {
        val gw = FakeGateway()
        val c = newController(gw)
        prepareRichChat(c, gw)
        runBlocking { repo.clearAll() }
        c.resetAfterClearAll()
        waitFor("清干净") { !file.exists() && c.state.value.messages.isEmpty() }
        // 「清空全部数据」会把 AI 配置也清掉；用户重新填好 Key 之后，复位的对话应当能照常继续用
        runBlocking { store.save(TEST_CONFIG) }

        gw.responder = { resp(amount = "18", note = "早饭") }
        c.send("早饭 18")
        waitFor("新对话收到回复且草稿就绪") {
            val s = c.state.value
            s.messages.size == 2 && !s.thinking && s.batches.size == 1
        }
        val batch = c.state.value.batches.values.single()
        assertEquals(2, c.state.value.messages.size)
        assertEquals("早饭", batch.items.single().note)
        assertEquals(18_00L, batch.items.single().amountCents)
        c.confirm(batch.id)
        waitFor("入账完成") {
            val s = c.state.value
            s.confirmingBatchId == null && !s.thinking && s.batches[batch.id]?.pendingItems?.isEmpty() == true
        }
        assertEquals(1, runBlocking { repo.countInLedger(1L) })
        waitFor("只有新对话落盘") { runBlocking { disk().let { it.messages.size == 2 && it.batches.size == 1 && it.batches.single().items.single().note == "早饭" && it.batches.single().items.single().status == DraftStatus.POSTED } } }
    }

    @Test
    fun `清空全部数据时还在路上的AI回复_复位后迟到也不会诈尸`() {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<String>()
        val gw = FakeGateway().apply {
            responder = {
                entered.complete(Unit)
                gate.await()
            }
        }
        val c = newController(gw)
        c.send("晚饭 30")
        runBlocking { withTimeout(5000) { entered.await() } }
        assertEquals(1, c.state.value.messages.size)

        runBlocking { repo.clearAll() }
        c.resetAfterClearAll()
        gate.complete(resp(amount = "30", note = "晚饭"))
        Thread.sleep(350)
        idle(c)

        assertTrue("迟到回复不能加回已清空的对话", c.state.value.messages.isEmpty())
        assertTrue(c.state.value.batches.isEmpty())
        assertFalse("也不能把旧对话写回磁盘", file.exists())
        assertEquals(0, runBlocking { repo.countInLedger(1L) })
    }

    @Test
    fun `普通的清空AI聊天记录仍然只清对话_保留自动记账开关`() {
        val gw = FakeGateway()
        val c = newController(gw)
        prepareRichChat(c, gw)
        c.clear()
        waitFor("普通清空只清记录和图片") { !file.exists() && images.allNames().isEmpty() }
        assertTrue("普通清空不碰设置", c.state.value.autoRecord)
        assertTrue(runBlocking { store.autoRecord() })
        assertTrue(c.state.value.messages.isEmpty())
        assertTrue(c.state.value.batches.isEmpty())
    }

    @Test
    fun `清空全部数据清掉了内存数据库里的设置_复位不会抛异常且状态开关为关`() {
        val c = AiChatController(
            FakeGateway(),
            repo,
            store,
            { day },
            scope,
            NoAiChatStore,
            images
        )
        c.setAuto(true)
        waitFor("开关写入") { runBlocking { store.autoRecord() } }
        assertTrue(c.state.value.autoRecord)
        runBlocking { repo.clearAll() }
        c.resetAfterClearAll()
        assertFalse(c.state.value.autoRecord)
        assertTrue(c.state.value.messages.isEmpty())
        assertFalse(runBlocking { store.autoRecord() })
        assertNotNull("测试前提：默认账本重新建好了", runBlocking { repo.currentLedgerId() })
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
