package com.xiaot.jizhang.ui.ai

/**
 * Vosk 返回的识别结果处理（纯 Kotlin，不依赖 Android，方便单测）。
 *
 * Vosk 的结果是一小段 JSON：说完一段是 {"text" : "..."}，说话途中是 {"partial" : "..."}。
 * 中文小模型还会把句子切成用空格分开的词："昨 天 打 车 三 十 二 块"，
 * 所以要拼回正常中文"昨天打车三十二块"再填进输入框。
 */
object VoskText {

    /** 取 JSON 里某个字符串字段的值；没有这个字段或格式不对时返回 null */
    fun field(json: String, name: String): String? {
        val key = "\"$name\""
        var from = 0
        while (true) {
            val k = json.indexOf(key, from)
            if (k < 0) return null
            var i = k + key.length
            while (i < json.length && json[i].isWhitespace()) i++
            if (i < json.length && json[i] == ':') {
                i++
                while (i < json.length && json[i].isWhitespace()) i++
                if (i < json.length && json[i] == '"') return readString(json, i + 1)
            }
            // 这个 key 后面不是字符串（比如 "result" 数组里别的对象），接着往后找
            from = k + key.length
            if (from <= k) return null
        }
    }

    /** 完整识别结果里的文字；解析不出来时是空串 */
    fun textOf(json: String): String = field(json, "text").orEmpty()

    /** 半截结果（说话途中）里的文字；解析不出来时是空串 */
    fun partialOf(json: String): String = field(json, "partial").orEmpty()

    /**
     * 把 Vosk 用空格分开的词拼回正常句子：
     * - 中文、中文数字、标点之间的空格全部去掉；
     * - 英文单词/数字之间保留一个空格（"hello world" 不会粘成 "helloworld"）。
     */
    fun joinTokens(raw: String): String {
        val tokens = raw.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        val sb = StringBuilder()
        for (t in tokens) {
            if (sb.isNotEmpty()) {
                val a = sb[sb.length - 1]
                val b = t[0]
                if (isAsciiLetterOrDigit(a) && isAsciiLetterOrDigit(b)) sb.append(' ')
            }
            sb.append(t)
        }
        return sb.toString()
    }

    private fun isAsciiLetterOrDigit(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    private val WHITESPACE = Regex("\\s+")

    /** 从 start（开引号后面那个位置）开始读一个 JSON 字符串，处理常见转义；没有结尾引号返回 null */
    private fun readString(s: String, start: Int): String? {
        val sb = StringBuilder()
        var i = start
        while (i < s.length) {
            val c = s[i]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (i + 1 >= s.length) return null
                    val n = s[i + 1]
                    i += 1
                    when (n) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> {
                            if (i + 4 >= s.length) return null
                            val code = s.substring(i + 1, i + 5).toIntOrNull(16) ?: return null
                            sb.append(code.toChar())
                            i += 4
                        }
                        else -> sb.append(n)
                    }
                }
                else -> sb.append(c)
            }
            i++
        }
        return null
    }
}
