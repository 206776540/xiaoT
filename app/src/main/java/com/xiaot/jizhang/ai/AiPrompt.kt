package com.xiaot.jizhang.ai

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * 给 AI 的「说明书」和请求体的拼装（需求 19）。
 *
 * 这里是纯函数：给同样的输入，永远得到同样的字符串，方便单元测试。
 */
object AiPrompt {

    /** 中文星期：星期一 … 星期日 */
    fun weekdayZh(date: LocalDate): String = when (date.dayOfWeek.value) {
        1 -> "星期一"
        2 -> "星期二"
        3 -> "星期三"
        4 -> "星期四"
        5 -> "星期五"
        6 -> "星期六"
        else -> "星期日"
    }

    /**
     * 系统提示词（System Prompt）。
     *
     * @param today 手机本地的「今天」：让 AI 把“昨天、上周天、12月13日”换算成具体日期
     * @param expenseCategories 现有支出分类名（用户可能自己改过分类，所以要实时读库）
     * @param incomeCategories 现有收入分类名
     */
    fun buildSystemPrompt(
        today: LocalDate,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): String {
        val expense = expenseCategories.joinToString("、").ifBlank { "（暂无）" }
        val income = incomeCategories.joinToString("、").ifBlank { "（暂无）" }
        return buildString {
            appendLine("你是一个中文记账助手，负责把用户的一句话拆成账目。")
            appendLine("只输出一个 json 对象，不要输出解释、Markdown 代码块或任何多余文字。")
            appendLine()
            appendLine("今天是 ${today}，${weekdayZh(today)}（以手机本地日期为准）。")
            appendLine("用户说“今天、昨天、前天、上周天、12月13日”等时间时，请按这个日期推算成 YYYY-MM-DD。")
            appendLine()
            appendLine("输出格式（json）：")
            appendLine("{\"reply\":\"给用户的一句简短回执\",\"items\":[{\"type\":\"expense\",\"amount\":\"437.4\",\"category\":\"餐饮\",\"note\":\"请朋友吃饭\",\"date\":\"2026-12-13\"}]}")
            appendLine()
            appendLine("规则：")
            appendLine("1. 一句话里可能有几笔账，就在 items 里放几个元素；如果没有账目（闲聊、提问），items 写 []，并在 reply 里简短回答。")
            appendLine("2. type 只能是 \"expense\"（支出）或 \"income\"（收入）。分不清时按支出处理。")
            appendLine("3. amount 是人民币元的数字字符串，例如 \"437.4\"、\"28\"；用户没说清金额就写 null，绝对不要编造或猜测。")
            appendLine("4. category 必须从对应类型的分类表里原样选一个；没有合适的就写 \"其他\"。")
            appendLine("5. note 用一句简短的话保留原话要点，不超过 20 个字。")
            appendLine("6. date 写成 YYYY-MM-DD，根据今天日期推算；算不出来就写 null，不要编造。")
            appendLine("7. reply 是给用户的一句简短、自然的中文回执（例如“好嘞，记下了”），不要卖萌、不要颜文字。")
            appendLine("8. 金额单位默认是人民币元。不要输出加减法算式，只输出最后的数字。")
            appendLine()
            appendLine("支出分类（只能从中选）：$expense")
            append("收入分类（只能从中选）：$income")
        }
    }

    /**
     * 组装普通对话的请求体（OpenAI Chat Completions 格式）。
     *
     * - stream 固定 false：我们只要一次性拿到完整结果
     * - thinking.disabled：只给内置的 DeepSeek / 智谱预设加（避免它们先“思考”一大段拖慢时间）
     * - response_format json_object：要求模型输出 JSON；有的平台不认，调用方收到 400 后会去掉它重试
     */
    fun buildRequestBody(
        config: AiConfig,
        systemPrompt: String,
        userText: String,
        maxTokens: Int = 1024,
        useResponseFormat: Boolean = true
    ): String = buildBody(config, systemPrompt, userText, maxTokens, useResponseFormat)

    /**
     * 「测试连接」用的小请求：只要模型回一句话就说明 Key、地址、模型名都是通的。
     * 提示词里同样带 json 字样，兼容 DeepSeek 的 JSON 模式要求。
     */
    fun buildPingRequestBody(config: AiConfig, useResponseFormat: Boolean = true): String = buildBody(
        config = config,
        systemPrompt = "你是一个连接测试助手。只回复一个 json 对象 {\"ok\":true}，不要输出任何其他文字。",
        userText = "在吗？请按约定回复 json。",
        maxTokens = 32,
        useResponseFormat = useResponseFormat
    )

    private fun buildBody(
        config: AiConfig,
        systemPrompt: String,
        userText: String,
        maxTokens: Int,
        useResponseFormat: Boolean
    ): String {
        val c = config.normalized()
        val root = JSONObject()
        root.put("model", c.model)
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        messages.put(JSONObject().put("role", "user").put("content", userText))
        root.put("messages", messages)
        root.put("stream", false)
        root.put("max_tokens", maxTokens)
        if (c.disableThinking) {
            root.put("thinking", JSONObject().put("type", "disabled"))
        }
        if (useResponseFormat) {
            root.put("response_format", JSONObject().put("type", "json_object"))
        }
        return root.toString()
    }
}
