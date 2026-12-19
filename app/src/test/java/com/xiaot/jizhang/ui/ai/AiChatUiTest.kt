package com.xiaot.jizhang.ui.ai

import com.xiaot.jizhang.ai.AiBatch
import com.xiaot.jizhang.ai.DateIssue
import com.xiaot.jizhang.ai.DraftItem
import com.xiaot.jizhang.ai.DraftStatus
import com.xiaot.jizhang.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 需求 19 ·「AI对话」层上显示的文字与开关：
 * 默认层、分段栏、金额正负号、缺字段标红文案、标黄提示、确认按钮、发送开关、语音报错翻译。
 * 纯逻辑，不用启动界面。
 */
class AiChatUiTest {

    private val day = LocalDate.of(2026, 12, 19)

    private fun item(
        id: Long = 1L,
        type: TxType? = TxType.EXPENSE,
        amountCents: Long? = 43740L,
        categoryId: Long? = 3L,
        categoryName: String = "餐饮",
        categoryEmoji: String = "🍜",
        guessed: Boolean = false,
        note: String = "请朋友吃饭",
        dateEpochDay: Long? = LocalDate.of(2026, 12, 13).toEpochDay(),
        dateIssue: DateIssue? = null,
        status: DraftStatus = DraftStatus.PENDING
    ) = DraftItem(
        id = id, batchId = 1L, type = type, amountCents = amountCents, categoryId = categoryId,
        categoryName = categoryName, categoryEmoji = categoryEmoji, categoryGuessed = guessed,
        note = note, dateEpochDay = dateEpochDay, dateIssue = dateIssue, status = status
    )

    // ==================== 明细页分层 ====================

    @Test
    fun `明细页默认落在AI对话层`() {
        assertEquals(DetailLayer.AI, DetailLayer.default)
    }

    @Test
    fun `顶部两段切换的文字是 AI对话 和 手动记账`() {
        assertEquals(listOf("AI对话", "手动记账"), DetailLayer.labels())
    }

    @Test
    fun `两层各有一个序号且越界时回到默认层`() {
        assertEquals(DetailLayer.AI, DetailLayer.entries[0])
        assertEquals(DetailLayer.MANUAL, DetailLayer.entries[1])
        assertEquals(DetailLayer.AI, DetailLayer.byOrdinal(0))
        assertEquals(DetailLayer.MANUAL, DetailLayer.byOrdinal(1))
        assertEquals(DetailLayer.AI, DetailLayer.byOrdinal(-1))
        assertEquals(DetailLayer.AI, DetailLayer.byOrdinal(99))
    }

    // ==================== 金额 / 类型 / 日期文字 ====================

    @Test
    fun `支出金额显示成负号加两位小数`() {
        assertEquals("-¥437.40", AiChatText.amountText(item()))
    }

    @Test
    fun `收入金额显示成正号`() {
        assertEquals("+¥12.00", AiChatText.amountText(item(type = TxType.INCOME, amountCents = 1200L, categoryName = "工资")))
    }

    @Test
    fun `缺金额时显示红色的请填写金额占位`() {
        val it = item(amountCents = null)
        assertEquals("请填写金额", AiChatText.amountText(it))
        assertTrue(it.amountMissing)
    }

    @Test
    fun `类型还没判断出来时金额不擅自加正负号`() {
        assertEquals("¥25.00", AiChatText.amountText(item(type = null, amountCents = 2500L)))
    }

    @Test
    fun `类型文字三种情况`() {
        assertEquals("支出", AiChatText.typeText(TxType.EXPENSE))
        assertEquals("收入", AiChatText.typeText(TxType.INCOME))
        assertEquals("请选择类型", AiChatText.typeText(null))
    }

    @Test
    fun `正常日期显示成年月日`() {
        assertEquals("2026-12-13", AiChatText.dateText(item()))
    }

    @Test
    fun `日期缺失时显示请填写日期`() {
        assertEquals("请填写日期", AiChatText.dateText(item(dateEpochDay = null, dateIssue = DateIssue.MISSING)))
        // 两个都为 null 也不能崩，同样显示请填写日期
        assertEquals("请填写日期", AiChatText.dateText(item(dateEpochDay = null, dateIssue = null)))
    }

    @Test
    fun `日期不合法时显示具体原因`() {
        assertEquals(DateIssue.FORMAT.message, AiChatText.dateText(item(dateEpochDay = null, dateIssue = DateIssue.FORMAT)))
        assertEquals(DateIssue.INVALID.message, AiChatText.dateText(item(dateEpochDay = null, dateIssue = DateIssue.INVALID)))
        assertEquals("日期不能晚于今天", AiChatText.dateText(item(dateEpochDay = null, dateIssue = DateIssue.FUTURE)))
    }

    // ==================== 标黄提示 ====================

    @Test
    fun `分类拿不准时给出带分类名的提示`() {
        val hint = AiChatText.categoryHint(item(guessed = true, categoryName = "其他", categoryEmoji = "📦"))
        assertNotNull(hint)
        assertTrue(hint!!.contains("其他"))
        assertTrue(hint.contains("拿不准"))
    }

    @Test
    fun `分类确定时没有标黄提示`() {
        assertNull(AiChatText.categoryHint(item(guessed = false)))
    }

    @Test
    fun `没有分类时不显示猜分类的提示`() {
        assertNull(AiChatText.categoryHint(item(guessed = true, categoryId = null, categoryName = "未分类")))
    }

    // ==================== 确认按钮 / 信息不全提示 ====================

    @Test
    fun `确认按钮文案带上待确认的笔数`() {
        val batch = AiBatch(1L, listOf(item(id = 1), item(id = 2)))
        assertEquals("确认记账（2 笔）", AiChatText.confirmLabel(batch))
    }

    @Test
    fun `全部处理完之后按钮变成已处理完`() {
        val batch = AiBatch(1L, listOf(item(status = DraftStatus.POSTED)))
        assertEquals("已处理完", AiChatText.confirmLabel(batch))
        assertFalse(batch.canConfirm)
    }

    @Test
    fun `有信息不全的草稿时提示还差几笔`() {
        val batch = AiBatch(1L, listOf(item(id = 1), item(id = 2, amountCents = null)))
        assertEquals("还有 1 笔信息不全，补齐后才能记账", AiChatText.incompleteHint(batch))
        assertFalse(batch.canConfirm)
    }

    @Test
    fun `信息齐了就没有提示且可以确认`() {
        val batch = AiBatch(1L, listOf(item(id = 1), item(id = 2)))
        assertNull(AiChatText.incompleteHint(batch))
        assertTrue(batch.canConfirm)
    }

    @Test
    fun `已入账或已撤销的草稿不算信息不全`() {
        val batch = AiBatch(
            1L,
            listOf(
                item(id = 1, status = DraftStatus.POSTED),
                item(id = 2, amountCents = null, status = DraftStatus.REVOKED)
            )
        )
        assertEquals(0, batch.pendingIncompleteCount)
        assertNull(AiChatText.incompleteHint(batch))
    }

    // ==================== 状态印章 ====================

    @Test
    fun `待确认不盖印章 已入账和已撤销各有印章`() {
        assertNull(AiChatText.stampText(DraftStatus.PENDING))
        assertEquals("已入账", AiChatText.stampText(DraftStatus.POSTED))
        assertEquals("已撤销", AiChatText.stampText(DraftStatus.REVOKED))
    }

    // ==================== 发送开关 ====================

    @Test
    fun `空输入不能发送`() {
        assertFalse(AiChatText.canSend("", false))
        assertFalse(AiChatText.canSend("   \n ", false))
    }

    @Test
    fun `正在等AI回复时不能发送`() {
        assertFalse(AiChatText.canSend("午饭 28", true))
    }

    @Test
    fun `有字且没在等回复时可以发送`() {
        assertTrue(AiChatText.canSend("午饭 28", false))
    }

    // ==================== 招呼语 ====================

    @Test
    fun `空状态有招呼语和说话的例子`() {
        assertEquals("说一句就能记账", AiChatText.GREETING_TITLE)
        assertEquals("比如：昨天打车 32 块", AiChatText.GREETING_SUBTITLE)
        assertTrue(AiChatText.GREETING_EXAMPLE.contains("一次说好几笔"))
        assertTrue(AiChatText.GREETING_TITLE.isNotBlank())
    }

    // ==================== 离线语音的中文提示 ====================

    @Test
    fun `语音提示都告诉用户可以用键盘输入`() {
        listOf(
            VoiceErrors.MSG_PERMISSION,
            VoiceErrors.MSG_NOT_HEARD,
            VoiceErrors.MSG_AUDIO,
            VoiceErrors.MSG_MODEL_FAILED,
            VoiceErrors.MSG_MEMORY,
            VoiceErrors.MSG_UNEXPECTED
        ).forEach { msg ->
            assertTrue("「$msg」要给用户留条后路", msg.contains("键盘输入"))
        }
    }

    @Test
    fun `没有麦克风权限时提示去系统设置`() {
        assertEquals(VoiceErrors.MSG_PERMISSION, VoiceErrors.forError(SecurityException()))
        assertTrue(VoiceErrors.MSG_PERMISSION.contains("麦克风权限"))
    }

    @Test
    fun `模型准备失败和内存不足各有专门的提示`() {
        assertEquals(VoiceErrors.MSG_MODEL_FAILED, VoiceErrors.forError(java.io.IOException("坏了")))
        assertEquals(VoiceErrors.MSG_MEMORY, VoiceErrors.forError(OutOfMemoryError()))
        assertEquals(VoiceErrors.MSG_UNEXPECTED, VoiceErrors.forError(IllegalStateException()))
        assertEquals(VoiceErrors.MSG_UNEXPECTED, VoiceErrors.forError(null))
    }

    @Test
    fun `语音状态行说明按住别松手 松开就发`() {
        // v1.4.3：麦克风改成按住说话、松开识别，状态行要告诉用户「别松手」「松开就发」
        assertEquals("正在准备离线语音，请按住别松手…", AiChatText.VOICE_PREPARING)
        assertEquals("正在听，松开就发…", AiChatText.VOICE_LISTENING)
        assertTrue(AiChatText.VOICE_PREPARING.contains("按住"))
        assertTrue(AiChatText.VOICE_LISTENING.contains("松开"))
    }

    @Test
    fun `空状态和权限提示都改成按住说话的说法`() {
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("按住 🎤"))
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("松开"))
        assertFalse("不能再写「点一下直接说一句」", AiChatText.GREETING_IMAGE_TIP.contains("直接说一句"))
        // 新老图片类型都要提到：美食照、风景照、账单
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("美食照"))
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("风景照"))
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("账单"))
        assertTrue(AiChatText.MSG_MIC_READY.contains("权限"))
        assertTrue(AiChatText.MSG_MIC_READY.contains("按住"))
        assertTrue(AiChatText.MSG_MIC_READY.contains("松开"))
    }
}
