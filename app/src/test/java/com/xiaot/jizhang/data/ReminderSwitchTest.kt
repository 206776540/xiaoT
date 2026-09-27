package com.xiaot.jizhang.data

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.util.CyclePeriod
import com.xiaot.jizhang.util.MonthCycle
import com.xiaot.jizhang.util.PhotoStore
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 「每天提醒预算结余」开关的回归测试（修 bug 19）。
 *
 * 【原来错在哪】这个开关的值存在两个地方：全局设置，和**当期预算行**里的字段。
 * 界面读的是"当期预算行"，写的时候两个都写。于是：
 *
 *   1. 用户在 9 月打开开关（9 月有预算）→ 预算行和全局设置都变成 true
 *   2. 用户翻到 10 月（10 月没预算）→ 读全局设置 → 显示开着
 *   3. 用户在 10 月把它关掉 → 预算行没得改（10 月没有预算行），只改了全局设置
 *   4. 用户翻回 9 月 → 又从 9 月那条预算行里读到 true → **开关自己变回开着**
 *
 * 可第 3 步里提醒其实已经被取消了。**开关在骗人**，用户看到的就是"按了没反应"。
 *
 * 现在改成只认全局设置这一个来源，下面这些测试就是钉死这一点。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReminderSwitchTest {

    private lateinit var db: AppDatabase
    private lateinit var photoStore: PhotoStore
    private lateinit var repo: Repository
    private lateinit var ctx: Context

    private val sep = YearMonth.of(2026, 9)
    private val oct = YearMonth.of(2026, 10)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        photoStore = PhotoStore(ctx)
        photoStore.deleteAll()
        repo = Repository(db, photoStore) { 1_700_000_000_000L }
    }

    @After
    fun tearDown() {
        db.close()
        photoStore.deleteAll()
    }

    private fun periodOf(ym: YearMonth): CyclePeriod =
        MonthCycle.periodOfMonth(ym, MonthCycle.DEFAULT_START_DAY)

    // ==================== 核心：一个开关只有一个来源 ====================

    @Test
    fun `默认是关的`() = runTest {
        repo.ensureSeeded()
        assertFalse(repo.dailyReminderOn())
    }

    @Test
    fun `打开之后读回来是开的`() = runTest {
        repo.ensureSeeded()
        repo.setDailyReminder(true)
        assertTrue(repo.dailyReminderOn())
    }

    /** 这一条就是 bug 19 的核心 */
    @Test
    fun `在没设预算的月份关掉开关_切回有预算的月份不能又变成开着`() = runTest {
        repo.ensureSeeded()
        val sepPeriod = periodOf(sep)

        // 9 月设了预算，并把提醒打开（写进 9 月那条预算行）
        repo.setBudgetForPeriod(sepPeriod, 300000L, overspendAlert = true, dailyReminder = true)
        repo.setDailyReminder(true)

        // 10 月没有预算。用户翻到 10 月，把开关关掉
        repo.setDailyReminder(false)

        // 翻回 9 月：必须还是关着。
        // 老代码在这里会去读 9 月预算行里的 dailyReminder (=true)，于是又显示成开着
        assertFalse("开关不能因为翻回 9 月就自己变回开着", repo.dailyReminderOn())

        // 反过来也一样：9 月预算行里那个字段现在完全不该影响开关
        val sepBudget = repo.budgetOfPeriod(sepPeriod)
        assertNotNull(sepBudget)
        assertEquals(true, sepBudget!!.dailyReminder)   // 行里还是老值
        assertFalse("但开关只认全局设置", repo.dailyReminderOn())
    }

    @Test
    fun `开关和账期完全无关`() = runTest {
        repo.ensureSeeded()
        // 只给 9 月设预算，10 月什么都没有
        repo.setBudgetForPeriod(periodOf(sep), 300000L, overspendAlert = true, dailyReminder = true)

        repo.setDailyReminder(true)
        assertTrue("9 月看是开的", repo.dailyReminderOn())

        // 10 月再看，还是开的 —— 每天一次的提醒跟哪个月没关系
        assertTrue("10 月看也必须是开的", repo.dailyReminderOn())
    }

    @Test
    fun `一个账期设过预算另一个没设过_开关状态都一致`() = runTest {
        repo.ensureSeeded()
        repo.setBudgetForPeriod(periodOf(sep), 300000L, overspendAlert = true, dailyReminder = false)

        // 先关（默认就是关），再打开
        assertFalse(repo.dailyReminderOn())
        repo.setDailyReminder(true)

        // 不管当前停在哪个账期，读到的都是同一个值
        assertTrue(repo.dailyReminderOn())
        assertTrue(repo.getBoolSetting(SettingsKeys.DAILY_REMINDER, false))
    }

    // ==================== 老用户兼容 ====================

    @Test
    fun `老版本只把开关存在预算行里_升级后不会平白丢掉`() = runTest {
        repo.ensureSeeded()
        // 模拟老版本的状态：预算行里 dailyReminder = true，但全局键压根不存在
        val p = repo.currentPeriod()
        repo.setBudgetForPeriod(p, 300000L, overspendAlert = true, dailyReminder = true)
        db.settingDao().remove(SettingsKeys.DAILY_REMINDER)
        assertNull(db.settingDao().get(SettingsKeys.DAILY_REMINDER))

        // 第一次读的时候应该从预算行里把值接过来
        assertTrue("老用户的设置不能凭空消失", repo.dailyReminderOn())
        // 接过来之后就固化成全局设置，以后不再看预算行
        assertEquals("true", db.settingDao().get(SettingsKeys.DAILY_REMINDER))
    }

    @Test
    fun `老版本预算行里是关着_升级后也保持关着`() = runTest {
        repo.ensureSeeded()
        val p = repo.currentPeriod()
        repo.setBudgetForPeriod(p, 300000L, overspendAlert = true, dailyReminder = false)
        db.settingDao().remove(SettingsKeys.DAILY_REMINDER)

        assertFalse(repo.dailyReminderOn())
        assertEquals("false", db.settingDao().get(SettingsKeys.DAILY_REMINDER))
    }

    @Test
    fun `没有预算也没有全局设置时默认关着`() = runTest {
        repo.ensureSeeded()
        db.settingDao().remove(SettingsKeys.DAILY_REMINDER)
        assertFalse(repo.dailyReminderOn())
    }

    @Test
    fun `全局设置是脏数据时当成关着`() = runTest {
        repo.ensureSeeded()
        db.settingDao().put(SettingEntity(SettingsKeys.DAILY_REMINDER, "是的"))
        assertFalse(repo.dailyReminderOn())
    }

    @Test
    fun `自定义账期下也能正确接管老值`() = runTest {
        repo.ensureSeeded()
        repo.setMonthStartDay(5)
        // 开始日 5 号时，当期预算的 key 应该是 2026-xx-05 这种
        val p = repo.currentPeriod()
        assertTrue("自定义账期的 key 应该带开始日", p.key.endsWith("-05"))
        repo.setBudgetForPeriod(p, 300000L, overspendAlert = true, dailyReminder = true)
        db.settingDao().remove(SettingsKeys.DAILY_REMINDER)

        assertTrue(repo.dailyReminderOn())
    }

    // ==================== 闹钟真的排上了没有 ====================

    @Test
    fun `打开开关后排上了每日闹钟`() = runTest {
        repo.ensureSeeded()
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        shadowOf(am).scheduledAlarms.clear()

        repo.setDailyReminder(true)
        assertTrue(com.xiaot.jizhang.util.ReminderScheduler.scheduleDaily(ctx))

        assertTrue(
            "闹钟必须真的排进 AlarmManager，不然开关开着也不会响",
            shadowOf(am).scheduledAlarms.isNotEmpty()
        )
    }

    @Test
    fun `关掉开关后闹钟被取消`() = runTest {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        com.xiaot.jizhang.util.ReminderScheduler.scheduleDaily(ctx)
        assertTrue(shadowOf(am).scheduledAlarms.isNotEmpty())

        com.xiaot.jizhang.util.ReminderScheduler.cancel(ctx)
        assertTrue(
            "关掉之后 AlarmManager 里不该还剩闹钟",
            shadowOf(am).scheduledAlarms.isEmpty()
        )
    }

    @Test
    fun `排的是每天重复的闹钟`() = runTest {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        shadowOf(am).scheduledAlarms.clear()
        com.xiaot.jizhang.util.ReminderScheduler.scheduleDaily(ctx)

        val alarm = shadowOf(am).scheduledAlarms.first()
        assertEquals(
            "必须是每天重复，不然只会响一次",
            AlarmManager.INTERVAL_DAY,
            alarm.interval
        )
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
    }

    // ==================== 提醒内容用的必须是账期口径 ====================

    @Test
    fun `自定义账期下也能查到预算`() = runTest {
        repo.ensureSeeded()
        repo.setMonthStartDay(5)
        val p = repo.currentPeriod()
        repo.setBudgetForPeriod(p, 300000L)

        // 老代码用 YearMonth.now() 拼了个自然月的 key 去查，永远查不到
        val byPeriod = repo.budgetOfPeriod(p)
        assertNotNull("按账期查必须查得到", byPeriod)
        assertEquals(300000L, byPeriod!!.amountCents)

        val naturalMonthKey = MonthCycle.periodOfMonth(YearMonth.now(), 1).key
        if (naturalMonthKey != p.key) {
            assertNull(
                "这正是老代码查不到的原因：自然月口径和账期口径对不上",
                repo.budgetOfPeriod(MonthCycle.periodOfMonth(YearMonth.now(), 1))
            )
        }
    }

    @Test
    fun `提醒里的今日可花和预算页口径一致`() = runTest {
        repo.ensureSeeded()
        val p = repo.currentPeriod()
        repo.setBudgetForPeriod(p, 300000L)
        val cid = repo.categories(TxType.EXPENSE).first { it.name == "餐饮" }.id
        val err = repo.saveTransaction(
            TxDraft(
                type = TxType.EXPENSE,
                expression = "1000",
                categoryId = cid,
                dateEpochDay = LocalDate.now().toEpochDay()
            )
        )
        assertNull(err)

        val spent = repo.periodSum(TxType.EXPENSE, p)
        val mine = repo.todaySpendableIn(p)
        val notifier = MonthCycle.todaySpendable(
            p,
            300000L,
            spent,
            LocalDate.now()
        )
        assertEquals("通知里算的数字必须和预算页一模一样", mine, notifier)
    }
}
