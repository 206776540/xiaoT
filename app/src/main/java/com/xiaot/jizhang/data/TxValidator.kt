package com.xiaot.jizhang.data

/**
 * 记账页的保存校验（PRD 5.1「校验规则」）。
 *
 * 写成纯函数，方便单元测试；界面只负责把错误显示成提示。
 */
sealed class TxError {
    /** 没选分类 -> "先选一个分类吧" */
    object NoCategory : TxError()

    /** 金额为空或 0 -> "请输入金额" */
    object NoAmount : TxError()

    /** 金额超过 1 亿 -> "金额太大了" */
    object TooLarge : TxError()

    /** 分类不存在 */
    object CategoryMissing : TxError()

    val message: String
        get() = when (this) {
            NoCategory -> "先选一个分类吧"
            NoAmount -> "请输入金额"
            TooLarge -> "金额太大了"
            CategoryMissing -> "这个分类不见了，换一个吧"
        }
}

object TxValidator {

    /** 1 亿元 = 100_000_000 元 = 10_000_000_000 分 */
    const val MAX_AMOUNT_CENTS = 10_000_000_000L

    /**
     * @param categoryId 选中的分类 id，没选传 null
     * @param amountCents 金额（分），可以是 0
     */
    fun validate(categoryId: Long?, amountCents: Long): TxError? {
        if (categoryId == null || categoryId <= 0L) return TxError.NoCategory
        if (amountCents <= 0L) return TxError.NoAmount
        if (amountCents > MAX_AMOUNT_CENTS) return TxError.TooLarge
        return null
    }
}

/** 记账页正在编辑的内容（界面状态） */
data class TxDraft(
    val id: Long = 0L,
    val type: TxType = TxType.EXPENSE,
    /** 键盘上正在输入的表达式，如 "21+35" */
    val expression: String = "",
    val categoryId: Long? = null,
    val note: String = "",
    val dateEpochDay: Long,
    val photoName: String? = null
) {
    /** 把表达式算成「分」；算不出来返回 null */
    val amountCents: Long?
        get() = com.xiaot.jizhang.util.Calculator.evaluateCents(expression)

    val isEditing: Boolean get() = id > 0L
}

/**
 * [Repository.saveTransactionDetailed] 的结果。
 * error 为 null 表示保存成功，此时 id 是这笔账在数据库里的 id；
 * 失败时 error 说明原因，id 为 null。
 */
data class SaveResult(val error: TxError?, val id: Long?)
