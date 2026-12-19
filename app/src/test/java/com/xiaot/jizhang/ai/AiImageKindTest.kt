package com.xiaot.jizhang.ai

import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * v1.4.3 · 图片类型（AI 认出的内容类型）的纯逻辑：
 * - 模型写的英文 / 中文别名都能归到四类；认不出来就是 null（不硬猜）
 * - 只有「美食照」「人文风景照」才在入账时把照片存进「记录」
 * - 解析器从 AI 回复里读出 image_kind；没有 / 写错都不影响拆账
 * - 美食照/风景照没拆出账时的兜底草稿：金额仍然是 null，绝不编造
 *
 * 用 Robolectric 是因为解析器用到了 Android 自带的 org.json。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiImageKindTest {

    private val day = LocalDate.of(2026, 12, 19)

    // ==================== 四种类型与归一 ====================

    @Test
    fun `四种图片类型各有中文名字`() {
        assertEquals(4, AiImageKind.entries.size)
        assertEquals("美食照", AiImageKind.FOOD.label)
        assertEquals("人文风景照", AiImageKind.SCENERY.label)
        assertEquals("支付账单", AiImageKind.BILL.label)
        assertEquals("其他图片", AiImageKind.OTHER.label)
    }

    @Test
    fun `只有美食照和人文风景照才保存到记录`() {
        assertTrue(AiImageKind.FOOD.savedToRecords)
        assertTrue(AiImageKind.SCENERY.savedToRecords)
        assertFalse(AiImageKind.BILL.savedToRecords)
        assertFalse(AiImageKind.OTHER.savedToRecords)
    }

    @Test
    fun `美食照的各种写法都归到FOOD`() {
        for (raw in listOf("food", "FOOD", " food ", "food_photo", "foodPhoto", "美食", "美食照", "食物照", "吃的")) {
            assertEquals("「$raw」应该是美食照", AiImageKind.FOOD, AiImageKind.fromWire(raw))
        }
    }

    @Test
    fun `人文风景照的各种写法都归到SCENERY`() {
        for (raw in listOf("scenery", "SCENERY", "landscape", "scenery_photo", "人文风景", "人文风景照", "风景照", "自然风景", "风景")) {
            assertEquals("「$raw」应该是人文风景照", AiImageKind.SCENERY, AiImageKind.fromWire(raw))
        }
    }

    @Test
    fun `支付账单的各种写法都归到BILL`() {
        for (raw in listOf(
            "bill", "BILL", "receipt", "payment_bill", "paymentBill", "payment",
            "支付账单", "账单", "账单截图", "付款截图", "付款记录", "小票", "发票", "收据", "订单截图"
        )) {
            assertEquals("「$raw」应该是支付账单", AiImageKind.BILL, AiImageKind.fromWire(raw))
        }
    }

    @Test
    fun `其他和拿不准的写法都归到OTHER`() {
        for (raw in listOf("other", "OTHER", "unknown", "others", "其它", "其他", "其他图片", "无法判定", "不确定", "拿不准")) {
            assertEquals("「$raw」应该是其他图片", AiImageKind.OTHER, AiImageKind.fromWire(raw))
        }
    }

    @Test
    fun `没给值或者认不出来的类型返回null_不硬猜`() {
        for (raw in listOf(null, "", "   ", "icecream", "美食照2", "随便", "null", "123")) {
            assertNull("「$raw」不应该被硬猜成某一类", AiImageKind.fromWire(raw))
        }
    }

    @Test
    fun `英文写法不区分大小写也不怕下划线和空格`() {
        assertEquals(AiImageKind.FOOD, AiImageKind.fromWire(" Food_Photo "))
        assertEquals(AiImageKind.SCENERY, AiImageKind.fromWire("Scenery-Photo"))
        assertEquals(AiImageKind.BILL, AiImageKind.fromWire(" Payment  Bill "))
        assertEquals(AiImageKind.OTHER, AiImageKind.fromWire("  Other  "))
    }

    // ==================== 解析器 ====================

    private fun parse(json: String): AiResult = AiResponseParser.parseContent(json)

    @Test
    fun `解析器读出美食照_并照常读出金额`() {
        val r = parse("""{"reply":"这碗面看着真香","image_kind":"food","items":[{"type":"expense","amount":"38","category":"餐饮","note":"牛肉面","date":"2026-12-19"}]}""")
        assertEquals(AiImageKind.FOOD, r.imageKind)
        assertEquals("这碗面看着真香", r.reply)
        assertEquals(1, r.items.size)
        assertEquals("38", r.items.single().amount)
        assertEquals("牛肉面", r.items.single().note)
        assertTrue(r.imageKind!!.savedToRecords)
    }

    @Test
    fun `解析器读出人文风景照_中文别名也认`() {
        val r = parse("""{"reply":"看起来是周末爬山","image_kind":"人文风景照","items":[]}""")
        assertEquals(AiImageKind.SCENERY, r.imageKind)
        assertTrue(r.items.isEmpty())
        assertEquals("看起来是周末爬山", r.reply)
        assertTrue(r.imageKind!!.savedToRecords)
    }

    @Test
    fun `解析器读出支付账单_不保存到记录`() {
        val r = parse("""{"reply":"账单是餐饮 437.4 元","image_kind":"bill","items":[{"type":"expense","amount":437.4,"category":"餐饮","note":"请客","date":"2026-12-13"}]}""")
        assertEquals(AiImageKind.BILL, r.imageKind)
        assertFalse(r.imageKind!!.savedToRecords)
        assertEquals(1, r.items.size)
    }

    @Test
    fun `解析器读出其他图片`() {
        assertEquals(AiImageKind.OTHER, parse("""{"reply":"看不出来","image_kind":"other","items":[]}""").imageKind)
    }

    @Test
    fun `没有image_kind字段就是null_老格式照样能解析`() {
        val r = parse("""{"reply":"好嘞","items":[{"type":"expense","amount":"32","category":"交通","note":"打车","date":"2026-12-19"}]}""")
        assertNull(r.imageKind)
        assertEquals("好嘞", r.reply)
        assertEquals(1, r.items.size)
    }

    @Test
    fun `image_kind为null或者认不出来的值_不影响其余内容`() {
        val a = parse("""{"reply":"好","image_kind":null,"items":[]}""")
        assertNull(a.imageKind)
        assertEquals("好", a.reply)

        val b = parse("""{"reply":"好","image_kind":"蛋糕","items":[{"type":"expense","amount":"20","category":"餐饮","note":"蛋糕","date":"2026-12-19"}]}""")
        assertNull(b.imageKind)
        assertEquals(1, b.items.size)

        val c = parse("""{"reply":"好","image_kind":{"type":"food"},"items":[]}""")
        assertNull("对象不是合法类型", c.imageKind)
        assertEquals("好", c.reply)
    }

    @Test
    fun `image_kind是数字或者布尔值也不当成类型`() {
        assertNull(parse("""{"reply":"好","image_kind":1,"items":[]}""").imageKind)
        assertNull(parse("""{"reply":"好","image_kind":true,"items":[]}""").imageKind)
    }

    @Test
    fun `包在markdown代码块里的回复也能读出图片类型`() {
        val r = parse("```json\n{\"reply\":\"收到\",\"image_kind\":\"SCENERY\",\"items\":[]}\n```")
        assertEquals(AiImageKind.SCENERY, r.imageKind)
    }

    // ==================== 兜底草稿 ====================

    @Test
    fun `美食照没拆出账时补的草稿_只差金额_不编造金额`() {
        val raw = DraftFactory.recordDraftFallback(AiImageKind.FOOD, day)
        assertEquals("expense", raw.type)
        assertNull("金额必须由用户自己填", raw.amount)
        assertNull("分类交给「其他」兜底", raw.category)
        assertEquals("美食照", raw.note)
        assertEquals("2026-12-19", raw.date)
    }

    private fun cat(id: Long, name: String, emoji: String) = CategoryEntity(
        id = id, name = name, emoji = emoji, type = TxType.EXPENSE.name, sortOrder = id.toInt(),
        isBuiltIn = true, createdAt = 0L, updatedAt = 0L
    )

    @Test
    fun `兜底草稿经过DraftFactory之后_类型和日期没问题_金额缺失标红_分类兜底为标黄的其它`() {
        // 和正式安装的 App 一样，账本里是有「其他」这个兜底分类的
        val pool = listOf(cat(1, "餐饮", "🍚"), cat(3, "其他", "📦"))
        val d = DraftFactory.from(
            DraftFactory.recordDraftFallback(AiImageKind.SCENERY, day),
            batchId = 1L, id = 2L,
            expenseCategories = pool, incomeCategories = emptyList(),
            today = day
        )
        assertEquals(TxType.EXPENSE, d.type)
        assertNull("绝不能编造金额", d.amountCents)
        assertTrue(d.amountMissing)
        assertFalse("缺金额就不能确认", d.isComplete)
        assertNull("日期用发送当天，不需要用户再补", d.dateIssue)
        assertEquals(day.toEpochDay(), d.dateEpochDay)
        assertEquals("兜底用「其他」分类", 3L, d.categoryId)
        assertEquals("其他", d.categoryName)
        assertTrue("兜底分类要标成猜的（界面上标黄提醒用户看一眼）", d.categoryGuessed)
        assertEquals("人文风景照", d.note)
        assertEquals(DraftStatus.PENDING, d.status)
        assertNull(d.txId)
        assertNull(d.recordPhotoName)
    }

    @Test
    fun `兜底草稿在没有分类可用时_分类保持为空标红_不硬编一个分类`() {
        val d = DraftFactory.from(
            DraftFactory.recordDraftFallback(AiImageKind.FOOD, day),
            batchId = 1L, id = 2L,
            expenseCategories = emptyList(), incomeCategories = emptyList(),
            today = day
        )
        assertEquals(TxType.EXPENSE, d.type)
        assertNull(d.categoryId)
        assertTrue("没有分类必须标成缺失，不能假装选好了", d.categoryMissing)
        assertFalse(d.categoryGuessed)
        assertEquals("", d.categoryName)
        assertFalse(d.isComplete)
        assertEquals("美食照", d.note)
        assertEquals(day.toEpochDay(), d.dateEpochDay)
    }
}
