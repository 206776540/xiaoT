package com.xiaot.jizhang.util

/**
 * 金额工具。
 *
 * 【硬性规定 · PRD 7.2 第 3 条】所有金额一律用「分」为单位的 Long 存储和计算，
 * 绝不用 Double/Float，否则会出现 0.1 + 0.2 = 0.30000000000000004 这种误差。
 */
object Money {

    /** 把「分」格式化成显示用的字符串：5600 -> "56.00"，123456789 -> "1,234,567.89" */
    fun formatCents(cents: Long): String {
        val negative = cents < 0
        // 注意 Long.MIN_VALUE 取反会溢出，这里用 Math.abs 的边界保护
        val abs = if (cents == Long.MIN_VALUE) Long.MAX_VALUE else if (negative) -cents else cents
        val yuan = abs / 100
        val fen = (abs % 100).toInt()
        val sb = StringBuilder()
        if (negative) sb.append('-')
        sb.append(groupThousands(yuan))
        sb.append('.')
        if (fen < 10) sb.append('0')
        sb.append(fen)
        return sb.toString()
    }

    /** 带符号的显示：支出 "-56.00"，收入 "+56.00" */
    fun formatSigned(cents: Long, isIncome: Boolean): String {
        val body = formatCents(if (cents < 0) -cents else cents)
        return if (isIncome) "+$body" else "-$body"
    }

    /** 带货币符号：12800 -> "¥128.00" */
    fun formatWithSymbol(cents: Long): String = "¥" + formatCents(cents)

    /** 千分位分组 */
    private fun groupThousands(value: Long): String {
        val s = value.toString()
        if (s.length <= 3) return s
        val sb = StringBuilder()
        val head = s.length % 3
        if (head > 0) sb.append(s, 0, head)
        var i = head
        while (i < s.length) {
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(s, i, i + 3)
            i += 3
        }
        return sb.toString()
    }

    /** 把 "56" / "56.5" / "56.55" 这样的用户输入转成「分」；非法返回 null */
    fun parseToCents(input: String): Long? {
        val s = input.trim()
        if (s.isEmpty()) return null
        val body = if (s.startsWith("-")) s.substring(1) else s
        val cents = Calculator.centsOfNumber(body) ?: return null
        return if (s.startsWith("-")) -cents else cents
    }
}

/**
 * 记账键盘的计算器。
 *
 * 只支持 `+` 和 `-`（PRD 5.1 明确：加减法计算器），
 * 全程用「分」的 Long 运算，所以不会有一分钱的误差。
 */
object Calculator {

    /**
     * 计算表达式，返回「分」。
     *
     * - "21+35"   -> 5600
     * - "100-30"  -> 7000
     * - "-5"      -> -500
     * - "21+"     -> null（结尾是运算符）
     * - "21++35"  -> null（连续运算符）
     * - "1.234"   -> null（超过两位小数）
     * - ""        -> null
     */
    fun evaluateCents(expr: String): Long? {
        val s = expr.trim()
        if (s.isEmpty()) return null

        var i = 0
        var sign = 1L
        val first = s[0]
        if (first == '-' || first == '+') {
            if (first == '-') sign = -1L
            i = 1
            if (i >= s.length) return null
        }

        var total = 0L
        while (i < s.length) {
            val start = i
            var dots = 0
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) {
                if (s[i] == '.') dots++
                i++
            }
            if (i == start) return null          // 运算符后面不是数字
            if (dots > 1) return null            // 多个小数点
            val numberText = s.substring(start, i)
            val cents = centsOfNumber(numberText) ?: return null
            total += sign * cents

            if (i >= s.length) break
            val op = s[i]
            if (op != '+' && op != '-') return null
            sign = if (op == '-') -1L else 1L
            i++
            if (i >= s.length) return null       // 结尾是运算符
        }
        return total
    }

    /**
     * 把纯数字串（不含正负号）转成「分」。
     * "0" -> 0, "56" -> 5600, "56.5" -> 5650, "56.55" -> 5655
     * 超过两位小数、含非法字符、空串一律返回 null。
     */
    fun centsOfNumber(num: String): Long? {
        if (num.isEmpty() || num == ".") return null
        val dot = num.indexOf('.')
        val intStr: String
        val fracStr: String
        if (dot < 0) {
            intStr = num
            fracStr = ""
        } else {
            if (num.indexOf('.', dot + 1) >= 0) return null   // 不止一个小数点
            intStr = num.substring(0, dot)
            fracStr = num.substring(dot + 1)
        }
        if (fracStr.length > 2) return null
        if (intStr.any { !it.isDigit() }) return null
        if (fracStr.any { !it.isDigit() }) return null
        val yuan = if (intStr.isEmpty()) 0L else intStr.toLongOrNull() ?: return null
        val fen = when (fracStr.length) {
            0 -> 0L
            1 -> fracStr.toLong() * 10
            else -> fracStr.toLong()
        }
        return yuan * 100 + fen
    }
}
