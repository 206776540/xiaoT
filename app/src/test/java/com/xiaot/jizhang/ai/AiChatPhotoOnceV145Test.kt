package com.xiaot.jizhang.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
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

/**
 * v1.4.5 回归 · 一张美食照 / 风景照只能对应「记录」里的一条账。
 *
 * 发现的漏洞（v1.4.3 引入）：同一批草稿如果分几次入账——自动记账先记了信息齐的那笔，
 * 用户稍后补全另一笔再点确认；或第一笔保存失败，用户修好后重试——
 * 旧代码每次进来都把「已挂照」当成 false，于是又复制一份照片、又挂到新入账的那笔上。
 *
 * 规则：只要本批还有一笔「已入账且数据库里确实挂着这张照片」的账，就不再复制；
 * 如果那笔账已被手动删除或已撤销（照片随之删掉），余下草稿补全入账时可以重新存一份。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiChatPhotoOnceV145Test {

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

    private class FakeGateway : AiGateway {
        @Volatile
        var responder: suspend (String, List<AiImage>) -> String = { _, _ -> "" }

        override suspend fun complete(config: AiConfig, systemPrompt: String, userText: String, images: List<AiImage>): String =
            responder(userText, images)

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

    private fun photosOnDisk(): Set<String> =
        photos.dir.listFiles()?.filter { it.isFile }?.map { it.name }?.toSet() ?: emptySet()

    private fun galleryIds(): List<Long> = runBlocking { repo.observeWithPhoto(1L).first() }.map { it.id }

    private fun expenseCategoryId(name: String = "餐饮"): Long =
        runBlocking { repo.categories(TxType.EXPENSE).first { it.name == name }.id }

    private fun resp(vararg items: String, kind: String = "food"): String =
        "{\"reply\":\"好嘞，你看看对不对\",\"image_kind\":\"$kind\",\"items\":[" + items.joinToString(",") + "]}"

    private fun itemJson(amount: String, note: String, category: String = "餐饮", date: String = "2026-12-19"): String =
        "{\"type\":\"expense\",\"amount\":\"$amount\",\"category\":\"$category\",\"note\":\"$note\",\"date\":\"$date\"}"

    private fun sendImage(c: AiChatController, text: String, imageName: String) {
        val before = c.state.value.messages.size
        c.send(text, imageName)
        waitFor("AI 回复") {
            val s = c.state.value
            !s.thinking && s.messages.size >= before + 2 && s.messages.last().role != AiChatRole.USER
        }
    }

    /** 等自动记账把信息齐的那笔记完，另一笔仍待补全 */
    private fun waitAutoPostedOne(c: AiChatController): AiBatch {
        waitFor("自动入账第一笔结束") {
            val s = c.state.value
            !s.thinking && s.confirmingBatchId == null && s.batches.values.singleOrNull()?.items?.any { it.status == DraftStatus.POSTED } == true
        }
        return c.state.value.batches.values.single()
    }

    private fun confirmAndWait(c: AiChatController, batchId: Long) {
        c.confirm(batchId)
        waitFor("入账结束") {
            val s = c.state.value
            s.confirmingBatchId == null && !s.thinking && s.batches[batchId]?.pendingItems?.isEmpty() == true
        }
        idle(c)
    }

    private fun fixAmount(c: AiChatController, item: DraftItem, cents: Long, note: String): Boolean =
        runBlocking { c.editItem(item.id, DraftEdit(TxType.EXPENSE, cents, expenseCategoryId(), note, day.toEpochDay())) }

    private fun twoItemsOneMissingAmount(): FakeGateway = FakeGateway().apply {
        responder = { _, _ -> resp(itemJson("38", "牛肉面"), itemJson("", "酸梅汤")) }
    }

    @Test
    fun `自动记账先记完整那笔并挂照_补全另一笔再确认_照片不能再复制第二次`() {
        val name = images.save(jpeg)!!
        val c = newController(twoItemsOneMissingAmount())
        c.setAuto(true)
        sendImage(c, "牛肉面和酸梅汤", name)
        val batch = waitAutoPostedOne(c)
        idle(c)
        val first = batch.items.first { it.status == DraftStatus.POSTED }
        val second = batch.items.first { it.status == DraftStatus.PENDING }
        assertNotNull("第一笔已挂照", first.recordPhotoName)
        assertNull("待补全那笔不能提前挂照", second.recordPhotoName)
        assertNull("缺金额的草稿不能自动入账", second.amountCents)
        assertEquals(setOf(first.recordPhotoName), photosOnDisk())
        assertEquals(listOf(first.txId!!), galleryIds())

        assertTrue("补全金额应成功", fixAmount(c, second, 600L, "酸梅汤"))
        confirmAndWait(c, batch.id)

        val done = c.state.value.batches.getValue(batch.id).items
        val doneFirst = done.first { it.id == first.id }
        val doneSecond = done.first { it.id == second.id }
        assertEquals(2, count())
        assertEquals(DraftStatus.POSTED, doneSecond.status)
        assertEquals("第一笔仍然是带照的那笔", first.recordPhotoName, doneFirst.recordPhotoName)
        assertNull("补全入账的第二笔不能再挂同一张聊天图片", doneSecond.recordPhotoName)
        val savedSecond = runBlocking { repo.getTransaction(doneSecond.txId!!) }!!
        assertEquals(600L, savedSecond.amountCents)
        assertNull("数据库里第二笔也不能有照片", savedSecond.photoName)
        assertEquals("照片目录始终只有一份", setOf(first.recordPhotoName), photosOnDisk())
        assertEquals("带图查询只有第一笔", listOf(doneFirst.txId!!), galleryIds())
        assertTrue("聊天原图不能被误删", images.exists(name))
        assertTrue("不能有报错气泡", c.state.value.messages.none { it.role == AiChatRole.ERROR })
        assertTrue("不能误报照片没存进记录", c.state.value.messages.none { it.text == AiChatController.MSG_RECORD_PHOTO_FAILED })
    }

    @Test
    fun `第一笔保存失败后第二笔已带照入账_修好第一笔重试时不能再复制一张照片`() {
        val name = images.save(jpeg)!!
        val catId = expenseCategoryId("餐饮")
        val missingCat = 987650001L
        assertTrue("测试前提：这个分类不在库里", runBlocking { repo.categories(TxType.EXPENSE) }.none { it.id == missingCat })
        val seed = AiChatSnapshot(
            messages = listOf(
                AiChatMessage(id = 10L, role = AiChatRole.USER, text = "牛肉面和酸梅汤", imageName = name),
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
                            categoryGuessed = false, note = "牛肉面", dateEpochDay = day.toEpochDay(), dateIssue = null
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

        c.confirm(700L)
        waitFor("第一轮入账结束并给出失败提示") {
            val s = c.state.value
            s.confirmingBatchId == null && s.messages.any { it.text == "有 1 笔没记上，请再试一次" }
        }
        idle(c)
        val round1 = c.state.value.batches.getValue(700L).items
        val failedFirst = round1.first { it.id == 701L }
        val postedSecond = round1.first { it.id == 702L }
        assertEquals(DraftStatus.PENDING, failedFirst.status)
        assertEquals(DraftStatus.POSTED, postedSecond.status)
        assertNotNull("第二笔先带照入账", postedSecond.recordPhotoName)
        assertNull(failedFirst.recordPhotoName)
        assertEquals(setOf(postedSecond.recordPhotoName), photosOnDisk())

        // 用户把第一笔改成库里存在的「餐饮」分类，再点确认
        assertTrue(runBlocking { c.editItem(701L, DraftEdit(TxType.EXPENSE, 3800L, catId, "牛肉面", day.toEpochDay())) })
        confirmAndWait(c, 700L)

        val round2 = c.state.value.batches.getValue(700L).items
        val retried = round2.first { it.id == 701L }
        assertEquals(DraftStatus.POSTED, retried.status)
        assertNull("重试成功的第一笔不能再挂同一张聊天图片", retried.recordPhotoName)
        assertNull(runBlocking { repo.getTransaction(retried.txId!!) }!!.photoName)
        assertEquals(postedSecond.recordPhotoName, round2.first { it.id == 702L }.recordPhotoName)
        assertEquals("照片目录仍只有一份", setOf(postedSecond.recordPhotoName), photosOnDisk())
        assertEquals("带图查询仍只有先成功的那笔", listOf(postedSecond.txId!!), galleryIds())
        assertEquals(2, count())
        assertArrayEquals(jpeg, photos.fileOf(postedSecond.recordPhotoName!!)!!.readBytes())
    }

    @Test
    fun `已挂照的账在手动记账删掉后_同批余下那笔补全确认时只重新存一张照片`() {
        val name = images.save(jpeg)!!
        val c = newController(twoItemsOneMissingAmount())
        c.setAuto(true)
        sendImage(c, "牛肉面和酸梅汤", name)
        val batch = waitAutoPostedOne(c)
        idle(c)
        val first = batch.items.first { it.status == DraftStatus.POSTED }
        val second = batch.items.first { it.status == DraftStatus.PENDING }
        val firstPhoto = first.recordPhotoName!!
        assertEquals(setOf(firstPhoto), photosOnDisk())

        // 用户去「手动记账」把先入账的那笔删了：账和它的照片一起没了
        runBlocking { repo.deleteTransaction(first.txId!!) }
        assertEquals(0, count())
        assertTrue("删账后记录照片目录应为空", photosOnDisk().isEmpty())
        assertTrue(galleryIds().isEmpty())

        assertTrue(fixAmount(c, second, 600L, "酸梅汤"))
        confirmAndWait(c, batch.id)

        val done = c.state.value.batches.getValue(batch.id).items
        val doneSecond = done.first { it.id == second.id }
        assertEquals(DraftStatus.POSTED, doneSecond.status)
        assertNotNull("第一笔已被删，余下那笔入账时应该重新把照片存进记录", doneSecond.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(doneSecond.txId!!) }!!
        assertEquals(doneSecond.recordPhotoName, saved.photoName)
        assertArrayEquals(jpeg, photos.fileOf(saved.photoName!!)!!.readBytes())
        assertEquals("只能存一张新照片，不能残留被删账的旧照或重复副本", setOf(doneSecond.recordPhotoName), photosOnDisk())
        assertEquals(1, count())
        assertEquals(listOf(doneSecond.txId!!), galleryIds())
        assertTrue(images.exists(name))
    }

    @Test
    fun `已入账的带照草稿撤销后_同批余下那笔补全确认时重新挂一份照片`() {
        val name = images.save(jpeg)!!
        val c = newController(twoItemsOneMissingAmount())
        c.setAuto(true)
        sendImage(c, "牛肉面和酸梅汤", name)
        val batch = waitAutoPostedOne(c)
        idle(c)
        val first = batch.items.first { it.status == DraftStatus.POSTED }
        val second = batch.items.first { it.status == DraftStatus.PENDING }
        val firstPhoto = first.recordPhotoName!!
        assertEquals(setOf(firstPhoto), photosOnDisk())

        c.undo(first.id)
        waitFor("撤销删除账目和照片") {
            val s = c.state.value
            s.batches.getValue(batch.id).items.first { it.id == first.id }.status == DraftStatus.REVOKED &&
                runBlocking { repo.getTransaction(first.txId!!) } == null && photosOnDisk().isEmpty()
        }
        idle(c)
        assertEquals(0, count())
        assertTrue(galleryIds().isEmpty())

        assertTrue(fixAmount(c, second, 600L, "酸梅汤"))
        confirmAndWait(c, batch.id)

        val done = c.state.value.batches.getValue(batch.id).items
        val doneSecond = done.first { it.id == second.id }
        assertEquals(DraftStatus.POSTED, doneSecond.status)
        assertNotNull("撤销后照片已删，余下那笔入账时要重新挂一份", doneSecond.recordPhotoName)
        val saved = runBlocking { repo.getTransaction(doneSecond.txId!!) }!!
        assertEquals(doneSecond.recordPhotoName, saved.photoName)
        assertArrayEquals(jpeg, photos.fileOf(saved.photoName!!)!!.readBytes())
        assertEquals(setOf(doneSecond.recordPhotoName), photosOnDisk())
        assertEquals(1, count())
        assertEquals(listOf(doneSecond.txId!!), galleryIds())
        assertTrue(images.exists(name))
    }

    @Test
    fun `重启恢复后补全另一笔再确认_照片也不能重复复制`() {
        val name = images.save(jpeg)!!
        val c1 = newController(twoItemsOneMissingAmount())
        c1.setAuto(true)
        sendImage(c1, "牛肉面和酸梅汤", name)
        val batch = waitAutoPostedOne(c1)
        idle(c1)
        val first = batch.items.first { it.status == DraftStatus.POSTED }
        val second = batch.items.first { it.status == DraftStatus.PENDING }
        assertNotNull(first.recordPhotoName)
        val firstTxId = first.txId!!
        waitFor("已入账带照状态落盘") {
            runBlocking { FileAiChatStore(file, images).load() }
                .batches.singleOrNull()?.items?.firstOrNull { it.id == first.id }?.recordPhotoName == first.recordPhotoName
        }

        // 模拟杀进程重开：换一个新控制器，从 chat.json 恢复
        val c2 = newController(FakeGateway().apply { responder = { _, _ -> error("恢复后不该再问 AI") } })
        waitFor("恢复聊天") { c2.state.value.batches.isNotEmpty() }
        val restored = c2.state.value.batches.getValue(batch.id)
        assertEquals(DraftStatus.POSTED, restored.items.first { it.id == first.id }.status)
        assertEquals(first.recordPhotoName, restored.items.first { it.id == first.id }.recordPhotoName)
        assertEquals(DraftStatus.PENDING, restored.items.first { it.id == second.id }.status)
        assertEquals(DraftStatus.PENDING, c2.state.value.batches.getValue(batch.id).items.first { it.id == second.id }.status)

        assertTrue(fixAmount(c2, second, 600L, "酸梅汤"))
        confirmAndWait(c2, batch.id)

        val done = c2.state.value.batches.getValue(batch.id).items
        val doneSecond = done.first { it.id == second.id }
        assertEquals(DraftStatus.POSTED, doneSecond.status)
        assertNull("重启后补记的第二笔也不能重复挂照", doneSecond.recordPhotoName)
        assertNull(runBlocking { repo.getTransaction(doneSecond.txId!!) }!!.photoName)
        assertEquals(setOf(first.recordPhotoName), photosOnDisk())
        assertEquals(listOf(firstTxId), galleryIds())
        assertEquals(2, count())
        assertTrue(images.exists(name))
    }

    private companion object {
        val TEST_CONFIG = AiConfig(providerId = "custom", baseUrl = "https://example.com/v1", model = "test-model", apiKey = "sk-test-123")
    }
}
