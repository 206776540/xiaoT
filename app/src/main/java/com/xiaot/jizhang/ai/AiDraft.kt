package com.xiaot.jizhang.ai

import com.xiaot.jizhang.data.BuiltInCategories
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxDraft
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.data.TxValidator
import com.xiaot.jizhang.util.Calculator
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** 一条 AI 草稿的状态 */
enum class DraftStatus(val label: String) {
    /** 待确认：等用户点确认或自动入账 */
    PENDING("待确认"),

    /** 已入账：数据库里已经有这笔账 */
    POSTED("已入账"),

    /** 已撤销：已经记进去又被撤销（数据库里已删除） */
    REVOKED("已撤销")
}

/** 日期字段的问题；null 表示日期没问题 */
enum class DateIssue(val message: String) {
    MISSING("请填写日期"),
    FORMAT("日期格式不对，要写成 2026-12-13 这样"),
    INVALID("这一天不存在，请重新填写"),
    FUTURE("日期不能晚于今天")
}

/**
 * AI 识别出来的一笔「草稿」（需求 19）。
 *
 * 还没写进数据库！等用户点了「确认记账」或「自动记账」开着，才会变成真正的账目。
 * 可空字段 = 还没填好（界面上标红、不能确认）。
 */
data class DraftItem(
    val id: Long,
    val batchId: Long,
    /** null = AI 没判断出是支出还是收入（标红） */
    val type: TxType?,
    /** null = 缺金额（标红） */
    val amountCents: Long?,
    /** null = 没有可用分类（标红） */
    val categoryId: Long?,
    val categoryName: String,
    val categoryEmoji: String,
    /** 分类是 AI 猜的 / 兜底的「其他」，界面上给个提示让用户看一眼 */
    val categoryGuessed: Boolean,
    val note: String,
    val dateEpochDay: Long?,
    /** 日期哪里不对；null 表示日期可用 */
    val dateIssue: DateIssue?,
    val status: DraftStatus = DraftStatus.PENDING,
    /** 已入账后，数据库里那笔账的 id（撤销时用） */
    val txId: Long? = null
) {
    /** 信息齐全、可以入账：有类型、有金额、有分类、日期没问题 */
    val isComplete: Boolean
        get() = type != null &&
            amountCents != null && amountCents > 0L &&
            categoryId != null &&
            dateEpochDay != null && dateIssue == null

    val amountMissing: Boolean get() = amountCents == null
    val typeMissing: Boolean get() = type == null
    val categoryMissing: Boolean get() = categoryId == null

    /**
     * 转成记账页用的 [TxDraft]，交给原来的 [com.xiaot.jizhang.data.Repository.saveTransactionDetailed] 保存。
     * 信息不齐时返回 null（不会硬记一笔错的账）。
     */
    fun toTxDraft(): TxDraft? {
        if (!isComplete) return null
        return TxDraft(
            type = type!!,
            expression = DraftFactory.moneyExpression(amountCents!!),
            categoryId = categoryId,
            note = note,
            dateEpochDay = dateEpochDay!!
        )
    }
}

/**
 * 「手动修改草稿」提交的内容（用户点某条草稿 → 改完 → 点保存）。
 */
data class DraftEdit(
    val type: TxType,
    val amountCents: Long,
    val categoryId: Long,
    val note: String,
    val dateEpochDay: Long
)

/**
 * 把 AI 返回的一条 [AiItem] 清洗成 [DraftItem]。
 * 规则：宁可标红让用户补，也绝不编造金额/日期；分类不认识就用「其他」并标记为猜的。
 */
object DraftFactory {

    /** 备注最长 200 字（PRD 5.1） */
    const val MAX_NOTE_LENGTH = 200

    private val DATE_RE = Regex("""\d{4}-\d{2}-\d{2}""")

    fun from(
        raw: AiItem,
        batchId: Long,
        id: Long,
        expenseCategories: List<CategoryEntity>,
        incomeCategories: List<CategoryEntity>,
        today: LocalDate
    ): DraftItem {
        val type: TxType? = when (raw.type?.trim()?.lowercase()) {
            "expense" -> TxType.EXPENSE
            "income" -> TxType.INCOME
            else -> null
        }
        val amount = parseAmount(raw.amount)
        val (epochDay, issue) = parseDate(raw.date, today)
        val note = (raw.note ?: "").trim().take(MAX_NOTE_LENGTH)

        val pool = when (type) {
            TxType.EXPENSE -> expenseCategories
            TxType.INCOME -> incomeCategories
            null -> emptyList()
        }
        var guessed = false
        var category: CategoryEntity? = null
        if (pool.isNotEmpty()) {
            val wanted = raw.category?.trim().orEmpty()
            category = pool.firstOrNull { it.name == wanted }
            if (category == null) {
                guessed = true
                category = pool.firstOrNull { it.name == BuiltInCategories.FALLBACK_NAME } ?: pool.first()
            }
        }
        // 注意：type 为 null 时没有分类池，category 保持 null → 界面标红「请选择类型」
        return DraftItem(
            id = id,
            batchId = batchId,
            type = type,
            amountCents = amount,
            categoryId = category?.id,
            categoryName = category?.name ?: "",
            categoryEmoji = category?.emoji ?: "❓",
            categoryGuessed = guessed,
            note = note,
            dateEpochDay = epochDay,
            dateIssue = issue,
            status = DraftStatus.PENDING,
            txId = null
        )
    }

    /**
     * 把 AI 给的金额字符串（单位：元）转成「分」。
     * 缺失、不是数字、负数、0、超过 2 位小数、超过 1 亿 → 一律 null（按「缺金额」处理）。
     */
    fun parseAmount(raw: String?): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val body = s.removePrefix("+")
        if (body.isEmpty() || body.startsWith("-") || body.startsWith("+")) return null
        val intPart = body.substringBefore('.')
        if (intPart.trimStart('0').length > 10) return null   // 先挡住位数，防 Long 溢出
        val cents = Calculator.centsOfNumber(body) ?: return null
        if (cents <= 0L || cents > TxValidator.MAX_AMOUNT_CENTS) return null
        return cents
    }

    /**
     * 把 AI 给的日期字符串解析成 epochDay。
     * 只认 YYYY-MM-DD；空 → MISSING；格式不对 → FORMAT；2 月 30 日这种 → INVALID；晚于今天 → FUTURE。
     */
    fun parseDate(raw: String?, today: LocalDate): Pair<Long?, DateIssue?> {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null to DateIssue.MISSING
        if (!DATE_RE.matches(s)) return null to DateIssue.FORMAT
        val date = try {
            LocalDate.parse(s)
        } catch (e: DateTimeParseException) {
            return null to DateIssue.INVALID
        }
        if (date.isAfter(today)) return null to DateIssue.FUTURE
        return date.toEpochDay() to null
    }

    /**
     * 把「分」写成记账键盘认识的算式：43740 → "437.4"，100 → "1"，5 → "0.05"。
     * 这样保存时走的就是和手动记账完全一样的校验和计算。
     */
    fun moneyExpression(cents: Long): String {
        if (cents < 0) return "-" + moneyExpression(-cents)
        val yuan = cents / 100
        val fen = (cents % 100).toInt()
        if (fen == 0) return yuan.toString()
        val two = if (fen < 10) "0$fen" else "$fen"
        val trimmed = two.trimEnd('0')
        return "$yuan.$trimmed"
    }
}
