package com.xiaot.jizhang.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 需求 19 · AI 接入配置：地址校验、预设切换、提示文案。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiConfigTest {

    @Test
    fun `默认配置是 DeepSeek 官方 deepseek-flash`() {
        val c = AiConfig()
        assertEquals("deepseek", c.providerId)
        assertEquals(AiProvider.DEEPSEEK, c.provider)
        assertEquals("https://api.deepseek.com", c.baseUrl)
        assertEquals("deepseek-flash", c.model)
        assertEquals("", c.apiKey)
        assertTrue(c.disableThinking)
    }

    @Test
    fun `三个内置预设的地址和模型名与官方文档一致`() {
        assertEquals("https://api.deepseek.com", AiProvider.DEEPSEEK.baseUrl)
        assertEquals("deepseek-flash", AiProvider.DEEPSEEK.model)
        assertEquals("https://open.bigmodel.cn/api/paas/v4", AiProvider.ZHIPU.baseUrl)
        assertEquals("glm-4.7-flash", AiProvider.ZHIPU.model)
        assertEquals("https://api.orcarouter.ai/v1", AiProvider.ORCAROUTER.baseUrl)
        assertEquals("deepseek/deepseek-v4.1-flash-1214-free", AiProvider.ORCAROUTER.model)
    }

    @Test
    fun `接口地址拼上 chat completions`() {
        assertEquals("https://api.deepseek.com/chat/completions", AiConfig().endpoint())
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4/chat/completions",
            AiConfig().selecting(AiProvider.ZHIPU).endpoint()
        )
        assertEquals(
            "https://api.orcarouter.ai/v1/chat/completions",
            AiConfig().selecting(AiProvider.ORCAROUTER).endpoint()
        )
    }

    @Test
    fun `地址末尾斜杠不会拼出双斜杠`() {
        val c = AiConfig(baseUrl = "https://api.deepseek.com/")
        assertEquals("https://api.deepseek.com/chat/completions", c.endpoint())
    }

    @Test
    fun `已经以 chat completions 结尾就不再重复拼`() {
        val c = AiConfig(baseUrl = "https://proxy.example.com/v1/chat/completions")
        assertEquals("https://proxy.example.com/v1/chat/completions", c.endpoint())
    }

    @Test
    fun `空白会去掉`() {
        val c = AiConfig(
            baseUrl = " https://api.deepseek.com/ ",
            model = " deepseek-flash ",
            apiKey = "  sk-abc  "
        ).normalized()
        assertEquals("https://api.deepseek.com", c.baseUrl)
        assertEquals("deepseek-flash", c.model)
        assertEquals("sk-abc", c.apiKey)
    }

    @Test
    fun `非 https 地址被拒绝`() {
        assertNotNull(AiConfig.validateBaseUrl("http://api.deepseek.com"))
        assertNotNull(AiConfig.validateBaseUrl("ftp://api.deepseek.com"))
        assertNotNull(AiConfig.validateBaseUrl("api.deepseek.com"))
        assertNotNull(AiConfig.validateBaseUrl(""))
        assertNotNull(AiConfig.validateBaseUrl("https://"))
    }

    @Test
    fun `https 地址通过`() {
        assertNull(AiConfig.validateBaseUrl("https://api.deepseek.com"))
        assertNull(AiConfig.validateBaseUrl("https://open.bigmodel.cn/api/paas/v4"))
        assertNull(AiConfig.validateBaseUrl("https://api.orcarouter.ai/v1/"))
    }

    @Test
    fun `地址里不能有空格和用户名密码`() {
        assertNotNull(AiConfig.validateBaseUrl("https://api.deepseek.com/a b"))
        assertNotNull(AiConfig.validateBaseUrl("https://user:pass@api.deepseek.com"))
    }

    @Test
    fun `只有本机回环地址允许 http`() {
        assertNull(AiConfig.validateBaseUrl("http://127.0.0.1:8080/v1"))
        assertNull(AiConfig.validateBaseUrl("http://localhost:8080"))
        // 局域网和公网的 http 仍然不行（防止 Key 明文上网）
        assertNotNull(AiConfig.validateBaseUrl("http://192.168.1.10:8080"))
        assertNotNull(AiConfig.validateBaseUrl("http://api.deepseek.com"))
    }

    @Test
    fun `缺 key 时提示去设置`() {
        val p = AiConfig().problem()
        assertNotNull(p)
        assertTrue(p!!.contains("API Key"))
    }

    @Test
    fun `缺地址时先提示地址`() {
        val p = AiConfig(baseUrl = "", apiKey = "sk-1").problem()
        assertNotNull(p)
        assertTrue(p!!.contains("接口地址"))
    }

    @Test
    fun `地址不合法时提示 https`() {
        val p = AiConfig(baseUrl = "http://api.deepseek.com", apiKey = "sk-1").problem()
        assertNotNull(p)
        assertTrue(p!!.contains("https://"))
    }

    @Test
    fun `缺模型名时提示模型名`() {
        val p = AiConfig(model = "", apiKey = "sk-1").problem()
        assertNotNull(p)
        assertTrue(p!!.contains("模型名"))
    }

    @Test
    fun `填齐后没有配置问题`() {
        val c = AiConfig(apiKey = "sk-123")
        assertNull(c.problem())
    }

    @Test
    fun `配置提示里不会出现 Key 本身`() {
        val c = AiConfig(apiKey = "sk-secret-123")
        assertNull(c.problem())
        assertFalse(c.problem().orEmpty().contains("sk-secret"))
    }

    @Test
    fun `切换预设会替换地址和模型但保留 Key`() {
        val c = AiConfig(apiKey = "sk-x").selecting(AiProvider.ZHIPU)
        assertEquals("zhipu", c.providerId)
        assertEquals("https://open.bigmodel.cn/api/paas/v4", c.baseUrl)
        assertEquals("glm-4.7-flash", c.model)
        assertEquals("sk-x", c.apiKey)
    }

    @Test
    fun `切到自定义会保留已填的地址和模型`() {
        val c = AiConfig(apiKey = "sk-x").selecting(AiProvider.ZHIPU).selecting(AiProvider.CUSTOM)
        assertEquals("custom", c.providerId)
        assertEquals("https://open.bigmodel.cn/api/paas/v4", c.baseUrl)
        assertEquals("glm-4.7-flash", c.model)
        assertFalse(c.disableThinking)
    }

    @Test
    fun `未知的预设 id 当作自定义`() {
        val c = AiConfig(providerId = "nope")
        assertEquals(AiProvider.CUSTOM, c.provider)
        assertEquals("custom", c.normalized().providerId)
        assertFalse(c.disableThinking)
    }

    @Test
    fun `只有内置的 DeepSeek 和智谱预设才关思考`() {
        assertTrue(AiConfig().selecting(AiProvider.DEEPSEEK).disableThinking)
        assertTrue(AiConfig().selecting(AiProvider.ZHIPU).disableThinking)
        assertFalse(AiConfig().selecting(AiProvider.ORCAROUTER).disableThinking)
        assertFalse(AiConfig().selecting(AiProvider.CUSTOM).disableThinking)
        // 就算自定义时自己填的是 DeepSeek 的地址，也不发 thinking 字段（自定义平台不一定认）
        assertFalse(AiConfig(providerId = "custom", baseUrl = "https://api.deepseek.com").disableThinking)
    }
}
