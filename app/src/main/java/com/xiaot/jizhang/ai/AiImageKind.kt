package com.xiaot.jizhang.ai

/**
 * AI 对用户发来图片的「内容类型」判断（v1.4.3）。
 *
 * 为什么要分类型（用户需求）：
 * - 美食照、人文风景照：是「生活记录」，入账时把图片一起存进「记录」，
 *   跟手动记账保存照片走完全同一套存储（PhotoStore + 账目表的 photoName 字段）；
 * - 支付账单：只是「拿来看的凭证」，只识别金额/分类等记账，不把账单截图存进「记录」；
 * - 其他 / 拿不准 / 模型没给：按最保守的方式 —— 只识别记账，不存图片。
 *
 * 模型怎么告诉我们：它会在 JSON 最外层多回一个 "image_kind" 字段（见 [AiPrompt]），
 * 这里负责把模型写的各种等价说法归一成 4 种；认不出来一律当 null（按「没拿准」处理）。
 */
enum class AiImageKind(val label: String) {
    FOOD("美食照"),
    SCENERY("人文风景照"),
    BILL("支付账单"),
    OTHER("其他图片");

    /**
     * 入账时要不要把这张图片存进「记录」。
     * 只有用户点名的两类生活照才存；账单和其他类型都不存。
     */
    val savedToRecords: Boolean
        get() = this == FOOD || this == SCENERY

    companion object {
        /**
         * 把模型回的值转成枚举。接受英文代号、中文名和几个常见别名；
         * 空、null、乱写的东西 → null（调用方按「其他 / 拿不准」处理，只识别记账不存图）。
         */
        fun fromWire(raw: String?): AiImageKind? {
            val s = raw?.trim()?.lowercase().orEmpty()
                .replace(" ", "")
                .replace("_", "")
                .replace("-", "")
            if (s.isEmpty()) return null
            return when (s) {
                "food", "foodphoto", "美食", "美食照", "食物", "食物照", "吃的" -> FOOD
                "scenery", "landscape", "sceneryphoto", "人文风景", "人文风景照", "风景", "风景照",
                "自然风景", "自然风景照", "风景照片" -> SCENERY
                "bill", "receipt", "paymentbill", "payment", "支付账单", "账单", "账单截图",
                "付款截图", "付款记录", "小票", "发票", "收据", "订单截图" -> BILL
                "other", "others", "unknown", "其他", "其它", "其他图片", "其他类型",
                "无法判定", "无法判断", "不确定", "拿不准", "unknownimage" -> OTHER
                else -> null
            }
        }
    }
}
