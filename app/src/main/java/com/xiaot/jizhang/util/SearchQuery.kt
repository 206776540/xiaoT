package com.xiaot.jizhang.util

/**
 * 搜索条件（需求 9）。
 *
 * 【为什么要专门解析一下】用户输入 "28" 的时候，他心里想的是**28 块钱**，
 * 而不只是"备注里含 28 这个字符"。所以纯数字的输入会同时当成金额处理：
 * 既匹配金额正好是 28.00 元的账，也匹配备注里写了 "28" 的账。
 * 这样不管他是想按金额找还是按备注找，都能找到。
 */
data class SearchQuery(
    /** 用户原样输入的 */
    val raw: String,
    /** 清洗后的文本（去掉首尾空格和 ¥ 号） */
    val text: String,
    /** 纯数字输入时解析出来的金额（分）；不是纯数字就是 null */
    val amountCents: Long?
) {
    /** 什么都没输入（空串或只有空格） */
    val isEmpty: Boolean get() = text.isEmpty() && amountCents == null

    /** 给 SQL LIKE 用的模式串，如 "%午饭%" */
    val likePattern: String get() = "%" + SearchQueryParser.escapeLike(text) + "%"
}

object SearchQueryParser {

    /**
     * LIKE 的转义符。**必须和 SQL 里写的 `ESCAPE '\'` 保持一致**。
     */
    const val ESCAPE_CHAR = '\\'

    /**
     * 纯数字才算金额：最多 9 位整数 + 最多 2 位小数。
     * "28" / "28.5" / "28.50" 算，"28.567" / "2a8" / "28-" 不算。
     */
    private val PURE_NUMBER = Regex("^\\d{1,9}(\\.\\d{1,2})?$")

    /** 金额为 0 的账目不可能存在（保存时会校验），所以 0 一律不当金额 */
    private const val MIN_AMOUNT_CENTS = 1L

    fun parse(input: String): SearchQuery {
        // 去掉首尾空白，再容忍用户顺手打下 ¥ / ￥ / $
        val clean = input.trim().trimStart('¥', '￥', '$').trim()
        val amount = if (PURE_NUMBER.matches(clean)) {
            Money.parseToCents(clean)?.takeIf { it >= MIN_AMOUNT_CENTS }
        } else {
            null
        }
        return SearchQuery(raw = input, text = clean, amountCents = amount)
    }

    /**
     * 把用户输入里的 LIKE 通配符转义掉。
     *
     * 【为什么必须做】LIKE 里 `%` 表示"任意多个字符"、`_` 表示"任意一个字符"。
     * 用户搜 "50%" 的时候，如果直接拼进 LIKE，就变成"以 50 开头的所有备注"，
     * 结果会多出一堆不相关的账。所以这三个字符要先加上转义符：
     *   `\` -> `\\`，`%` -> `\%`，`_` -> `\_`
     * 顺序很重要：反斜杠必须**第一个**换，否则会把后面新加的转义符又转一遍。
     */
    fun escapeLike(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (ch in text) {
            when (ch) {
                ESCAPE_CHAR -> sb.append(ESCAPE_CHAR).append(ESCAPE_CHAR)
                '%' -> sb.append(ESCAPE_CHAR).append('%')
                '_' -> sb.append(ESCAPE_CHAR).append('_')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
