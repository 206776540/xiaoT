package com.xiaot.jizhang.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 离线语音识别结果处理：Vosk 小中文模型返回的 JSON 取出文字，并把切开的词拼回正常中文。
 */
class VoskTextTest {

    // ==================== 取字段 ====================

    @Test
    fun `取完整结果里的文字`() {
        assertEquals("今天 天气 不错", VoskText.textOf("{\"text\" : \"今天 天气 不错\"}"))
    }

    @Test
    fun `取半截结果里的文字`() {
        assertEquals("今天", VoskText.partialOf("{\"partial\" : \"今天\"}"))
    }

    @Test
    fun `半截结果里没有text字段 取text得到空串`() {
        assertEquals("", VoskText.textOf("{\"partial\" : \"今天\"}"))
        assertEquals("", VoskText.partialOf("{\"text\" : \"今天\"}"))
    }

    @Test
    fun `完整结果是空文字`() {
        assertEquals("", VoskText.textOf("{\"text\" : \"\"}"))
    }

    @Test
    fun `字段名紧凑写法也能取到`() {
        assertEquals("午饭 28", VoskText.textOf("{\"text\":\"午饭 28\"}"))
    }

    @Test
    fun `不认识的内容和坏JSON不崩溃 返回null或空串`() {
        assertNull(VoskText.field("", "text"))
        assertNull(VoskText.field("not json", "text"))
        assertNull(VoskText.field("{\"text\" : \"没有结尾引号}", "text"))
        assertEquals("", VoskText.textOf("{}"))
        assertEquals("", VoskText.textOf("{\"text\": 123}"))
    }

    @Test
    fun `带result数组的完整结果 取的是最外层text而不是单词里的内容`() {
        val json = "{\"result\":[{\"conf\":1.0,\"word\":\"打车\"}],\"text\":\"打车\"}"
        assertEquals("打车", VoskText.textOf(json))
    }

    @Test
    fun `带转义引号和反斜杠的文字能还原`() {
        assertEquals("他说\"好\"", VoskText.textOf("{\"text\":\"他说\\\"好\\\"\"}"))
        assertEquals("a\\b", VoskText.textOf("{\"text\":\"a\\\\b\"}"))
    }

    @Test
    fun `unicode转义也能还原`() {
        assertEquals("你好", VoskText.textOf("{\"text\":\"\\u4f60\\u597d\"}"))
    }

    @Test
    fun `字段前后有多余空白也能取到`() {
        assertEquals("吃饭", VoskText.textOf("  { \"text\"  :  \"吃饭\" }  "))
    }

    // ==================== 拼回自然中文 ====================

    @Test
    fun `中文词之间的空格全部去掉`() {
        assertEquals("昨天打车三十二块", VoskText.joinTokens("昨 天 打 车 三 十 二 块"))
    }

    @Test
    fun `中文和阿拉伯数字之间也不留空格`() {
        assertEquals("午饭28块", VoskText.joinTokens("午 饭 28 块"))
        assertEquals("我买了3个苹果", VoskText.joinTokens("我 买 了 3 个 苹 果"))
    }

    @Test
    fun `英文单词之间保留一个空格`() {
        assertEquals("hello world", VoskText.joinTokens("hello world"))
        assertEquals("hello world", VoskText.joinTokens("hello   world"))
    }

    @Test
    fun `中英文混说时英文单词之间保留空格 和中文之间不留`() {
        assertEquals("买了iPhone 15 Pro手机", VoskText.joinTokens("买 了 iPhone 15 Pro 手 机"))
    }

    @Test
    fun `数字中间的连字符和标点不留空格`() {
        assertEquals("我在7-11买了水", VoskText.joinTokens("我 在 7 - 11 买 了 水"))
        assertEquals("你好，世界！", VoskText.joinTokens("你 好 ， 世 界 ！"))
    }

    @Test
    fun `换行和制表符也当空格处理`() {
        assertEquals("今天天气不错", VoskText.joinTokens(" 今天\n天气\t不错 "))
    }

    @Test
    fun `空串和只有空格给空串`() {
        assertEquals("", VoskText.joinTokens(""))
        assertEquals("", VoskText.joinTokens("   \n\t "))
    }

    @Test
    fun `单个字原样返回`() {
        assertEquals("好", VoskText.joinTokens("好"))
    }
}
