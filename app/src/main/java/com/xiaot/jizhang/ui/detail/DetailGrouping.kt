package com.xiaot.jizhang.ui.detail

import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.data.TransactionEntity

/**
 * 明细页的分组与统计逻辑。
 *
 * 【为什么抽成纯函数】明细页是看得最多的一页，分组的排序规则、每天的小计、
 * 待删除项的隐藏，这些一旦出错就是「数字对不上」，必须一条条测清楚。
 */
object DetailGrouping {

    /** 一天的分组 */
    data class DayGroup(
        val epochDay: Long,
        val incomeCents: Long,
        val expenseCents: Long,
        val items: List<TransactionEntity>
    ) {
        val hasIncome: Boolean get() = incomeCents > 0L
        val hasExpense: Boolean get() = expenseCents > 0L
    }

    /**
     * 把某个月的账目按天分组。
     *
     * 规则（PRD 3.4）：
     *  - 日期倒序，最新的在最上面
     *  - 同一天内按记账时间（createdAt）倒序，后记的在上面
     *  - 每天统计收入小计和支出小计
     *  - [pendingDeleteId] 是「刚删掉、还在 3 秒撤销窗口里」的那一条，要从列表里隐藏
     */
    fun group(
        list: List<TransactionEntity>,
        pendingDeleteId: Long? = null
    ): List<DayGroup> {
        val visible = if (pendingDeleteId == null) list else list.filter { it.id != pendingDeleteId }
        if (visible.isEmpty()) return emptyList()

        return visible
            .groupBy { it.dateEpochDay }
            .toSortedMap(reverseOrder())
            .map { (day, items) ->
                var income = 0L
                var expense = 0L
                items.forEach { tx ->
                    if (tx.type == TxType.INCOME.name) income += tx.amountCents
                    else expense += tx.amountCents
                }
                DayGroup(
                    epochDay = day,
                    incomeCents = income,
                    expenseCents = expense,
                    items = items.sortedByDescending { it.createdAt }
                )
            }
    }

    /** 月度合计 */
    data class MonthTotal(val incomeCents: Long, val expenseCents: Long) {
        val balanceCents: Long get() = incomeCents - expenseCents
    }

    /**
     * 算月度合计。同样要排除待删除的那一条，否则界面上的合计跟列表对不上。
     */
    fun monthTotal(list: List<TransactionEntity>, pendingDeleteId: Long? = null): MonthTotal {
        var income = 0L
        var expense = 0L
        list.forEach { tx ->
            if (tx.id == pendingDeleteId) return@forEach
            if (tx.type == TxType.INCOME.name) income += tx.amountCents
            else expense += tx.amountCents
        }
        return MonthTotal(income, expense)
    }
}
