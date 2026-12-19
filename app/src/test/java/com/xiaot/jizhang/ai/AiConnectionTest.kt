package com.xiaot.jizhang.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.util.PhotoStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 需求 19 ·「AI 记账设置」里的「测试连接」：
 * 成功返回 null；失败返回能看懂的原因；配置本身有问题时在本地就挡下、不发请求；
 * 测试连接不会动到已有的对话和账目。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiConnectionTest {

    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var store: AiSettingsStore
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, PhotoStore(ctx)) { 1_700_000_000_000L }
        runBlocking { repo.ensureSeeded() }
        store = AiSettingsStore(repo)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private class PingGateway(@Volatile var onPing: suspend (AiConfig) -> String = { "pong" }) : AiGateway {
        val pings = CopyOnWriteArrayList<AiConfig>()
        override suspend fun complete(
            config: AiConfig,
            systemPrompt: String,
            userText: String,
            images: List<AiImage>
        ): String =
            error("测试连接不应该走对话接口")

        override suspend fun ping(config: AiConfig): String {
            pings.add(config)
            return onPing(config)
        }
    }

    private val good = AiConfig(providerId = "custom", baseUrl = "https://example.com/v1", model = "test-model", apiKey = "sk-test-123")

    private fun controller(gw: PingGateway) = AiChatController(gw, repo, store, { LocalDate.of(2026, 12, 19) }, scope)

    @Test
    fun `测试连接成功返回 null 并且真的调了 ping`() = runBlocking {
        val gw = PingGateway()
        val c = controller(gw)
        val err = c.testConnection(good)
        assertNull(err)
        assertEquals(1, gw.pings.size)
    }

    @Test
    fun `测试连接把配置去掉首尾空白和末尾斜杠后再发出去`() = runBlocking {
        val gw = PingGateway()
        val c = controller(gw)
        val messy = good.copy(baseUrl = "  https://example.com/v1///  ", model = "  test-model  ", apiKey = "  sk-test-123  ")
        assertNull(c.testConnection(messy))
        val sent = gw.pings.single()
        assertEquals("https://example.com/v1", sent.baseUrl)
        assertEquals("test-model", sent.model)
        assertEquals("sk-test-123", sent.apiKey)
    }

    @Test
    fun `接口报 Key 不对时把原因原样带回来`() = runBlocking {
        val gw = PingGateway { throw AiFailure(HttpAiGateway.MSG_KEY, 401) }
        val c = controller(gw)
        assertEquals(HttpAiGateway.MSG_KEY, c.testConnection(good))
    }

    @Test
    fun `接口报余额不足时把原因原样带回来`() = runBlocking {
        val gw = PingGateway { throw AiFailure(HttpAiGateway.MSG_BALANCE, 402) }
        assertEquals(HttpAiGateway.MSG_BALANCE, controller(gw).testConnection(good))
    }

    @Test
    fun `网络连不上时把原因原样带回来`() = runBlocking {
        val gw = PingGateway { throw AiFailure(HttpAiGateway.MSG_NETWORK) }
        assertEquals(HttpAiGateway.MSG_NETWORK, controller(gw).testConnection(good))
    }

    @Test
    fun `网关抛了没见过的异常时给一句笼统的失败提示`() = runBlocking {
        val gw = PingGateway { throw IllegalStateException("boom") }
        assertEquals("连接失败，请稍后再试", controller(gw).testConnection(good))
    }

    @Test
    fun `没填 Key 时本地就挡下 不会发请求`() = runBlocking {
        val gw = PingGateway()
        val err = controller(gw).testConnection(good.copy(apiKey = ""))
        assertNotNull(err)
        assertTrue(err!!.contains("API Key"))
        assertEquals(0, gw.pings.size)
    }

    @Test
    fun `没填模型名时本地就挡下 不会发请求`() = runBlocking {
        val gw = PingGateway()
        val err = controller(gw).testConnection(good.copy(model = "  "))
        assertNotNull(err)
        assertTrue(err!!.contains("模型"))
        assertEquals(0, gw.pings.size)
    }

    @Test
    fun `地址不是 https 时本地就挡下 不会发请求`() = runBlocking {
        val gw = PingGateway()
        val err = controller(gw).testConnection(good.copy(baseUrl = "http://example.com/v1"))
        assertNotNull(err)
        assertEquals(0, gw.pings.size)
    }

    @Test
    fun `测试连接不会改动对话状态 也不会写进账本`() = runBlocking {
        val gw = PingGateway { throw AiFailure(HttpAiGateway.MSG_KEY) }
        val c = controller(gw)
        val before = c.state.value
        val countBefore = repo.countInLedger(1L)
        c.testConnection(good)
        assertEquals(before, c.state.value)
        assertEquals(countBefore, repo.countInLedger(1L))
    }
}
