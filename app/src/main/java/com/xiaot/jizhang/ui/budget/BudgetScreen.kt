package com.xiaot.jizhang.ui.budget

import com.xiaot.jizhang.ui.components.nbClickable
import com.xiaot.jizhang.ui.components.NbTextButton
import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.SettingsKeys
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbButton
import com.xiaot.jizhang.ui.components.NbCard
import com.xiaot.jizhang.ui.components.NbDivider
import com.xiaot.jizhang.ui.components.NbProgressBar
import com.xiaot.jizhang.ui.components.NbHeroCard
import com.xiaot.jizhang.ui.components.NbSwitchRow
import com.xiaot.jizhang.ui.record.KeypadLogic
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.CyclePeriod
import com.xiaot.jizhang.util.MonthCycle
import com.xiaot.jizhang.util.Money
import com.xiaot.jizhang.util.ReminderScheduler
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * ④ 预算页。
 *
 * 需求：PRD 5.4 / 验收 F1-F8
 * 形态：进度条 + 今日可花（**不是数字列表**）
 */
@Composable
fun BudgetScreen(modifier: Modifier = Modifier) {
    val repo = Graph.repository
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val colors = NbTheme.colors

    var monthStartDay by remember { mutableStateOf(MonthCycle.DEFAULT_START_DAY) }
    var ledgerId by remember { mutableStateOf(1L) }
    var period by remember { mutableStateOf<CyclePeriod?>(null) }
    var view by remember { mutableStateOf<BudgetView?>(null) }
    var overspendAlert by remember { mutableStateOf(true) }
    var dailyReminder by remember { mutableStateOf(false) }
    /** 开关下面那行小字：告诉用户为什么没生效，而不是让他对着开关发呆 */
    var reminderHint by remember { mutableStateOf<String?>(null) }
    /** 用户想打开每天提醒、但还卡在通知权限那一步 */
    var pendingReminderOn by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var editExpr by remember { mutableStateOf("") }

    // ---- 分类预算（需求 4）----
    var expenseCategories by remember { mutableStateOf<List<CategoryEntity>>(emptyList()) }
    var categoryLimits by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
    var categorySpent by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
    var showAllCategories by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<CategoryBudgetRow?>(null) }

    val today = LocalDate.now()

    suspend fun reload() {
        val p = period ?: return
        val budget = repo.budgetOfPeriod(p, ledgerId)
        val spent = repo.periodSum(TxType.EXPENSE, p, ledgerId)
        view = BudgetCalculator.build(
            period = p,
            monthLabel = MonthCycle.label(p, monthStartDay),
            budgetCents = budget?.amountCents,
            spentCents = spent,
            today = today
        )
        overspendAlert = budget?.overspendAlert
            ?: repo.getBoolSetting(SettingsKeys.OVERSPEND_ALERT, true)
    }

    /**
     * 打开 / 关掉「每天提醒预算结余」（修 bug 19）。
     *
     * 三个要点：
     *  1. **只写全局设置**，不碰预算行。老代码两个地方都写，结果开关在不同月份显示得不一样。
     *  2. 先真的把闹钟排上，**成功了才把开关拨过去**。排不上就保持关闭并说明原因，
     *     绝不出现"开关开着但永远不会响"。
     *  3. 关掉时真的取消闹钟。
     */
    suspend fun applyReminder(on: Boolean) {
        if (on) {
            val scheduled = ReminderScheduler.scheduleDaily(context)
            if (!scheduled) {
                dailyReminder = false
                repo.setDailyReminder(false)
                reminderHint = "系统没让排提醒（可能被省电策略拦了），先去系统设置里允许自启动"
                return
            }
            repo.setDailyReminder(true)
            dailyReminder = true
            reminderHint = if (view?.hasBudget == true) {
                "每天 21:00 提醒你今天还能花多少"
            } else {
                "已开。但你还没设这个月的预算，提醒里只能提示你先设一个"
            }
        } else {
            ReminderScheduler.cancel(context)
            repo.setDailyReminder(false)
            dailyReminder = false
            reminderHint = null
        }
    }

    // 先读「每月开始日」，再定出当前周期（需求 6）
    LaunchedEffect(Unit) {
        ledgerId = repo.currentLedgerId()
        val sd = repo.monthStartDay()
        monthStartDay = sd
        period = MonthCycle.periodOf(today, sd)
        // 开关只认全局设置这一个来源（修 bug 19）
        dailyReminder = repo.dailyReminderOn()
        if (dailyReminder) {
            // 每次进来都补排一次：闹钟可能被系统清掉，也可能被重启清掉
            ReminderScheduler.scheduleDaily(context)
        }
    }

    LaunchedEffect(period, ledgerId) { reload() }

    /**
     * 分类预算走订阅（需求 4）：
     * 额度、分类、账目任意一个变了都重算，改完额度立刻能看到进度条动。
     */
    LaunchedEffect(period, ledgerId) {
        val p = period ?: return@LaunchedEffect
        combine(
            repo.observeCategoryBudgets(p, ledgerId),
            repo.observeCategories(TxType.EXPENSE),
            repo.observeSumByCategoryIn(TxType.EXPENSE, p, ledgerId)
        ) { limits, cats, sums ->
            Triple(limits, cats, sums.associate { it.categoryId to it.total })
        }.collect { (limits, cats, sums) ->
            categoryLimits = limits
            expenseCategories = cats
            categorySpent = sums
        }
    }

    // 通知权限申请（Android 13+）
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val wanted = pendingReminderOn
        pendingReminderOn = false
        scope.launch {
            if (granted && wanted) {
                // 授权成功 → 真正去排提醒并把开关拨过去。
                // 老代码在这里只写了设置项，没同步开关也没写预算行，
                // 结果开关一刷新就弹回关闭 —— 用户看到的就是"按了没反应"。
                applyReminder(true)
            } else if (wanted) {
                // 用户拒绝了通知权限：不能假装打开了
                ReminderScheduler.cancel(context)
                repo.setDailyReminder(false)
                dailyReminder = false
                reminderHint = "没给通知权限，提醒发不出来。想开的话去系统设置里允许通知"
            }
        }
    }

    val v = view
    // 分类预算的展示数据：总预算变了也要跟着重算，所以放在这里算而不是存状态里
    val categoryBudgetView = remember(expenseCategories, categoryLimits, categorySpent, v?.budgetCents) {
        CategoryBudgetCalculator.build(
            categories = expenseCategories,
            limits = categoryLimits,
            spentByCategory = categorySpent,
            totalBudgetCents = if (v?.hasBudget == true) v.budgetCents else null
        )
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        // ==================== 月份切换 ====================
        Row(
            Modifier
                .fillMaxWidth()
                .clip(NbShape.pill)
                .background(colors.surfaceVariant)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "‹",
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Medium,
                color = colors.primary,
                modifier = Modifier
                    .nbClickable { period?.let { period = MonthCycle.previous(it, monthStartDay) } }
                    .padding(horizontal = 14.dp, vertical = 2.dp)
            )
            Text(
                v?.monthLabel ?: "",
                color = colors.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            val canNext = period?.let { MonthCycle.canGoNext(it, today, monthStartDay) } ?: false
            Text(
                "›",
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Medium,
                color = if (canNext) colors.primary else colors.subText.copy(alpha = 0.35f),
                modifier = Modifier
                    .nbClickable(enabled = canNext) {
                        period?.let { period = MonthCycle.next(it, monthStartDay) }
                    }
                    .padding(horizontal = 14.dp, vertical = 2.dp)
            )
        }

        Spacer(Modifier.height(16.dp))

        if (v == null) return@Column

        // ==================== 预算金额 ====================
        NbCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("月度总预算  ·  点击金额可修改", color = colors.subText, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                if (v.hasBudget) {
                    Text(
                        Money.formatCents(v.budgetCents),
                        color = colors.text,
                        fontSize = 34.sp,
                        lineHeight = 42.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.nbClickable {
                            editExpr = expressionOf(v.budgetCents)
                            editing = true
                        }
                    )
                } else {
                    NbButton(
                        text = "点击设置本月预算",
                        onClick = {
                            editExpr = ""
                            editing = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // ==================== 进度条 ====================
        if (v.hasBudget) {
            NbCard(Modifier.fillMaxWidth()) {
                Column {
                    NbProgressBar(
                        progress = v.barFraction,
                        danger = v.isOverspent,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("已花", color = colors.subText, fontSize = 12.sp)
                            Text(
                                Money.formatCents(v.spentCents),
                                color = colors.text,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (v.isOverspent) "超支" else "剩余",
                                color = colors.subText,
                                fontSize = 12.sp
                            )
                            Text(
                                if (v.isOverspent) Money.formatCents(v.overspentCents)
                                else Money.formatCents(v.remainCents),
                                color = if (v.isOverspent) colors.danger else colors.income,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Column(Modifier.weight(0.7f)) {
                            Text("已用", color = colors.subText, fontSize = 12.sp)
                            Text(
                                v.progressPercentText,
                                color = if (v.isOverspent) colors.danger else colors.text,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (v.isOverspent) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "已超支 " + Money.formatCents(v.overspentCents),
                            color = colors.danger,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // ==================== 今日可花 ====================
            NbHeroCard(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 22.dp, vertical = 20.dp)) {
                Column(Modifier.fillMaxWidth()) {
                    Text("今天还能花", color = colors.onHeroMuted, fontSize = 13.sp, lineHeight = 20.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        Money.formatCents(v.todaySpendableCents ?: 0L),
                        color = colors.onHero,
                        fontSize = 38.sp,
                        lineHeight = 46.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.6).sp,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "剩余预算 ÷ 本月还有 ${v.remainingDays} 天   ·   量入为出，慢慢来",
                        color = colors.onHeroMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // ==================== 分类预算（需求 4）====================
        CategoryBudgetSection(
            view = categoryBudgetView,
            showAll = showAllCategories,
            onToggleShowAll = { showAllCategories = !showAllCategories },
            onEdit = { editingCategory = it }
        )

        Spacer(Modifier.height(16.dp))

        // ==================== 开关 ====================
        NbCard(Modifier.fillMaxWidth()) {
            Column {
                NbSwitchRow(
                    label = "超支提醒",
                    checked = overspendAlert,
                    onCheckedChange = { on ->
                        overspendAlert = on
                        scope.launch {
                            period?.let { repo.setBudgetFlagsForPeriod(it, on, dailyReminder, ledgerId) }
                            repo.putSetting(SettingsKeys.OVERSPEND_ALERT, on.toString())
                        }
                    }
                )

                NbDivider()

                // ==================== 每天提醒预算结余（修 bug 19）====================
                NbSwitchRow(
                    label = "每天提醒预算结余",
                    checked = dailyReminder,
                    onCheckedChange = { on ->
                        if (on && needNotificationPermission(context)) {
                            // 先把"用户想开"记下来，等授权结果回来再真正动手。
                            // 老代码在这里直接就把开关拨过去了，授权回来又没同步，
                            // 于是开关自己弹回去 —— 看起来就像"按了没反应"。
                            pendingReminderOn = true
                            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            scope.launch { applyReminder(on) }
                        }
                    }
                )
                reminderHint?.let {
                    Text(
                        it,
                        color = if (dailyReminder) colors.subText else colors.danger,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }

    // ==================== 输入预算的键盘弹窗 ====================
    if (editing) {
        KeypadDialog(
            title = "设置本月预算",
            initial = editExpr,
            onDismiss = { editing = false },
            onConfirm = { expr ->
                val cents = com.xiaot.jizhang.util.Calculator.evaluateCents(expr)
                if (cents != null && cents > 0L) {
                    scope.launch {
                        period?.let { repo.setBudgetForPeriod(it, cents, overspendAlert, dailyReminder, ledgerId) }
                        editing = false
                        reload()
                    }
                } else {
                    editing = false
                }
            }
        )
    }

    // ==================== 输入分类额度的键盘弹窗（需求 4）====================
    editingCategory?.let { row ->
        KeypadDialog(
            title = row.emoji + " " + row.name + " 的额度",
            initial = row.limitCents?.let { expressionOf(it) } ?: "",
            onDismiss = { editingCategory = null },
            onConfirm = { expr ->
                val cents = com.xiaot.jizhang.util.Calculator.evaluateCents(expr)
                scope.launch {
                    when {
                        // 空着或者输了个 1.234 这种非法值：什么都不做，别把已有额度误删掉
                        cents == null -> Unit
                        // 填 0 就是取消额度（repository 里 <= 0 会删记录）
                        else -> period?.let { p ->
                            repo.setCategoryBudget(p, row.categoryId, cents, ledgerId)
                        }
                    }
                    editingCategory = null
                }
            },
            secondary = if (row.hasLimit) {
                "取消这个分类的额度" to {
                    scope.launch {
                        period?.let { repo.removeCategoryBudget(it, row.categoryId, ledgerId) }
                        editingCategory = null
                    }
                }
            } else null
        )
    }
}

/**
 * 分类预算整块（需求 4）。
 *
 * 只列「需要关注的」行：超支的、设了额度的、花过钱的。
 * 其余分类点「＋ 给其他分类设额度」才会展开。
 */
@Composable
private fun CategoryBudgetSection(
    view: CategoryBudgetView,
    showAll: Boolean,
    onToggleShowAll: () -> Unit,
    onEdit: (CategoryBudgetRow) -> Unit
) {
    val colors = NbTheme.colors
    NbCard(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "分类预算",
                        color = colors.text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(view.summaryText, color = colors.subText, fontSize = 12.sp)
                }
                Text(view.assignedText, color = colors.subText, fontSize = 12.sp)
            }

            if (view.isOverAssigned) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "各分类额度加起来比总预算多了 " + Money.formatCents(view.overAssignedCents),
                    color = colors.danger,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(6.dp))

            view.visibleRows(showAll).forEach { row ->
                CategoryBudgetLine(row = row, onClick = { onEdit(row) })
            }

            Text(
                if (showAll) "收起没设额度的分类" else "＋ 给其他分类设额度",
                color = colors.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .nbClickable(onClick = onToggleShowAll)
                    .padding(vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun CategoryBudgetLine(row: CategoryBudgetRow, onClick: () -> Unit) {
    val colors = NbTheme.colors
    val statusColor = when {
        row.isOverspent -> colors.danger
        row.isNearLimit -> colors.warning
        else -> colors.subText
    }
    Column(
        Modifier
            .fillMaxWidth()
            .nbClickable(onClick = onClick)
            .padding(vertical = 7.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(row.emoji, fontSize = 16.sp)
            Spacer(Modifier.width(8.dp))
            Text(
                row.name,
                color = colors.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (row.hasLimit) row.amountText else "未设额度",
                color = colors.subText,
                fontSize = 12.sp
            )
        }
        if (row.hasLimit) {
            Spacer(Modifier.height(6.dp))
            NbProgressBar(
                progress = row.barFraction,
                danger = row.isOverspent,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(row.statusText, color = statusColor, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(row.percentText, color = statusColor, fontSize = 12.sp, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),)
            }
        } else if (row.spentCents > 0L) {
            Spacer(Modifier.height(3.dp))
            Text(
                "已花 " + Money.formatCents(row.spentCents),
                color = colors.subText,
                fontSize = 12.sp
            )
        }
    }
}

/**
 * 金额键盘弹窗。总预算和分类额度共用一套，避免两份几乎一样的代码各自跑偏。
 *
 * @param secondary 可选的第二个动作，比如"取消这个分类的额度"
 */
@Composable
private fun KeypadDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    secondary: Pair<String, () -> Unit>? = null
) {
    val colors = NbTheme.colors
    // 用 title/initial 做 key：换一个分类时不至于把上一个分类的输入带过来
    var expr by remember(title, initial) { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(
                    "¥ " + KeypadLogic.display(expr),
                    color = colors.text,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    textAlign = TextAlign.End
                )
                val keys = listOf(
                    listOf("7", "8", "9", "⌫"),
                    listOf("4", "5", "6", "."),
                    listOf("1", "2", "3", "0")
                )
                keys.forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { k ->
                            Box(
                                Modifier
                                    .weight(1f)
                                    .padding(3.dp)
                                    .height(48.dp)
                                    .clip(NbShape.button)
                                    .background(colors.surfaceVariant)
                                    .nbClickable {
                                        expr = when {
                                            k == "⌫" -> KeypadLogic.backspace(expr)
                                            k == "." -> KeypadLogic.pressDot(expr)
                                            else -> KeypadLogic.pressDigit(expr, k[0])
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(k, color = colors.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                if (secondary != null) {
                    Spacer(Modifier.height(6.dp))
                    NbTextButton(onClick = secondary.second, modifier = Modifier.fillMaxWidth()) {
                        Text(secondary.first, color = colors.danger)
                    }
                }
            }
        },
        confirmButton = {
            NbTextButton(onClick = { onConfirm(expr) }) { Text("保存") }
        },
        dismissButton = {
            NbTextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun expressionOf(cents: Long): String {
    val yuan = cents / 100
    val fen = cents % 100
    return if (fen == 0L) "$yuan" else "$yuan." + fen.toString().padStart(2, '0')
}

private fun needNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
        android.content.pm.PackageManager.PERMISSION_GRANTED
}
