package com.xiaot.jizhang.ui.budget

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.data.SettingsKeys
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbButton
import com.xiaot.jizhang.ui.components.NbCard
import com.xiaot.jizhang.ui.components.NbProgressBar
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
    var editing by remember { mutableStateOf(false) }
    var editExpr by remember { mutableStateOf("") }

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
        dailyReminder = budget?.dailyReminder
            ?: repo.getBoolSetting(SettingsKeys.DAILY_REMINDER, false)
    }

    // 先读「每月开始日」，再定出当前周期（需求 6）
    LaunchedEffect(Unit) {
        ledgerId = repo.currentLedgerId()
        val sd = repo.monthStartDay()
        monthStartDay = sd
        period = MonthCycle.periodOf(today, sd)
    }

    LaunchedEffect(period, ledgerId) { reload() }

    // 通知权限申请（Android 13+）
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            ReminderScheduler.scheduleDaily(context)
            scope.launch { repo.putSetting(SettingsKeys.DAILY_REMINDER, "true") }
        } else {
            dailyReminder = false
            scope.launch {
                period?.let { repo.setBudgetFlagsForPeriod(it, overspendAlert, false, ledgerId) }
                repo.putSetting(SettingsKeys.DAILY_REMINDER, "false")
            }
        }
    }

    val v = view
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        // ==================== 月份切换 ====================
        Row(
            Modifier
                .fillMaxWidth()
                .clip(NbShape.button)
                .background(colors.card)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "◀",
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = colors.text,
                modifier = Modifier
                    .clickable { period?.let { period = MonthCycle.previous(it, monthStartDay) } }
                    .padding(horizontal = 10.dp)
            )
            Text(
                v?.monthLabel ?: "",
                color = colors.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            val canNext = period?.let { MonthCycle.canGoNext(it, today, monthStartDay) } ?: false
            Text(
                "▶",
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (canNext) colors.text else colors.subText.copy(alpha = 0.35f),
                modifier = Modifier
                    .clickable(enabled = canNext) {
                        period?.let { period = MonthCycle.next(it, monthStartDay) }
                    }
                    .padding(horizontal = 10.dp)
            )
        }

        Spacer(Modifier.height(16.dp))

        if (v == null) return@Column

        // ==================== 预算金额 ====================
        NbCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("月度总预算", color = colors.subText, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                if (v.hasBudget) {
                    Text(
                        Money.formatCents(v.budgetCents),
                        color = colors.text,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.clickable {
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
                                fontWeight = FontWeight.ExtraBold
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
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Column(Modifier.weight(0.7f)) {
                            Text("已用", color = colors.subText, fontSize = 12.sp)
                            Text(
                                v.progressPercentText,
                                color = if (v.isOverspent) colors.danger else colors.text,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                    if (v.isOverspent) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "已超支 " + Money.formatCents(v.overspentCents),
                            color = colors.danger,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // ==================== 今日可花 ====================
            NbCard(Modifier.fillMaxWidth(), background = colors.primary) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("今天还能花", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        Money.formatCents(v.todaySpendableCents ?: 0L),
                        color = if (v.todaySpendableCents == 0L) colors.danger else colors.text,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "（剩余 ÷ 本月还有 ${v.remainingDays} 天）",
                        color = colors.text.copy(alpha = 0.7f),
                        fontSize = 12.sp
                    )
                }
            }
        }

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
                NbSwitchRow(
                    label = "每天提醒预算结余",
                    checked = dailyReminder,
                    onCheckedChange = { on ->
                        dailyReminder = on
                        scope.launch {
                            period?.let { repo.setBudgetFlagsForPeriod(it, overspendAlert, on, ledgerId) }
                            repo.putSetting(SettingsKeys.DAILY_REMINDER, on.toString())
                            if (on) {
                                if (needNotificationPermission(context)) {
                                    permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    ReminderScheduler.scheduleDaily(context)
                                }
                            } else {
                                ReminderScheduler.cancel(context)
                            }
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(20.dp))
    }

    // ==================== 输入预算的键盘弹窗 ====================
    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("设置本月预算", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column {
                    Text(
                        "¥ " + KeypadLogic.display(editExpr),
                        color = colors.text,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End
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
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(colors.card)
                                        .clickable {
                                            editExpr = when {
                                                k == "⌫" -> KeypadLogic.backspace(editExpr)
                                                k == "." -> KeypadLogic.pressDot(editExpr)
                                                else -> KeypadLogic.pressDigit(editExpr, k[0])
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(k, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cents = com.xiaot.jizhang.util.Calculator.evaluateCents(editExpr)
                    if (cents != null && cents > 0L) {
                        scope.launch {
                            period?.let { repo.setBudgetForPeriod(it, cents, overspendAlert, dailyReminder, ledgerId) }
                            editing = false
                            reload()
                        }
                    } else {
                        editing = false
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) { Text("取消") }
            }
        )
    }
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
