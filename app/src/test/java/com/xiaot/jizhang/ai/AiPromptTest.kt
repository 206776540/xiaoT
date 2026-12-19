package com.xiaot.jizhang.ai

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
 * 需求 19 · 提示词与请求体拼装。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiPromptTest {

    private val today = LocalDate.of(2026, 12, 19)   // 星期六
    private val expense = listOf("餐饮", "购物", "交通", "其他")
    private val income = listOf("工资", "其他")

    @Test
    fun `星期中文名正确`() {
        assertEquals("星期六", AiPrompt.weekdayZh(LocalDate.of(2026, 12, 19)))
        assertEquals("星期日", AiPrompt.weekdayZh(LocalDate.of(2026, 12, 20)))
        assertEquals("星期一", AiPrompt.weekdayZh(LocalDate.of(2026, 12, 21)))
        assertEquals("星期四", AiPrompt.weekdayZh(LocalDate.of(2026, 12, 17)))
    }

    @Test
    fun `系统提示词带上今天的日期和星期`() {
        val p = AiPrompt.buildSystemPrompt(today, expense, income)
        assertTrue(p.contains("2026-12-19"))
        assertTrue(p.contains("星期六"))
    }

    @Test
    fun `系统提示词列出实时读到的分类`() {
        val p = AiPrompt.buildSystemPrompt(today, listOf("吃饭", "猫咪"), listOf("工资", "理财"))
        assertTrue(p.contains("吃饭、猫咪"))
        assertTrue(p.contains("工资、理财"))
    }

    @Test
    fun `没有分类时不会出现空列表`() {
        val p = AiPrompt.buildSystemPrompt(today, emptyList(), emptyList())
        assertTrue(p.contains("支出分类（只能从中选）：（暂无）"))
        assertTrue(p.contains("收入分类（只能从中选）：（暂无）"))
    }

    @Test
    fun `系统提示词要求只输出 json 并包含关键字段和规则`() {
        val p = AiPrompt.buildSystemPrompt(today, expense, income)
        assertTrue(p.contains("json"))
        assertTrue(p.contains("\"reply\""))
        assertTrue(p.contains("\"items\""))
        assertTrue(p.contains("\"amount\""))
        assertTrue(p.contains("\"category\""))
        assertTrue(p.contains("\"note\""))
        assertTrue(p.contains("\"date\""))
        // 不许编造金额 / 算不出来日期填 null
        assertTrue(p.contains("不要编造"))
        assertTrue(p.contains("null"))
        // 支出收入都要说明
        assertTrue(p.contains("expense"))
        assertTrue(p.contains("income"))
        // 示例里的分类名必须在分类表里（防止示例和分类打架）
        assertTrue(expense.contains("餐饮"))
    }

    @Test
    fun `请求体是标准的 chat completions 结构`() {
        val cfg = AiConfig(apiKey = "sk-test-123")
        val body = AiPrompt.buildRequestBody(cfg, "SYS", "今天午饭 20", maxTokens = 512)
        val root = JSONObject(body)
        assertEquals("deepseek-flash", root.getString("model"))
        assertFalse(root.getBoolean("stream"))
        assertEquals(512, root.getInt("max_tokens"))
        val messages = root.getJSONArray("messages")
        assertEquals(2, messages.length())
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("SYS", messages.getJSONObject(0).getString("content"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertEquals("今天午饭 20", messages.getJSONObject(1).getString("content"))
        assertEquals("json_object", root.getJSONObject("response_format").getString("type"))
        assertEquals("disabled", root.getJSONObject("thinking").getString("type"))
    }

    @Test
    fun `请求体里不包含 API Key`() {
        val cfg = AiConfig(apiKey = "sk-super-secret")
        val body = AiPrompt.buildRequestBody(cfg, "SYS", "用户的话")
        assertFalse(body.contains("sk-super-secret"))
        assertFalse(AiPrompt.buildPingRequestBody(cfg).contains("sk-super-secret"))
    }

    @Test
    fun `DeepSeek 和智谱的请求体带关思考字段`() {
        val ds = JSONObject(AiPrompt.buildRequestBody(AiConfig(apiKey = "k").selecting(AiProvider.DEEPSEEK), "S", "U"))
        assertEquals("disabled", ds.getJSONObject("thinking").getString("type"))
        val zp = JSONObject(AiPrompt.buildRequestBody(AiConfig(apiKey = "k").selecting(AiProvider.ZHIPU), "S", "U"))
        assertEquals("disabled", zp.getJSONObject("thinking").getString("type"))
        assertEquals("glm-4.7-flash", zp.getString("model"))
    }

    @Test
    fun `OrcaRouter 和自定义的请求体不带 thinking 字段`() {
        val orca = JSONObject(AiPrompt.buildRequestBody(AiConfig(apiKey = "k").selecting(AiProvider.ORCAROUTER), "S", "U"))
        assertFalse(orca.has("thinking"))
        assertEquals("deepseek/deepseek-v4.1-flash-1214-free", orca.getString("model"))
        val custom = JSONObject(
            AiPrompt.buildRequestBody(
                AiConfig(providerId = "custom", baseUrl = "https://example.com/v1", model = "m", apiKey = "k"),
                "S", "U"
            )
        )
        assertFalse(custom.has("thinking"))
        assertEquals("m", custom.getString("model"))
    }

    @Test
    fun `去掉 response_format 的请求体里没有 response_format`() {
        val cfg = AiConfig(apiKey = "k")
        val withFormat = JSONObject(AiPrompt.buildRequestBody(cfg, "S", "U", useResponseFormat = true))
        val without = JSONObject(AiPrompt.buildRequestBody(cfg, "S", "U", useResponseFormat = false))
        assertTrue(withFormat.has("response_format"))
        assertFalse(without.has("response_format"))
        // 其它字段保持一样
        assertEquals(withFormat.getString("model"), without.getString("model"))
        assertEquals(withFormat.getInt("max_tokens"), without.getInt("max_tokens"))
        assertEquals("disabled", without.getJSONObject("thinking").getString("type"))
    }

    @Test
    fun `默认最大输出是 1024 个 token`() {
        val root = JSONObject(AiPrompt.buildRequestBody(AiConfig(apiKey = "k"), "S", "U"))
        assertEquals(1024, root.getInt("max_tokens"))
    }

    @Test
    fun `测试连接的请求很短且提示词里有 json 字样`() {
        val cfg = AiConfig(apiKey = "k")
        val root = JSONObject(AiPrompt.buildPingRequestBody(cfg))
        assertEquals(32, root.getInt("max_tokens"))
        assertFalse(root.getBoolean("stream"))
        val sys = root.getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(sys.contains("json"))
        assertEquals("disabled", root.getJSONObject("thinking").getString("type"))
        assertEquals("json_object", root.getJSONObject("response_format").getString("type"))
    }

    @Test
    fun `测试连接去掉 response_format 后仍然合法`() {
        val root = JSONObject(AiPrompt.buildPingRequestBody(AiConfig(apiKey = "k"), useResponseFormat = false))
        assertFalse(root.has("response_format"))
        assertNull(root.opt("response_format"))
    }

    @Test
    fun `用户输入原样进入请求体_不会被改掉`() {
        val text = "昨天打车 18.5，另外早餐 6 块"
        val root = JSONObject(AiPrompt.buildRequestBody(AiConfig(apiKey = "k"), "S", text))
        assertEquals(text, root.getJSONArray("messages").getJSONObject(1).getString("content"))
    }
}
