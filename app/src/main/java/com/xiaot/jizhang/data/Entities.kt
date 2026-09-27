package com.xiaot.jizhang.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 收支方向 */
enum class TxType { EXPENSE, INCOME }

/**
 * 一笔账目。
 *
 * 设计要点（PRD 7.2）：
 *  - 金额用「分」的 Long 存，绝不用 Double
 *  - 照片只存**文件名**，不存完整路径（沙盒路径会变）
 *  - 带 createdAt / updatedAt，为将来的导出备份预留
 */
@Entity(
    tableName = "transactions",
    indices = [
        Index("dateEpochDay"),
        Index("categoryId"),
        // 需求 2：所有汇总查询都是「按类型 + 按日期范围」过滤，加复合索引避免全表扫描
        Index("type", "dateEpochDay")
    ]
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val type: String,
    /** 金额，单位「分」，恒为正数；正负由 type 决定 */
    val amountCents: Long,
    val categoryId: Long,
    val note: String = "",
    /** 用 LocalDate.toEpochDay() 存日期，天然可排序、无时区问题 */
    val dateEpochDay: Long,
    /** 照片文件名，如 "20260926_083012_a1b2c3.jpg"；没有照片就是 null */
    val photoName: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * 分类。
 *
 * 内置分类 isBuiltIn = true，不可删除，只能改名和换图标（PRD 5.9）。
 */
@Entity(
    tableName = "categories",
    indices = [Index(value = ["type", "sortOrder"])]
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val emoji: String,
    val type: String,
    val sortOrder: Int,
    val isBuiltIn: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * 月度预算。一个月一条，主键就是月份键 "2026-09"。
 */
@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey val monthKey: String,
    val amountCents: Long,
    val overspendAlert: Boolean = true,
    val dailyReminder: Boolean = false,
    val updatedAt: Long
)

/**
 * 备注历史，用于「备注智能提示」（PRD 5.1）。
 * 记一笔就往这里累加一次使用次数。
 */
@Entity(tableName = "note_history")
data class NoteHistoryEntity(
    @PrimaryKey val text: String,
    val useCount: Int = 1,
    val lastUsedAt: Long
)

/**
 * 设置项，键值对。
 * 键名见 [SettingsKeys]。
 */
@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String
)

/** 设置项的键 */
object SettingsKeys {
    const val THEME_MODE = "theme_mode"          // LIGHT / DARK / SYSTEM
    const val SOUND_ENABLED = "sound_enabled"    // true / false
    const val HIDE_AMOUNT = "hide_amount"        // true / false
    const val DETAIL_TAB = "detail_tab"          // 明细页上次看的年月，如 "2026-09"

    /** 每日预算结余提醒开关（PRD 5.4） */
    const val DAILY_REMINDER = "daily_reminder"  // true / false

    /** 超支提醒开关（PRD 5.4） */
    const val OVERSPEND_ALERT = "overspend_alert" // true / false

    /** 每月记账周期的开始日（需求 6），1~28 */
    const val MONTH_START_DAY = "month_start_day"

    /** 当前选中的账本 id（需求 5 分账本） */
    const val CURRENT_LEDGER_ID = "current_ledger_id"

    /** 数据库结构版本，将来做导出/升级用（PRD 7.3 预留 4） */
    const val DB_SCHEMA_VERSION = "db_schema_version"
}
