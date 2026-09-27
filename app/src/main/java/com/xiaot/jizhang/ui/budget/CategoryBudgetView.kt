package com.xiaot.jizhang.ui.budget

import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.util.Money

/**
 * 分类预算的一行（需求 4）。
 *
 * 和 [BudgetView] 一样，「算」和「画」分开：这里只负责算，界面只负责画。
 */
data class CategoryBudgetRow(
    val categoryId: Long,
    val name: String,
    val emoji: String,
    /** 额度（分）；**没设额度就是 null**，和"设成 0"是两回事 */
    val limitCents: Long?,
    /** 这个分类在本周期已花的钱（分） */
    val spentCents: Long
) {
    val hasLimit: Boolean get() = limitCents != null && limitCents > 0L

    /** 剩余额度；没设额度时是 0（用它之前请先看 hasLimit） */
    val remainCents: Long
        get() = if (!hasLimit) 0L else (limitCents!! - spentCents).coerceAtLeast(0L)

    val isOverspent: Boolean get() = hasLimit && spentCents > limitCents!!

    val overspentCents: Long
        get() = if (!hasLimit) 0L else (spentCents - limitCents!!).coerceAtLeast(0L)

    /** 原始比例，可能 > 1 */
    val progress: Float
        get() = if (!hasLimit) 0f else spentCents.toFloat() / limitCents!!.toFloat()

    /** 进度条只能画 0~1，超支部分靠颜色表达 */
    val barFraction: Float get() = progress.coerceIn(0f, 1f)

    val percentText: String
        get() = if (!hasLimit) "" else "${Math.round(progress * 100)}%"

    /** 用掉 80% 以上但还没超支 —— 界面可以提前变黄提醒 */
    val isNearLimit: Boolean get() = hasLimit && !isOverspent && progress >= 0.8f

    /** 一行里右侧的状态文字 */
    val statusText: String
        get() = when {
            !hasLimit -> if (spentCents > 0L) "已花 " + Money.formatCents(spentCents) else "未设额度"
            isOverspent -> "超支 " + Money.formatCents(overspentCents)
            else -> "还剩 " + Money.formatCents(remainCents)
        }

    /** 一行里左侧的金额文字，比如 "1200 / 2000" */
    val amountText: String
        get() = if (hasLimit) {
            Money.formatCents(spentCents) + " / " + Money.formatCents(limitCents!!)
        } else {
            Money.formatCents(spentCents)
        }
}

/**
 * 分类预算整块要显示的内容。
 */
data class CategoryBudgetView(
    /** 全部支出分类，已经排好序 */
    val rows: List<CategoryBudgetRow>,
    /** 总预算（分）；没设就是 null */
    val totalBudgetCents: Long?,
    /** 已分配给各分类的额度合计 */
    val assignedCents: Long
) {
    val hasAnyLimit: Boolean get() = rows.any { it.hasLimit }

    val limitCount: Int get() = rows.count { it.hasLimit }

    val overspentRows: List<CategoryBudgetRow> get() = rows.filter { it.isOverspent }

    val overspentCount: Int get() = overspentRows.size

    /** 分类额度之和超过总预算的金额；没超、或者压根没设总预算时为 0 */
    val overAssignedCents: Long
        get() {
            val total = totalBudgetCents ?: return 0L
            // 总预算是 0 等于"没设"，这时候谈不上超分配（和 assignedText 的口径保持一致）
            if (total <= 0L) return 0L
            return (assignedCents - total).coerceAtLeast(0L)
        }

    val isOverAssigned: Boolean get() = overAssignedCents > 0L

    /** "已分配 ¥X / 总预算 ¥Y"；没设总预算时只显示已分配 */
    val assignedText: String
        get() {
            val total = totalBudgetCents
            return if (total == null || total <= 0L) {
                "已分配 " + Money.formatCents(assignedCents)
            } else {
                "已分配 " + Money.formatCents(assignedCents) + " / " + Money.formatCents(total)
            }
        }

    /** 顶部的一句总结 */
    val summaryText: String
        get() = when {
            !hasAnyLimit -> "还没给分类设额度"
            overspentCount > 0 -> "$overspentCount 个分类超支了"
            else -> "$limitCount 个分类设了额度"
        }

    /**
     * 界面上默认只显示"需要关注的"行：超支的、设了额度的、有支出的。
     * [showAll] 为 true 时才把剩下那些没额度也没花过钱的分类也列出来。
     */
    fun visibleRows(showAll: Boolean): List<CategoryBudgetRow> =
        if (showAll) rows else rows.filter { it.hasLimit || it.spentCents > 0L }
}

object CategoryBudgetCalculator {

    /**
     * @param categories      支出分类（一般直接用内置 + 自定义的全部支出分类）
     * @param limits          分类 id -> 额度（分）
     * @param spentByCategory 分类 id -> 本周期已花（分）
     * @param totalBudgetCents 月度总预算，没设传 null
     */
    fun build(
        categories: List<CategoryEntity>,
        limits: Map<Long, Long>,
        spentByCategory: Map<Long, Long>,
        totalBudgetCents: Long? = null
    ): CategoryBudgetView {
        val rows = categories.map { c ->
            // 额度只认正数：0 或者负数一律当成"没设"，
            // 免得界面上出现一个 0 元额度、进度条永远是红的
            val raw = limits[c.id]
            val limit = if (raw != null && raw > 0L) raw else null
            CategoryBudgetRow(
                categoryId = c.id,
                name = c.name,
                emoji = c.emoji,
                limitCents = limit,
                spentCents = spentByCategory[c.id] ?: 0L
            )
        }.sortedWith(comparator)

        return CategoryBudgetView(
            rows = rows,
            totalBudgetCents = totalBudgetCents,
            assignedCents = rows.sumOf { it.limitCents ?: 0L }
        )
    }

    /**
     * 排序规则（都是"更需要关注的排前面"）：
     *   1. 超支的，超出越多越靠前
     *   2. 设了额度并且花过钱的，按用掉的比例从高到低
     *   3. 设了额度但还没花过的
     *   4. 没额度但花过钱的，按花钱多少从高到低
     *   5. 剩下没额度也没花过的（保持分类原本的顺序）
     */
    private fun rank(row: CategoryBudgetRow): Int = when {
        row.isOverspent -> 0
        row.hasLimit && row.spentCents > 0L -> 1
        row.hasLimit -> 2
        row.spentCents > 0L -> 3
        else -> 4
    }

    /** 同一档里的次级排序键，越大越靠前 */
    private fun weight(row: CategoryBudgetRow): Long = when (rank(row)) {
        0 -> row.overspentCents
        1 -> (row.progress * 10000f).toLong()
        3 -> row.spentCents
        else -> 0L
    }

    /**
     * 排序：先按 [rank]**升序**（0 最靠前，也就是超支的最先看到），
     * 同一档里再按 [weight] 降序（数字越大越靠前）。
     */
    private val comparator: Comparator<CategoryBudgetRow> =
        compareBy<CategoryBudgetRow> { rank(it) }
            .thenByDescending { weight(it) }
}
