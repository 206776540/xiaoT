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
            appendLine("9. 用户可能同时发来图片（美食照、人文风景照、支付账单截图等）和文字，请把图片和文字放在一起理解，先判断图片是哪一类（见第 10 条），再分类处理：")
            appendLine("   ① 美食照、人文风景照：这是用户想留作生活记录的照片，要当成一笔账来记——按图里能看到的消费信息（店名、菜品、门票、地点、日期、金额都算线索）和文字里的说明拆成账目。哪怕看不出金额，也至少要输出一笔草稿：type 写 \"expense\"，amount 写 null，category 选最接近的，note 写你看到的，日期看不出来就写 null；用户补全后入账，这张照片才会一起存进「记录」。")
            appendLine("   ② 支付账单（付款截图、账单、小票、发票、收据、订单金额截图等）：只是凭证，只用来读出金额、分类、备注、日期并按账单内容拆账，不要凭空多记。")
            appendLine("   ③ 其他图片或拿不准：能看出消费或收入就照常拆账；看不出来就 items 写 []，并在 reply 里简短说明原因。")
            appendLine("   以上任何情况，看不清或图片里没有的金额、日期都写 null，绝对不要编造。")
            appendLine("10. 收到图片时，在最外层加一个 \"image_kind\" 字段，只能四选一：\"food\"=美食照，\"scenery\"=人文风景照，\"bill\"=支付账单（付款截图、账单、小票、发票、收据、订单金额截图等），\"other\"=其它或拿不准。拿不准就写 \"other\"，不要硬猜。没有收到图片时不要输出这个字段。")
            appendLine()
            appendLine("收到图片时的输出格式示例（image_kind 只是示意，按图片实际内容选）：")
            appendLine("{\"reply\":\"看到一张账单，帮你拆好了\",\"image_kind\":\"bill\",\"items\":[{\"type\":\"expense\",\"amount\":\"437.4\",\"category\":\"餐饮\",\"note\":\"请朋友吃饭\",\"date\":\"2026-12-13\"}]}")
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
     * - images：聊天里一起发来的图片。没有图片时 content 是普通字符串（和老版本完全一样）；
     *   有图片时 content 是数组：[{type:text}, {type:image_url}...]，这是 OpenAI 兼容的多模态写法，
     *   DeepSeek 官方 deepseek-flash 支持（图片用 base64 的 data URL 内联，不必先传到网上）
     */
    fun buildRequestBody(
        config: AiConfig,
        systemPrompt: String,
        userText: String,
        maxTokens: Int = 1024,
        useResponseFormat: Boolean = true,
        images: List<AiImage> = emptyList()
    ): String = buildBody(config, systemPrompt, userText, maxTokens, useResponseFormat, images)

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
        useResponseFormat: Boolean,
        images: List<AiImage> = emptyList()
    ): String {
        val c = config.normalized()
        val root = JSONObject()
        root.put("model", c.model)
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        if (images.isEmpty()) {
            messages.put(JSONObject().put("role", "user").put("content", userText))
        } else {
            val content = JSONArray()
            val text = userText.ifBlank { IMAGE_ONLY_PROMPT }
            content.put(JSONObject().put("type", "text").put("text", text))
            for (img in images) {
                val imageUrl = JSONObject().put("url", ChatImagePolicy.dataUrlPrefix(img.mimeType) + img.base64)
                content.put(JSONObject().put("type", "image_url").put("image_url", imageUrl))
            }
            messages.put(JSONObject().put("role", "user").put("content", content))
        }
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

    /** 只发图片、没打字时，代替空文字的那句话 */
    /** v1.4.3：不再预设图片是账单，让 AI 先判断类型再按约定处理（美食照/风景照也照常拆成草稿） */
    const val IMAGE_ONLY_PROMPT = "请先判断这张图片是哪一类，再按约定处理并拆成账目。"
}
