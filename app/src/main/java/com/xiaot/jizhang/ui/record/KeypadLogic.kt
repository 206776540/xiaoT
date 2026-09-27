package com.xiaot.jizhang.ui.record

/**
 * 记账键盘的输入逻辑。
 *
 * 【为什么单独抽出来】键盘是记账页用得最多的地方，规则琐碎（小数点只能一个、
 * 运算符不能连着打、前导零要去掉），写成纯函数才能一条条测清楚。
 */
object KeypadLogic {

    private const val MAX_DECIMALS = 2
    private const val MAX_INT_DIGITS = 9   // 最多 9 位整数，配合校验的 1 亿上限

    /** 取表达式里最后一个数（还没被运算符分隔的那一段） */
    private fun lastNumber(expr: String): String {
        var i = expr.length
        while (i > 0 && expr[i - 1] != '+' && expr[i - 1] != '-') i--
        return expr.substring(i)
    }

    private fun isOperator(c: Char) = c == '+' || c == '-'

    /** 点数字 */
    fun pressDigit(expr: String, digit: Char): String {
        require(digit.isDigit())
        val num = lastNumber(expr)
        val head = expr.substring(0, expr.length - num.length)

        val dotIndex = num.indexOf('.')
        if (dotIndex >= 0) {
            // 已经有小数点了，最多两位
            val decimals = num.length - dotIndex - 1
            if (decimals >= MAX_DECIMALS) return expr
            return expr + digit
        }
        // 整数部分
        val intPart = num.trimStart('-')
        if (intPart == "0") {
            // 前导零：0 后面直接打数字就替换掉
            return if (digit == '0') expr else head + num.dropLast(1) + digit
        }
        if (intPart.length >= MAX_INT_DIGITS) return expr
        return expr + digit
    }

    /** 点小数点 */
    fun pressDot(expr: String): String {
        val num = lastNumber(expr)
        if (num.contains('.')) return expr
        if (num.isEmpty()) return expr + "0."
        if (num == "-") return expr + "0."
        return expr + "."
    }

    /** 点 + 或 - */
    fun pressOperator(expr: String, op: Char): String {
        require(isOperator(op))
        if (expr.isEmpty()) {
            // 开头允许一个负号
            return if (op == '-') "-" else expr
        }
        val last = expr.last()
        if (isOperator(last)) {
            // 连着打运算符 -> 把最后一个换掉（开头那个负号不动）
            if (expr.length == 1) return if (op == '-') expr else expr
            return expr.dropLast(1) + op
        }
        if (last == '.') {
            // "21." + "+" -> "21+"
            return expr.dropLast(1) + op
        }
        return expr + op
    }

    /** 退格 */
    fun backspace(expr: String): String =
        if (expr.isEmpty()) expr else expr.dropLast(1)

    /**
     * 显示在金额区的文本。
     * 输入的是表达式（如 "21+35"），这里只做美化，不做求值。
     */
    fun display(expr: String): String = if (expr.isEmpty()) "0" else expr

    /** 清空 */
    fun clear(): String = ""
}
