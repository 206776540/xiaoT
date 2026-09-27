package com.xiaot.jizhang.ui.budget

import com.xiaot.jizhang.util.CyclePeriod
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.MonthCycle
import com.xiaot.jizhang.util.Money
import java.time.LocalDate
import java.time.YearMonth

/**
 * 预算页要显示的全部内容。
 *
 * 把「算」和「画」分开：这个类只负责算，界面只负责画。
 * 「今日可花」的公式见 PRD 6.3；需求 6 之后，分母改成**记账周期的剩余天数**。
 */
data class BudgetView(
    val monthLabel: String,
    val hasBudget: Boolean,
    val budgetCents: Long,
    val spentCents: Long,
    val remainCents: Long,
    /** 原始比例，可能 > 1（超支） */
    val progress: Float,
    val isOverspent: Boolean,
    val overspentCents: Long,
    /** 今日可花；没设预算时为 null */
    val todaySpendableCents: Long?,
    val remainingDays: Int
) {
    /** 进度条只能画 0~1，超支部分靠颜色表达 */
    val barFraction: Float get() = progress.coerceIn(0f, 1f)

    val progressPercentText: String get() = "${Math.round(progress * 100)}%"

    /** 顶部那行状态文字 */
    val statusText: String
        get() = when {
            !hasBudget -> "还没设预算，点这里设置"
            isOverspent -> "已超支 " + Money.formatCents(overspentCents)
            else -> "已花 " + Money.formatCents(spentCents)
        }
}

object BudgetCalculator {

    /**
     * 按**记账周期**算（需求 6 之后的主路径）。
     */
    fun build(
        period: CyclePeriod,
        monthLabel: String,
        budgetCents: Long?,
        spentCents: Long,
        today: LocalDate
    ): BudgetView {
        val hasBudget = budgetCents != null && budgetCents > 0L
        val budget = budgetCents ?: 0L
        val remain = budget - spentCents
        return BudgetView(
            monthLabel = monthLabel,
            hasBudget = hasBudget,
            budgetCents = budget,
            spentCents = spentCents,
            remainCents = if (remain > 0) remain else 0L,
            progress = DateUtils.budgetProgress(budgetCents, spentCents),
            isOverspent = DateUtils.isOverspent(budgetCents, spentCents),
            overspentCents = DateUtils.overspentCents(budgetCents, spentCents),
            todaySpendableCents = MonthCycle.todaySpendable(period, budgetCents, spentCents, today),
            remainingDays = MonthCycle.remainingDays(period, today)
        )
    }

    /**
     * 便捷重载：按**自然月**算（等价于开始日 = 1）。
     * 保留它是因为默认场景下这就是自然月，行为和历史一致。
     */
    fun build(
        monthLabel: String,
        budgetCents: Long?,
        spentCents: Long,
        today: LocalDate
    ): BudgetView = build(
        period = MonthCycle.periodOfMonth(YearMonth.from(today), MonthCycle.DEFAULT_START_DAY),
        monthLabel = monthLabel,
        budgetCents = budgetCents,
        spentCents = spentCents,
        today = today
    )
}
