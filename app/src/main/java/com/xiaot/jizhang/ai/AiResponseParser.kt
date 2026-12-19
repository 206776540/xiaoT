package com.xiaot.jizhang.ai

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

/**
 * AI 回复不是我们要的结构时，统一抛这个错。
 * message 直接是给用户看的话（「没听懂，换个说法再试一次」）。
 */
class AiParseException(message: String) : Exception(message)

/** AI 原样返回的一笔账（字段可能缺、类型可能不对，交给 [DraftFactory] 清洗） */
data class AiItem(
    val type: String?,
    val amount: String?,
    val category: String?,
    val note: String?,
    val date: String?
)

/** 从 AI 回复正文里解析出来的东西 */
data class AiResult(
    val reply: String,
    val items: List<AiItem>,
    /**
     * v1.4.3：AI 对用户发来图片的类型判断（美食照 / 人文风景照 / 支付账单 / 其他）。
     * 没发图片、模型没给或给了认不出的值 → null（界面不提示，入账按「不存图」处理）。
     */
    val imageKind: AiImageKind? = null
)

/**
 * 解析 AI 的回复（需求 19）。
 *
 * 分两步：
 * 1. [parseCompletion]：从 HTTP 响应体里取出 choices[0].message.content
 * 2. [parseContent]：把 content 当 JSON 解析成 [AiResult]
 *
 * AI 有时候会把 JSON 包在 ```json 代码块里，或者前后带一句话；这里都尽量容错。
 * 但「真的不是 JSON」时不会硬编，而是抛错让用户重说。
 */
object AiResponseParser {

    /** 解析失败时给用户看的话 */
    const val MSG = "没听懂，换个说法再试一次"

    /** 从完整的 HTTP 响应里取 AI 回复的正文 */
    fun parseCompletion(httpBody: String): String {
        val root = try {
            JSONObject(httpBody)
        } catch (e: Exception) {
            throw AiParseException(MSG)
        }
        val choices = root.optJSONArray("choices") ?: throw AiParseException(MSG)
        if (choices.length() == 0) throw AiParseException(MSG)
        val first = choices.optJSONObject(0) ?: throw AiParseException(MSG)
        val message = first.optJSONObject("message") ?: throw AiParseException(MSG)
        val content = when (val raw = message.opt("content")) {
            is String -> raw
            is JSONArray -> {
                // 个别平台的 content 是分片数组：[{"type":"text","text":"..."}]
                val sb = StringBuilder()
                for (i in 0 until raw.length()) {
                    val part = raw.optJSONObject(i) ?: continue
                    if (part.opt("text") is String) sb.append(part.optString("text"))
                }
                sb.toString()
            }
            else -> ""
        }
        if (content.isBlank()) throw AiParseException(MSG)
        return content
    }

    /** 把 AI 回复的正文（应该是个 JSON 对象）解析成 [AiResult] */
    fun parseContent(content: String): AiResult {
        val text = stripToJsonObject(content)
        val obj = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw AiParseException(MSG)
        }
        val reply = obj.opt("reply").asText().orEmpty().trim()
        val items: List<AiItem> = when (val rawItems = obj.opt("items")) {
            null, JSONObject.NULL -> emptyList()
            is JSONArray -> (0 until rawItems.length()).map { i ->
                val o = rawItems.optJSONObject(i) ?: throw AiParseException(MSG)
                AiItem(
                    // 缺失 / null / 类型不对的字段统一保留成 null，交给 DraftFactory 决定怎么兜底
                    type = o.opt("type").asText()?.trim(),
                    amount = o.opt("amount").asAmountText(),
                    category = o.opt("category").asText()?.trim(),
                    note = o.opt("note").asText()?.trim(),
                    date = o.opt("date").asText()?.trim()
                )
            }
            else -> throw AiParseException(MSG)
        }
        val finalReply = reply.ifEmpty {
            if (items.isEmpty()) "好的" else "识别到 ${items.size} 笔，你看看对不对"
        }
        // v1.4.3：图片类型。缺失 / null / 认不出的值 → null（不硬猜）
        val imageKind = AiImageKind.fromWire(obj.opt("image_kind").asText())
        return AiResult(finalReply, items, imageKind)
    }

    /** 一步到位：HTTP 响应体 → [AiResult] */
    fun parse(httpBody: String): AiResult = parseContent(parseCompletion(httpBody))

    /**
     * 去掉 Markdown 代码块围栏，并截取第一个 { 到最后一个 } 之间的内容。
     * 只是尽量容错；内容确实不是 JSON 对象时留给 JSONObject 去抛错。
     */
    internal fun stripToJsonObject(content: String): String {
        var s = content.trim()
        if (s.startsWith("```")) {
            val nl = s.indexOf('\n')
            s = if (nl >= 0) s.substring(nl + 1) else s.removePrefix("```")
            val end = s.lastIndexOf("```")
            if (end >= 0) s = s.substring(0, end)
            s = s.trim()
        }
        val first = s.indexOf('{')
        val last = s.lastIndexOf('}')
        if (first < 0 || last < first) return s
        return s.substring(first, last + 1)
    }
}

/** null / JSON 的 null / 对象 / 数组 都当作「没有」；字符串、数字、布尔转文字 */
private fun Any?.asText(): String? = when (this) {
    null, JSONObject.NULL -> null
    is String -> this
    is Number, is Boolean -> this.toString()
    else -> null
}

/** 金额允许模型写成数字（437.4）或字符串（"437.4"），统一转成字符串；别的类型当作没有 */
private fun Any?.asAmountText(): String? = when (this) {
    null, JSONObject.NULL -> null
    is String -> this.trim().ifEmpty { null }
    is Number, is BigDecimal -> try {
        BigDecimal(this.toString()).stripTrailingZeros().toPlainString()
    } catch (e: Exception) {
        this.toString()
    }
    else -> null
}
