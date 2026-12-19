package com.xiaot.jizhang.ui.ai

import com.xiaot.jizhang.ai.AiBatch
import com.xiaot.jizhang.ai.AiChatController
import com.xiaot.jizhang.ai.AiImageKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.4.3 · 聊天界面上「按图片类型分别处理」的文案：
 * 草稿卡片上要明确告诉用户：这张图被认成什么、入账后照片存不存进「记录」；
 * 存图失败时也要如实说明，不能假装成功。
 */
class AiChatUiV143Test {

    private fun batch(kind: AiImageKind?, imageName: String? = "img_test.jpg") =
        AiBatch(id = 1L, items = emptyList(), imageName = imageName, imageKind = kind)

    @Test
    fun `美食照提示确认后照片一起存进记录_并说明和手动记账同一处`() {
        val hint = AiChatText.imageKindHint(batch(AiImageKind.FOOD))
        assertNotNull(hint)
        assertTrue(hint!!.contains("美食照"))
        assertTrue(hint.contains("确认记账后"))
        assertTrue(hint.contains("一起存进「记录」"))
        assertTrue(hint.contains("同一处"))
    }

    @Test
    fun `人文风景照提示确认后照片一起存进记录`() {
        val hint = AiChatText.imageKindHint(batch(AiImageKind.SCENERY))
        assertNotNull(hint)
        assertTrue(hint!!.contains("人文风景照"))
        assertTrue(hint.contains("确认记账后"))
        assertTrue(hint.contains("一起存进「记录」"))
    }

    @Test
    fun `支付账单提示只识别内容记账_截图不存进记录`() {
        val hint = AiChatText.imageKindHint(batch(AiImageKind.BILL))
        assertNotNull(hint)
        assertTrue(hint!!.contains("支付账单"))
        assertTrue(hint.contains("只识别"))
        assertTrue(hint.contains("不存进「记录」"))
        assertFalse("账单不能说会存进记录", hint.contains("一起存进"))
    }

    @Test
    fun `其他图片提示只识别不存图`() {
        val hint = AiChatText.imageKindHint(batch(AiImageKind.OTHER))
        assertNotNull(hint)
        assertTrue(hint!!.contains("其他图片"))
        assertTrue(hint.contains("拿不准"))
        assertTrue(hint.contains("不存进「记录」"))
        assertFalse(hint.contains("一起存进"))
    }

    @Test
    fun `模型没判断出类型时也说清楚不存图`() {
        val hint = AiChatText.imageKindHint(batch(null))
        assertNotNull(hint)
        assertTrue(hint!!.contains("没判断出"))
        assertTrue(hint.contains("只识别内容记账"))
        assertTrue(hint.contains("不存进「记录」"))
        assertFalse(hint.contains("一起存进"))
    }

    @Test
    fun `没发图片的纯文字批次不显示图片类型提示`() {
        assertNull(AiChatText.imageKindHint(batch(AiImageKind.FOOD, imageName = null)))
        assertNull(AiChatText.imageKindHint(batch(AiImageKind.BILL, imageName = null)))
        assertNull(AiChatText.imageKindHint(batch(null, imageName = null)))
    }

    @Test
    fun `存图失败的提示说清楚账已记上只是图片没存进记录`() {
        val msg = AiChatController.MSG_RECORD_PHOTO_FAILED
        assertTrue(msg.contains("账已经记上了"))
        assertTrue(msg.contains("图片没能存进「记录」"))
        assertTrue("要给用户补救办法", msg.contains("手动记账"))
    }
}
