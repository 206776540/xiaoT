package com.xiaot.jizhang.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.xiaot.jizhang.data.dao.BudgetDao
import com.xiaot.jizhang.data.dao.CategoryBudgetDao
import com.xiaot.jizhang.data.dao.CategoryDao
import com.xiaot.jizhang.data.dao.LedgerDao
import com.xiaot.jizhang.data.dao.NoteHistoryDao
import com.xiaot.jizhang.data.dao.SettingDao
import com.xiaot.jizhang.data.dao.TransactionDao

/**
 * 本地数据库。
 *
 * 【PRD 7.1】所有数据存在 App 私有目录的 `xiaot.db` 里，不需要任何存储权限。
 * 照片另外放在 `files/photos/`，表里只存文件名。
 */
@Database(
    entities = [
        LedgerEntity::class,
        TransactionEntity::class,
        CategoryEntity::class,
        BudgetEntity::class,
        CategoryBudgetEntity::class,
        NoteHistoryEntity::class,
        SettingEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun ledgerDao(): LedgerDao
    abstract fun transactionDao(): TransactionDao
    abstract fun categoryDao(): CategoryDao
    abstract fun budgetDao(): BudgetDao
    abstract fun categoryBudgetDao(): CategoryBudgetDao
    abstract fun noteHistoryDao(): NoteHistoryDao
    abstract fun settingDao(): SettingDao

    companion object {
        const val NAME = "xiaot.db"

        /** 默认账本的固定 id，老数据迁移过来都归到它名下 */
        const val DEFAULT_LEDGER_ID = 1L

        /**
         * v1 -> v2：给账目表加复合索引 (type, dateEpochDay)。
         *
         * 【为什么不用 fallbackToDestructiveMigration】那会把用户已有的账目全部清掉。
         * 加索引是纯结构变更，用一条 CREATE INDEX 就能平滑升级，数据一条不动。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_transactions_type_dateEpochDay " +
                        "ON transactions(type, dateEpochDay)"
                )
            }
        }

        /**
         * v2 -> v3：加入「分账本」（需求 5）。
         *
         * 步骤：
         *  1. 建 ledgers 表，并插入一个默认账本「日常」（自增 id 自然是 1）
         *  2. 给 transactions 加 ledgerId 列，默认 1 —— **老账目自动归入默认账本，一条不丢**
         *  3. 把旧索引换成以 ledgerId 打头的新索引
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ledgers` (
                        `id` INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                        `name` TEXT NOT NULL,
                        `emoji` TEXT NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT INTO ledgers (name, emoji, isDefault, sortOrder, createdAt, updatedAt) " +
                        "VALUES ('日常', '📒', 1, 0, 0, 0)"
                )
                db.execSQL(
                    "ALTER TABLE transactions ADD COLUMN ledgerId INTEGER NOT NULL DEFAULT 1"
                )
                // 旧索引不再适用于「按账本过滤」的查询，换掉
                db.execSQL("DROP INDEX IF EXISTS index_transactions_dateEpochDay")
                db.execSQL("DROP INDEX IF EXISTS index_transactions_type_dateEpochDay")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_transactions_ledgerId_dateEpochDay " +
                        "ON transactions(ledgerId, dateEpochDay)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_transactions_ledgerId_type_dateEpochDay " +
                        "ON transactions(ledgerId, type, dateEpochDay)"
                )
                // 预算表主键加上账本维度（需求 5）
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `budgets_new` (
                        `ledgerId` INTEGER NOT NULL DEFAULT 1,
                        `monthKey` TEXT NOT NULL,
                        `amountCents` INTEGER NOT NULL,
                        `overspendAlert` INTEGER NOT NULL,
                        `dailyReminder` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`ledgerId`, `monthKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT INTO budgets_new (ledgerId, monthKey, amountCents, overspendAlert, dailyReminder, updatedAt) " +
                        "SELECT 1, monthKey, amountCents, overspendAlert, dailyReminder, updatedAt FROM budgets"
                )
                db.execSQL("DROP TABLE IF EXISTS budgets")
                db.execSQL("ALTER TABLE budgets_new RENAME TO budgets")
            }
        }

        /**
         * v3 -> v4：加入「分类预算」（需求 4）。
         *
         * 纯新增一张表，**不动任何已有数据**。老用户升级后账目、预算、照片全都在，
         * 只是预算页多出一块"分类额度"可以填。
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `category_budgets` (
                        `ledgerId` INTEGER NOT NULL DEFAULT 1,
                        `monthKey` TEXT NOT NULL,
                        `categoryId` INTEGER NOT NULL,
                        `amountCents` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`ledgerId`, `monthKey`, `categoryId`)
                    )
                    """.trimIndent()
                )
                // 删分类时要顺手删掉它的额度，所以按 categoryId 建索引
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_category_budgets_categoryId " +
                        "ON category_budgets(categoryId)"
                )
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()

        /** 测试用：内存数据库，跑完就没了 */
        fun buildInMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}
