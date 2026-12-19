package com.xiaot.jizhang.data

import com.xiaot.jizhang.data.dao.BudgetDao
import com.xiaot.jizhang.data.dao.CategoryBudgetDao
import com.xiaot.jizhang.data.dao.CategoryDao
import com.xiaot.jizhang.data.dao.CategorySum
import com.xiaot.jizhang.data.dao.DaySum
import com.xiaot.jizhang.data.dao.LedgerDao
import com.xiaot.jizhang.data.dao.NoteHistoryDao
import com.xiaot.jizhang.data.dao.SettingDao
import com.xiaot.jizhang.data.dao.TransactionDao
import com.xiaot.jizhang.util.CyclePeriod
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.LedgerStats
import com.xiaot.jizhang.util.MonthCycle
import com.xiaot.jizhang.util.PhotoStore
import com.xiaot.jizhang.util.SearchQuery
import com.xiaot.jizhang.util.StatsCalculator
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 业务仓库：界面只跟它打交道，不直接碰数据库。
 *
 * 这一层负责把 PRD 里那些「必须遵守」的规则落到实处：
 *  - 删分类要改归属而不是删账目（PRD 7.2 第 5 条）
 *  - 删账目要连照片一起删（PRD 7.2 第 4 条）
 *  - 保存要过校验（PRD 5.1）
 *  - **需求 5：账目、预算、统计一律按账本隔离**
 *  - **需求 6：所有「本月」都按用户设置的自定义周期算**
 */
class Repository(
    private val db: AppDatabase,
    private val photoStore: PhotoStore,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    private val ledgerDao: LedgerDao = db.ledgerDao()
    private val txDao: TransactionDao = db.transactionDao()
    private val categoryDao: CategoryDao = db.categoryDao()
    private val budgetDao: BudgetDao = db.budgetDao()
    private val categoryBudgetDao: CategoryBudgetDao = db.categoryBudgetDao()
    private val noteDao: NoteHistoryDao = db.noteHistoryDao()
    private val settingDao: SettingDao = db.settingDao()

    /**
     * 当前账本 id 的缓存。
     *
     * 【为什么要缓存】Kotlin 不允许在默认参数值里调用 suspend 函数，
     * 而「取当前账本」需要读数据库。所以用一个普通属性做缓存，
     * 由 currentLedgerId() / setCurrentLedger() 负责维护它。
     */
    @Volatile
    private var cachedLedgerId: Long = AppDatabase.DEFAULT_LEDGER_ID

    // ==================== 初始化 ====================

    /**
     * 首次启动灌入内置分类和默认账本。已经有数据就什么都不做。
     * @return 是否真的灌了
     */
    suspend fun ensureSeeded(): Boolean {
        val ts = now()
        // 默认账本（需求 5）
        if (ledgerDao.count() == 0) {
            ledgerDao.insert(
                LedgerEntity(
                    // 【必须显式指定 id】SQLite 的 AUTOINCREMENT 不复用已删的 id，
                    // 清空数据后如果让它自增，默认账本会变成 id=3、id=4……
                    // 那样 AppDatabase.DEFAULT_LEDGER_ID 这个常量就失效了。
                    id = AppDatabase.DEFAULT_LEDGER_ID,
                    name = "日常",
                    emoji = "📒",
                    isDefault = true,
                    sortOrder = 0,
                    createdAt = ts,
                    updatedAt = ts
                )
            )
        }
        if (categoryDao.count() > 0) return false
        val list = BuiltInCategories.ALL.mapIndexed { index, seed ->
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
        currentLedgerId()   // 暖一下缓存
        return true
    }

    // ==================== 账本（需求 5）====================

    /** 当前选中的账本 id。存的值失效时自动回退到默认账本 */
    suspend fun currentLedgerId(): Long {
        val saved = settingDao.get(SettingsKeys.CURRENT_LEDGER_ID)?.toLongOrNull()
        val resolved = if (saved != null && ledgerDao.getById(saved) != null) {
            saved
        } else {
            (ledgerDao.getDefault() ?: ledgerDao.getAll().firstOrNull())?.id
                ?: AppDatabase.DEFAULT_LEDGER_ID
        }
        cachedLedgerId = resolved
        return resolved
    }

    suspend fun setCurrentLedger(id: Long) {
        if (ledgerDao.getById(id) == null) return
        settingDao.put(SettingEntity(SettingsKeys.CURRENT_LEDGER_ID, id.toString()))
        cachedLedgerId = id
    }

    suspend fun currentLedger(): LedgerEntity? = ledgerDao.getById(currentLedgerId())

    fun observeLedgers(): Flow<List<LedgerEntity>> = ledgerDao.observeAll()

    suspend fun ledgers(): List<LedgerEntity> = ledgerDao.getAll()

    suspend fun addLedger(name: String, emoji: String = "📒"): Long {
        val ts = now()
        return ledgerDao.insert(
            LedgerEntity(
                name = name.trim(),
                emoji = emoji,
                isDefault = false,
                sortOrder = ledgerDao.maxSortOrder() + 1,
                createdAt = ts,
                updatedAt = ts
            )
        )
    }

    suspend fun renameLedger(id: Long, name: String, emoji: String) {
        val l = ledgerDao.getById(id) ?: return
        ledgerDao.update(l.copy(name = name.trim(), emoji = emoji, updatedAt = now()))
    }

    /**
     * 删除账本。
     *
     * 【规则】默认账本不能删；非空账本的账目会**整体搬到默认账本**，一条都不丢。
     *
     * @return 被搬走的账目条数；不能删时返回 -1
     */
    suspend fun deleteLedger(id: Long): Int {
        val target = ledgerDao.getById(id) ?: return -1
        if (target.isDefault) return -1
        val def = ledgerDao.getDefault() ?: return -1
        if (def.id == id) return -1
        val moved = txDao.countByLedger(id)
        if (moved > 0) {
            txDao.reassignLedger(id, def.id, now())
        }
        // 账本没了，它的分类额度也没有意义了（需求 4）。
        // 这里不搬到默认账本：两个账本的分类额度口径不同，硬搬反而会造出莫名其妙的额度。
        categoryBudgetDao.deleteByLedger(id)
        ledgerDao.deleteById(id)
        // 如果删的正好是当前账本，切回默认
        if (currentLedgerId() == id) setCurrentLedger(def.id)
        return moved
    }

    suspend fun countInLedger(id: Long): Int = txDao.countByLedger(id)

    // ==================== 自定义记账周期（需求 6）====================

    /** 从设置里读「每月开始日」，读不到就用 1 号 */
    suspend fun monthStartDay(): Int {
        val raw = settingDao.get(SettingsKeys.MONTH_START_DAY)?.toIntOrNull()
        return MonthCycle.normalize(raw ?: MonthCycle.DEFAULT_START_DAY)
    }

    suspend fun setMonthStartDay(day: Int) {
        settingDao.put(SettingEntity(SettingsKeys.MONTH_START_DAY, MonthCycle.normalize(day).toString()))
    }

    /** 某一天属于哪个记账周期（按当前账本的设置） */
    suspend fun periodOf(date: LocalDate): CyclePeriod =
        MonthCycle.periodOf(date, monthStartDay())

    /** 今天所在的记账周期 */
    suspend fun currentPeriod(today: LocalDate = LocalDate.now()): CyclePeriod = periodOf(today)

    // ==================== 记账 ====================

    /**
     * 保存一笔账（新增或编辑）。
     * @return 校验失败返回 [TxError]，成功返回 null
     */
    suspend fun saveTransaction(draft: TxDraft, ledgerId: Long? = null): TxError? =
        saveTransactionDetailed(draft, ledgerId).error

    /**
     * 跟 [saveTransaction] 完全一样，只是成功时会多返回一个数据库 id。
     * AI 记账「自动入账」之后要能「撤销」，所以得知道记进去的是哪一笔。
     */
    suspend fun saveTransactionDetailed(draft: TxDraft, ledgerId: Long? = null): SaveResult {
        val amount = draft.amountCents
        TxValidator.validate(draft.categoryId, amount ?: 0L)?.let { return SaveResult(it, null) }
        val categoryId = draft.categoryId!!
        categoryDao.getById(categoryId) ?: return SaveResult(TxError.CategoryMissing, null)
        val ts = now()
        val ledger = ledgerId ?: currentLedgerId()
        val savedId: Long

        if (draft.isEditing) {
            val old = txDao.getById(draft.id) ?: return SaveResult(TxError.CategoryMissing, null)
            val oldPhoto = old.photoName?.takeIf { it != draft.photoName }
            txDao.update(
                old.copy(
                    ledgerId = ledger,
                    type = draft.type.name,
                    amountCents = amount!!,
                    categoryId = categoryId,
                    note = draft.note.trim(),
                    dateEpochDay = draft.dateEpochDay,
                    photoName = draft.photoName,
                    updatedAt = ts
                )
            )
            // v1.4.5：等数据库改成功以后再删被换掉的旧照片。
            // 以前先删后改，万一改库失败，账还指着旧照片、文件却已经没了。
            // 删文件失败也不影响账已改好（下次启动的孤儿照片清理会收尾）。
            if (oldPhoto != null) runCatching { photoStore.delete(oldPhoto) }
            savedId = old.id
        } else {
            savedId = txDao.insert(
                TransactionEntity(
                    ledgerId = ledger,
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
        return SaveResult(null, savedId)
    }

    /** 删除一笔账，同时删掉它的照片（PRD 7.2 第 4 条） */
    suspend fun deleteTransaction(id: Long) {
        val tx = txDao.getById(id) ?: return
        txDao.deleteById(id)
        photoStore.delete(tx.photoName)
    }

    suspend fun getTransaction(id: Long): TransactionEntity? = txDao.getById(id)

    // ==================== AI 记账：按图片类型保存「记录」照片（v1.4.3） ====================

    /**
     * 把 AI 对话里的一张图片（美食照 / 人文风景照）存成账目照片，行为和手动记账拍照完全一样：
     * 同一套 [PhotoStore]（同一个 photos 目录、同样的命名规则），数据库里同样只存文件名。
     * 调用方拿到文件名后把它交给 [saveTransactionDetailed] 的 TxDraft.photoName 即可，「记录」页无需任何改动。
     *
     * @return 保存成功返回文件名；bytes 为空或写盘失败返回 null（调用方只提示，不阻止记账）
     */
    fun saveRecordPhoto(bytes: ByteArray?): String? {
        if (bytes == null || bytes.isEmpty()) return null
        return try {
            val name = photoStore.newFileName()
            val file = photoStore.newFile(name)
            file.writeBytes(bytes)
            if (file.exists() && file.length() > 0L) {
                name
            } else {
                file.delete()
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 删除一张还没真正挂到账目上的照片（例如照片复制好了、但这一笔入账失败）。
     * 已入账账目的照片由 [deleteTransaction] 负责删除，不要重复删。
     */
    fun deleteRecordPhoto(name: String?) {
        if (name.isNullOrBlank()) return
        try {
            photoStore.delete(name)
        } catch (e: Exception) {
            // 忽略
        }
    }

    // ==================== 备注智能提示 ====================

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

    suspend fun suggestNotes(prefix: String, limit: Int = 8): List<String> {
        val p = prefix.trim()
        if (p.isEmpty()) return emptyList()
        return noteDao.suggestByPrefix(p, limit).map { it.text }
    }

    // ==================== 明细 / 统计（按账本 + 周期）====================

    fun observePeriod(p: CyclePeriod, ledgerId: Long): Flow<List<TransactionEntity>> =
        txDao.observeByDayRange(ledgerId, p.startEpochDay, p.endEpochDay)

    suspend fun periodList(p: CyclePeriod, ledgerId: Long = cachedLedgerId): List<TransactionEntity> =
        txDao.getByDayRange(ledgerId, p.startEpochDay, p.endEpochDay)

    suspend fun periodSum(
        type: TxType,
        p: CyclePeriod,
        ledgerId: Long = cachedLedgerId
    ): Long = txDao.sum(ledgerId, type.name, p.startEpochDay, p.endEpochDay)

    suspend fun sumByCategoryIn(
        type: TxType,
        p: CyclePeriod,
        ledgerId: Long = cachedLedgerId
    ): List<CategorySum> =
        txDao.observeSumByCategory(ledgerId, type.name, p.startEpochDay, p.endEpochDay).first()

    /** 上面那个的响应式版本（需求 4 分类预算要跟着账目实时变） */
    fun observeSumByCategoryIn(
        type: TxType,
        p: CyclePeriod,
        ledgerId: Long
    ): Flow<List<CategorySum>> =
        txDao.observeSumByCategory(ledgerId, type.name, p.startEpochDay, p.endEpochDay)

    /** 周期内某类收支合计的响应式版本 */
    fun observePeriodSum(type: TxType, p: CyclePeriod, ledgerId: Long): Flow<Long> =
        txDao.observeSum(ledgerId, type.name, p.startEpochDay, p.endEpochDay)

    suspend fun sumByDayIn(
        type: TxType,
        p: CyclePeriod,
        ledgerId: Long = cachedLedgerId
    ): List<DaySum> = txDao.sumByDay(ledgerId, type.name, p.startEpochDay, p.endEpochDay)

    suspend fun topThreeOfDay(
        type: TxType,
        day: LocalDate,
        ledgerId: Long = cachedLedgerId
    ): List<TransactionEntity> =
        txDao.topThreeOfDay(ledgerId, type.name, day.toEpochDay())

    // ---- 自然月便捷方法（开始日 = 1 时与周期等价，测试与默认场景用）----

    fun observeMonth(ym: YearMonth, ledgerId: Long): Flow<List<TransactionEntity>> =
        observePeriod(MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY), ledgerId)

    suspend fun observeMonthSum(type: TxType, ym: YearMonth, ledgerId: Long): Flow<Long> {
        val p = MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY)
        return txDao.observeSum(ledgerId, type.name, p.startEpochDay, p.endEpochDay)
    }

    suspend fun monthSum(
        type: TxType,
        ym: YearMonth,
        ledgerId: Long = cachedLedgerId
    ): Long = periodSum(type, MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY), ledgerId)

    suspend fun monthList(
        ym: YearMonth,
        ledgerId: Long = cachedLedgerId
    ): List<TransactionEntity> =
        periodList(MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY), ledgerId)

    suspend fun sumByCategory(
        type: TxType,
        from: LocalDate,
        to: LocalDate,
        ledgerId: Long = cachedLedgerId
    ): Flow<List<CategorySum>> = txDao.observeSumByCategory(ledgerId, type.name, from.toEpochDay(), to.toEpochDay())

    suspend fun sumByDay(
        type: TxType,
        from: LocalDate,
        to: LocalDate,
        ledgerId: Long = cachedLedgerId
    ): List<DaySum> = txDao.sumByDay(ledgerId, type.name, from.toEpochDay(), to.toEpochDay())

    /** 图表页用的响应式版本（v1.4.5）：账目增删改后自动重新聚合 */
    fun observeSumByDay(
        type: TxType,
        from: LocalDate,
        to: LocalDate,
        ledgerId: Long = cachedLedgerId
    ): Flow<List<DaySum>> = txDao.observeSumByDay(ledgerId, type.name, from.toEpochDay(), to.toEpochDay())

    /** 图表页用的响应式分类占比（v1.4.5）；旧的 sumByCategory 留给已有调用/测试 */
    fun observeSumByCategory(
        type: TxType,
        from: LocalDate,
        to: LocalDate,
        ledgerId: Long = cachedLedgerId
    ): Flow<List<CategorySum>> = txDao.observeSumByCategory(ledgerId, type.name, from.toEpochDay(), to.toEpochDay())

    // ==================== 相册 ====================

    fun observeWithPhoto(ledgerId: Long): Flow<List<TransactionEntity>> =
        txDao.observeWithPhoto(ledgerId)

    fun observePhotoCount(ledgerId: Long): Flow<Int> = txDao.observePhotoCount(ledgerId)

    fun observeTxCount(ledgerId: Long): Flow<Int> = txDao.observeCount(ledgerId)

    /** 使用天数：从第一笔账到今天。用 MIN 查询而不是全表扫描（需求 2） */
    suspend fun usedDays(today: LocalDate = LocalDate.now(), ledgerId: Long = cachedLedgerId): Int {
        val first = txDao.firstDay(ledgerId) ?: return 0
        return (today.toEpochDay() - first).toInt() + 1
    }

    /** 记账统计（需求 16）：连续打卡、记账总天数、记账总笔数 */
    suspend fun stats(today: LocalDate = LocalDate.now(), ledgerId: Long = cachedLedgerId): LedgerStats {
        val days = txDao.distinctDays(ledgerId)
        val count = txDao.countIn(ledgerId)
        return StatsCalculator.compute(days, count, today)
    }

    /**
     * 记账统计的**响应式版本**（bug 17）。
     *
     * 「我的」页需要"记完一笔账回来，连续打卡/总天数/总笔数立刻变"。
     * 用 Flow 订阅，Room 检测到 transactions 表变化会自动重算。
     *
     * 只订阅一条 SQL（把每天的日期全查出来），保证一次改动只推一次，
     * 不会出现"天数变了、笔数还没变"的中间态。
     */
    fun observeStats(today: LocalDate = LocalDate.now(), ledgerId: Long): Flow<LedgerStats> =
        txDao.observeAllDays(ledgerId).map { days ->
            StatsCalculator.compute(days, days.size, today)
        }

    /** 已用天数的响应式版本（bug 17）：从第一笔账到今天 */
    fun observeUsedDays(today: LocalDate = LocalDate.now(), ledgerId: Long): Flow<Int> =
        txDao.observeFirstDay(ledgerId).map { first ->
            if (first == null) 0 else (today.toEpochDay() - first).toInt() + 1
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
        if (c.isBuiltIn) return 0
        val fallback = categoryDao.findByName(c.type, BuiltInCategories.FALLBACK_NAME) ?: return 0
        if (fallback.id == id) return 0
        val affected = txDao.countByCategory(id)
        txDao.reassignCategory(id, fallback.id, now())
        // 分类都没了，它的额度也一并清掉（需求 4），否则会留下指不到分类的孤儿额度
        categoryBudgetDao.deleteByCategory(id)
        categoryDao.deleteById(id)
        return affected
    }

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
        list.forEachIndexed { index, category -> categoryDao.updateSortOrder(category.id, index, ts) }
    }

    suspend fun countByCategory(id: Long): Int = txDao.countByCategory(id)

    // ==================== 预算 ====================

    suspend fun budgetOfPeriod(p: CyclePeriod, ledgerId: Long = cachedLedgerId): BudgetEntity? =
        budgetDao.get(ledgerId, p.key)

    fun observeBudgetOfPeriod(p: CyclePeriod, ledgerId: Long): Flow<BudgetEntity?> =
        budgetDao.observe(ledgerId, p.key)

    suspend fun setBudgetForPeriod(
        p: CyclePeriod,
        amountCents: Long,
        overspendAlert: Boolean = true,
        dailyReminder: Boolean = false,
        ledgerId: Long = cachedLedgerId
    ) {
        val existing = budgetDao.get(ledgerId, p.key)
        budgetDao.upsert(
            BudgetEntity(
                ledgerId = ledgerId,
                monthKey = p.key,
                amountCents = amountCents,
                overspendAlert = existing?.overspendAlert ?: overspendAlert,
                dailyReminder = existing?.dailyReminder ?: dailyReminder,
                updatedAt = now()
            )
        )
    }

    suspend fun setBudgetFlagsForPeriod(
        p: CyclePeriod,
        overspendAlert: Boolean,
        dailyReminder: Boolean,
        ledgerId: Long = cachedLedgerId
    ) {
        val existing = budgetDao.get(ledgerId, p.key) ?: return
        budgetDao.upsert(
            existing.copy(
                overspendAlert = overspendAlert,
                dailyReminder = dailyReminder,
                updatedAt = now()
            )
        )
    }

    // ==================== 每日预算提醒开关（修 bug 19）====================

    /**
     * 「每天提醒预算结余」到底是开还是关。
     *
     * 【为什么单独拎出来】这个开关以前存在两个地方：
     *  - 全局设置 `DAILY_REMINDER`
     *  - **当期预算行**里的 `dailyReminder` 字段
     *
     * 界面读的是"当期预算行"，写的时候两个都写。问题就来了：
     * 预算只在部分月份设过，于是同一个开关在不同月份显示不一样；
     * 在没设预算的那个月关掉之后（只改到全局设置），切回设过预算的月份，
     * 又从预算行里读出"开着"——**但提醒其实已经被取消了，开关在骗人**。
     *
     * 现在改成**只认全局设置**这一个来源：每天一次的提醒本来就跟"哪个月"没关系。
     *
     * 兼容处理：全局键还没有值时（老版本的用户），
     * 用当前账期预算行里的值初始化一次，免得老用户的设置平白丢掉。
     */
    suspend fun dailyReminderOn(): Boolean {
        val raw = settingDao.get(SettingsKeys.DAILY_REMINDER)
        if (raw != null) return raw.toBooleanStrictOrNull() ?: false

        val seeded = runCatching {
            budgetDao.get(cachedLedgerId, currentPeriod().key)?.dailyReminder
        }.getOrNull() ?: false
        settingDao.put(SettingEntity(SettingsKeys.DAILY_REMINDER, seeded.toString()))
        return seeded
    }

    suspend fun setDailyReminder(on: Boolean) {
        settingDao.put(SettingEntity(SettingsKeys.DAILY_REMINDER, on.toString()))
    }

    /** 周期内的「今日可花」 */
    suspend fun todaySpendableIn(
        p: CyclePeriod,
        today: LocalDate = LocalDate.now(),
        ledgerId: Long = cachedLedgerId
    ): Long? {
        val budget = budgetOfPeriod(p, ledgerId) ?: return null
        val spent = periodSum(TxType.EXPENSE, p, ledgerId)
        return MonthCycle.todaySpendable(p, budget.amountCents, spent, today)
    }

    /** 兼容旧签名（自然月） */
    suspend fun budgetOf(ym: YearMonth, ledgerId: Long = cachedLedgerId): BudgetEntity? =
        budgetOfPeriod(MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY), ledgerId)

    fun observeBudget(ym: YearMonth, ledgerId: Long): Flow<BudgetEntity?> =
        observeBudgetOfPeriod(MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY), ledgerId)

    suspend fun setBudget(
        ym: YearMonth,
        amountCents: Long,
        overspendAlert: Boolean = true,
        dailyReminder: Boolean = false
    ) = setBudgetForPeriod(
        MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY),
        amountCents,
        overspendAlert,
        dailyReminder
    )

    suspend fun setBudgetFlags(ym: YearMonth, overspendAlert: Boolean, dailyReminder: Boolean) =
        setBudgetFlagsForPeriod(
            MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY),
            overspendAlert,
            dailyReminder
        )

    suspend fun todaySpendable(ym: YearMonth, today: LocalDate = LocalDate.now()): Long? =
        todaySpendableIn(MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY), today)

    // ==================== 分类预算（需求 4）====================

    /**
     * 某周期下所有设了额度的分类。
     *
     * 返回的是 `分类id -> 额度(分)` 的映射，界面直接拿去对。
     */
    suspend fun categoryBudgets(
        p: CyclePeriod,
        ledgerId: Long = cachedLedgerId
    ): Map<Long, Long> =
        categoryBudgetDao.list(ledgerId, p.key).associate { it.categoryId to it.amountCents }

    fun observeCategoryBudgets(p: CyclePeriod, ledgerId: Long): Flow<Map<Long, Long>> =
        categoryBudgetDao.observe(ledgerId, p.key).map { list ->
            list.associate { it.categoryId to it.amountCents }
        }

    /**
     * 给某个分类设额度。
     *
     * 【规则】额度 <= 0 视为「取消这个分类的额度」，直接把记录删掉，
     * 而不是留一条 0 元的记录 —— 否则界面上会分不清"没设"和"设成 0"。
     */
    suspend fun setCategoryBudget(
        p: CyclePeriod,
        categoryId: Long,
        amountCents: Long,
        ledgerId: Long = cachedLedgerId
    ) {
        if (amountCents <= 0L) {
            categoryBudgetDao.remove(ledgerId, p.key, categoryId)
            return
        }
        categoryBudgetDao.upsert(
            CategoryBudgetEntity(
                ledgerId = ledgerId,
                monthKey = p.key,
                categoryId = categoryId,
                amountCents = amountCents,
                updatedAt = now()
            )
        )
    }

    suspend fun removeCategoryBudget(
        p: CyclePeriod,
        categoryId: Long,
        ledgerId: Long = cachedLedgerId
    ) = categoryBudgetDao.remove(ledgerId, p.key, categoryId)

    /**
     * 从总预算里已经分配给各分类的金额合计。
     *
     * 用来在界面上提示「已分配 X / 总预算 Y」，
     * 分配超过总预算时也靠它提醒（不阻止保存，只是提示）。
     */
    suspend fun assignedCategoryBudget(
        p: CyclePeriod,
        ledgerId: Long = cachedLedgerId
    ): Long = categoryBudgetDao.list(ledgerId, p.key).sumOf { it.amountCents }

    // ==================== 搜索（需求 9）====================

    /**
     * 搜索结果默认最多返回这么多条，防止一次捞太多把界面卡住。
     * 放在 companion 里是因为 const 只能定义在顶层或伴生对象里。
     */
    companion object {
        const val SEARCH_LIMIT = 200
    }

    /**
     * 搜索账目。
     *
     * 搜的是**整个账本的历史**，不只是当前账期 —— 用户找一笔几个月前的账很正常。
     * 匹配范围：备注、分类名、金额。
     *
     * @param type 限定只看支出或收入；null 表示都看
     */
    suspend fun search(
        query: SearchQuery,
        type: TxType? = null,
        ledgerId: Long = cachedLedgerId,
        limit: Int = SEARCH_LIMIT
    ): List<TransactionEntity> {
        if (query.isEmpty) return emptyList()
        return txDao.search(
            ledgerId = ledgerId,
            like = query.likePattern,
            amountCents = query.amountCents,
            type = type?.name,
            limit = limit
        )
    }

    /** 搜索命中的总条数（超过 [limit] 时界面上要说明"只显示前 N 条"） */
    suspend fun searchCount(
        query: SearchQuery,
        type: TxType? = null,
        ledgerId: Long = cachedLedgerId
    ): Int {
        if (query.isEmpty) return 0
        return txDao.searchCount(ledgerId, query.likePattern, query.amountCents, type?.name)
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
     * 清空全部数据（PRD 5.8）。
     * 账目、账本、分类、预算、备注历史、设置、**照片文件**全部清掉，然后重新灌种子。
     */
    suspend fun clearAll() {
        txDao.deleteAll()
        listOf(TxType.EXPENSE, TxType.INCOME).forEach { t ->
            categoryDao.getByType(t.name).forEach { categoryDao.deleteById(it.id) }
        }
        ledgerDao.deleteAll()
        budgetDao.deleteAll()
        categoryBudgetDao.deleteAll()
        noteDao.deleteAll()
        settingDao.deleteAll()
        photoStore.deleteAll()
        ensureSeeded()
    }

    /** 清理没有对应账目的孤儿照片，返回清理数量 */
    suspend fun cleanOrphanPhotos(): Int = photoStore.cleanOrphans(txDao.allPhotoNames())
}
