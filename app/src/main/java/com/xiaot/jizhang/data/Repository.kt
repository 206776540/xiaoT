package com.xiaot.jizhang.data

import com.xiaot.jizhang.data.dao.BudgetDao
import com.xiaot.jizhang.data.dao.CategoryDao
import com.xiaot.jizhang.data.dao.CategorySum
import com.xiaot.jizhang.data.dao.DaySum
import com.xiaot.jizhang.data.dao.NoteHistoryDao
import com.xiaot.jizhang.data.dao.SettingDao
import com.xiaot.jizhang.data.dao.TransactionDao
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.MonthCycle
import com.xiaot.jizhang.util.CyclePeriod
import com.xiaot.jizhang.util.PhotoStore
import com.xiaot.jizhang.util.LedgerStats
import com.xiaot.jizhang.util.StatsCalculator
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 业务仓库：界面只跟它打交道，不直接碰数据库。
 *
 * 这一层负责把 PRD 里那些「必须遵守」的规则落到实处，例如：
 *  - 删分类要改归属而不是删账目（PRD 7.2 第 5 条）
 *  - 删账目要连照片一起删（PRD 7.2 第 4 条）
 *  - 保存要过校验（PRD 5.1）
 */
class Repository(
    private val db: AppDatabase,
    private val photoStore: PhotoStore,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    private val txDao: TransactionDao = db.transactionDao()
    private val categoryDao: CategoryDao = db.categoryDao()
    private val budgetDao: BudgetDao = db.budgetDao()
    private val noteDao: NoteHistoryDao = db.noteHistoryDao()
    private val settingDao: SettingDao = db.settingDao()

    // ==================== 初始化 ====================

    /**
     * 首次启动灌入内置分类。已经有分类就什么都不做。
     * 返回是否真的灌了。
     */
    suspend fun ensureSeeded(): Boolean {
        if (categoryDao.count() > 0) return false
        val ts = now()
        val list = BuiltInCategories.ALL.mapIndexed { index, seed ->
            // 每个类型内部单独排序：支出 0..11，收入 0..5
            val order = if (seed.type == TxType.EXPENSE) index else index - BuiltInCategories.EXPENSE.size
            CategoryEntity(
                name = seed.name,
                emoji = seed.emoji,
                type = seed.type.name,
                sortOrder = order,
                isBuiltIn = true,
                createdAt = ts,
                updatedAt = ts
            )
        }
        categoryDao.insertAll(list)
        settingDao.put(SettingEntity(SettingsKeys.DB_SCHEMA_VERSION, "1"))
        return true
    }

    // ==================== 记账 ====================

    /**
     * 保存一笔账（新增或编辑）。
     * @return 校验失败返回 [TxError]，成功返回 null
     */
    suspend fun saveTransaction(draft: TxDraft): TxError? {
        val amount = draft.amountCents
        TxValidator.validate(draft.categoryId, amount ?: 0L)?.let { return it }
        val categoryId = draft.categoryId!!
        // 分类必须真实存在
        categoryDao.getById(categoryId) ?: return TxError.CategoryMissing
        val ts = now()
        if (draft.isEditing) {
            val old = txDao.getById(draft.id) ?: return TxError.CategoryMissing
            // 编辑时如果换了照片，把旧照片删掉
            if (old.photoName != null && old.photoName != draft.photoName) {
                photoStore.delete(old.photoName)
            }
            txDao.update(
                old.copy(
                    type = draft.type.name,
                    amountCents = amount!!,
                    categoryId = categoryId,
                    note = draft.note.trim(),
                    dateEpochDay = draft.dateEpochDay,
                    photoName = draft.photoName,
                    updatedAt = ts
                )
            )
        } else {
            txDao.insert(
                TransactionEntity(
                    type = draft.type.name,
                    amountCents = amount!!,
                    categoryId = categoryId,
                    note = draft.note.trim(),
                    dateEpochDay = draft.dateEpochDay,
                    photoName = draft.photoName,
                    createdAt = ts,
                    updatedAt = ts
                )
            )
        }
        recordNote(draft.note)
        return null
    }

    /** 删除一笔账，同时删掉它的照片（PRD 7.2 第 4 条） */
    suspend fun deleteTransaction(id: Long) {
        val tx = txDao.getById(id) ?: return
        txDao.deleteById(id)
        photoStore.delete(tx.photoName)
    }

    suspend fun getTransaction(id: Long): TransactionEntity? = txDao.getById(id)

    // ==================== 自定义记账周期（需求 6）====================

    /** 从设置里读「每月开始日」，读不到就用 1 号 */
    suspend fun monthStartDay(): Int {
        val raw = settingDao.get(SettingsKeys.MONTH_START_DAY)?.toIntOrNull()
        return MonthCycle.normalize(raw ?: MonthCycle.DEFAULT_START_DAY)
    }

    suspend fun setMonthStartDay(day: Int) {
        settingDao.put(SettingEntity(SettingsKeys.MONTH_START_DAY, MonthCycle.normalize(day).toString()))
    }

    /** 某一天属于哪个记账周期 */
    suspend fun periodOf(date: LocalDate): CyclePeriod =
        MonthCycle.periodOf(date, monthStartDay())

    /** 今天所在的记账周期 */
    suspend fun currentPeriod(today: LocalDate = LocalDate.now()): CyclePeriod = periodOf(today)

    /** 观察某个记账周期的流水 */
    fun observePeriod(p: CyclePeriod): Flow<List<TransactionEntity>> =
        txDao.observeByDayRange(p.startEpochDay, p.endEpochDay)

    suspend fun periodList(p: CyclePeriod): List<TransactionEntity> =
        txDao.getByDayRange(p.startEpochDay, p.endEpochDay)

    suspend fun periodSum(type: TxType, p: CyclePeriod): Long =
        txDao.sum(type.name, p.startEpochDay, p.endEpochDay)

    suspend fun sumByCategoryIn(type: TxType, p: CyclePeriod): List<CategorySum> =
        txDao.observeSumByCategory(type.name, p.startEpochDay, p.endEpochDay).first()

    suspend fun sumByDayIn(type: TxType, p: CyclePeriod): List<DaySum> =
        txDao.sumByDay(type.name, p.startEpochDay, p.endEpochDay)

    // ---- 预算也按周期走 ----

    suspend fun budgetOfPeriod(p: CyclePeriod): BudgetEntity? = budgetDao.getByMonth(p.key)

    fun observeBudgetOfPeriod(p: CyclePeriod): Flow<BudgetEntity?> = budgetDao.observeByMonth(p.key)

    suspend fun setBudgetForPeriod(
        p: CyclePeriod,
        amountCents: Long,
        overspendAlert: Boolean = true,
        dailyReminder: Boolean = false
    ) {
        val existing = budgetDao.getByMonth(p.key)
        budgetDao.upsert(
            BudgetEntity(
                monthKey = p.key,
                amountCents = amountCents,
                overspendAlert = existing?.overspendAlert ?: overspendAlert,
                dailyReminder = existing?.dailyReminder ?: dailyReminder,
                updatedAt = now()
            )
        )
    }

    suspend fun setBudgetFlagsForPeriod(p: CyclePeriod, overspendAlert: Boolean, dailyReminder: Boolean) {
        val existing = budgetDao.getByMonth(p.key) ?: return
        budgetDao.upsert(
            existing.copy(
                overspendAlert = overspendAlert,
                dailyReminder = dailyReminder,
                updatedAt = now()
            )
        )
    }

    /** 周期内的「今日可花」 */
    suspend fun todaySpendableIn(p: CyclePeriod, today: LocalDate = LocalDate.now()): Long? {
        val budget = budgetOfPeriod(p) ?: return null
        val spent = periodSum(TxType.EXPENSE, p)
        return MonthCycle.todaySpendable(p, budget.amountCents, spent, today)
    }

    // ==================== 备注智能提示 ====================

    /** 记一笔就往备注历史里累加一次 */
    private suspend fun recordNote(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val existing = noteDao.find(text)
        noteDao.upsert(
            if (existing == null) {
                NoteHistoryEntity(text = text, useCount = 1, lastUsedAt = now())
            } else {
                existing.copy(useCount = existing.useCount + 1, lastUsedAt = now())
            }
        )
    }

    /** 备注智能提示：输入 "早" 弹出 "早餐" */
    suspend fun suggestNotes(prefix: String, limit: Int = 8): List<String> {
        val p = prefix.trim()
        if (p.isEmpty()) return emptyList()
        return noteDao.suggestByPrefix(p, limit).map { it.text }
    }

    // ==================== 明细页查询 ====================

    /** 观察某个月的流水 */
    fun observeMonth(ym: YearMonth): Flow<List<TransactionEntity>> {
        val start = ym.atDay(1).toEpochDay()
        val end = ym.atEndOfMonth().toEpochDay()
        return txDao.observeByDayRange(start, end)
    }

    fun observeMonthSum(type: TxType, ym: YearMonth): Flow<Long> {
        val start = ym.atDay(1).toEpochDay()
        val end = ym.atEndOfMonth().toEpochDay()
        return txDao.observeSum(type.name, start, end)
    }

    suspend fun monthSum(type: TxType, ym: YearMonth): Long {
        val start = ym.atDay(1).toEpochDay()
        val end = ym.atEndOfMonth().toEpochDay()
        return txDao.sum(type.name, start, end)
    }

    suspend fun monthList(ym: YearMonth): List<TransactionEntity> {
        val start = ym.atDay(1).toEpochDay()
        val end = ym.atEndOfMonth().toEpochDay()
        return txDao.getByDayRange(start, end)
    }

    // ==================== 图表页 ====================

    suspend fun sumByCategory(type: TxType, from: LocalDate, to: LocalDate) =
        txDao.observeSumByCategory(type.name, from.toEpochDay(), to.toEpochDay())

    suspend fun sumByDay(type: TxType, from: LocalDate, to: LocalDate) =
        txDao.sumByDay(type.name, from.toEpochDay(), to.toEpochDay())

    suspend fun topThreeOfDay(type: TxType, day: LocalDate) =
        txDao.topThreeOfDay(type.name, day.toEpochDay())

    // ==================== 相册 ====================

    fun observeWithPhoto(): Flow<List<TransactionEntity>> = txDao.observeWithPhoto()

    fun observePhotoCount(): Flow<Int> = txDao.observePhotoCount()

    fun observeTxCount(): Flow<Int> = txDao.observeCount()

    /**
     * 使用天数：从第一笔账到今天。
     * 用 MIN 查询而不是把全表捞出来，需求 2 的延迟优化也用得上。
     */
    suspend fun usedDays(today: LocalDate = LocalDate.now()): Int {
        val first = txDao.firstDay() ?: return 0
        return (today.toEpochDay() - first).toInt() + 1
    }

    /**
     * 记账统计（需求 16）：连续打卡、记账总天数、记账总笔数。
     */
    suspend fun stats(today: LocalDate = LocalDate.now()): LedgerStats {
        val days = txDao.distinctDays()
        val count = txDao.count()
        return StatsCalculator.compute(days, count, today)
    }

    // ==================== 分类 ====================

    fun observeCategories(type: TxType): Flow<List<CategoryEntity>> =
        categoryDao.observeByType(type.name)

    suspend fun categories(type: TxType): List<CategoryEntity> = categoryDao.getByType(type.name)

    suspend fun addCategory(name: String, emoji: String, type: TxType): Long {
        val ts = now()
        val order = categoryDao.maxSortOrder(type.name) + 1
        return categoryDao.insert(
            CategoryEntity(
                name = name.trim(),
                emoji = emoji,
                type = type.name,
                sortOrder = order,
                isBuiltIn = false,
                createdAt = ts,
                updatedAt = ts
            )
        )
    }

    suspend fun renameCategory(id: Long, name: String, emoji: String) {
        val c = categoryDao.getById(id) ?: return
        categoryDao.update(c.copy(name = name.trim(), emoji = emoji, updatedAt = now()))
    }

    /**
     * 删除分类。
     *
     * 【PRD 7.2 第 5 条】绝不删账目！该分类下的账目全部改归属到同类型的「其他」。
     * @return 被改归属的账目条数
     */
    suspend fun deleteCategory(id: Long): Int {
        val c = categoryDao.getById(id) ?: return 0
        if (c.isBuiltIn) return 0                     // 内置分类不可删
        val fallback = categoryDao.findByName(c.type, BuiltInCategories.FALLBACK_NAME)
            ?: return 0
        if (fallback.id == id) return 0               // 「其他」自己不删
        val affected = txDao.countByCategory(id)
        txDao.reassignCategory(id, fallback.id, now())
        categoryDao.deleteById(id)
        return affected
    }

    /** 拖拽排序：把某个分类移到指定位置，其余顺延 */
    suspend fun moveCategory(id: Long, newIndex: Int) {
        val c = categoryDao.getById(id) ?: return
        val list = categoryDao.getByType(c.type).toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return
        val target = newIndex.coerceIn(0, list.size - 1)
        if (from == target) return
        val item = list.removeAt(from)
        list.add(target, item)
        val ts = now()
        list.forEachIndexed { index, category ->
            categoryDao.updateSortOrder(category.id, index, ts)
        }
    }

    suspend fun countByCategory(id: Long): Int = txDao.countByCategory(id)

    // ==================== 预算 ====================

    suspend fun budgetOf(ym: YearMonth): BudgetEntity? = budgetDao.getByMonth(DateUtils.monthKey(ym.atDay(1)))

    fun observeBudget(ym: YearMonth): Flow<BudgetEntity?> =
        budgetDao.observeByMonth(DateUtils.monthKey(ym.atDay(1)))

    suspend fun setBudget(
        ym: YearMonth,
        amountCents: Long,
        overspendAlert: Boolean = true,
        dailyReminder: Boolean = false
    ) {
        val key = DateUtils.monthKey(ym.atDay(1))
        val existing = budgetDao.getByMonth(key)
        budgetDao.upsert(
            BudgetEntity(
                monthKey = key,
                amountCents = amountCents,
                overspendAlert = existing?.overspendAlert ?: overspendAlert,
                dailyReminder = existing?.dailyReminder ?: dailyReminder,
                updatedAt = now()
            )
        )
    }

    suspend fun setBudgetFlags(ym: YearMonth, overspendAlert: Boolean, dailyReminder: Boolean) {
        val key = DateUtils.monthKey(ym.atDay(1))
        val existing = budgetDao.getByMonth(key) ?: return
        budgetDao.upsert(existing.copy(overspendAlert = overspendAlert, dailyReminder = dailyReminder, updatedAt = now()))
    }

    /** 今日可花（PRD 6.3）。没设预算返回 null */
    suspend fun todaySpendable(ym: YearMonth, today: LocalDate = LocalDate.now()): Long? {
        val budget = budgetOf(ym) ?: return null
        val spent = monthSum(TxType.EXPENSE, ym)
        return DateUtils.todaySpendable(budget.amountCents, spent, today)
    }

    // ==================== 设置 ====================

    suspend fun getSetting(key: String): String? = settingDao.get(key)

    fun observeSetting(key: String): Flow<String?> = settingDao.observe(key)

    suspend fun putSetting(key: String, value: String) {
        settingDao.put(SettingEntity(key, value))
    }

    suspend fun getBoolSetting(key: String, default: Boolean): Boolean =
        settingDao.get(key)?.toBooleanStrictOrNull() ?: default

    fun observeBoolSetting(key: String, default: Boolean): Flow<Boolean> =
        settingDao.observe(key).map { it?.toBooleanStrictOrNull() ?: default }

    // ==================== 清空全部数据 ====================

    /**
     * 清空全部数据（PRD 5.8「清空全部数据」）。
     * 账目、分类、预算、备注历史、设置、**照片文件**全部清掉。
     * 内置分类会重新灌一遍，免得清完没法记账。
     */
    suspend fun clearAll() {
        txDao.deleteAll()
        categoryDao.let { dao ->
            // 逐个删掉所有分类
            val allTypes = listOf(TxType.EXPENSE, TxType.INCOME)
            allTypes.forEach { t -> dao.getByType(t.name).forEach { dao.deleteById(it.id) } }
        }
        budgetDao.deleteAll()
        noteDao.deleteAll()
        settingDao.deleteAll()
        photoStore.deleteAll()
        ensureSeeded()
    }

    /** 清理没有对应账目的孤儿照片，返回清理数量 */
    suspend fun cleanOrphanPhotos(): Int = photoStore.cleanOrphans(txDao.allPhotoNames())
}
