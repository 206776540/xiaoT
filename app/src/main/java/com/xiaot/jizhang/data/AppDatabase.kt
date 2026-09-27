package com.xiaot.jizhang.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.xiaot.jizhang.data.dao.BudgetDao
import com.xiaot.jizhang.data.dao.CategoryDao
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
        TransactionEntity::class,
        CategoryEntity::class,
        BudgetEntity::class,
        NoteHistoryEntity::class,
        SettingEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun transactionDao(): TransactionDao
    abstract fun categoryDao(): CategoryDao
    abstract fun budgetDao(): BudgetDao
    abstract fun noteHistoryDao(): NoteHistoryDao
    abstract fun settingDao(): SettingDao

    companion object {
        const val NAME = "xiaot.db"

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

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2)
                .build()

        /** 测试用：内存数据库，跑完就没了 */
        fun buildInMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}
