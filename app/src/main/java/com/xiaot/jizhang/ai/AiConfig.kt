package com.xiaot.jizhang.ai

import java.net.URI

/**
 * AI 服务商预设（需求 19 · AI 记账）。
 *
 * 「预设」只帮你把「接口地址 + 模型名」填好，填完以后仍然可以手动改。
 * disableThinking：只有 DeepSeek / 智谱的预设才附带 {"thinking":{"type":"disabled"}}，
 * 别家平台不认这个字段，发了可能被拒（400）。
 */
enum class AiProvider(
    val id: String,
    val label: String,
    val shortLabel: String,
    val baseUrl: String,
    val model: String,
    val disableThinking: Boolean
) {
    DEEPSEEK(
        id = "deepseek",
        label = "DeepSeek 官方",
        shortLabel = "DeepSeek",
        baseUrl = "https://api.deepseek.com",
        model = "deepseek-flash",
        disableThinking = true
    ),
    ZHIPU(
        id = "zhipu",
        label = "智谱 GLM-4.7-Flash（免费）",
        shortLabel = "智谱",
        baseUrl = "https://open.bigmodel.cn/api/paas/v4",
        model = "glm-4.7-flash",
        disableThinking = true
    ),
    ORCAROUTER(
        id = "orcarouter",
        label = "OrcaRouter · DeepSeek 免费版（需代理）",
        shortLabel = "OrcaRouter",
        baseUrl = "https://api.orcarouter.ai/v1",
        model = "deepseek/deepseek-v4.1-flash-1214-free",
        disableThinking = false
    ),
    CUSTOM(
        id = "custom",
        label = "自定义（其它 OpenAI 兼容平台）",
        shortLabel = "自定义",
        baseUrl = "",
        model = "",
        disableThinking = false
    );

    companion object {
        /** 找不到就当「自定义」，不崩 */
        fun byId(id: String?): AiProvider? = entries.firstOrNull { it.id == id }
    }
}

/**
 * AI 接入配置（只存在本机设置表里，不打日志、不导出）。
 */
data class AiConfig(
    val providerId: String = AiProvider.DEEPSEEK.id,
    val baseUrl: String = AiProvider.DEEPSEEK.baseUrl,
    val model: String = AiProvider.DEEPSEEK.model,
    val apiKey: String = ""
) {
    val provider: AiProvider
        get() = AiProvider.byId(providerId) ?: AiProvider.CUSTOM

    /** 是否附带关思考的字段（只认内置预设，自定义不发） */
    val disableThinking: Boolean
        get() = AiProvider.byId(providerId)?.disableThinking == true

    /** 去掉首尾空白、末尾多余的斜杠 */
    fun normalized(): AiConfig = copy(
        providerId = provider.id,
        baseUrl = baseUrl.trim().trimEnd('/'),
        model = model.trim(),
        apiKey = apiKey.trim()
    )

    /** 真正的请求地址：{baseUrl}/chat/completions */
    fun endpoint(): String {
        val base = normalized().baseUrl
        return if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
    }

    /**
     * 切换服务商预设：选内置预设会自动把地址和模型名换成它的默认值；
     * 选「自定义」时保留当前填的内容，方便接着改。
     */
    fun selecting(provider: AiProvider): AiConfig =
        if (provider == AiProvider.CUSTOM) {
            copy(providerId = provider.id)
        } else {
            copy(providerId = provider.id, baseUrl = provider.baseUrl, model = provider.model)
        }

    /**
     * 配置能不能用来发请求。能就返回 null，不能返回给人看的原因。
     * 【注意】提示里绝不能出现 Key 本身。
     */
    fun problem(): String? {
        val c = normalized()
        if (c.baseUrl.isBlank()) return "还没填接口地址，请先到 AI 设置里填好"
        validateBaseUrl(c.baseUrl)?.let { return it }
        if (c.model.isBlank()) return "还没填模型名，请先到 AI 设置里填好"
        if (c.apiKey.isBlank()) return "还没填 API Key，请先到 AI 设置里填好"
        return null
    }

    companion object {
        /**
         * 接口地址必须是 https:// 开头。
         * 唯一的例外是本机回环地址（只给自动化测试的假服务器用）。
         */
        fun validateBaseUrl(raw: String): String? {
            val s = raw.trim()
            if (s.isEmpty()) return "接口地址不能为空"
            if (s.any { it.isWhitespace() }) return "接口地址里不能有空格"
            val uri: URI = try {
                URI(s)
            } catch (e: Exception) {
                return "接口地址格式不对，要以 https:// 开头"
            }
            val scheme = uri.scheme?.lowercase()
            val host = uri.host
            if (host.isNullOrBlank()) return "接口地址格式不对，要以 https:// 开头"
            if (uri.userInfo != null) return "接口地址里不要带用户名或密码"
            val local = host.equals("127.0.0.1", ignoreCase = true) || host.equals("localhost", ignoreCase = true)
            if (scheme != "https" && !(scheme == "http" && local)) {
                return "接口地址要以 https:// 开头"
            }
            return null
        }
    }
}
