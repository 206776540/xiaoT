package com.xiaot.jizhang.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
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
    version = 1,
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

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                // 第一版没有备份恢复，不提供破坏性迁移，宁可崩溃也不要静默清库
                .build()

        /** 测试用：内存数据库，跑完就没了 */
        fun buildInMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}
