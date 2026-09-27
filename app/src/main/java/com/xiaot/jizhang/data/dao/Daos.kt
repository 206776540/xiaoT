package com.xiaot.jizhang.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.xiaot.jizhang.data.BudgetEntity
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.NoteHistoryEntity
import com.xiaot.jizhang.data.SettingEntity
import com.xiaot.jizhang.data.TransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {

    @Insert
    suspend fun insert(tx: TransactionEntity): Long

    /** 批量插入，性能测试和将来导入数据用 */
    @Insert
    suspend fun insertAll(items: List<TransactionEntity>)

    @Update
    suspend fun update(tx: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getById(id: Long): TransactionEntity?

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()

    // ---------- 明细页：按月查流水 ----------

    @Query(
        """
        SELECT * FROM transactions
        WHERE dateEpochDay BETWEEN :startDay AND :endDay
        ORDER BY dateEpochDay DESC, createdAt DESC
        """
    )
    fun observeByDayRange(startDay: Long, endDay: Long): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        WHERE dateEpochDay BETWEEN :startDay AND :endDay
        ORDER BY dateEpochDay DESC, createdAt DESC
        """
    )
    suspend fun getByDayRange(startDay: Long, endDay: Long): List<TransactionEntity>

    // ---------- 合计 ----------

    @Query(
        """
        SELECT COALESCE(SUM(amountCents), 0) FROM transactions
        WHERE type = :type AND dateEpochDay BETWEEN :startDay AND :endDay
        """
    )
    fun observeSum(type: String, startDay: Long, endDay: Long): Flow<Long>

    @Query(
        """
        SELECT COALESCE(SUM(amountCents), 0) FROM transactions
        WHERE type = :type AND dateEpochDay BETWEEN :startDay AND :endDay
        """
    )
    suspend fun sum(type: String, startDay: Long, endDay: Long): Long

    // ---------- 图表页：按分类聚合 ----------

    @Query(
        """
        SELECT categoryId AS categoryId, SUM(amountCents) AS total
        FROM transactions
        WHERE type = :type AND dateEpochDay BETWEEN :startDay AND :endDay
        GROUP BY categoryId
        ORDER BY total DESC
        """
    )
    fun observeSumByCategory(type: String, startDay: Long, endDay: Long): Flow<List<CategorySum>>

    @Query(
        """
        SELECT dateEpochDay AS day, SUM(amountCents) AS total
        FROM transactions
        WHERE type = :type AND dateEpochDay BETWEEN :startDay AND :endDay
        GROUP BY dateEpochDay
        ORDER BY dateEpochDay ASC
        """
    )
    suspend fun sumByDay(type: String, startDay: Long, endDay: Long): List<DaySum>

    /** 点折线某天时，看当天最大 3 笔（PRD 5.3） */
    @Query(
        """
        SELECT * FROM transactions
        WHERE type = :type AND dateEpochDay = :day
        ORDER BY amountCents DESC
        LIMIT 3
        """
    )
    suspend fun topThreeOfDay(type: String, day: Long): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun count(): Int

    /**
     * 有记账的那些天（去重）。
     * 需求 16 的「记账总天数」和「连续打卡」都靠它算。
     */
    @Query("SELECT DISTINCT dateEpochDay FROM transactions")
    suspend fun distinctDays(): List<Long>

    /** 第一笔账的日期，用来算「已用天数」 */
    @Query("SELECT MIN(dateEpochDay) FROM transactions")
    suspend fun firstDay(): Long?

    // ---------- 相册 ----------

    @Query("SELECT * FROM transactions WHERE photoName IS NOT NULL ORDER BY dateEpochDay DESC, createdAt DESC")
    fun observeWithPhoto(): Flow<List<TransactionEntity>>

    @Query("SELECT COUNT(*) FROM transactions WHERE photoName IS NOT NULL")
    fun observePhotoCount(): Flow<Int>

    /** 换手机 / 清缓存前把所有照片名捞出来，用于清理孤儿文件 */
    @Query("SELECT photoName FROM transactions WHERE photoName IS NOT NULL")
    suspend fun allPhotoNames(): List<String>

    // ---------- 删除分类时改归属（PRD 7.2 第 5 条）----------

    @Query("UPDATE transactions SET categoryId = :toCategoryId, updatedAt = :now WHERE categoryId = :fromCategoryId")
    suspend fun reassignCategory(fromCategoryId: Long, toCategoryId: Long, now: Long)

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId = :categoryId")
    suspend fun countByCategory(categoryId: Long): Int
}

/** 分类聚合结果 */
data class CategorySum(val categoryId: Long, val total: Long)

/** 按天聚合结果 */
data class DaySum(val day: Long, val total: Long)

@Dao
interface CategoryDao {

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Insert
    suspend fun insertAll(categories: List<CategoryEntity>)

    @Update
    suspend fun update(category: CategoryEntity)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM categories WHERE type = :type ORDER BY sortOrder ASC, id ASC")
    fun observeByType(type: String): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE type = :type ORDER BY sortOrder ASC, id ASC")
    suspend fun getByType(type: String): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getById(id: Long): CategoryEntity?

    @Query("SELECT * FROM categories WHERE type = :type AND name = :name LIMIT 1")
    suspend fun findByName(type: String, name: String): CategoryEntity?

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM categories WHERE type = :type")
    suspend fun countByType(type: String): Int

    @Query("UPDATE categories SET sortOrder = :order, updatedAt = :now WHERE id = :id")
    suspend fun updateSortOrder(id: Long, order: Int, now: Long)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM categories WHERE type = :type")
    suspend fun maxSortOrder(type: String): Int
}

@Dao
interface BudgetDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(budget: BudgetEntity)

    @Query("SELECT * FROM budgets WHERE monthKey = :monthKey")
    suspend fun getByMonth(monthKey: String): BudgetEntity?

    @Query("SELECT * FROM budgets WHERE monthKey = :monthKey")
    fun observeByMonth(monthKey: String): Flow<BudgetEntity?>

    @Query("DELETE FROM budgets")
    suspend fun deleteAll()
}

@Dao
interface NoteHistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: NoteHistoryEntity)

    @Query("SELECT * FROM note_history WHERE text = :text LIMIT 1")
    suspend fun find(text: String): NoteHistoryEntity?

    /**
     * 备注智能提示：按「用得多 + 最近用过」排序，返回匹配的历史备注。
     */
    @Query(
        """
        SELECT * FROM note_history
        WHERE text LIKE :prefix || '%'
        ORDER BY useCount DESC, lastUsedAt DESC
        LIMIT :limit
        """
    )
    suspend fun suggestByPrefix(prefix: String, limit: Int = 8): List<NoteHistoryEntity>

    @Query("SELECT * FROM note_history ORDER BY lastUsedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int = 20): List<NoteHistoryEntity>

    @Query("DELETE FROM note_history")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM note_history")
    suspend fun count(): Int
}

@Dao
interface SettingDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(setting: SettingEntity)

    @Query("SELECT value FROM settings WHERE key = :key")
    suspend fun get(key: String): String?

    @Query("SELECT value FROM settings WHERE key = :key")
    fun observe(key: String): Flow<String?>

    @Query("DELETE FROM settings WHERE key = :key")
    suspend fun remove(key: String)

    @Query("DELETE FROM settings")
    suspend fun deleteAll()
}
