package com.xiaot.jizhang.ui.calendar

import com.xiaot.jizhang.ui.components.nbClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbButton
import com.xiaot.jizhang.ui.components.NbCard
import com.xiaot.jizhang.ui.components.NbEmptyState
import com.xiaot.jizhang.ui.components.NbTopBar
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.util.CyclePeriod
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.MonthCycle
import com.xiaot.jizhang.util.Money
import java.time.LocalDate
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine

/**
 * 日历页（需求 7：查看、补记）。
 *
 * 形态：一个**账期的日历**，有记账的日子打点；点某一天 → 下面列出那天的账目，
 * 并提供一个「补记这一天的账」的入口。
 *
 * 【为什么日历覆盖的范围是账期而不是自然月】
 * 需求 6 支持自定义每月开始日，比如 5 号开始，那「9月账期」= 9月5日 ~ 10月4日。
 * 如果日历死板地按自然月画，9月5日~9月30日 和 10月1日~10月4日 会被割成两半，
 * 对不上明细页和预算页的口径。所以这里直接按账期画。
 */
@Composable
fun CalendarScreen(
    onBack: () -> Unit,
    onEditTransaction: (Long) -> Unit,
    onAddForDate: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val colors = NbTheme.colors

    val today = LocalDate.now()

    var ledgerId by remember { mutableStateOf(1L) }
    var monthStartDay by remember { mutableStateOf(MonthCycle.DEFAULT_START_DAY) }
    var period by remember { mutableStateOf<CyclePeriod?>(null) }
    var transactions by remember { mutableStateOf(emptyList<com.xiaot.jizhang.data.TransactionEntity>()) }
    var categories by remember { mutableStateOf(emptyMap<Long, String>()) }
    var selectedDay by remember { mutableStateOf<LocalDate?>(null) }
    // 需求 8：本月总预算，用来算每日额度、标红超支的日子
    var monthlyBudgetCents by remember { mutableStateOf<Long?>(null) }

    // 先读「每月开始日」，再定出当前账期（需求 6）
    LaunchedEffect(Unit) {
        ledgerId = repo.currentLedgerId()
        val sd = repo.monthStartDay()
        monthStartDay = sd
        period = MonthCycle.periodOf(today, sd)
        selectedDay = today
    }

    // 账目和预算都订阅：补记完回来，日历上的点和金额会立刻出现
    LaunchedEffect(period, ledgerId) {
        val p = period ?: return@LaunchedEffect
        combine(
            repo.observePeriod(p, ledgerId),
            repo.observeBudgetOfPeriod(p, ledgerId)
        ) { list, budget -> list to budget?.amountCents }
            .collect { (list, budget) ->
                transactions = list
                monthlyBudgetCents = budget
            }
    }

    LaunchedEffect(Unit) {
        val all = repo.categories(TxType.EXPENSE) + repo.categories(TxType.INCOME)
        categories = all.associate { it.id to it.name }
    }

    // 每天的笔数和收支小计（需求 7 用笔数，需求 8 用金额）
    val dayTotals = remember(transactions) {
        transactions.groupBy { it.dateEpochDay }.mapValues { (_, list) ->
            DayTotal(
                count = list.size,
                expenseCents = list.filter { it.type == TxType.EXPENSE.name }
                    .sumOf { it.amountCents },
                incomeCents = list.filter { it.type == TxType.INCOME.name }
                    .sumOf { it.amountCents }
            )
        }
    }

    val calendar = remember(period, today, dayTotals, monthlyBudgetCents) {
        period?.let { CalendarBuilder.build(it, today, dayTotals, monthlyBudgetCents) }
    }

    val dayList = remember(transactions, selectedDay) {
        val d = selectedDay
        if (d == null) {
            emptyList()
        } else {
            // 支出排前面，同类型按记账先后
            transactions.filter { it.dateEpochDay == d.toEpochDay() }
                .sortedWith(compareBy({ it.type != TxType.EXPENSE.name }, { it.createdAt }))
        }
    }

    // 选中那天的收支小计
    val selectedTotal = remember(selectedDay, dayTotals) {
        dayTotals[selectedDay?.toEpochDay()] ?: DayTotal()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        NbTopBar(title = "日历", onBack = onBack)

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            // ==================== 账期切换 ====================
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
                    fontWeight = FontWeight.Medium,
                    color = colors.primary,
                    modifier = Modifier
                        .nbClickable { period?.let { period = MonthCycle.previous(it, monthStartDay) } }
                        .padding(horizontal = 10.dp)
                )
                Text(
                    period?.let { MonthCycle.label(it, monthStartDay) } ?: "",
                    color = colors.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                val canNext = period?.let { MonthCycle.canGoNext(it, today, monthStartDay) } ?: false
                Text(
                    "›",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (canNext) colors.primary else colors.subText.copy(alpha = 0.35f),
                    modifier = Modifier
                        .nbClickable(enabled = canNext) {
                            period?.let { period = MonthCycle.next(it, monthStartDay) }
                        }
                        .padding(horizontal = 10.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            // ==================== 日历主体 ====================
            NbCard(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
            ) {
                Column {
                    // 表头：一 二 三 四 五 六 日
                    Row(Modifier.fillMaxWidth()) {
                        CalendarBuilder.WEEK_HEADERS.forEachIndexed { index, name ->
                            Text(
                                name,
                                color = if (index >= 5) colors.subText else colors.text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    calendar?.weeks?.forEach { week ->
                        Row(Modifier.fillMaxWidth()) {
                            week.forEach { cell ->
                                DayCell(
                                    cell = cell,
                                    selected = cell.date == selectedDay,
                                    onClick = { selectedDay = cell.date },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // 超支口径说明（需求 8）
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            calendar?.dailyQuotaCents?.let {
                                "每天该花 ¥" + Money.formatCents(it) + "，超过的标红"
                            } ?: "设个月度预算，花超的日子会自动标红",
                            color = colors.subText,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        val over = calendar?.overspentCount ?: 0
                        if (over > 0) {
                            Text(
                                "$over 天超支",
                                color = colors.danger,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // ==================== 选中那天的账目 ====================
            val d = selectedDay
            if (d != null) {
                NbCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    DateUtils.formatMonthDayWeek(d),
                                    color = colors.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    if (dayList.isEmpty()) "这天还没有记账"
                                    else "共 ${dayList.size} 笔",
                                    color = colors.subText,
                                    fontSize = 12.sp
                                )
                            }
                            if (d.isAfter(today)) {
                                Text("未来", color = colors.subText, fontSize = 12.sp)
                            }
                        }

                        // 需求 8：这天的收支小计 + 超支提醒
                        if (selectedTotal.count > 0) {
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth()) {
                                Column(Modifier.weight(1f)) {
                                    Text("支出", color = colors.subText, fontSize = 12.sp)
                                    Text(
                                        Money.formatCents(selectedTotal.expenseCents),
                                        color = colors.expense,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("收入", color = colors.subText, fontSize = 12.sp)
                                    Text(
                                        Money.formatCents(selectedTotal.incomeCents),
                                        color = colors.income,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("结余", color = colors.subText, fontSize = 12.sp)
                                    val net = selectedTotal.incomeCents - selectedTotal.expenseCents
                                    Text(
                                        Money.formatCents(net),
                                        color = if (net < 0) colors.danger else colors.text,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            val cell = calendar?.cells?.firstOrNull { it.date == d }
                            if (cell != null && cell.isOverspent) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "这天比每日额度多花了 " + Money.formatCents(cell.overspentCents),
                                    color = colors.danger,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        if (dayList.isEmpty()) {
                            NbEmptyState(
                                title = "这天是空的",
                                subtitle = "想起了什么？补一笔吧"
                            )
                        } else {
                            dayList.forEach { tx ->
                                DayTransactionRow(
                                    title = categories[tx.categoryId] ?: "未知分类",
                                    note = tx.note,
                                    amountText = Money.formatSigned(
                                        tx.amountCents,
                                        tx.type == TxType.INCOME.name
                                    ),
                                    isIncome = tx.type == TxType.INCOME.name,
                                    hasPhoto = tx.photoName != null,
                                    onClick = { onEditTransaction(tx.id) }
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // 未来不给记（PRD 5.1：不允许记未来的账）
                        NbButton(
                            text = "＋ 补记这一天的账",
                            enabled = !d.isAfter(today),
                            onClick = { onAddForDate(d.toEpochDay()) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

/**
 * 一个日期格。
 *
 * 需求 7 打点表示"这天有记账"；需求 8 改成直接写当天花了多少（格子太窄，用紧凑写法），
 * 花超了每日额度的日子标红。今天用亮黄底，账期外的日子画灰。
 */
@Composable
private fun DayCell(
    cell: CalendarCell,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = NbTheme.colors
    val overspent = cell.isOverspent
    val textColor = when {
        !cell.inPeriod -> colors.subText.copy(alpha = 0.4f)
        selected -> colors.primary
        cell.isFuture -> colors.subText
        else -> colors.text
    }
    Column(
        modifier = modifier
            .aspectRatio(0.82f)
            .padding(2.dp)
            .clip(NbShape.button)
            .background(
                when {
                    overspent && selected -> colors.primaryContainer
                    overspent -> colors.dangerContainer
                    selected -> colors.primaryContainer
                    cell.isToday -> colors.surfaceVariant
                    else -> Color.Transparent
                }
            )
            .then(
                when {
                    // 超支的日子：不管选没选中，都用红框提醒
                    overspent -> Modifier.border(Nb.BorderWidth, colors.danger, NbShape.button)
                    cell.isToday || selected ->
                        Modifier.border(Nb.BorderWidth, colors.primary, NbShape.button)
                    else -> Modifier
                }
            )
            .nbClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            cell.dayOfMonth.toString(),
            color = textColor,
            fontSize = 14.sp,
            fontWeight = if (cell.isToday || selected) FontWeight.SemiBold else FontWeight.Normal
        )
        Spacer(Modifier.height(2.dp))
        val amount = cell.info.compactExpense
        when {
            // 有支出：写金额，超支标红
            amount.isNotEmpty() -> Text(
                amount,
                color = if (overspent) colors.danger else textColor,
                fontSize = 11.sp,
                fontWeight = if (overspent || selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
            // 只记了收入：画个小点（金额留给下面那栏显示）
            cell.hasRecords -> Box(
                Modifier
                    .width(5.dp)
                    .height(5.dp)
                    .clip(NbShape.pill)
                    .background(if (cell.isFuture) colors.subText else colors.income)
            )
            else -> Spacer(Modifier.height(12.dp))
        }
    }
}

/** 选中那天里的一行账目 */
@Composable
private fun DayTransactionRow(
    title: String,
    note: String,
    amountText: String,
    isIncome: Boolean,
    hasPhoto: Boolean,
    onClick: () -> Unit
) {
    val colors = NbTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .nbClickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            if (note.isNotBlank()) {
                Text(note, color = colors.subText, fontSize = 12.sp, maxLines = 1)
            }
        }
        if (hasPhoto) {
            Text("图", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            amountText,
            color = if (isIncome) colors.income else colors.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
        )
    }
}
