package com.xiaot.jizhang.ai

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 需求 19 · 真正走网络的实现 [HttpAiGateway]。
 *
 * 在本机起一个极简的假 AI 服务器（JDK 自带的 ServerSocket，监听 127.0.0.1 的随机端口），检查：
 * 请求发到哪、带没带鉴权头、请求体长什么样、各种 HTTP 错误码翻译成什么中文提示、
 * 平台不认 response_format 时会不会自动重试、会不会把 Key 泄露进提示里。
 * 全程不连外网。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiHttpTest {

    private data class Req(
        val method: String,
        val path: String,
        val authorization: String?,
        val contentType: String?,
        val accept: String?,
        val body: String
    )

    private data class Resp(val code: Int, val body: String)

    private lateinit var serverSocket: ServerSocket
    private lateinit var baseUrl: String
    private var port: Int = 0
    private val received = CopyOnWriteArrayList<Req>()
    private val pool = Executors.newCachedThreadPool()
    @Volatile
    private var responder: (Req) -> Resp = { Resp(200, completion("""{"reply":"好","items":[]}""")) }

    private val key = "sk-test-key-abc123"
    private val config = AiConfig(
        providerId = "custom",
        baseUrl = "https://placeholder.invalid/v1",
        model = "test-model",
        apiKey = key
    )

    private fun localConfig(providerId: String = "custom") =
        AiConfig(providerId = providerId, baseUrl = baseUrl, model = "test-model", apiKey = key)

    @Before
    fun setUp() {
        received.clear()
        serverSocket = ServerSocket()
        serverSocket.reuseAddress = true
        serverSocket.bind(InetSocketAddress("127.0.0.1", 0))
        port = serverSocket.localPort
        baseUrl = "http://127.0.0.1:$port/v1"
        pool.execute {
            while (!serverSocket.isClosed) {
                val socket = try {
                    serverSocket.accept()
                } catch (e: Exception) {
                    break
                }
                pool.execute { runCatching { handle(socket) } }
            }
        }
    }

    @After
    fun tearDown() {
        runCatching { serverSocket.close() }
        pool.shutdownNow()
    }

    // ==================== 极简 HTTP 服务器 ====================

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("ISO-8859-1")
            if (b == '\n'.code) {
                val s = out.toString("ISO-8859-1")
                return s.substring(0, s.length - 1)
            }
            out.write(b)
        }
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 5000
            val input = s.getInputStream()
            val output = s.getOutputStream()
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1].substringBefore("?")
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val len = headers["content-length"]?.toIntOrNull() ?: 0
            val buf = ByteArray(len)
            var read = 0
            while (read < len) {
                val n = input.read(buf, read, len - read)
                if (n < 0) break
                read += n
            }
            val req = Req(
                method = method,
                path = path,
                authorization = headers["authorization"],
                contentType = headers["content-type"],
                accept = headers["accept"],
                body = String(buf, 0, read, Charsets.UTF_8)
            )
            received.add(req)
            val resp = responder(req)
            val bytes = resp.body.toByteArray(Charsets.UTF_8)
            val reason = when (resp.code) {
                200 -> "OK"
                302 -> "Found"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                402 -> "Payment Required"
                403 -> "Forbidden"
                404 -> "Not Found"
                408 -> "Request Timeout"
                418 -> "I'm a teapot"
                429 -> "Too Many Requests"
                500 -> "Internal Server Error"
                502 -> "Bad Gateway"
                503 -> "Service Unavailable"
                else -> "Status"
            }
            val head = buildString {
                append("HTTP/1.1 ").append(resp.code).append(' ').append(reason).append("\r\n")
                append("Content-Type: application/json; charset=utf-8\r\n")
                append("Content-Length: ").append(bytes.size).append("\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(head.toByteArray(Charsets.US_ASCII))
            output.write(bytes)
            output.flush()
        }
    }

    private fun completion(content: String): String {
        val msg = JSONObject().put("role", "assistant").put("content", content)
        val choice = JSONObject().put("index", 0).put("message", msg)
        return JSONObject().put("id", "fake").put("choices", JSONArray().put(choice)).toString()
    }

    private fun gateway(readTimeoutMs: Int = 5000) =
        HttpAiGateway(connectTimeoutMs = 3000, readTimeoutMs = readTimeoutMs)

    private fun expectFailure(block: suspend () -> Unit): AiFailure {
        try {
            runBlocking { block() }
        } catch (e: AiFailure) {
            return e
        }
        fail("应该抛 AiFailure")
        throw AssertionError()
    }

    /** 记账请求的「回复不是 AI 格式」由 AiParseException 表示，控制器会转成「没听懂，换个说法再试一次」 */
    private fun expectParseFailure(block: suspend () -> Unit): AiParseException {
        try {
            runBlocking { block() }
        } catch (e: AiParseException) {
            return e
        }
        fail("应该抛 AiParseException")
        throw AssertionError()
    }

    // ==================== 正常请求 ====================

    @Test
    fun `complete 发 POST 到 chat-completions 带鉴权头和规范请求体`() {
        val content = """{"reply":"好嘞","items":[{"type":"expense","amount":"25","category":"餐饮","note":"午饭","date":"2026-12-19"}]}"""
        responder = { Resp(200, completion(content)) }

        val out = runBlocking { gateway().complete(localConfig(), "系统提示词", "午饭25") }
        assertEquals(content, out)

        val req = received.single()
        assertEquals("POST", req.method)
        assertEquals("/v1/chat/completions", req.path)
        assertEquals("Bearer $key", req.authorization)
        assertTrue(req.contentType!!.startsWith("application/json"))
        assertTrue(req.accept!!.contains("application/json"))

        val body = JSONObject(req.body)
        assertEquals("test-model", body.getString("model"))
        assertFalse(body.getBoolean("stream"))
        assertEquals(1024, body.getInt("max_tokens"))
        assertEquals("json_object", body.getJSONObject("response_format").getString("type"))
        val msgs = body.getJSONArray("messages")
        assertEquals(2, msgs.length())
        assertEquals("system", msgs.getJSONObject(0).getString("role"))
        assertEquals("系统提示词", msgs.getJSONObject(0).getString("content"))
        assertEquals("user", msgs.getJSONObject(1).getString("role"))
        assertEquals("午饭25", msgs.getJSONObject(1).getString("content"))
        // 自定义平台：不发 thinking 字段
        assertFalse(body.has("thinking"))
        // 请求体里绝不能有 Key（Key 只在请求头）
        assertFalse(req.body.contains(key))
    }

    @Test
    fun `DeepSeek 官方预设的请求体带关思考字段_自定义平台不带`() {
        responder = { Resp(200, completion("""{"reply":"好","items":[]}""")) }
        val gw = gateway()
        runBlocking { gw.complete(localConfig("deepseek"), "s", "u") }
        runBlocking { gw.complete(localConfig("zhipu"), "s", "u") }
        runBlocking { gw.complete(localConfig("orcarouter"), "s", "u") }
        assertEquals(3, received.size)

        val ds = JSONObject(received[0].body)
        assertEquals("disabled", ds.getJSONObject("thinking").getString("type"))
        val zp = JSONObject(received[1].body)
        assertEquals("disabled", zp.getJSONObject("thinking").getString("type"))
        val orca = JSONObject(received[2].body)
        assertFalse(orca.has("thinking"))
        assertEquals("json_object", orca.getJSONObject("response_format").getString("type"))
    }

    @Test
    fun `ping 成功时返回模型回复_请求很小`() {
        responder = { Resp(200, completion("""{"ok":true}""")) }
        val out = runBlocking { gateway().ping(localConfig()) }
        assertEquals("""{"ok":true}""", out)
        val req = received.single()
        assertEquals("/v1/chat/completions", req.path)
        val body = JSONObject(req.body)
        assertEquals(32, body.getInt("max_tokens"))
        assertEquals("test-model", body.getString("model"))
        // 按 DeepSeek JSON 模式的要求，提示词里要有 json 字样
        val sys = body.getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(sys.contains("json"))
    }

    // ==================== 错误码翻译 ====================

    @Test
    fun `401 和 403 翻译成 Key 不对_提示里不出现 Key`() {
        for (code in listOf(401, 403)) {
            responder = { Resp(code, """{"error":{"message":"invalid api key $key"}}""") }
            val e = expectFailure { gateway().complete(localConfig(), "s", "u") }
            assertEquals(code, e.code)
            assertEquals(HttpAiGateway.MSG_KEY, e.message)
            assertFalse(e.message!!.contains(key))
        }
    }

    @Test
    fun `各种 HTTP 状态码都有看得懂的中文提示`() {
        val cases = listOf(
            402 to HttpAiGateway.MSG_BALANCE,
            408 to HttpAiGateway.MSG_TIMEOUT,
            429 to HttpAiGateway.MSG_RATE,
            500 to HttpAiGateway.MSG_BUSY,
            502 to HttpAiGateway.MSG_BUSY,
            503 to HttpAiGateway.MSG_BUSY,
            404 to "接口地址不对（404），请检查 AI 设置里的地址",
            418 to "请求没成功（418），请检查 AI 设置后重试"
        )
        for ((code, expected) in cases) {
            responder = { Resp(code, """{"error":{"message":"boom $key"}}""") }
            val e = expectFailure { gateway().complete(localConfig(), "s", "u") }
            assertEquals("状态码 $code", code, e.code)
            assertEquals("状态码 $code 的提示", expected, e.message)
            assertFalse(e.message!!.contains(key))
        }
    }

    @Test
    fun `301 重定向不会自动跟随_提示检查地址且Key不会被带到新地址`() {
        responder = { Resp(302, "") }
        val e = expectFailure { gateway().complete(localConfig(), "s", "u") }
        assertEquals(302, e.code)
        assertEquals("接口地址发生了跳转，请检查 AI 设置里的地址", e.message)
        assertEquals(1, received.size)
    }

    @Test
    fun `400 时去掉 response_format 重试一次_第二次成功`() {
        responder = { req ->
            if (JSONObject(req.body).has("response_format")) Resp(400, """{"error":{"message":"response_format is not supported"}}""")
            else Resp(200, completion("""{"reply":"重试成功","items":[]}"""))
        }
        val out = runBlocking { gateway().complete(localConfig(), "s", "午饭25") }
        assertEquals("""{"reply":"重试成功","items":[]}""", out)
        assertEquals(2, received.size)
        val first = JSONObject(received[0].body)
        val second = JSONObject(received[1].body)
        assertTrue(first.has("response_format"))
        assertFalse(second.has("response_format"))
        // 除了 response_format，其它内容两次一模一样
        assertTrue(first.getString("model") == second.getString("model"))
        assertEquals(first.getJSONArray("messages").toString(), second.getJSONArray("messages").toString())
        assertEquals(first.getInt("max_tokens"), second.getInt("max_tokens"))
        // 重试时仍然带鉴权头
        assertEquals("Bearer $key", received[1].authorization)
    }

    @Test
    fun `400 重试后还是失败时给出400提示`() {
        responder = { Resp(400, """{"error":{"message":"bad request"}}""") }
        val e = expectFailure { gateway().complete(localConfig(), "s", "u") }
        assertEquals(400, e.code)
        assertEquals("请求没成功（400），请检查 AI 设置后重试", e.message)
        assertEquals(2, received.size)
    }

    @Test
    fun `ping 时同样支持去掉 response_format 重试`() {
        val n = AtomicInteger(0)
        responder = { req ->
            if (n.getAndIncrement() == 0) Resp(400, "bad") else Resp(200, completion("""{"ok":true}"""))
        }
        val out = runBlocking { gateway().ping(localConfig()) }
        assertEquals("""{"ok":true}""", out)
        assertEquals(2, received.size)
        assertEquals(32, JSONObject(received[1].body).getInt("max_tokens"))
        assertFalse(JSONObject(received[1].body).has("response_format"))
    }

    // ==================== 返回内容 / 网络 / 配置 ====================

    @Test
    fun `返回了网页或垃圾内容时_complete 报换个说法_ping 提示检查地址`() {
        responder = { Resp(200, "<html><body>欢迎访问我的网站</body></html>") }
        val e1 = expectParseFailure { gateway().complete(localConfig(), "s", "u") }
        assertEquals(AiResponseParser.MSG, e1.message)

        val e2 = expectFailure { gateway().ping(localConfig()) }
        assertEquals("服务器有回应，但返回的内容不像 AI 的回答，请检查接口地址和模型名", e2.message)
    }

    @Test
    fun `返回 200 但 choices 里 content 为空时按解析失败处理`() {
        responder = { Resp(200, """{"choices":[{"message":{"role":"assistant","content":""}}]}""") }
        val e = expectParseFailure { gateway().complete(localConfig(), "s", "u") }
        assertEquals(AiResponseParser.MSG, e.message)
    }

    @Test
    fun `服务器连不上时报网络错误`() {
        val ss = ServerSocket(0)
        val deadPort = ss.localPort
        ss.close()
        val dead = AiConfig(providerId = "custom", baseUrl = "http://127.0.0.1:$deadPort/v1", model = "m", apiKey = key)
        // 配置本身是合法的（本机回环地址允许 http），但端口已经关了 → 连接被拒绝，走 IOException 分支
        assertNull(AiConfig.validateBaseUrl(dead.baseUrl))
        val e = expectFailure { gateway().complete(dead, "s", "u") }
        assertEquals(HttpAiGateway.MSG_NETWORK, e.message)
        assertNull(e.code)
        val e2 = expectFailure { gateway().ping(dead) }
        assertEquals(HttpAiGateway.MSG_NETWORK, e2.message)
        assertNull(e2.code)
    }

    @Test
    fun `配置不完整或地址不是 https 时直接报错_不发任何请求`() {
        val gw = gateway()
        val noKey = localConfig().copy(apiKey = "")
        val e1 = expectFailure { gw.complete(noKey, "s", "u") }
        assertEquals("还没填 API Key，请先到 AI 设置里填好", e1.message)

        val noModel = localConfig().copy(model = "  ")
        val e2 = expectFailure { gw.complete(noModel, "s", "u") }
        assertEquals("还没填模型名，请先到 AI 设置里填好", e2.message)

        val plainHttp = AiConfig(providerId = "custom", baseUrl = "http://example.com/v1", model = "m", apiKey = key)
        val e3 = expectFailure { gw.complete(plainHttp, "s", "u") }
        assertEquals("接口地址要以 https:// 开头", e3.message)

        val noKeyPing = expectFailure { gw.ping(noKey) }
        assertEquals("还没填 API Key，请先到 AI 设置里填好", noKeyPing.message)

        val noKeyAtAll = AiConfig(providerId = "custom", baseUrl = "", model = "", apiKey = "")
        val e4 = expectFailure { gw.complete(noKeyAtAll, "s", "u") }
        assertNotNull(e4.message)
        assertTrue(e4.message!!.contains("接口地址"))

        assertTrue("配置就不对时不应该发出任何网络请求", received.isEmpty())
    }

    @Test
    fun `自定义地址末尾带斜杠或已经写了 chat-completions 都能正确拼地址`() {
        responder = { Resp(200, completion("""{"reply":"好","items":[]}""")) }
        val gw = gateway()
        val root = "http://127.0.0.1:$port"
        runBlocking { gw.complete(localConfig().copy(baseUrl = "$root/v1/"), "s", "u") }
        runBlocking { gw.complete(localConfig().copy(baseUrl = "$root/v1/chat/completions"), "s", "u") }
        assertEquals(listOf("/v1/chat/completions", "/v1/chat/completions"), received.map { it.path })
    }
}
