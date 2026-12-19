package com.xiaot.jizhang.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.4.2 · AI 对话层输入区的纯逻辑：
 * - 语音识别结束后直接发送（不再回填输入框等用户点发送）
 * - 输入框左侧的加图按钮、待发送图片、最右边的麦克风/停止/带图发送如何切换
 */
class AiChatInputV142Test {

    // ==================== 语音说完 → 直接发送 ====================

    @Test
    fun `语音识别出文字_空闲时直接作为消息发送`() {
        val act = AiChatInput.afterVoice("昨天打车 32", thinking = false)
        assertEquals(VoiceAction.Send("昨天打车 32"), act)
    }

    @Test
    fun `语音识别出的文字前后空白会去掉再发`() {
        assertEquals(VoiceAction.Send("午饭 28"), AiChatInput.afterVoice("  午饭 28 \n", thinking = false))
    }

    @Test
    fun `语音识别结果为空或全是空白_什么都不做`() {
        assertEquals(VoiceAction.Ignore, AiChatInput.afterVoice("", thinking = false))
        assertEquals(VoiceAction.Ignore, AiChatInput.afterVoice("   \n\t ", thinking = false))
        assertEquals(VoiceAction.Ignore, AiChatInput.afterVoice("", thinking = true))
        assertEquals(VoiceAction.Ignore, AiChatInput.afterVoice("  ", thinking = true))
    }

    @Test
    fun `AI还在回复时说完话_先放进输入框不打断也不丢字`() {
        val act = AiChatInput.afterVoice("  打车 32 ", thinking = true)
        assertEquals(VoiceAction.KeepInInput("打车 32"), act)
    }

    @Test
    fun `语音动作只有发送 保留 忽略三种`() {
        assertTrue(VoiceAction.Send("x") is VoiceAction)
        assertTrue(VoiceAction.KeepInInput("x") is VoiceAction)
        assertTrue(VoiceAction.Ignore is VoiceAction)
        // data object 是单例，值相等
        assertEquals(VoiceAction.Ignore, VoiceAction.Ignore)
    }

    // ==================== 右侧按钮：发送(带图) / 麦克风（v1.4.3 起没有「停止键」状态了） ====================

    @Test
    fun `平时右边是麦克风`() {
        assertEquals(RightSlot.MIC, AiChatInput.rightSlot(hasImage = false))
    }

    @Test
    fun `按住说话时按钮不变停止键_还是麦克风_松开靠手指抬起`() {
        // v1.4.3：按住=录音、松开=识别，不需要也不应该再让用户「点一下停」
        val names = RightSlot.entries.map { it.name }
        assertEquals(listOf("SEND_IMAGE", "MIC"), names)
        assertFalse(names.contains("STOP_VOICE"))
        assertEquals(RightSlot.MIC, AiChatInput.rightSlot(hasImage = false))
    }

    @Test
    fun `选了图片还没发时右边出现发送`() {
        assertEquals(RightSlot.SEND_IMAGE, AiChatInput.rightSlot(hasImage = true))
    }

    @Test
    fun `有没有图片决定右边是发送还是麦克风_不存在纯文字常驻发送`() {
        assertEquals(RightSlot.MIC, AiChatInput.rightSlot(hasImage = false))
        assertEquals(RightSlot.SEND_IMAGE, AiChatInput.rightSlot(hasImage = true))
    }

    // ==================== 能不能发 ====================

    @Test
    fun `有文字可以发`() {
        assertTrue(AiChatInput.canSend("打车 32", thinking = false, hasImage = false))
    }

    @Test
    fun `只有文字但AI还在回复时不能发`() {
        assertFalse(AiChatInput.canSend("打车 32", thinking = true, hasImage = false))
    }

    @Test
    fun `空白文字没有图片不能发`() {
        assertFalse(AiChatInput.canSend("", thinking = false, hasImage = false))
        assertFalse(AiChatInput.canSend("   ", thinking = false, hasImage = false))
    }

    @Test
    fun `只有一张图片文字空着也能发`() {
        assertTrue(AiChatInput.canSend("", thinking = false, hasImage = true))
        assertTrue(AiChatInput.canSend("   ", thinking = false, hasImage = true))
    }

    @Test
    fun `图文都有可以发`() {
        assertTrue(AiChatInput.canSend("这是昨晚的晚饭", thinking = false, hasImage = true))
    }

    @Test
    fun `AI还在回复时即使有图也不能发`() {
        assertFalse(AiChatInput.canSend("", thinking = true, hasImage = true))
        assertFalse(AiChatInput.canSend("晚饭", thinking = true, hasImage = true))
    }

    @Test
    fun `AiChatText的canSend默认和带图片参数都和输入区逻辑一致`() {
        assertTrue(AiChatText.canSend("打车", false))
        assertFalse(AiChatText.canSend("   ", false))
        assertTrue(AiChatText.canSend("", false, hasImage = true))
        assertFalse(AiChatText.canSend("", true, hasImage = true))
        for (text in listOf("", " ", "abc", "  abc  ")) {
            for (thinking in listOf(false, true)) {
                for (img in listOf(false, true)) {
                    assertEquals(
                        AiChatInput.canSend(text, thinking, img),
                        AiChatText.canSend(text, thinking, hasImage = img)
                    )
                }
            }
        }
    }

    // ==================== 新增文案 ====================

    @Test
    fun `新增的输入区文案都不为空`() {
        listOf(
            AiChatText.GREETING_IMAGE_TIP,
            AiChatText.INPUT_PLACEHOLDER,
            AiChatText.INPUT_PLACEHOLDER_IMAGE,
            AiChatText.IMAGE_PENDING_HINT,
            AiChatText.IMAGE_MISSING,
            AiChatText.MSG_IMAGE_READ_FAILED,
            AiChatText.MSG_PHOTO_FAILED
        ).forEach { assertTrue(it.isNotBlank()) }
    }

    @Test
    fun `带图时的占位提示提醒可以补一句说明`() {
        assertTrue(AiChatText.INPUT_PLACEHOLDER_IMAGE.contains("说明"))
        assertTrue(AiChatText.IMAGE_PENDING_HINT.contains("图片"))
        assertTrue(AiChatText.INPUT_PLACEHOLDER.contains("记一笔"))
    }

    @Test
    fun `空状态招呼语提到了加号发图和麦克风`() {
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("＋"))
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("账单"))
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("美食照"))
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("风景照"))
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("🎤"))
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("按住"))
        assertTrue(AiChatText.GREETING_IMAGE_TIP.contains("松开"))
    }

    @Test
    fun `识别不到图片和没拍到照片的提示都告诉用户怎么办`() {
        assertTrue(AiChatText.MSG_IMAGE_READ_FAILED.contains("换一张"))
        assertTrue(AiChatText.MSG_PHOTO_FAILED.contains("再试"))
    }
}
