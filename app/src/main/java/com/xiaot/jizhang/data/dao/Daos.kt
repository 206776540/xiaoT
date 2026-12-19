package com.xiaot.jizhang.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.xiaot.jizhang.data.BudgetEntity
import com.xiaot.jizhang.data.CategoryBudgetEntity
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.LedgerEntity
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

    // ---------- 明细页：按账本 + 日期范围查流水（需求 5）----------

    @Query(
        """
        SELECT * FROM transactions
        WHERE ledgerId = :ledgerId AND dateEpochDay BETWEEN :startDay AND :endDay
        ORDER BY dateEpochDay DESC, createdAt DESC
        """
    )
    fun observeByDayRange(ledgerId: Long, startDay: Long, endDay: Long): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        WHERE ledgerId = :ledgerId AND dateEpochDay BETWEEN :startDay AND :endDay
        ORDER BY dateEpochDay DESC, createdAt DESC
        """
    )
    suspend fun getByDayRange(ledgerId: Long, startDay: Long, endDay: Long): List<TransactionEntity>

    // ---------- 合计 ----------

    @Query(
        """
        SELECT COALESCE(SUM(amountCents), 0) FROM transactions
        WHERE ledgerId = :ledgerId AND type = :type AND dateEpochDay BETWEEN :startDay AND :endDay
        """
    )
    fun observeSum(ledgerId: Long, type: String, startDay: Long, endDay: Long): Flow<Long>

    @Query(
        """
        SELECT COALESCE(SUM(amountCents), 0) FROM transactions
        WHERE ledgerId = :ledgerId AND type = :type AND dateEpochDay BETWEEN :startDay AND :endDay
        """
    )
    suspend fun sum(ledgerId: Long, type: String, startDay: Long, endDay: Long): Long

    // ---------- 图表页：按分类聚合 ----------

    @Query(
        """
        SELECT categoryId AS categoryId, SUM(amountCents) AS total
        FROM transactions
        WHERE ledgerId = :ledgerId AND type = :type AND dateEpochDay BETWEEN :startDay AND :endDay
        GROUP BY categoryId
        ORDER BY total DESC
        """
    )
    fun observeSumByCategory(ledgerId: Long, type: String, startDay: Long, endDay: Long): Flow<List<CategorySum>>

    /**
     * v1.4.5：按天聚合的响应式版本。
     * 图表页原来只查一次 sumByDay + observeSumByCategory.first()：
     * 停在图表页时如果有账目变化（自动记账延迟入账、3 秒待删除到期、撤销），图不会跟着变。
     * 改用 Flow 之后 transactions 表一变，Room 自动重新查询并推给图表。
     */
    @Query(
        """
        SELECT dateEpochDay AS day, SUM(amountCents) AS total
        FROM transactions
        WHERE ledgerId = :ledgerId AND type = :type AND dateEpochDay BETWEEN :startDay AND :endDay
        GROUP BY dateEpochDay
        ORDER BY dateEpochDay ASC
        """
    )
    fun observeSumByDay(ledgerId: Long, type: String, startDay: Long, endDay: Long): Flow<List<DaySum>>

    @Query(
        """
        SELECT dateEpochDay AS day, SUM(amountCents) AS total
        FROM transactions
        WHERE ledgerId = :ledgerId AND type = :type AND dateEpochDay BETWEEN :startDay AND :endDay
        GROUP BY dateEpochDay
        ORDER BY dateEpochDay ASC
        """
    )
    suspend fun sumByDay(ledgerId: Long, type: String, startDay: Long, endDay: Long): List<DaySum>

    /** 点折线某天时，看当天最大 3 笔（PRD 5.3） */
    @Query(
        """
        SELECT * FROM transactions
        WHERE ledgerId = :ledgerId AND type = :type AND dateEpochDay = :day
        ORDER BY amountCents DESC
        LIMIT 3
        """
    )
    suspend fun topThreeOfDay(ledgerId: Long, type: String, day: Long): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions WHERE ledgerId = :ledgerId")
    fun observeCount(ledgerId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM transactions WHERE ledgerId = :ledgerId")
    suspend fun countIn(ledgerId: Long): Int

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun count(): Int

    /**
     * 有记账的那些天（去重），按账本隔离。
     * 需求 16 的「记账总天数」和「连续打卡」都靠它算。
     */
    @Query("SELECT DISTINCT dateEpochDay FROM transactions WHERE ledgerId = :ledgerId")
    suspend fun distinctDays(ledgerId: Long): List<Long>

    /** 第一笔账的日期，用来算「已用天数」 */
    @Query("SELECT MIN(dateEpochDay) FROM transactions WHERE ledgerId = :ledgerId")
    suspend fun firstDay(ledgerId: Long): Long?

    /**
     * 上面那两个的**响应式版本**（bug 17）。
     *
     * 「我的」页要在记账之后立刻刷新统计数字，
     * 原来用 `distinctDays()` / `firstDay()` 只查一次，账目变了页面还是老数字。
     * 换成 Flow 之后，Room 会在 transactions 表变化时自动重新查询。
     *
     * 【为什么这把日期全查出来、而不是查 COUNT(DISTINCT)】
     * 连续打卡需要知道**具体是哪几天**，光有天数算不出来。
     * 而且只查一条 SQL 就只有一次推送 —— 如果拆成"天数"和"笔数"两条 Flow 再 combine，
     * 一次记账会推出两个中间状态，界面会闪一下错误数字（天数已更新、笔数还没更新）。
     */
    @Query(
        "SELECT dateEpochDay FROM transactions WHERE ledgerId = :ledgerId " +
            "ORDER BY dateEpochDay"
    )
    fun observeAllDays(ledgerId: Long): Flow<List<Long>>

    @Query("SELECT MIN(dateEpochDay) FROM transactions WHERE ledgerId = :ledgerId")
    fun observeFirstDay(ledgerId: Long): Flow<Long?>

    // ---------- 相册 ----------

    @Query(
        """
        SELECT * FROM transactions
        WHERE ledgerId = :ledgerId AND photoName IS NOT NULL
        ORDER BY dateEpochDay DESC, createdAt DESC
        """
    )
    fun observeWithPhoto(ledgerId: Long): Flow<List<TransactionEntity>>

    @Query("SELECT COUNT(*) FROM transactions WHERE ledgerId = :ledgerId AND photoName IS NOT NULL")
    fun observePhotoCount(ledgerId: Long): Flow<Int>

    // ---------- 搜索（需求 9）----------

    /**
     * 按「备注 / 分类名 / 金额」搜索，**跨整个账本的历史**（不只当前账期）。
     *
     * @param like        已经拼好并且转义过的模式串，如 "%午饭%"
     * @param amountCents 纯数字输入解析出来的金额；不是纯数字传 null
     * @param type        限定收支方向，null 表示不限
     *
     * 【ESCAPE '\' 是干嘛的】用户搜 "50%" 时，`%` 必须当普通字符，
     * 否则 LIKE 会把它当通配符，搜出一堆不相关的账。
     * 注意这里的 `'\'` 在 Kotlin 三引号字符串里就是**一个反斜杠**，不是转义序列。
     */
    @Query(
        """
        SELECT * FROM transactions
        WHERE ledgerId = :ledgerId
          AND (:type IS NULL OR type = :type)
          AND (
            note LIKE :like ESCAPE '\'
            OR categoryId IN (SELECT id FROM categories WHERE name LIKE :like ESCAPE '\')
            OR (:amountCents IS NOT NULL AND amountCents = :amountCents)
          )
        ORDER BY dateEpochDay DESC, createdAt DESC
        LIMIT :limit
        """
    )
    suspend fun search(
        ledgerId: Long,
        like: String,
        amountCents: Long?,
        type: String?,
        limit: Int
    ): List<TransactionEntity>

    /** 搜索命中的条数（用来判断是不是被 limit 截断了） */
    @Query(
        """
        SELECT COUNT(*) FROM transactions
        WHERE ledgerId = :ledgerId
          AND (:type IS NULL OR type = :type)
          AND (
            note LIKE :like ESCAPE '\'
            OR categoryId IN (SELECT id FROM categories WHERE name LIKE :like ESCAPE '\')
            OR (:amountCents IS NOT NULL AND amountCents = :amountCents)
          )
        """
    )
    suspend fun searchCount(
        ledgerId: Long,
        like: String,
        amountCents: Long?,
        type: String?
    ): Int

    /** 换手机 / 清缓存前把所有照片名捞出来，用于清理孤儿文件（跨账本） */
    @Query("SELECT photoName FROM transactions WHERE photoName IS NOT NULL")
    suspend fun allPhotoNames(): List<String>

    // ---------- 删除分类时改归属（PRD 7.2 第 5 条）----------

    @Query("UPDATE transactions SET categoryId = :toCategoryId, updatedAt = :now WHERE categoryId = :fromCategoryId")
    suspend fun reassignCategory(fromCategoryId: Long, toCategoryId: Long, now: Long)

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId = :categoryId")
    suspend fun countByCategory(categoryId: Long): Int

    // ---------- 账本相关（需求 5）----------

    @Query("SELECT COUNT(*) FROM transactions WHERE ledgerId = :ledgerId")
    suspend fun countByLedger(ledgerId: Long): Int

    @Query("DELETE FROM transactions WHERE ledgerId = :ledgerId")
    suspend fun deleteByLedger(ledgerId: Long)

    /** 把某个账本下的账目整体搬到另一个账本（删账本时用） */
    @Query("UPDATE transactions SET ledgerId = :toLedgerId, updatedAt = :now WHERE ledgerId = :fromLedgerId")
    suspend fun reassignLedger(fromLedgerId: Long, toLedgerId: Long, now: Long)
}

@Dao
interface LedgerDao {

    @Insert
    suspend fun insert(ledger: LedgerEntity): Long

    @Update
    suspend fun update(ledger: LedgerEntity)

    @Query("DELETE FROM ledgers WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM ledgers ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<LedgerEntity>>

    @Query("SELECT * FROM ledgers ORDER BY sortOrder ASC, id ASC")
    suspend fun getAll(): List<LedgerEntity>

    @Query("SELECT * FROM ledgers WHERE id = :id")
    suspend fun getById(id: Long): LedgerEntity?

    @Query("SELECT * FROM ledgers WHERE isDefault = 1 LIMIT 1")
    suspend fun getDefault(): LedgerEntity?

    @Query("SELECT COUNT(*) FROM ledgers")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM ledgers")
    suspend fun maxSortOrder(): Int

    @Query("DELETE FROM ledgers")
    suspend fun deleteAll()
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

    /** 需求 5：预算是「账本 + 周期」维度的 */
    @Query("SELECT * FROM budgets WHERE ledgerId = :ledgerId AND monthKey = :monthKey")
    suspend fun get(ledgerId: Long, monthKey: String): BudgetEntity?

    @Query("SELECT * FROM budgets WHERE ledgerId = :ledgerId AND monthKey = :monthKey")
    fun observe(ledgerId: Long, monthKey: String): Flow<BudgetEntity?>

    @Query("DELETE FROM budgets")
    suspend fun deleteAll()
}

@Dao
interface CategoryBudgetDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(budget: CategoryBudgetEntity)

    /** 某个账本 + 某个周期下的全部分类额度 */
    @Query("SELECT * FROM category_budgets WHERE ledgerId = :ledgerId AND monthKey = :monthKey")
    suspend fun list(ledgerId: Long, monthKey: String): List<CategoryBudgetEntity>

    @Query("SELECT * FROM category_budgets WHERE ledgerId = :ledgerId AND monthKey = :monthKey")
    fun observe(ledgerId: Long, monthKey: String): Flow<List<CategoryBudgetEntity>>

    @Query(
        "DELETE FROM category_budgets " +
            "WHERE ledgerId = :ledgerId AND monthKey = :monthKey AND categoryId = :categoryId"
    )
    suspend fun remove(ledgerId: Long, monthKey: String, categoryId: Long)

    /** 删分类时顺手清掉它的额度，免得留下指不到分类的孤儿行 */
    @Query("DELETE FROM category_budgets WHERE categoryId = :categoryId")
    suspend fun deleteByCategory(categoryId: Long)

    /** 删账本时清掉这个账本的所有分类额度 */
    @Query("DELETE FROM category_budgets WHERE ledgerId = :ledgerId")
    suspend fun deleteByLedger(ledgerId: Long)

    @Query("DELETE FROM category_budgets")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM category_budgets")
    suspend fun count(): Int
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
