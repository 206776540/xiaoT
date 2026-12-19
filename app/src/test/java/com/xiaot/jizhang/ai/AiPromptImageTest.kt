package com.xiaot.jizhang.ai

import org.json.JSONArray
import org.json.JSONObject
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
 * v1.4.2 · 图文一起发给 AI 时的请求体（OpenAI 兼容的多模态写法）。
 *
 * 参考 DeepSeek 官方文档「图像理解」：user 的 content 写成数组，
 * 先放 {type:text}，再放 {type:image_url, image_url:{url:"data:image/jpeg;base64,..."}}。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiPromptImageTest {

    private val config = AiConfig(
        providerId = "deepseek",
        baseUrl = "https://api.deepseek.com",
        model = "deepseek-flash",
        apiKey = "sk-test"
    )
    private val system = "系统提示词"

    private fun body(
        userText: String,
        images: List<AiImage> = emptyList(),
        useResponseFormat: Boolean = true
    ): JSONObject = JSONObject(
        AiPrompt.buildRequestBody(config, system, userText, useResponseFormat = useResponseFormat, images = images)
    )

    // ==================== 不带图片：保持老样子 ====================

    @Test
    fun `不带图片时user的content还是普通字符串_兼容所有老平台`() {
        val user = body("昨天打车 32").getJSONArray("messages").getJSONObject(1)
        assertEquals("user", user.getString("role"))
        val content = user.get("content")
        assertTrue(content is String)
        assertEquals("昨天打车 32", content)
        val raw = body("昨天打车 32").toString()
        assertFalse(raw.contains("image_url"))
        assertFalse(raw.contains("base64"))
    }

    @Test
    fun `不带图片时文字为空仍然是空字符串`() {
        val user = body("").getJSONArray("messages").getJSONObject(1)
        assertEquals("", user.getString("content"))
    }

    // ==================== 带图片：content 变成数组 ====================

    @Test
    fun `带一张图片时_先文字后图片_content是数组`() {
        val img = AiImage("image/jpeg", "QUJD")
        val root = body("这是昨晚的晚饭", listOf(img))
        val messages = root.getJSONArray("messages")
        assertEquals(2, messages.length())
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals(system, messages.getJSONObject(0).getString("content"))

        val user = messages.getJSONObject(1)
        assertEquals("user", user.getString("role"))
        val content = user.getJSONArray("content")
        assertEquals(2, content.length())

        val textPart = content.getJSONObject(0)
        assertEquals("text", textPart.getString("type"))
        assertEquals("这是昨晚的晚饭", textPart.getString("text"))

        val imagePart = content.getJSONObject(1)
        assertEquals("image_url", imagePart.getString("type"))
        val url = imagePart.getJSONObject("image_url").getString("url")
        assertEquals("data:image/jpeg;base64,QUJD", url)
    }

    @Test
    fun `带多张图片时按顺序都放进数组`() {
        val a = AiImage("image/jpeg", "AAAA")
        val b = AiImage("image/png", "BBBB")
        val content = body("两张小票", listOf(a, b)).getJSONArray("messages").getJSONObject(1).getJSONArray("content")
        assertEquals(3, content.length())
        assertEquals("两张小票", content.getJSONObject(0).getString("text"))
        assertEquals("data:image/jpeg;base64,AAAA", content.getJSONObject(1).getJSONObject("image_url").getString("url"))
        assertEquals("data:image/png;base64,BBBB", content.getJSONObject(2).getJSONObject("image_url").getString("url"))
        // 只能有一个 text 段
        val types = (0 until content.length()).map { content.getJSONObject(it).getString("type") }
        assertEquals(listOf("text", "image_url", "image_url"), types)
    }

    @Test
    fun `只发图片不打字时_自动补一句让AI识别图片的话`() {
        val content = body("", listOf(AiImage("image/jpeg", "QUJD")))
            .getJSONArray("messages").getJSONObject(1).getJSONArray("content")
        val text = content.getJSONObject(0).getString("text")
        assertEquals(AiPrompt.IMAGE_ONLY_PROMPT, text)
        assertTrue(text.contains("图片"))
        assertTrue(text.trim().isNotEmpty())
    }

    @Test
    fun `只发图片并且只有空格时也补那句识别图片的话`() {
        val content = body("   ", listOf(AiImage("image/jpeg", "QUJD")))
            .getJSONArray("messages").getJSONObject(1).getJSONArray("content")
        assertEquals(AiPrompt.IMAGE_ONLY_PROMPT, content.getJSONObject(0).getString("text"))
    }

    @Test
    fun `有文字又有图片时文字原样作为补充说明`() {
        val content = body("  这是昨晚的晚饭  ", listOf(AiImage("image/jpeg", "QUJD")))
            .getJSONArray("messages").getJSONObject(1).getJSONArray("content")
        assertEquals("  这是昨晚的晚饭  ", content.getJSONObject(0).getString("text"))
    }

    @Test
    fun `base64原样拼在data URL里_不截断不加换行`() {
        val b64 = "aGVsbG8=".repeat(200)
        val url = body("图", listOf(AiImage("image/webp", b64)))
            .getJSONArray("messages").getJSONObject(1).getJSONArray("content")
            .getJSONObject(1).getJSONObject("image_url").getString("url")
        assertEquals("data:image/webp;base64,$b64", url)
    }

    // ==================== 其它字段保持不变 ====================

    @Test
    fun `带图片时模型 json模式 关闭思考 等字段照旧`() {
        val root = body("图", listOf(AiImage("image/jpeg", "QUJD")))
        assertEquals("deepseek-flash", root.getString("model"))
        assertFalse(root.getBoolean("stream"))
        assertEquals("json_object", root.getJSONObject("response_format").getString("type"))
        assertEquals("disabled", root.getJSONObject("thinking").getString("type"))
        assertEquals(1024, root.getInt("max_tokens"))
    }

    @Test
    fun `兼容重试去掉json模式时带图片也正常`() {
        val root = body("图", listOf(AiImage("image/jpeg", "QUJD")), useResponseFormat = false)
        assertFalse(root.has("response_format"))
        assertEquals(2, root.getJSONArray("messages").getJSONObject(1).getJSONArray("content").length())
    }

    @Test
    fun `测试连接的小请求不带图片字段`() {
        val root = JSONObject(AiPrompt.buildPingRequestBody(config))
        val user = root.getJSONArray("messages").getJSONObject(1)
        assertTrue(user.get("content") is String)
        assertFalse(root.toString().contains("image_url"))
    }

    // ==================== 系统提示词里的看图规则 ====================

    @Test
    fun `系统提示词告诉AI怎么处理图片`() {
        val prompt = AiPrompt.buildSystemPrompt(LocalDate.of(2026, 12, 19), listOf("餐饮"), listOf("工资"))
        assertTrue(prompt.contains("图片与文字") || prompt.contains("图片和文字"))
        assertTrue(prompt.contains("小票"))
        assertTrue(prompt.contains("看不清或图片里没有的金额"))
        assertTrue(prompt.contains("写 null"))
        assertTrue(prompt.contains("不要编造"))
        assertTrue(prompt.contains("支出分类（只能从中选）：餐饮"))
        assertTrue(prompt.contains("收入分类（只能从中选）：工资"))
        // 输出格式的约定不变
        assertTrue(prompt.contains("\"reply\""))
        assertTrue(prompt.contains("\"items\""))
    }

    @Test
    fun `只发图片的代问句不是空字符串`() {
        assertTrue(AiPrompt.IMAGE_ONLY_PROMPT.isNotBlank())
        assertNull(AiPrompt.IMAGE_ONLY_PROMPT.find { it == '\n' })
    }

    // ==================== v1.4.3：让 AI 先判断图片是哪一类 ====================

    @Test
    fun `系统提示词要求AI判断图片类型_四种取值都写明`() {
        val prompt = AiPrompt.buildSystemPrompt(LocalDate.of(2026, 12, 19), listOf("餐饮"), listOf("工资"))
        assertTrue(prompt.contains("image_kind"))
        assertTrue(prompt.contains("\"food\""))
        assertTrue(prompt.contains("\"scenery\""))
        assertTrue(prompt.contains("\"bill\""))
        assertTrue(prompt.contains("\"other\""))
        assertTrue(prompt.contains("拿不准") && prompt.contains("other"))
    }

    @Test
    fun `系统提示词说明了三种图片分别怎么理解`() {
        val prompt = AiPrompt.buildSystemPrompt(LocalDate.of(2026, 12, 19), listOf("餐饮"), listOf("工资"))
        // 美食照、人文风景照：要当成一笔账来记，看不出金额也至少出一笔草稿，用户补全后入账照片才存进记录
        assertTrue(prompt.contains("美食照"))
        assertTrue(prompt.contains("人文风景照"))
        assertTrue(prompt.contains("留作生活记录"))
        assertTrue(prompt.contains("至少要输出一笔草稿"))
        assertTrue(prompt.contains("amount 写 null"))
        assertTrue(prompt.contains("补全后入账"))
        assertTrue(prompt.contains("一起存进「记录」"))
        // 支付账单：只是凭证，只读内容记账
        assertTrue(prompt.contains("支付账单"))
        assertTrue(prompt.contains("只是凭证"))
        // 其他/拿不准：能看出消费就照常拆账，看不出来 items 写 []
        assertTrue(prompt.contains("其他图片或拿不准"))
        assertTrue(prompt.contains("items 写 []"))
        assertTrue(prompt.contains("说明原因"))
    }

    @Test
    fun `系统提示词说明没有图片时不要输出image_kind`() {
        val prompt = AiPrompt.buildSystemPrompt(LocalDate.of(2026, 12, 19), listOf("餐饮"), listOf("工资"))
        assertTrue(prompt.contains("没有收到图片时不要输出这个字段"))
        assertTrue(prompt.contains("收到图片时，在最外层加一个 \"image_kind\" 字段"))
    }

    @Test
    fun `系统提示词给了一个带image_kind的输出示例`() {
        val prompt = AiPrompt.buildSystemPrompt(LocalDate.of(2026, 12, 19), listOf("餐饮"), listOf("工资"))
        // 示例里的 image_kind 放在最外层，和 reply、items 平级
        val example = prompt.substringAfter("收到图片时的输出格式示例", "")
        assertTrue(example.contains("\"image_kind\""))
        assertTrue(example.contains("\"reply\""))
        assertTrue(example.contains("\"items\""))
        assertTrue(example.indexOf("\"image_kind\"") < example.indexOf("\"items\""))
    }

    @Test
    fun `只发图片时用的代问句不暗示图片一定是一张账单`() {
        assertFalse(AiPrompt.IMAGE_ONLY_PROMPT.contains("账单"))
        assertFalse(AiPrompt.IMAGE_ONLY_PROMPT.contains("小票"))
        assertTrue(AiPrompt.IMAGE_ONLY_PROMPT.contains("先判断这张图片是哪一类"))
    }
}
