package com.xiaot.jizhang.ai

import com.xiaot.jizhang.data.TxType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.4.2 · 聊天记录持久化：把「气泡 + 草稿卡片 + 重试原话」写成 json、再原样读回来。
 *
 * 用 Robolectric 是因为 org.json 在纯 JVM 单测里只是空壳。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiChatStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun richSnapshot(): AiChatSnapshot = AiChatSnapshot(
        messages = listOf(
            AiChatMessage(id = 10L, role = AiChatRole.USER, text = "昨天打车 32，午饭 28", imageName = "img_10_1.jpg"),
            AiChatMessage(id = 11L, role = AiChatRole.AI, text = "好嘞，你看对不对", batchId = 500L),
            AiChatMessage(id = 12L, role = AiChatRole.ERROR, text = "网络连不上，检查一下网络", retryText = "昨天打车 32"),
            AiChatMessage(id = 13L, role = AiChatRole.ERROR, text = "还没填 API Key", needsSettings = true)
        ),
        batches = listOf(
            AiBatch(
                id = 500L,
                items = listOf(
                    DraftItem(
                        id = 21L, batchId = 500L, type = TxType.EXPENSE, amountCents = 3200L,
                        categoryId = 3L, categoryName = "交通", categoryEmoji = "🚕", categoryGuessed = false,
                        note = "打车", dateEpochDay = 20000L, dateIssue = null,
                        status = DraftStatus.PENDING, txId = null
                    ),
                    DraftItem(
                        id = 22L, batchId = 500L, type = TxType.INCOME, amountCents = 500000L,
                        categoryId = 7L, categoryName = "工资", categoryEmoji = "💰", categoryGuessed = true,
                        note = "发工资", dateEpochDay = 19999L, dateIssue = null,
                        status = DraftStatus.POSTED, txId = 77L
                    ),
                    DraftItem(
                        id = 23L, batchId = 500L, type = null, amountCents = null,
                        categoryId = null, categoryName = "", categoryEmoji = "❓", categoryGuessed = false,
                        note = "", dateEpochDay = null, dateIssue = DateIssue.FUTURE,
                        status = DraftStatus.PENDING, txId = null
                    ),
                    DraftItem(
                        id = 24L, batchId = 500L, type = TxType.EXPENSE, amountCents = 1500L,
                        categoryId = 9L, categoryName = "餐饮", categoryEmoji = "🍜", categoryGuessed = false,
                        note = "早饭", dateEpochDay = 20000L, dateIssue = null,
                        status = DraftStatus.REVOKED, txId = 78L
                    )
                )
            )
        ),
        retryText = "昨天打车 32",
        retryImageName = "img_10_1.jpg"
    )

    // ==================== 编码 / 解码 ====================

    @Test
    fun `快照编码再解码_每个字段都不丢`() {
        val original = richSnapshot()
        val decoded = FileAiChatStore.decode(FileAiChatStore.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun `空快照编码再解码还是空的`() {
        val decoded = FileAiChatStore.decode(FileAiChatStore.encode(AiChatSnapshot()))
        assertEquals(AiChatSnapshot(), decoded)
    }

    @Test
    fun `编码出来的json带版本号`() {
        val obj = org.json.JSONObject(FileAiChatStore.encode(AiChatSnapshot()))
        assertEquals(FileAiChatStore.VERSION, obj.getInt("version"))
        assertTrue(obj.has("messages"))
        assertTrue(obj.has("batches"))
    }

    @Test
    fun `不是json的内容当作没有记录`() {
        assertEquals(AiChatSnapshot(), FileAiChatStore.decode("这不是 json"))
        assertEquals(AiChatSnapshot(), FileAiChatStore.decode(""))
        assertEquals(AiChatSnapshot(), FileAiChatStore.decode("   "))
        assertEquals(AiChatSnapshot(), FileAiChatStore.decode("[]"))
        assertEquals(AiChatSnapshot(), FileAiChatStore.decode("{}"))
    }

    @Test
    fun `个别坏条目会被跳过_好的照常恢复`() {
        val text = """
            {
              "version": 1,
              "messages": [
                {"id": 1, "role": "USER", "text": "好的那条"},
                {"id": "不是数字", "role": "USER", "text": "坏 id"},
                {"id": 2, "role": "不知道的角色", "text": "坏角色"},
                {"role": "USER", "text": "缺 id"},
                {"id": 3, "role": "AI", "text": "第二条好的", "batchId": 50},
                "这一条根本不是对象"
              ],
              "batches": [
                {"id": 50, "items": [
                  {"id": 5, "status": "PENDING", "type": "EXPENSE", "amountCents": 1200, "categoryId": 2, "categoryName": "餐饮", "categoryEmoji": "🍜", "note": "面", "dateEpochDay": 20000},
                  {"id": 6, "status": "不认识的状态"},
                  {"id": 7, "status": "PENDING", "type": "不是类型"},
                  "坏条目"
                ]},
                {"id": 51, "items": []},
                {"items": []}
              ]
            }
        """.trimIndent()
        val snap = FileAiChatStore.decode(text)
        assertEquals(listOf(1L, 3L), snap.messages.map { it.id })
        assertEquals(listOf("好的那条", "第二条好的"), snap.messages.map { it.text })
        assertEquals(50L, snap.messages[1].batchId)
        assertEquals(listOf(50L, 51L), snap.batches.map { it.id })
        val items = snap.batches.first().items
        // id=7 那条类型写坏了但其余字段正常：保留下来，只是类型变成 null（界面会标红让用户补）
        assertEquals(listOf(5L, 7L), items.map { it.id })
        assertEquals(TxType.EXPENSE, items[0].type)
        assertEquals(1200L, items[0].amountCents)
        assertNull(items[1].type)
        assertNull(items[1].amountCents)
        assertEquals(DraftStatus.PENDING, items[1].status)
    }

    @Test
    fun `json里的null写成null_读回来还是null而不是字符串null`() {
        val item = DraftItem(
            id = 1L, batchId = 2L, type = null, amountCents = null, categoryId = null,
            categoryName = "其他", categoryEmoji = "❓", categoryGuessed = true, note = "",
            dateEpochDay = null, dateIssue = null, status = DraftStatus.PENDING, txId = null
        )
        val snap = AiChatSnapshot(batches = listOf(AiBatch(2L, listOf(item))))
        val json = FileAiChatStore.encode(snap)
        val decoded = FileAiChatStore.decode(json)
        val got = decoded.batches.single().items.single()
        assertNull(got.type)
        assertNull(got.amountCents)
        assertNull(got.categoryId)
        assertNull(got.dateEpochDay)
        assertNull(got.dateIssue)
        assertNull(got.txId)
        assertEquals("", got.note)
    }

    @Test
    fun `分类表情是空白时读回来给一个兜底表情`() {
        val item = DraftItem(
            id = 1L, batchId = 2L, type = null, amountCents = 100L, categoryId = 1L,
            categoryName = "其他", categoryEmoji = "  ", categoryGuessed = false, note = "",
            dateEpochDay = 20000L, dateIssue = null, status = DraftStatus.PENDING, txId = null
        )
        val decoded = FileAiChatStore.decode(
            FileAiChatStore.encode(AiChatSnapshot(batches = listOf(AiBatch(2L, listOf(item)))))
        )
        assertEquals("❓", decoded.batches.single().items.single().categoryEmoji)
    }

    @Test
    fun `聊天记录里不会出现APIKey`() {
        val text = FileAiChatStore.encode(richSnapshot())
        assertFalse(text.contains("sk-"))
        assertFalse(text.contains("apiKey"))
        assertFalse(text.contains("api_key"))
        assertFalse(text.contains("authorization", ignoreCase = true))
    }

    // ==================== 文件存取 ====================

    @Test
    fun `保存再读取_文件方式往返一致`() = runBlocking {
        val file = File(tmp.root, "ai_chat/chat.json")
        val store = FileAiChatStore(file)
        val original = richSnapshot()
        store.save(original)
        assertTrue(file.isFile)
        assertEquals(original, store.load())
        // 中文直接按 UTF-8 存，方便以后排查
        assertTrue(file.readText(Charsets.UTF_8).contains("昨天打车 32"))
    }

    @Test
    fun `再次保存是整体覆盖_旧消息不会残留`() = runBlocking {
        val file = File(tmp.root, "chat.json")
        val store = FileAiChatStore(file)
        store.save(richSnapshot())
        val small = AiChatSnapshot(messages = listOf(AiChatMessage(99L, AiChatRole.USER, "只有这一条")))
        store.save(small)
        assertEquals(small, store.load())
        assertFalse(file.readText().contains("昨天打车"))
    }

    @Test
    fun `文件不存在或内容坏了都是空快照_不抛错`() = runBlocking {
        val missing = FileAiChatStore(File(tmp.root, "没有这个文件.json"))
        assertEquals(AiChatSnapshot(), missing.load())

        val bad = File(tmp.root, "bad.json")
        bad.writeText("{ 半个 json")
        assertEquals(AiChatSnapshot(), FileAiChatStore(bad).load())

        bad.writeText("   ")
        assertEquals(AiChatSnapshot(), FileAiChatStore(bad).load())
    }

    @Test
    fun `清空会删掉聊天记录文件和聊天图片`() = runBlocking {
        val dir = tmp.newFolder("ai_chat")
        val file = File(dir, "chat.json")
        val images = ChatImageStore(File(dir, "images"))
        val store = FileAiChatStore(file, images)
        store.save(richSnapshot())
        val img = images.save(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x01))
        assertNotNull(img)

        store.clear()

        assertFalse(file.exists())
        assertTrue(images.allNames().isEmpty())
        assertEquals(AiChatSnapshot(), store.load())
    }

    @Test
    fun `清空后再保存仍然正常`() = runBlocking {
        val file = File(tmp.root, "chat.json")
        val store = FileAiChatStore(file)
        store.save(richSnapshot())
        store.clear()
        val fresh = AiChatSnapshot(messages = listOf(AiChatMessage(1L, AiChatRole.USER, "清空后的新消息")))
        store.save(fresh)
        assertEquals(fresh, store.load())
    }

    @Test
    fun `不接存储的默认实现什么都不做也不报错`() = runBlocking {
        assertEquals(AiChatSnapshot(), NoAiChatStore.load())
        NoAiChatStore.save(richSnapshot())
        NoAiChatStore.clear()
        assertEquals(AiChatSnapshot(), NoAiChatStore.load())
    }
}
