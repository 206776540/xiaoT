package com.xiaot.jizhang.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.data.TxDraft
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.util.PhotoStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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

/**
 * v1.4.3 · AI 对话里的图片按「AI 认出是什么」分别处理：
 * - 美食照 / 人文风景照：确认入账（或自动入账）后，图片要存进「记录」——和手动记账同一个 photos 目录、
 *   同一个数据库 photoName 字段、同一个 observeWithPhoto 查询；确认之前绝不提前写库、绝不提前存照片。
 * - 支付账单：只识别内容记账，不存进「记录」（照片目录里一个文件都不多）。
 * - 其他 / 拿不准 / 模型没给：保持原有处理（只识别内容记账），不存照片。
 * - 美食照 / 风景照但 AI 没听出金额等：补一笔「缺金额」的待补全草稿（标红、不能确认、自动记账也不入账），
 *   等用户补全确认后再把照片存进记录。
 * - 账照记、照片没存成：不挡记账，只用 AI 普通气泡如实说明；单笔入账失败时照片转挂给本批第一笔成功的账。
 *
 * 假 AI 网关 + 真的内存数据库 + 临时目录里的真文件，不需要联网和手机。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiChatRecordPhotoV143Test {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var store: AiSettingsStore
    private lateinit var scope: CoroutineScope
    private lateinit var file: File
    private lateinit var images: ChatImageStore
    private lateinit var photos: PhotoStore
    private val day: LocalDate = LocalDate.of(2026, 12, 19)
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        photos = PhotoStore(ctx)
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, photos) { 1_700_000_000_000L }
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

    private class FakeGateway : AiGateway {
        val calls = CopyOnWriteArrayList<Pair<String, List<AiImage>>>()

        @Volatile
        var responder: suspend (String, List<AiImage>) -> String = { _, _ -> "" }

        override suspend fun complete(
            config: AiConfig,
            systemPrompt: String,
            userText: String,
            images: List<AiImage>
        ): String {
            calls.add(userText to images)
            return responder(userText, images)
        }

        override suspend fun ping(config: AiConfig): String = "pong"
    }

    /** 正式构造函数：带持久化的聊天记录（每个用例的 TemporaryFolder 都是新的） */
    private fun newController(gw: AiGateway): AiChatController =
        AiChatController(gw, repo, store, { day }, scope, FileAiChatStore(file, images), images)

    /** 不落盘的控制器：同一个用例里要跑多轮互不干扰的对话时用 */
    private fun plainController(gw: AiGateway): AiChatController =
        AiChatController(gw, repo, store, { day }, scope, NoAiChatStore, images)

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

    /** 「记录」照片目录里现有的文件名（Photos 是手动记账与 AI 入账共用的那一套） */
    private fun photosOnDisk(): Set<String> =
        photos.dir.listFiles()?.filter { it.isFile }?.map { it.name }?.toSet() ?: emptySet()

    private fun galleryIds(): List<Long> = runBlocking { repo.observeWithPhoto(1L).first() }.map { it.id }

    private fun expenseCategoryId(name: String = "餐饮"): Long =
        runBlocking { repo.categories(TxType.EXPENSE).first { it.name == name }.id }

    private fun resp(vararg items: String, kind: String? = null, reply: String = "好嘞，你看看对不对"): String {
        val parts = mutableListOf<String>()
        parts += "\"reply\":\"" + reply + "\""
        if (kind != null) parts += "\"image_kind\":\"" + kind + "\""
        parts += "\"items\":[" + items.joinToString(",") + "]"
        return "{" + parts.joinToString(",") + "}"
    }

    private fun itemJson(
        amount: String = "88",
        category: String = "餐饮",
        note: String = "牛肉面",
        date: String = "2026-12-19",
        type: String = "expense"
    ): String = "{\"type\":\"" + type + "\",\"amount\":\"" + amount + "\",\"category\":\"" + category +
        "\",\"note\":\"" + note + "\",\"date\":\"" + date + "\"}"

    /** 带图发一句，等 AI 回复完（AI 气泡已经出现） */
    private fun sendImage(c: AiChatController, text: String, imageName: String) {
        val before = c.state.value.messages.size
        c.send(text, imageName)
        waitFor("AI 回复") {
            val s = c.state.value
            !s.thinking && s.messages.size >= before + 2 && s.messages.last().role != AiChatRole.USER
        }
    }

    /** 纯文字发一句，等 AI 回复完 */
    private fun sendText(c: AiChatController, text: String) {
        val before = c.state.value.messages.size
        c.send(text)
        waitFor("AI 回复") {
            val s = c.state.value
            !s.thinking && s.messages.size >= before + 2 && s.messages.last().role != AiChatRole.USER
        }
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

    private fun aiTexts(c: AiChatController): List<String> =
        c.state.value.messages.filter { it.role == AiChatRole.AI }.map { it.text }

    // ==================== 美食照 ====================

    @Test
    fun `美食照_确认前不写库不存照_确认后照片副本进记录并能被带图查询查到`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "88", note = "牛肉面"), kind = "food") }
        }
        val c = newController(gw)
        sendImage(c, "昨晚的牛肉面", name)

        val batch = c.state.value.batches.values.single()
        assertEquals(AiImageKind.FOOD, batch.imageKind)
        assertEquals(name, batch.imageName)
        assertTrue(batch.canConfirm)
        val item = batch.items.single()
        assertEquals(DraftStatus.PENDING, item.status)
        assertNull(item.recordPhotoName)
        assertEquals("确认前绝不写库", 0, count())
        assertEquals("确认前绝不往记录照片目录存文件", 0, photosOnDisk().size)
        assertTrue("聊天图片还在聊天目录", images.exists(name))
        assertEquals("AI 回复的图片类型要作为普通提示显示", listOf("好嘞，你看看对不对"), aiTexts(c))

        confirmAndWait(c, batch.id)

        assertEquals(1, count())
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        assertNotNull("入账成功后草稿要记下保存到记录的照片文件名", done.recordPhotoName)
        assertNotNull(done.txId)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }!!
        assertEquals(done.recordPhotoName, saved.photoName)
        assertEquals(TxType.EXPENSE.name, saved.type)
        assertEquals(8800L, saved.amountCents)
        assertEquals("牛肉面", saved.note)
        assertArrayEquals("记录里的照片和聊天里发的是同一张图", jpeg, photos.fileOf(saved.photoName)!!.readBytes())
        assertNotEquals("记录里是另存的副本，不是把聊天图片改名搬走", name, saved.photoName)
        assertTrue("聊天里那张图还在原处", images.exists(name))
        assertEquals("记录照片目录只多了一张", 1, photosOnDisk().size)
        assertEquals("带图查询（记录页同一套查询）能查到这一笔", listOf(done.txId!!), galleryIds())
        assertEquals("AI 普通气泡里没有多出错误提示", listOf("好嘞，你看看对不对"), aiTexts(c))
        assertTrue("没有任何失败气泡", c.state.value.messages.none { it.role == AiChatRole.ERROR })
    }

    @Test
    fun `模型回中文别名_美食照也能端到端存进记录`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "38", note = "小笼包"), kind = "美食照") }
        }
        val c = newController(gw)
        sendImage(c, "早饭", name)
        val batch = c.state.value.batches.values.single()
        assertEquals(AiImageKind.FOOD, batch.imageKind)
        confirmAndWait(c, batch.id)
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        assertNotNull(done.recordPhotoName)
        assertEquals(done.recordPhotoName, runBlocking { repo.getTransaction(done.txId!!) }!!.photoName)
        assertTrue(photos.exists(done.recordPhotoName))
    }

    @Test
    fun `自动记账开着_美食照信息齐全时直接入账并带上照片`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "88", note = "牛肉面"), kind = "food") }
        }
        val c = newController(gw)
        c.setAuto(true)
        waitFor("自动记账开关生效") { c.state.value.autoRecord }
        sendImage(c, "昨晚的牛肉面", name)
        waitFor("自动入账并挂上照片") {
            count() == 1 && c.state.value.confirmingBatchId == null &&
                c.state.value.batches.values.singleOrNull()?.items?.singleOrNull()?.status == DraftStatus.POSTED
        }
        idle(c)
        val done = c.state.value.batches.values.single().items.single()
        assertNotNull(done.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }!!
        assertEquals(done.recordPhotoName, saved.photoName)
        assertTrue(photos.exists(done.recordPhotoName))
        assertArrayEquals(jpeg, photos.fileOf(done.recordPhotoName)!!.readBytes())
        assertEquals(listOf(done.txId!!), galleryIds())
        assertTrue(images.exists(name))
        assertTrue(c.state.value.messages.none { it.role == AiChatRole.ERROR })
    }

    // ==================== 人文风景照 ====================

    @Test
    fun `人文风景照_入账后与手动记账的照片在同一个目录同一张查询里`() {
        val manualName = photos.newFileName()
        photos.newFile(manualName).writeBytes(jpeg)
        val catId = expenseCategoryId()
        val err = runBlocking {
            repo.saveTransaction(
                TxDraft(
                    type = TxType.EXPENSE,
                    expression = "12",
                    categoryId = catId,
                    note = "手动记的午饭",
                    dateEpochDay = day.toEpochDay(),
                    photoName = manualName
                )
            )
        }
        assertNull(err)

        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "120", note = "爬山门票"), kind = "scenery") }
        }
        val c = newController(gw)
        sendImage(c, "周末爬山", name)
        val batch = c.state.value.batches.values.single()
        assertEquals(AiImageKind.SCENERY, batch.imageKind)
        assertEquals(name, batch.imageName)
        confirmAndWait(c, batch.id)

        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        assertNotNull(done.recordPhotoName)
        assertNotEquals("AI 存的照片不能覆盖手动记账的照片", manualName, done.recordPhotoName)
        assertTrue("手动记账的照片不受影响", photos.exists(manualName))
        assertTrue(photos.exists(done.recordPhotoName))

        val gallery = runBlocking { repo.observeWithPhoto(1L).first() }
        assertEquals("手动记的和 AI 记的带图账都在同一张查询里", 2, gallery.size)
        val aiRow = gallery.first { it.id == done.txId }
        assertEquals(done.recordPhotoName, aiRow.photoName)
        assertEquals(12000L, aiRow.amountCents)
        assertEquals("爬山门票", aiRow.note)
        assertNotNull("手动记的那笔也在", gallery.firstOrNull { it.photoName == manualName })
        for (row in gallery) assertTrue("每一条带图账的照片文件都真实存在", photos.exists(row.photoName))
        assertEquals(setOf(manualName, done.recordPhotoName), photosOnDisk())
    }

    @Test
    fun `风景照_模型没给金额时先补一笔待补全草稿_补全确认后才存照`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ ->
                resp(kind = "scenery", reply = "风景真好看，这是哪里呀？一共花了多少？")
            }
        }
        val c = newController(gw)
        sendImage(c, "周末爬山", name)

        val batch = c.state.value.batches.values.single()
        assertEquals(AiImageKind.SCENERY, batch.imageKind)
        val item = batch.items.single()
        assertEquals(TxType.EXPENSE, item.type)
        assertNull("不能编造金额", item.amountCents)
        assertTrue(item.amountMissing)
        assertTrue("兜底分类要标记为猜的", item.categoryGuessed)
        assertNotNull("至少要有兜底分类", item.categoryId)
        assertEquals("其他", item.categoryName)
        assertNull(item.dateIssue)
        assertEquals("日期用今天", day.toEpochDay(), item.dateEpochDay)
        assertEquals("人文风景照", item.note)
        assertFalse(item.isComplete)
        assertFalse("缺金额不能确认", batch.canConfirm)
        assertNull(item.recordPhotoName)
        assertNull("兜底草稿不该提前说有照片", item.toTxDraft(null)?.photoName)

        c.confirm(batch.id)
        Thread.sleep(150)
        idle(c)
        assertEquals("信息不全时点确认也不能入账", 0, count())
        assertTrue("没入账就不往记录存照片", photosOnDisk().isEmpty())
        assertTrue(galleryIds().isEmpty())

        val cat = expenseCategoryId("餐饮")
        val ok = runBlocking {
            c.editItem(item.id, DraftEdit(TxType.EXPENSE, 12000L, cat, "爬山门票", day.toEpochDay()))
        }
        assertTrue(ok)
        waitFor("补全后可以确认") { c.state.value.batches.getValue(batch.id).canConfirm }
        val fixed = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(12000L, fixed.amountCents)
        assertEquals("爬山门票", fixed.note)
        assertFalse(fixed.categoryGuessed)
        assertTrue("只是补全了草稿，还没点确认，不应该已经存了照片", photosOnDisk().isEmpty())
        assertEquals(0, count())

        confirmAndWait(c, batch.id)
        assertEquals(1, count())
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        assertNotNull(done.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }!!
        assertEquals(12000L, saved.amountCents)
        assertEquals("爬山门票", saved.note)
        assertEquals(cat, saved.categoryId)
        assertEquals(done.recordPhotoName, saved.photoName)
        assertArrayEquals(jpeg, photos.fileOf(saved.photoName)!!.readBytes())
        assertEquals(listOf(done.txId!!), galleryIds())
    }

    // ==================== 支付账单 ====================

    @Test
    fun `支付账单_只识别内容记账_照片不存进记录`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "249", note = "给老公买上衣"), kind = "bill") }
        }
        val c = newController(gw)
        sendImage(c, "帮我记一下这个账单", name)

        val batch = c.state.value.batches.values.single()
        assertEquals(AiImageKind.BILL, batch.imageKind)
        assertEquals(name, batch.imageName)
        assertTrue(batch.canConfirm)

        confirmAndWait(c, batch.id)

        assertEquals(1, count())
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        assertNull("账单类型不得记录照片名", done.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }!!
        assertEquals(24900L, saved.amountCents)
        assertEquals("给老公买上衣", saved.note)
        assertNull("数据库里这笔账不带照片", saved.photoName)
        assertTrue("记录照片目录里不该多出文件", photosOnDisk().isEmpty())
        assertTrue("带图查询查不到账单", galleryIds().isEmpty())
        assertTrue("聊天里的原图还在（聊天记录要能回看）", images.exists(name))
        assertTrue("账单照常记账，不该有失败气泡", c.state.value.messages.none { it.role == AiChatRole.ERROR })
        assertTrue("账单入账成功不该出现存图失败提示", c.state.value.messages.none { it.text == AiChatController.MSG_RECORD_PHOTO_FAILED })
    }

    @Test
    fun `账单里有多笔消费_每笔都记上但一张照片都不存`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ ->
                resp(
                    itemJson(amount = "249", note = "给老公买上衣"),
                    itemJson(amount = "437.4", note = "请朋友吃饭"),
                    kind = "bill"
                )
            }
        }
        val c = newController(gw)
        sendImage(c, "", name)
        val batch = c.state.value.batches.values.single()
        assertEquals(AiImageKind.BILL, batch.imageKind)
        assertEquals(2, batch.items.size)
        confirmAndWait(c, batch.id)

        assertEquals(2, count())
        val items = c.state.value.batches.getValue(batch.id).items
        assertEquals(2, items.size)
        assertTrue(items.all { it.status == DraftStatus.POSTED })
        assertTrue("账单的每一笔都不能挂照片", items.all { it.recordPhotoName == null })
        val rows = items.map { runBlocking { repo.getTransaction(it.txId!!) }!! }
        assertEquals(setOf(24900L, 43740L), rows.map { it.amountCents }.toSet())
        assertTrue(rows.all { it.photoName == null })
        assertTrue(photosOnDisk().isEmpty())
        assertTrue(galleryIds().isEmpty())
        assertTrue(images.exists(name))
    }

    @Test
    fun `自动记账开着_账单也只记账不存照片`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "249", note = "给老公买上衣"), kind = "bill") }
        }
        val c = newController(gw)
        c.setAuto(true)
        waitFor("自动记账开关生效") { c.state.value.autoRecord }
        sendImage(c, "", name)
        waitFor("自动入账") {
            count() == 1 && c.state.value.confirmingBatchId == null &&
                c.state.value.batches.values.singleOrNull()?.items?.singleOrNull()?.status == DraftStatus.POSTED
        }
        idle(c)
        val done = c.state.value.batches.values.single().items.single()
        assertNull(done.recordPhotoName)
        assertNull(runBlocking { repo.getTransaction(done.txId!!) }!!.photoName)
        assertTrue(photosOnDisk().isEmpty())
        assertTrue(galleryIds().isEmpty())
        assertTrue(images.exists(name))
    }

    // ==================== 其他 / 拿不准 / 没给类型 ====================

    @Test
    fun `其他类型_拿不准_模型乱写的类型_都只记账不存照`() {
        val kinds = listOf("other", null, "unknown-value")
        var expectedCount = 0
        for (kind in kinds) {
            val name = images.save(jpeg)!!
            val gw = FakeGateway().apply {
                responder = { _, _ ->
                    val body = itemJson(amount = "20", note = "矿泉水")
                    if (kind == null) resp(body, reply = "看图记账") else resp(body, kind = kind, reply = "看图记账")
                }
            }
            val c = plainController(gw)
            sendImage(c, "", name)
            val batch = c.state.value.batches.values.single()
            assertEquals("模型给的 $kind 要归一成", if (kind == "other") AiImageKind.OTHER else null, batch.imageKind)
            assertEquals(name, batch.imageName)
            confirmAndWait(c, batch.id)
            expectedCount++
            assertEquals(expectedCount, count())
            val done = c.state.value.batches.getValue(batch.id).items.single()
            assertEquals(DraftStatus.POSTED, done.status)
            assertNull("类型=$kind 不应存照片", done.recordPhotoName)
            val saved = runBlocking { repo.getTransaction(done.txId!!) }!!
            assertNull("类型=$kind 数据库这笔账不应带照片", saved.photoName)
            assertTrue("类型=$kind 照片目录应为空", photosOnDisk().isEmpty())
            assertTrue("类型=$kind 带图查询应为空", galleryIds().isEmpty())
            assertEquals("类型=$kind 聊天图还在", true, images.exists(name))
            assertTrue("类型=$kind 不该有失败气泡", c.state.value.messages.none { it.role == AiChatRole.ERROR })
        }
    }

    @Test
    fun `纯文字记账_模型就算多给了美食照类型_没有图片也不存照`() {
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "38", note = "牛肉面"), kind = "food", reply = "好嘞") }
        }
        val c = newController(gw)
        sendText(c, "牛肉面 38")
        val batch = c.state.value.batches.values.single()
        assertNull("纯文字没有图片，批次不能记图片名", batch.imageName)
        assertNull("纯文字没有图片，模型乱给的类型要忽略", batch.imageKind)
        assertEquals(1, batch.items.size)
        confirmAndWait(c, batch.id)
        assertEquals(1, count())
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        assertNull(done.recordPhotoName)
        assertNull(runBlocking { repo.getTransaction(done.txId!!) }!!.photoName)
        assertTrue(photosOnDisk().isEmpty())
        assertTrue(galleryIds().isEmpty())
        assertTrue(c.state.value.messages.none { it.role == AiChatRole.ERROR })
    }

    // ==================== 美食照但信息不全：待补全草稿 ====================

    @Test
    fun `美食照_AI只回了认出来是吃的但没给金额_自动记账也不入账_补全确认后才带照入账`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(kind = "food", reply = "看起来是一碗牛肉面，多少钱呀？") }
        }
        val c = newController(gw)
        c.setAuto(true)
        waitFor("自动记账开关生效") { c.state.value.autoRecord }
        sendImage(c, "昨晚吃的", name)

        val batch = c.state.value.batches.values.single()
        assertEquals("用户的话和 AI 的回复都在", 2, c.state.value.messages.size)
        assertEquals(AiImageKind.FOOD, batch.imageKind)
        assertEquals(name, batch.imageName)
        val item = batch.items.single()
        assertEquals(TxType.EXPENSE, item.type)
        assertNull("绝不能编造金额", item.amountCents)
        assertTrue(item.amountMissing)
        assertTrue(item.categoryGuessed)
        assertNotNull(item.categoryId)
        assertEquals("其他", item.categoryName)
        assertNull(item.dateIssue)
        assertEquals("日期用今天", day.toEpochDay(), item.dateEpochDay)
        assertEquals("美食照", item.note)
        assertFalse(item.isComplete)
        assertFalse("缺金额的草稿不能确认", batch.canConfirm)
        assertNull(item.recordPhotoName)

        Thread.sleep(200)
        idle(c)
        assertEquals("自动记账开着也不能把缺金额的草稿记进去", 0, count())
        assertTrue("没入账就不往记录存照片", photosOnDisk().isEmpty())
        c.confirm(batch.id)
        Thread.sleep(150)
        idle(c)
        assertEquals("硬点确认也不能入账", 0, count())

        val cat = expenseCategoryId("餐饮")
        val ok = runBlocking {
            c.editItem(item.id, DraftEdit(TxType.EXPENSE, 3800L, cat, "牛肉面", day.toEpochDay()))
        }
        assertTrue(ok)
        waitFor("补全后可以确认") { c.state.value.batches.getValue(batch.id).canConfirm }
        val fixed = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(3800L, fixed.amountCents)
        assertEquals(cat, fixed.categoryId)
        assertEquals("牛肉面", fixed.note)
        assertFalse(fixed.categoryGuessed)
        assertTrue("补全还不等于确认，照片不能提前存", photosOnDisk().isEmpty())
        assertEquals(0, count())

        confirmAndWait(c, batch.id)
        assertEquals(1, count())
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        assertNotNull("补全确认后照片要存进记录", done.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }!!
        assertEquals(3800L, saved.amountCents)
        assertEquals("牛肉面", saved.note)
        assertEquals(cat, saved.categoryId)
        assertEquals(done.recordPhotoName, saved.photoName)
        assertArrayEquals(jpeg, photos.fileOf(saved.photoName)!!.readBytes())
        assertEquals(listOf(done.txId!!), galleryIds())
        assertTrue(images.exists(name))
        assertTrue(c.state.value.messages.none { it.role == AiChatRole.ERROR })
    }

    @Test
    fun `同批有信息不全的草稿时不能整批确认_删掉那一笔后美食照随完整的一笔存进记录`() {
        val name = images.save(jpeg)!!
        val incomplete = "{\"type\":\"expense\",\"amount\":null,\"category\":\"餐饮\",\"note\":\"小菜\",\"date\":\"2026-12-19\"}"
        val gw = FakeGateway().apply {
            responder = { _, _ ->
                resp(itemJson(amount = "38", note = "牛肉面"), incomplete, kind = "food")
            }
        }
        val c = newController(gw)
        sendImage(c, "牛肉面和小菜", name)
        val batch = c.state.value.batches.values.single()
        assertEquals(AiImageKind.FOOD, batch.imageKind)
        assertEquals(2, batch.items.size)
        val okItem = batch.items.first { it.isComplete }
        val badItem = batch.items.first { !it.isComplete }
        assertEquals("小菜", badItem.note)
        assertNull(badItem.amountCents)
        assertTrue("有一笔没填齐", batch.pendingIncompleteCount == 1)
        assertFalse("信息不全时不能整批确认", batch.canConfirm)

        c.confirm(batch.id)
        Thread.sleep(150)
        idle(c)
        assertEquals("整批不能确认时一笔都不记", 0, count())
        assertTrue(photosOnDisk().isEmpty())

        c.deleteItem(badItem.id)
        waitFor("删掉不完整的一笔后可以确认") { c.state.value.batches.getValue(batch.id).canConfirm }
        assertEquals(1, c.state.value.batches.getValue(batch.id).items.size)
        assertEquals(okItem.id, c.state.value.batches.getValue(batch.id).items.single().id)
        assertTrue("删草稿不等于入账，照片不能提前存", photosOnDisk().isEmpty())

        confirmAndWait(c, batch.id)
        assertEquals(1, count())
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        assertEquals(3800L, done.amountCents)
        assertNotNull(done.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }!!
        assertEquals(done.recordPhotoName, saved.photoName)
        assertEquals("牛肉面", saved.note)
        assertArrayEquals(jpeg, photos.fileOf(saved.photoName)!!.readBytes())
        assertEquals(listOf(done.txId!!), galleryIds())
        assertTrue(photosOnDisk().size == 1)
    }

    // ==================== 没识别出账目 ====================

    @Test
    fun `账单_其他_类型不明_没识别出账目时不补草稿也不存图`() {
        val kinds = listOf("bill", "other", "unknown-value", null)
        for (kind in kinds) {
            val name = images.save(jpeg)!!
            val gw = FakeGateway().apply {
                responder = { _, _ ->
                    if (kind == null) resp(reply = "这张图我没看出要记的账")
                    else resp(kind = kind, reply = "这张图我没看出要记的账")
                }
            }
            val c = plainController(gw)
            sendImage(c, "", name)
            assertTrue("类型=$kind 没有消费内容时不该补出草稿", c.state.value.batches.isEmpty())
            assertEquals("类型=$kind 用户的气泡还在", AiChatRole.USER, c.state.value.messages.first().role)
            assertEquals("类型=$kind 用户气泡带着图片名", name, c.state.value.messages.first().imageName)
            assertEquals("类型=$kind AI 要如实回复", "这张图我没看出要记的账", c.state.value.messages.last().text)
            assertEquals("类型=$kind AI 回复是普通气泡不是报错", AiChatRole.AI, c.state.value.messages.last().role)
            assertNull(c.state.value.messages.last().batchId)
            assertEquals(0, count())
            assertTrue("类型=$kind 不能存照片", photosOnDisk().isEmpty())
            assertTrue("类型=$kind 聊天图还在", images.exists(name))
        }
    }

    @Test
    fun `纯文字没听出账目_模型乱给美食照类型_也不补草稿`() {
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(kind = "food", reply = "没听出金额，再说一次吧") }
        }
        val c = newController(gw)
        sendText(c, "今天天气不错")
        assertTrue(c.state.value.batches.isEmpty())
        assertEquals(2, c.state.value.messages.size)
        assertEquals("没听出金额，再说一次吧", c.state.value.messages.last().text)
        assertEquals(AiChatRole.AI, c.state.value.messages.last().role)
        assertEquals("纯文字不该出现存图失败的提示", 1, aiTexts(c).size)
        assertEquals(0, count())
        assertTrue(photosOnDisk().isEmpty())
    }

    // ==================== 多笔 / 失败 / 存图失败 ====================

    @Test
    fun `美食照识别出两笔_两笔都记上_照片只挂在本批第一笔成功的账上`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ ->
                resp(
                    itemJson(amount = "38", note = "牛肉面"),
                    itemJson(amount = "6", note = "可乐"),
                    kind = "food"
                )
            }
        }
        val c = newController(gw)
        sendImage(c, "午饭", name)
        val batch = c.state.value.batches.values.single()
        assertTrue(batch.canConfirm)
        confirmAndWait(c, batch.id)
        assertEquals(2, count())
        val items = c.state.value.batches.getValue(batch.id).items
        assertEquals(2, items.size)
        assertTrue(items.all { it.status == DraftStatus.POSTED })
        assertNotNull("第一笔带上照片", items[0].recordPhotoName)
        assertNull("第二笔不重复挂照片", items[1].recordPhotoName)
        val t0 = runBlocking { repo.getTransaction(items[0].txId!!) }!!
        val t1 = runBlocking { repo.getTransaction(items[1].txId!!) }!!
        assertEquals(items[0].recordPhotoName, t0.photoName)
        assertNull(t1.photoName)
        assertEquals(setOf(3800L, 600L), setOf(t0.amountCents, t1.amountCents))
        assertEquals("照片目录只多一张", setOf(items[0].recordPhotoName), photosOnDisk())
        assertEquals("带图查询只有挂了照片的那一笔", listOf(items[0].txId!!), galleryIds())
        assertTrue(images.exists(name))
        assertTrue(c.state.value.messages.none { it.role == AiChatRole.ERROR })
    }

    @Test
    fun `第一笔分类失联入账失败_照片转挂给同批第二笔成功的账_并如实提示失败一笔`() {
        val name = images.save(jpeg)!!
        val catId = expenseCategoryId("餐饮")
        val missingCat = 987654321L
        assertTrue("测试前提：这个分类不在库里", runBlocking { repo.categories(TxType.EXPENSE) }.none { it.id == missingCat })
        val seed = AiChatSnapshot(
            messages = listOf(
                AiChatMessage(id = 10L, role = AiChatRole.USER, text = "烤肉和酸梅汤", imageName = name),
                AiChatMessage(id = 11L, role = AiChatRole.AI, text = "好嘞，你看看对不对", batchId = 700L)
            ),
            batches = listOf(
                AiBatch(
                    id = 700L,
                    imageName = name,
                    imageKind = AiImageKind.FOOD,
                    items = listOf(
                        DraftItem(
                            id = 701L, batchId = 700L, type = TxType.EXPENSE, amountCents = 3800L,
                            categoryId = missingCat, categoryName = "失联分类", categoryEmoji = "🍽",
                            categoryGuessed = false, note = "烤肉", dateEpochDay = day.toEpochDay(), dateIssue = null
                        ),
                        DraftItem(
                            id = 702L, batchId = 700L, type = TxType.EXPENSE, amountCents = 600L,
                            categoryId = catId, categoryName = "餐饮", categoryEmoji = "🍜",
                            categoryGuessed = false, note = "酸梅汤", dateEpochDay = day.toEpochDay(), dateIssue = null
                        )
                    )
                )
            )
        )
        runBlocking { FileAiChatStore(file, images).save(seed) }

        val c = newController(FakeGateway().apply { responder = { _, _ -> error("恢复后不该再问 AI") } })
        waitFor("恢复聊天") { c.state.value.batches.isNotEmpty() }
        assertTrue(c.state.value.batches.getValue(700L).canConfirm)

        c.confirm(700L)
        waitFor("入账结束并给出失败提示") {
            val s = c.state.value
            s.confirmingBatchId == null && s.messages.any { it.text == "有 1 笔没记上，请再试一次" }
        }
        idle(c)

        val items = c.state.value.batches.getValue(700L).items
        val first = items.first { it.id == 701L }
        val second = items.first { it.id == 702L }
        assertEquals("分类不存在的第一笔不能入账", 1, count())
        assertEquals("失败的那笔保持待确认", DraftStatus.PENDING, first.status)
        assertNull("失败的那笔不能挂照片名", first.recordPhotoName)
        assertNull(first.txId)
        assertEquals("第二笔成功入账", DraftStatus.POSTED, second.status)
        assertNotNull("第一笔失败后，照片要转挂给同批第二笔成功的账", second.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(second.txId!!) }!!
        assertEquals("酸梅汤", saved.note)
        assertEquals(second.recordPhotoName, saved.photoName)
        assertArrayEquals(jpeg, photos.fileOf(saved.photoName)!!.readBytes())
        assertEquals("照片目录只留转挂成功的那一张", setOf(second.recordPhotoName), photosOnDisk())
        assertEquals(listOf(second.txId!!), galleryIds())

        val errors = c.state.value.messages.filter { it.role == AiChatRole.ERROR }
        assertEquals(1, errors.size)
        assertEquals("有 1 笔没记上，请再试一次", errors.single().text)
        assertTrue("照片存成功并挂上了，就不该再说存图失败", c.state.value.messages.none { it.text == AiChatController.MSG_RECORD_PHOTO_FAILED })
        assertTrue("聊天里那张图还在", images.exists(name))
    }

    @Test
    fun `两笔都入账失败_复制过来的照片要清掉_不留没用的文件_也不谎称存图成功`() {
        val name = images.save(jpeg)!!
        val missingCat = 987654322L
        val seed = AiChatSnapshot(
            messages = listOf(
                AiChatMessage(id = 20L, role = AiChatRole.USER, text = "牛肉面", imageName = name),
                AiChatMessage(id = 21L, role = AiChatRole.AI, text = "好嘞", batchId = 710L)
            ),
            batches = listOf(
                AiBatch(
                    id = 710L,
                    imageName = name,
                    imageKind = AiImageKind.SCENERY,
                    items = listOf(
                        DraftItem(
                            id = 711L, batchId = 710L, type = TxType.EXPENSE, amountCents = 3800L,
                            categoryId = missingCat, categoryName = "失联分类", categoryEmoji = "🍽",
                            categoryGuessed = false, note = "牛肉面", dateEpochDay = day.toEpochDay(), dateIssue = null
                        )
                    )
                )
            )
        )
        runBlocking { FileAiChatStore(file, images).save(seed) }
        val c = newController(FakeGateway().apply { responder = { _, _ -> error("恢复后不该再问 AI") } })
        waitFor("恢复聊天") { c.state.value.batches.isNotEmpty() }
        c.confirm(710L)
        waitFor("入账结束并给出失败提示") {
            val s = c.state.value
            s.confirmingBatchId == null && s.messages.any { it.text == "有 1 笔没记上，请再试一次" }
        }
        idle(c)
        assertEquals(0, count())
        val item = c.state.value.batches.getValue(710L).items.single()
        assertEquals(DraftStatus.PENDING, item.status)
        assertNull(item.recordPhotoName)
        assertTrue("两笔都没入账时，复制到照片目录的副本要清掉", photosOnDisk().isEmpty())
        assertTrue(galleryIds().isEmpty())
        assertTrue("聊天原图不能删", images.exists(name))
        assertTrue("一笔都没记上就不能说「账已经记上了」", c.state.value.messages.none { it.text == AiChatController.MSG_RECORD_PHOTO_FAILED })
    }

    @Test
    fun `账照记_但聊天里的图片读不到了_不要报错到记不了账_只用普通气泡说明照片没存进记录`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ ->
                // 模拟 AI 回复期间/之后聊天图片文件被系统清掉了
                images.delete(name)
                resp(itemJson(amount = "88", note = "牛肉面"), kind = "food")
            }
        }
        val c = newController(gw)
        sendImage(c, "昨晚的牛肉面", name)
        val batch = c.state.value.batches.values.single()
        assertEquals(AiImageKind.FOOD, batch.imageKind)
        assertTrue(batch.canConfirm)
        confirmAndWait(c, batch.id)

        assertEquals("照片存不成不能挡记账", 1, count())
        val done = c.state.value.batches.getValue(batch.id).items.single()
        assertEquals("账照记", DraftStatus.POSTED, done.status)
        assertNull("照片没存成不能谎称存了", done.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }!!
        assertEquals(8800L, saved.amountCents)
        assertNull(saved.photoName)
        assertTrue(photosOnDisk().isEmpty())
        assertTrue(galleryIds().isEmpty())
        assertEquals("不弹报错气泡（不引导去重试一篇已经记好的账）", 0, c.state.value.messages.count { it.role == AiChatRole.ERROR })
        val notice = c.state.value.messages.last()
        assertEquals(AiChatRole.AI, notice.role)
        assertEquals(AiChatController.MSG_RECORD_PHOTO_FAILED, notice.text)
        assertNull("提示只是普通通知，不挂草稿卡片", notice.batchId)
        assertEquals("原来的 AI 回复气泡还在", "好嘞，你看看对不对", aiTexts(c).first())
    }

    // ==================== 撤销 / 持久化 / 清空聊天 ====================

    @Test
    fun `撤销已入账的美食照_账目和记录里的照片一起删掉_聊天原图还在`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "88", note = "牛肉面"), kind = "food") }
        }
        val c = newController(gw)
        sendImage(c, "昨晚的牛肉面", name)
        val batchId = c.state.value.batches.keys.single()
        confirmAndWait(c, batchId)
        val done = c.state.value.batches.getValue(batchId).items.single()
        val txId = done.txId!!
        val photoName = done.recordPhotoName!!
        assertTrue(photos.exists(photoName))
        assertEquals(listOf(txId), galleryIds())

        c.undo(done.id)
        waitFor("撤销后数据库里的账目被删掉") { runBlocking { repo.getTransaction(txId) } == null }
        idle(c)
        val after = c.state.value.batches.getValue(batchId).items.single()
        assertEquals(DraftStatus.REVOKED, after.status)
        assertFalse("记录照片要随账目一起删掉（与手动记账删除一致）", photos.exists(photoName))
        assertTrue(photosOnDisk().isEmpty())
        assertTrue(galleryIds().isEmpty())
        assertTrue("聊天里那张图还留着给宝宝回看", images.exists(name))
        assertEquals(0, count())
        assertTrue(c.state.value.messages.none { it.role == AiChatRole.ERROR })
    }

    @Test
    fun `还没确认的图片类型和图片名会落盘_重启恢复后确认仍把美食照存进记录`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "88", note = "牛肉面"), kind = "food") }
        }
        val c1 = newController(gw)
        sendImage(c1, "昨晚的牛肉面", name)
        val b1 = c1.state.value.batches.values.single()
        waitFor("图片类型和图片名落盘") {
            val d = disk()
            d.batches.singleOrNull()?.imageKind == AiImageKind.FOOD &&
                d.batches.single().imageName == name &&
                d.batches.single().items.single().recordPhotoName == null
        }

        val c2 = newController(FakeGateway().apply { responder = { _, _ -> error("恢复不该再问 AI") } })
        waitFor("恢复聊天记录") { c2.state.value.batches.isNotEmpty() }
        val restored = c2.state.value.batches.values.single()
        assertEquals(b1.id, restored.id)
        assertEquals(AiImageKind.FOOD, restored.imageKind)
        assertEquals(name, restored.imageName)
        assertEquals(DraftStatus.PENDING, restored.items.single().status)
        assertNull(restored.items.single().recordPhotoName)
        assertTrue("重启后还没确认，照片目录仍为空", photosOnDisk().isEmpty())
        assertTrue(restored.canConfirm)

        confirmAndWait(c2, restored.id)
        assertEquals(1, count())
        val done = c2.state.value.batches.getValue(restored.id).items.single()
        assertEquals(DraftStatus.POSTED, done.status)
        assertNotNull("重启恢复后确认，仍要按记住的类型把照片存进记录", done.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(done.txId!!) }!!
        assertEquals(done.recordPhotoName, saved.photoName)
        assertEquals(8800L, saved.amountCents)
        assertArrayEquals(jpeg, photos.fileOf(saved.photoName)!!.readBytes())
        assertEquals(listOf(done.txId!!), galleryIds())
    }

    @Test
    fun `已入账的带照草稿_重启恢复后照片文件名和账目都还在_也不会再让确认一次`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "88", note = "牛肉面"), kind = "food") }
        }
        val c1 = newController(gw)
        sendImage(c1, "昨晚的牛肉面", name)
        val batchId = c1.state.value.batches.keys.single()
        confirmAndWait(c1, batchId)
        val done = c1.state.value.batches.getValue(batchId).items.single()
        waitFor("入账结果落盘") {
            disk().batches.singleOrNull()?.items?.singleOrNull()?.recordPhotoName == done.recordPhotoName &&
                disk().batches.single().imageKind == AiImageKind.FOOD
        }
        assertNotNull(done.recordPhotoName)
        assertTrue(photos.exists(done.recordPhotoName))

        val c2 = newController(FakeGateway().apply { responder = { _, _ -> error("恢复不该再问 AI") } })
        waitFor("恢复聊天记录") { c2.state.value.batches.isNotEmpty() }
        val restored = c2.state.value.batches.getValue(batchId)
        val item = restored.items.single()
        assertEquals(DraftStatus.POSTED, item.status)
        assertEquals(done.txId, item.txId)
        assertEquals(done.recordPhotoName, item.recordPhotoName)
        assertEquals(AiImageKind.FOOD, restored.imageKind)
        assertEquals(name, restored.imageName)
        assertFalse("已入账的批次不能再点确认", restored.canConfirm)
        assertTrue(photos.exists(item.recordPhotoName))
        assertTrue(images.exists(name))
        assertEquals(listOf(done.txId!!), galleryIds())
        assertEquals(1, count())
    }

    @Test
    fun `清空聊天记录_只清聊天和聊天图片_记录里的账目和照片不能被误删`() {
        val name = images.save(jpeg)!!
        val gw = FakeGateway().apply {
            responder = { _, _ -> resp(itemJson(amount = "88", note = "牛肉面"), kind = "food") }
        }
        val c = newController(gw)
        sendImage(c, "昨晚的牛肉面", name)
        val batchId = c.state.value.batches.keys.single()
        confirmAndWait(c, batchId)
        val done = c.state.value.batches.getValue(batchId).items.single()
        val txId = done.txId!!
        val photoName = done.recordPhotoName!!
        assertTrue(photos.exists(photoName))

        c.clear()
        waitFor("聊天记录和聊天图片都清掉了") { !file.exists() && images.allNames().isEmpty() }
        assertFalse(images.exists(name))
        assertTrue(c.state.value.messages.isEmpty())
        assertTrue(c.state.value.batches.isEmpty())

        assertTrue("记录里的照片绝对不能因为清空聊天被删", photos.exists(photoName))
        val saved = runBlocking { repo.getTransaction(txId) }!!
        assertEquals("账还在，照片名也没变", photoName, saved.photoName)
        assertEquals(listOf(txId), galleryIds())
        assertEquals(1, count())
        assertEquals(setOf(photoName), photosOnDisk())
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
