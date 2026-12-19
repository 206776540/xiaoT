package com.xiaot.jizhang.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 需求 19 · 解析 AI 回复：正常 JSON、被 Markdown 包住、各种残缺和乱码。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiResponseParserTest {

    private fun completion(content: String): String =
        """{"id":"abc","choices":[{"index":0,"message":{"role":"assistant","content":${org.json.JSONObject.quote(content)}}}]}"""

    private fun expectFail(block: () -> Unit): AiParseException {
        try {
            block()
        } catch (e: AiParseException) {
            return e
        }
        fail("应该抛 AiParseException")
        throw AssertionError()
    }

    @Test
    fun `标准回复能解析出回执和一笔账`() {
        val body = completion(
            """{"reply":"好嘞，记下了","items":[{"type":"expense","amount":"437.4","category":"餐饮","note":"请朋友吃饭","date":"2026-12-13"}]}"""
        )
        val r = AiResponseParser.parse(body)
        assertEquals("好嘞，记下了", r.reply)
        assertEquals(1, r.items.size)
        val it = r.items[0]
        assertEquals("expense", it.type)
        assertEquals("437.4", it.amount)
        assertEquals("餐饮", it.category)
        assertEquals("请朋友吃饭", it.note)
        assertEquals("2026-12-13", it.date)
    }

    @Test
    fun `一句话拆成多笔账`() {
        val body = completion(
            """{"reply":"记下两笔","items":[
              {"type":"expense","amount":"35","category":"餐饮","note":"午饭","date":"2026-12-19"},
              {"type":"expense","amount":"8","category":"交通","note":"地铁","date":"2026-12-19"}
            ]}"""
        )
        val r = AiResponseParser.parse(body)
        assertEquals(2, r.items.size)
        assertEquals("午饭", r.items[0].note)
        assertEquals("地铁", r.items[1].note)
    }

    @Test
    fun `收入也能解析`() {
        val r = AiResponseParser.parse(
            completion("""{"reply":"收到","items":[{"type":"income","amount":8000,"category":"工资","note":"发工资","date":"2026-12-15"}]}""")
        )
        assertEquals("income", r.items[0].type)
        assertEquals("8000", r.items[0].amount)
    }

    @Test
    fun `金额是数字时统一转成字符串`() {
        val r = AiResponseParser.parse(
            completion("""{"reply":"好","items":[{"type":"expense","amount":437.40,"category":"餐饮","note":"","date":"2026-12-13"}]}""")
        )
        assertEquals("437.4", r.items[0].amount)
        val r2 = AiResponseParser.parse(
            completion("""{"reply":"好","items":[{"type":"expense","amount":28,"category":"餐饮","note":"","date":"2026-12-13"}]}""")
        )
        assertEquals("28", r2.items[0].amount)
    }

    @Test
    fun `金额缺失或为 null 时保持 null`() {
        val r = AiResponseParser.parse(
            completion("""{"reply":"多少钱呀","items":[{"type":"expense","amount":null,"category":"餐饮","note":"吃饭","date":"2026-12-13"}]}""")
        )
        assertNull(r.items[0].amount)
        val r2 = AiResponseParser.parse(
            completion("""{"reply":"多少钱呀","items":[{"type":"expense","category":"餐饮"}]}""")
        )
        assertNull(r2.items[0].amount)
        assertNull(r2.items[0].date)
        assertNull(r2.items[0].note)
    }

    @Test
    fun `数字金额不会出现科学计数法或多余的零`() {
        val r = AiResponseParser.parse(
            completion("""{"reply":"好","items":[{"type":"expense","amount":100.50,"category":"餐饮"},{"type":"expense","amount":0.01,"category":"餐饮"}]}""")
        )
        assertEquals("100.5", r.items[0].amount)
        assertEquals("0.01", r.items[1].amount)
    }

    @Test
    fun `items 为空表示没有账目`() {
        val r = AiResponseParser.parse(completion("""{"reply":"你好呀，我是记账小助手","items":[]}"""))
        assertEquals("你好呀，我是记账小助手", r.reply)
        assertTrue(r.items.isEmpty())
    }

    @Test
    fun `items 缺失也当作没有账目`() {
        val r = AiResponseParser.parse(completion("""{"reply":"好的"}"""))
        assertTrue(r.items.isEmpty())
        assertEquals("好的", r.reply)
    }

    @Test
    fun `reply 缺失时给一个兜底回复`() {
        val r = AiResponseParser.parse(completion("""{"items":[{"type":"expense","amount":"12","category":"餐饮"}]}"""))
        assertTrue(r.reply.isNotBlank())
        assertTrue(r.reply.contains("1"))
        val r2 = AiResponseParser.parse(completion("""{"items":[]}"""))
        assertTrue(r2.reply.isNotBlank())
    }

    @Test
    fun `内容被 json 代码块包住也能解析`() {
        val content = "```json\n{\"reply\":\"好了\",\"items\":[{\"type\":\"expense\",\"amount\":\"6\",\"category\":\"餐饮\",\"note\":\"早餐\",\"date\":\"2026-12-19\"}]}\n```"
        val r = AiResponseParser.parse(completion(content))
        assertEquals("好了", r.reply)
        assertEquals("6", r.items[0].amount)
    }

    @Test
    fun `内容前后带解释文字也能截出 json`() {
        val content = "好的，这是结果：{\"reply\":\"记好啦\",\"items\":[{\"type\":\"income\",\"amount\":\"100\",\"category\":\"红包\",\"note\":\"红包\",\"date\":\"2026-12-19\"}]} 希望有帮助"
        val r = AiResponseParser.parse(completion(content))
        assertEquals("记好啦", r.reply)
        assertEquals(1, r.items.size)
    }

    @Test
    fun `代码块没写 json 三个字母也行`() {
        val content = "```\n{\"reply\":\"好\",\"items\":[]}\n```"
        val r = AiResponseParser.parse(completion(content))
        assertEquals("好", r.reply)
    }

    @Test
    fun `HTTP 响应不是 JSON 时报错`() {
        val e = expectFail { AiResponseParser.parse("<html>502 Bad Gateway</html>") }
        assertEquals(AiResponseParser.MSG, e.message)
    }

    @Test
    fun `HTTP 响应没有 choices 时报错`() {
        val e = expectFail { AiResponseParser.parse("""{"error":{"message":"invalid key"}}""") }
        assertEquals(AiResponseParser.MSG, e.message)
    }

    @Test
    fun `choices 为空数组时报错`() {
        val e = expectFail { AiResponseParser.parse("""{"choices":[]}""") }
        assertEquals(AiResponseParser.MSG, e.message)
    }

    @Test
    fun `AI 回复为空字符串时报错`() {
        val body = """{"choices":[{"message":{"role":"assistant","content":""}}]}"""
        val e = expectFail { AiResponseParser.parse(body) }
        assertEquals(AiResponseParser.MSG, e.message)
    }

    @Test
    fun `AI 回复只有空白时报错`() {
        val e = expectFail { AiResponseParser.parse(completion("   \n  ")) }
        assertEquals(AiResponseParser.MSG, e.message)
    }

    @Test
    fun `AI 回复不是 JSON 时提示换个说法`() {
        val e = expectFail { AiResponseParser.parse(completion("今天天气不错，我不太明白你的意思")) }
        assertEquals("没听懂，换个说法再试一次", e.message)
    }

    @Test
    fun `items 不是数组时报错`() {
        val e = expectFail { AiResponseParser.parse(completion("""{"reply":"好","items":"没有"}""")) }
        assertEquals(AiResponseParser.MSG, e.message)
    }

    @Test
    fun `items 里混进不是对象的东西时报错`() {
        val e = expectFail { AiResponseParser.parse(completion("""{"reply":"好","items":["午饭20"]}""")) }
        assertEquals(AiResponseParser.MSG, e.message)
    }

    @Test
    fun `字段是对象而不是文字时当作缺失而不是崩掉`() {
        val r = AiResponseParser.parse(
            completion("""{"reply":"好","items":[{"type":{"x":1},"amount":[1],"category":123,"note":null,"date":false}]}""")
        )
        assertEquals(1, r.items.size)
        assertNull(r.items[0].type)
        assertNull(r.items[0].amount)
        assertEquals("123", r.items[0].category)
        assertNull(r.items[0].note)
        assertEquals("false", r.items[0].date)
    }

    @Test
    fun `内容分片的数组格式也能取出文字`() {
        val body = """{"choices":[{"message":{"role":"assistant","content":[{"type":"text","text":"{\"reply\":\"好\","},{"type":"text","text":"\"items\":[]}"}]}}]}"""
        val r = AiResponseParser.parse(body)
        assertEquals("好", r.reply)
    }

    @Test
    fun `解析错误信息不会是空的`() {
        val e = expectFail { AiResponseParser.parseContent("oops") }
        assertNotNull(e.message)
        assertTrue(e.message!!.isNotBlank())
    }

    @Test
    fun `嵌套的 json 文本不会被截坏`() {
        val body = completion("""{"reply":"含大括号{的回复}","items":[{"type":"expense","amount":"5","category":"其他","note":"备注里有{符号}","date":"2026-12-19"}]}""")
        val r = AiResponseParser.parse(body)
        assertEquals("含大括号{的回复}", r.reply)
        assertEquals("备注里有{符号}", r.items[0].note)
    }
}
