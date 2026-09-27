package com.xiaot.jizhang.util

import java.time.LocalDate

/**
 * 记账统计（需求 16）。
 */
data class LedgerStats(
    /** 记账总笔数 */
    val totalCount: Int,
    /** 记账总天数：有多少天记过账 */
    val totalDays: Int,
    /** 当前连续打卡天数 */
    val currentStreak: Int,
    /** 历史最长连续天数 */
    val longestStreak: Int
) {
    val hasAny: Boolean get() = totalCount > 0
}

/**
 * 统计计算（需求 16：连续打卡、记账总天数、记账总笔数）。
 *
 * 纯函数，输入是「有记账的那些天」的 epochDay 集合和总笔数。
 *
 * **连续打卡的口径**：
 *  - 今天记了 → 从今天往回数连续多少天
 *  - 今天还没记，但昨天记了 → 从昨天往回数（给今天留个缓冲，白天不会显示断签）
 *  - 今天和昨天都没记 → 0
 */
object StatsCalculator {

    fun compute(
        recordedDays: Collection<Long>,
        totalCount: Int,
        today: LocalDate
    ): LedgerStats {
        if (recordedDays.isEmpty()) {
            return LedgerStats(totalCount = totalCount, totalDays = 0, currentStreak = 0, longestStreak = 0)
        }
        val days = recordedDays.toHashSet()
        val todayEpoch = today.toEpochDay()

        val current = when {
            days.contains(todayEpoch) -> countBack(days, todayEpoch)
            days.contains(todayEpoch - 1) -> countBack(days, todayEpoch - 1)
            else -> 0
        }

        return LedgerStats(
            totalCount = totalCount,
            totalDays = days.size,
            currentStreak = current,
            longestStreak = longestStreak(days)
        )
    }

    private fun countBack(days: Set<Long>, from: Long): Int {
        var cursor = from
        var n = 0
        while (days.contains(cursor)) {
            n++
            cursor--
        }
        return n
    }

    /** 历史最长连续天数 */
    fun longestStreak(recordedDays: Collection<Long>): Int {
        if (recordedDays.isEmpty()) return 0
        val sorted = recordedDays.toSortedSet().toList()
        var best = 1
        var run = 1
        for (i in 1 until sorted.size) {
            run = if (sorted[i] == sorted[i - 1] + 1L) run + 1 else 1
            if (run > best) best = run
        }
        return best
    }
}
