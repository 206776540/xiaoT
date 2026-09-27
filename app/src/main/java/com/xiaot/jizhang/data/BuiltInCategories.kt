package com.xiaot.jizhang.data

/**
 * 首次启动时灌入的内置分类（PRD 5.9）。
 *
 * 支出 12 个 + 收入 6 个。全部 isBuiltIn = true，用户可以改名、换图标、排序，但不能删除。
 */
object BuiltInCategories {

    data class Seed(val name: String, val emoji: String, val type: TxType)

    val EXPENSE: List<Seed> = listOf(
        Seed("餐饮", "🍚", TxType.EXPENSE),
        Seed("购物", "🛒", TxType.EXPENSE),
        Seed("交通", "🚌", TxType.EXPENSE),
        Seed("住房", "🏠", TxType.EXPENSE),
        Seed("娱乐", "🎮", TxType.EXPENSE),
        Seed("医疗", "💊", TxType.EXPENSE),
        Seed("学习", "📚", TxType.EXPENSE),
        Seed("日用", "🧻", TxType.EXPENSE),
        Seed("服饰", "👕", TxType.EXPENSE),
        Seed("通讯", "📱", TxType.EXPENSE),
        Seed("人情", "🎁", TxType.EXPENSE),
        Seed("其他", "📦", TxType.EXPENSE)
    )

    val INCOME: List<Seed> = listOf(
        Seed("工资", "💰", TxType.INCOME),
        Seed("奖金", "🏆", TxType.INCOME),
        Seed("兼职", "💼", TxType.INCOME),
        Seed("红包", "🧧", TxType.INCOME),
        Seed("理财", "📈", TxType.INCOME),
        Seed("其他", "📦", TxType.INCOME)
    )

    val ALL: List<Seed> = EXPENSE + INCOME

    /** 删除分类时，账目要归到的兜底分类名（PRD 7.2 第 5 条：改归属，不删数据） */
    const val FALLBACK_NAME = "其他"

    /** 记账页九宫格第一屏显示几个，其余收进「更多」 */
    const val GRID_FIRST_PAGE = 12
}
