package com.xiaot.jizhang.ui.ai

import com.xiaot.jizhang.ai.DraftEdit
import com.xiaot.jizhang.ai.DraftFactory
import com.xiaot.jizhang.ai.DraftItem
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxType
import java.time.LocalDate

/**
 * 「修改这一笔」弹窗里的表单数据。
 * 金额和日期先按用户输入的原样存成文字，点保存时再校验、换算。
 */
data class DraftEditForm(
    val type: TxType = TxType.EXPENSE,
    val amountText: String = "",
    val categoryId: Long? = null,
    val note: String = "",
    val dateText: String = ""
) {
    companion object {
        /** 拿草稿里已有的内容填进表单；缺的东西留空，不替用户瞎填 */
        fun from(item: DraftItem): DraftEditForm {
            val date = item.dateEpochDay?.let { LocalDate.ofEpochDay(it).toString() }.orEmpty()
            val amount = item.amountCents?.let { DraftFactory.moneyExpression(it) }.orEmpty()
            return DraftEditForm(
                type = item.type ?: TxType.EXPENSE,
                amountText = amount,
                categoryId = item.categoryId,
                note = item.note,
                dateText = date
            )
        }
    }
}

/** 校验结果：要么可以保存，要么带着一处或多处要改的地方 */
sealed interface DraftEditResult {
    data class Ok(val edit: DraftEdit) : DraftEditResult

    data class Bad(
        val amountError: String? = null,
        val categoryError: String? = null,
        val dateError: String? = null
    ) : DraftEditResult {
        /** 有哪几处要改（弹窗里逐条显示） */
        val messages: List<String> get() = listOfNotNull(amountError, categoryError, dateError)
    }
}

/**
 * 弹窗保存前的本地校验：不联网也能把明显填错的东西挡下来，
 * 和手动记账页用的是同一套规则（金额上限、日期不能晚于今天、分类要属于当前类型）。
 */
object DraftEditValidator {
    const val MSG_AMOUNT_EMPTY = "请填写金额"
    const val MSG_AMOUNT_BAD = "金额要大于 0，最多两位小数，不能超过一亿"
    const val MSG_CATEGORY_EMPTY = "请选择分类"
    const val MAX_AMOUNT_TEXT_LENGTH = 12

    /**
     * @param expense 支出分类列表（来自数据库）
     * @param income 收入分类列表
     * @param today 今天（测试时固定注入）
     */
    fun validate(
        form: DraftEditForm,
        expense: List<CategoryEntity>,
        income: List<CategoryEntity>,
        today: LocalDate
    ): DraftEditResult {
        val raw = form.amountText.trim()
        val cents: Long? = if (raw.isEmpty()) null else DraftFactory.parseAmount(raw)
        val amountError: String? = when {
            raw.isEmpty() -> MSG_AMOUNT_EMPTY
            cents == null -> MSG_AMOUNT_BAD
            else -> null
        }

        val pool = if (form.type == TxType.INCOME) income else expense
        val category = pool.firstOrNull { it.id == form.categoryId }
        val categoryError: String? = if (category == null) MSG_CATEGORY_EMPTY else null

        val (epoch, issue) = DraftFactory.parseDate(form.dateText, today)
        val dateError: String? = issue?.message

        if (amountError != null || categoryError != null || dateError != null || cents == null || category == null || epoch == null) {
            return DraftEditResult.Bad(amountError, categoryError, dateError)
        }
        return DraftEditResult.Ok(
            DraftEdit(
                type = form.type,
                amountCents = cents,
                categoryId = category.id,
                note = form.note.trim().take(DraftFactory.MAX_NOTE_LENGTH),
                dateEpochDay = epoch
            )
        )
    }

    /** 金额输入框里只留数字和小数点，最长 12 个字符（避免手滑粘进一大段文字） */
    fun sanitizeAmountInput(raw: String): String =
        raw.filter { it.isDigit() || it == '.' }.take(MAX_AMOUNT_TEXT_LENGTH)
}
