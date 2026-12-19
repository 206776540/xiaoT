package com.xiaot.jizhang.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 收支方向 */
enum class TxType { EXPENSE, INCOME }

/**
 * 账本（需求 5：分账本，独立场景）。
 *
 * 每个账本的账目、预算、统计都是**互相隔离**的，
 * 比如「日常」「装修」「旅行」三个账本各记各的，互不串账。
 */
@Entity(tableName = "ledgers")
data class LedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val emoji: String = "📒",
    /** 默认账本不可删除 */
    val isDefault: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * 一笔账目。
 *
 * 设计要点（PRD 7.2）：
 *  - 金额用「分」的 Long 存，绝不用 Double
 *  - 照片只存**文件名**，不存完整路径（沙盒路径会变）
 *  - 带 createdAt / updatedAt，为将来的导出备份预留
 *  - 需求 5：带 ledgerId，所有查询都按账本隔离
 */
@Entity(
    tableName = "transactions",
    indices = [
        Index("categoryId"),
        // 需求 5：所有查询都先按账本过滤，索引以 ledgerId 打头
        Index("ledgerId", "dateEpochDay"),
        // 汇总查询是「账本 + 类型 + 日期范围」
        Index("ledgerId", "type", "dateEpochDay")
    ]
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /**
     * 所属账本（需求 5）。
     *
     * 声明 defaultValue = "1" 是必须的：Room 会拿实体定义去校验迁移后的表结构，
     * 如果实体没写默认值而数据库列有默认值，校验会失败。
     */
    @ColumnInfo(defaultValue = "1") val ledgerId: Long = 1L,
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
 * 月度预算。
 *
 * 需求 5：预算也按账本隔离 —— 主键是「账本 + 周期」。
 * 装修账本和日常账本各有各的预算，互不干扰。
 */
@Entity(tableName = "budgets", primaryKeys = ["ledgerId", "monthKey"])
data class BudgetEntity(
    @ColumnInfo(defaultValue = "1") val ledgerId: Long = 1L,
    val monthKey: String,
    val amountCents: Long,
    val overspendAlert: Boolean = true,
    val dailyReminder: Boolean = false,
    val updatedAt: Long
)

/**
 * 分类预算（需求 4：在总预算之下加分类额度）。
 *
 * 比如总预算 3000 元，可以再规定「餐饮 1000、购物 500、交通 300」，
 * 花超了单独标红，不用等到总预算爆掉才发现。
 *
 * 主键是「账本 + 周期 + 分类」：
 *  - 带 ledgerId：和账目、总预算一样按账本隔离
 *  - monthKey 用和总预算**同一套周期口径**（[com.xiaot.jizhang.util.CyclePeriod.key]），
 *    所以「每月 5 号开始记账」时，9 月账期的分类预算 key 是 `2026-09-05`
 */
@Entity(
    tableName = "category_budgets",
    primaryKeys = ["ledgerId", "monthKey", "categoryId"],
    indices = [Index("categoryId")]
)
data class CategoryBudgetEntity(
    @ColumnInfo(defaultValue = "1") val ledgerId: Long = 1L,
    val monthKey: String,
    val categoryId: Long,
    /** 该分类的额度，单位「分」 */
    val amountCents: Long,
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

    /** 按键震动开关（需求 18）。和音效分开，各管各的 */
    const val VIBRATE_ENABLED = "vibrate_enabled" // true / false

    /** 每月记账周期的开始日（需求 6），1~28 */
    const val MONTH_START_DAY = "month_start_day"

    /** 当前选中的账本 id（需求 5 分账本） */
    const val CURRENT_LEDGER_ID = "current_ledger_id"

    /** 数据库结构版本，将来做导出/升级用（PRD 7.3 预留 4） */
    const val DB_SCHEMA_VERSION = "db_schema_version"

    // ---------- 需求 19 · AI 记账（都存在 settings 表，不升数据库版本） ----------

    /** AI 服务商预设 id：deepseek / zhipu / orcarouter / custom */
    const val AI_PROVIDER = "ai_provider"

    /** 接口地址，如 https://api.deepseek.com */
    const val AI_BASE_URL = "ai_base_url"

    /** 模型名，如 deepseek-flash */
    const val AI_MODEL = "ai_model"

    /** API Key。只存在本机；不写日志、不进导出、不进 git */
    const val AI_API_KEY = "ai_api_key"

    /** 「自动记账」开关：true 时识别到完整账目直接入账（默认 false） */
    const val AI_AUTO_RECORD = "ai_auto_record"
}
