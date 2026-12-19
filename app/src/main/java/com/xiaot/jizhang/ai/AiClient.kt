package com.xiaot.jizhang.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 调 AI 失败时抛这个错。message 是已经翻译好的、可以直接给用户看的中文。
 * code 是 HTTP 状态码（网络层失败时为 null）。
 */
class AiFailure(message: String, val code: Int? = null) : Exception(message)

/**
 * 「问 AI 一句话，拿回它的回答正文」。做成接口是为了测试时可以换成假的。
 */
interface AiGateway {
    /**
     * 普通记账请求：返回 AI 回复的正文（应该是一段 JSON）。
     * images 是随这句话一起发去的图片（可能没有）。
     */
    suspend fun complete(
        config: AiConfig,
        systemPrompt: String,
        userText: String,
        images: List<AiImage> = emptyList()
    ): String

    /** 测试连接：发一个很小的请求，成功返回模型回复，失败抛 [AiFailure] */
    suspend fun ping(config: AiConfig): String
}

/**
 * 真正走网络的实现（需求 19）。
 *
 * 【硬性约束】这是全 App 里唯一会联网的地方，而且只会在用户点「发送 / 测试连接 / 确认入账」时调用。
 * - 只用 JDK 自带的 HttpURLConnection，不引入任何网络库
 * - 地址必须是 https（validateBaseUrl），并且禁止自动跟随重定向
 * - API Key 只放在请求头里，不放进 URL、不写日志、不出现在任何错误提示里
 */
class HttpAiGateway(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000,
    private val opener: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) : AiGateway {

    override suspend fun complete(
        config: AiConfig,
        systemPrompt: String,
        userText: String,
        images: List<AiImage>
    ): String =
        withContext(Dispatchers.IO) {
            val c = config.normalized()
            AiConfig.validateBaseUrl(c.baseUrl)?.let { throw AiFailure(it) }
            c.problem()?.let { throw AiFailure(it) }
            val raw = postChat(c) { useResponseFormat ->
                AiPrompt.buildRequestBody(c, systemPrompt, userText, useResponseFormat = useResponseFormat, images = images)
            }
            AiResponseParser.parseCompletion(raw)
        }

    override suspend fun ping(config: AiConfig): String = withContext(Dispatchers.IO) {
        val c = config.normalized()
        AiConfig.validateBaseUrl(c.baseUrl)?.let { throw AiFailure(it) }
        c.problem()?.let { throw AiFailure(it) }
        val raw = postChat(c) { useResponseFormat ->
            AiPrompt.buildPingRequestBody(c, useResponseFormat = useResponseFormat)
        }
        try {
            AiResponseParser.parseCompletion(raw)
        } catch (e: AiParseException) {
            // 能连上，但对方回的不是 AI 回答的格式（例如地址填成了网页地址）
            throw AiFailure("服务器有回应，但返回的内容不像 AI 的回答，请检查接口地址和模型名")
        }
    }

    private data class Response(val code: Int, val body: String)

    /**
     * 发请求。如果带了 response_format 被平台以 400 拒绝，就去掉它再试一次
     * （有些 OpenAI 兼容平台不支持 response_format json_object）。
     */
    private fun postChat(config: AiConfig, build: (Boolean) -> String): String {
        val first = postOnce(config, build(true))
        if (first.code in 200..299) return first.body
        if (first.code == 400) {
            val second = postOnce(config, build(false))
            if (second.code in 200..299) return second.body
            throw failureFor(400)
        }
        throw failureFor(first.code)
    }

    private fun postOnce(config: AiConfig, body: String): Response {
        val url = try {
            URL(config.endpoint())
        } catch (e: Exception) {
            throw AiFailure("接口地址不对，请到 AI 设置里检查")
        }
        var conn: HttpURLConnection? = null
        try {
            conn = opener(url)
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.useCaches = false
            conn.instanceFollowRedirects = false   // 不自动跳转，防止把 Key 带到别的地址去
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Response(code, text)
        } catch (e: AiFailure) {
            throw e
        } catch (e: IOException) {
            // 没网、超时、DNS 失败、TLS 失败、连接被拒……统一按「网络连不上」处理
            throw AiFailure(MSG_NETWORK)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    companion object {
        const val MSG_NETWORK = "网络连不上，检查一下网络"
        const val MSG_KEY = "API Key 不对，请到设置里检查"
        const val MSG_BALANCE = "DeepSeek 账户余额不足，请到官网充值"
        const val MSG_RATE = "请求太频繁了，等几秒再试"
        const val MSG_BUSY = "AI 服务暂时繁忙，稍后再试"
        const val MSG_TIMEOUT = "AI 响应有点慢，稍后再试"

        /** 把 HTTP 状态码翻译成给用户看的原因 */
        fun failureFor(code: Int): AiFailure = when (code) {
            401, 403 -> AiFailure(MSG_KEY, code)
            402 -> AiFailure(MSG_BALANCE, code)
            404 -> AiFailure("接口地址不对（404），请检查 AI 设置里的地址", code)
            408 -> AiFailure(MSG_TIMEOUT, code)
            429 -> AiFailure(MSG_RATE, code)
            in 300..399 -> AiFailure("接口地址发生了跳转，请检查 AI 设置里的地址", code)
            in 500..599 -> AiFailure(MSG_BUSY, code)
            else -> AiFailure("请求没成功（$code），请检查 AI 设置后重试", code)
        }
    }
}
