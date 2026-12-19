package com.xiaot.jizhang.ui.detail

import com.xiaot.jizhang.ui.components.nbClickable
import com.xiaot.jizhang.ui.components.nbCombinedClickable
import com.xiaot.jizhang.ui.components.NbTextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.SettingsKeys
import com.xiaot.jizhang.data.TransactionEntity
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.ai.AiChatScreen
import com.xiaot.jizhang.ui.ai.DetailLayer
import com.xiaot.jizhang.ui.components.NbDivider
import com.xiaot.jizhang.ui.components.NbEmptyState
import com.xiaot.jizhang.ui.components.NbHeroCard
import com.xiaot.jizhang.ui.components.NbSegmented
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.Money
import com.xiaot.jizhang.util.Feedback
import com.xiaot.jizhang.util.CyclePeriod
import com.xiaot.jizhang.util.MonthCycle
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.launch

/**
 * ① 明细页（首页）。
 *
 * 需求 19：这一页分成上下两层——顶部一条「AI对话 ｜ 手动记账」切换栏，
 * 默认落在「AI对话」；「手动记账」就是原来那一页（流水列表），内容与交互原样保留。
 * 流水依旧**只显示列表，不画图表**（图表在独立的第 ② 页）。
 */
@Composable
fun DetailScreen(
    onEdit: (Long) -> Unit,
    onOpenLedger: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenAiSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = NbTheme.colors
    // 用序号保存，rememberSaveable 能直接存 Int；切到别的底部页再回来也还记得停在哪一层
    var layerOrdinal by rememberSaveable { mutableStateOf(DetailLayer.default.ordinal) }
    val layer = DetailLayer.byOrdinal(layerOrdinal)

    Column(modifier.fillMaxSize().background(colors.bg)) {
        // 顶部：AI对话 ｜ 手动记账（两段切换）
        Box(
            Modifier
                .fillMaxWidth()
                .background(colors.bg)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)
        ) {
            NbSegmented(
                options = DetailLayer.labels(),
                selectedIndex = layer.ordinal,
                onSelect = { layerOrdinal = it },
                modifier = Modifier.fillMaxWidth()
            )
        }
        when (layer) {
            DetailLayer.AI -> AiChatScreen(onOpenSettings = onOpenAiSettings, modifier = Modifier.weight(1f))
            DetailLayer.MANUAL -> ManualDetailLayer(
                onEdit = onEdit,
                onOpenLedger = onOpenLedger,
                onOpenCalendar = onOpenCalendar,
                onOpenSearch = onOpenSearch,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * 「手动记账」层：需求 1~18 的明细页原样保留
 * （流水按天分组、左滑删除 3 秒撤销、切账本、日历、搜索…全部不动）。
 */
@Composable
private fun ManualDetailLayer(
    onEdit: (Long) -> Unit,
    onOpenLedger: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val scope = rememberCoroutineScope()
    val colors = NbTheme.colors

    var monthStartDay by remember { mutableStateOf(MonthCycle.DEFAULT_START_DAY) }
    // 需求 5：当前账本
    var ledgerId by remember { mutableStateOf(1L) }
    var ledgerLabel by remember { mutableStateOf("📒 日常") }
    var period by remember { mutableStateOf<CyclePeriod?>(null) }
    var list by remember { mutableStateOf<List<TransactionEntity>>(emptyList()) }
    var categories by remember { mutableStateOf<Map<Long, CategoryEntity>>(emptyMap()) }
    var hideAmount by remember { mutableStateOf(false) }
    var revealAmount by remember { mutableStateOf(false) }
    // v1.4.5：待删除的账目和 3 秒计时器放在 App 级的 PendingDeleteStore 里。
    // 以前这里的 remember 状态 + LaunchedEffect 会随「切到 AI 对话」被一起拆掉，导致账目删不掉。
    val pendingDeletes = Graph.pendingDeletes
    val pendingDelete by pendingDeletes.pending.collectAsState()
    var showMonthPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<TransactionEntity?>(null) }

    // ---- 读「每月开始日」，定出当前记账周期（需求 6）----
    LaunchedEffect(Unit) {
        ledgerId = repo.currentLedgerId()
        repo.currentLedger()?.let { ledgerLabel = it.emoji + " " + it.name }
        val sd = repo.monthStartDay()
        monthStartDay = sd
        period = MonthCycle.periodOf(LocalDate.now(), sd)
    }

    // ---- 观察当前周期的流水 ----
    LaunchedEffect(period, ledgerId) {
        val p = period ?: return@LaunchedEffect
        repo.observePeriod(p, ledgerId).collect { list = it }
    }

    // ---- 分类表（画图标和名字用）----
    LaunchedEffect(Unit) {
        val all = repo.categories(TxType.EXPENSE) + repo.categories(TxType.INCOME)
        categories = all.associateBy { it.id }
    }

    // ---- 隐藏金额设置 ----
    LaunchedEffect(Unit) {
        hideAmount = repo.getBoolSetting(SettingsKeys.HIDE_AMOUNT, false)
    }

    val groups = remember(list, pendingDelete?.id) {
        DetailGrouping.group(list, pendingDelete?.id)
    }
    val total = remember(list, pendingDelete?.id) {
        DetailGrouping.monthTotal(list, pendingDelete?.id)
    }
    val showNumbers = !hideAmount || revealAmount

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        // ==================== 柔光概览区：账本切换 + 搜索/日历 + 深青支出卡 ====================
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // 账本切换入口（需求 5）
                Box(
                    Modifier
                        .clip(NbShape.pill)
                        .background(colors.card)
                        .border(1.dp, colors.border, NbShape.pill)
                        .nbClickable(onClick = onOpenLedger)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(ledgerLabel + "  ▾", color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.weight(1f))
                // 搜索入口（需求 9）
                Box(
                    Modifier
                        .clip(NbShape.pill)
                        .background(colors.surfaceVariant)
                        .nbClickable(onClick = onOpenSearch)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) { Text("搜索", color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                Spacer(Modifier.width(8.dp))
                // 日历入口（需求 7）
                Box(
                    Modifier
                        .clip(NbShape.pill)
                        .background(colors.surfaceVariant)
                        .nbClickable(onClick = onOpenCalendar)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) { Text("日历  ›", color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            }
            Spacer(Modifier.height(14.dp))
            // 周期标签（需求 6：自定义周期时显示起止日期）
            Row(
                Modifier.nbClickable { showMonthPicker = true }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    period?.let { MonthCycle.label(it, monthStartDay) } ?: "…",
                    color = colors.text,
                    fontSize = 24.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.3).sp
                )
                Text("  ▾", color = colors.subText, fontSize = 14.sp)
            }
            Spacer(Modifier.height(10.dp))
            NbHeroCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .nbClickable(enabled = hideAmount && !revealAmount) { revealAmount = true },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp)
            ) {
                Text("本月支出", color = colors.onHeroMuted, fontSize = 13.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Text(
                        numberText(total.expenseCents, showNumbers),
                        color = colors.onHero,
                        fontSize = 38.sp,
                        lineHeight = 46.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.6).sp,
                        modifier = Modifier.weight(1f)
                    )
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 4.dp)) {
                        Text("本月收入", color = colors.onHeroMuted, fontSize = 12.sp, lineHeight = 18.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            numberText(total.incomeCents, showNumbers),
                            color = colors.onHero,
                            fontSize = 17.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        // ==================== 流水区 ====================
        Box(Modifier.weight(1f)) {
            if (groups.isEmpty()) {
                NbEmptyState(
                    title = "还没有账目",
                    subtitle = "点中间的 ＋ 记第一笔",
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                LazyColumn(
                    state = rememberLazyListState(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    groups.forEach { group ->
                        item(key = "header-${group.epochDay}") {
                            DayHeader(group)
                        }
                        items(group.items, key = { it.id }) { tx ->
                            SwipeableRow(
                                tx = tx,
                                category = categories[tx.categoryId],
                                showAmount = showNumbers,
                                onTap = { onEdit(tx.id) },
                                onLongPress = { confirmDelete = tx },
                                onSwipeDelete = { Feedback.deleted(); pendingDeletes.schedule(tx) }
                            )
                        }
                    }
                    item(key = "tail") { Spacer(Modifier.height(12.dp)) }
                }
            }
        }

        // ==================== 撤销条 ====================
        if (pendingDelete != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(colors.primaryDeep)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "已删除",
                    color = colors.onHero,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "撤销",
                    color = colors.onHero,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .nbClickable { pendingDeletes.undo() }
                        .padding(horizontal = 8.dp)
                )
            }
        }
    }

    // ---- 月份选择（选完换算成记账周期）----
    if (showMonthPicker) {
        MonthPickerDialog(
            initial = YearMonth.from(period?.start ?: LocalDate.now()),
            onDismiss = { showMonthPicker = false },
            onPick = { ym ->
                period = MonthCycle.periodOfMonth(ym, monthStartDay)
                showMonthPicker = false
            }
        )
    }

    // ---- 长按删除确认 ----
    confirmDelete?.let { target ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除这一笔？", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    (categories[target.categoryId]?.name ?: "") + "  " +
                        Money.formatCents(target.amountCents)
                )
            },
            confirmButton = {
                NbTextButton(onClick = {
                    pendingDeletes.schedule(target)
                    confirmDelete = null
                }) { Text("删除") }
            },
            dismissButton = {
                NbTextButton(onClick = { confirmDelete = null }) { Text("取消") }
            }
        )
    }
}

private fun numberText(cents: Long, show: Boolean): String =
    if (show) Money.formatCents(cents) else "****"

@Composable
private fun DayHeader(group: DetailGrouping.DayGroup) {
    val colors = NbTheme.colors
    val date = LocalDate.ofEpochDay(group.epochDay)
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .padding(horizontal = 22.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            DateUtils.formatMonthDayWeek(date),
            color = colors.subText,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        if (group.hasIncome) {
            Text(
                "收 " + Money.formatCents(group.incomeCents),
                color = colors.income,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(end = 10.dp)
            )
        }
        if (group.hasExpense) {
            Text(
                "支 " + Money.formatCents(group.expenseCents),
                color = colors.subText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/**
 * 一行账目。
 * 【PRD 附录 A.4】明细列表行**不加框**，只用细黑线分隔，全靠左滑和长按操作。
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SwipeableRow(
    tx: TransactionEntity,
    category: CategoryEntity?,
    showAmount: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onSwipeDelete: () -> Unit
) {
    val colors = NbTheme.colors
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onSwipeDelete()
                true
            } else false
        }
    )
    SwipeToDismissBox(
        state = dismissState,
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 3.dp)
            .clip(NbShape.cell),
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.danger)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text("删除", color = androidx.compose.ui.graphics.Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(colors.card)
                .nbCombinedClickable(onClick = onTap, onLongClick = onLongPress)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(NbShape.button)
                    .background(colors.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(category?.emoji ?: "📦", fontSize = 19.sp)
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    category?.name ?: "未知分类",
                    color = colors.text,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium
                )
                if (tx.note.isNotBlank()) {
                    Text(
                        tx.note,
                        color = colors.subText,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        maxLines = 1
                    )
                }
            }
            Text(
                if (showAmount) {
                    Money.formatSigned(tx.amountCents, tx.type == TxType.INCOME.name)
                } else "****",
                color = if (tx.type == TxType.INCOME.name) colors.income else colors.expense,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

/** 年月选择弹窗 */
@Composable
private fun MonthPickerDialog(
    initial: YearMonth,
    onDismiss: () -> Unit,
    onPick: (YearMonth) -> Unit
) {
    val colors = NbTheme.colors
    var year by remember { mutableStateOf(initial.year) }
    val thisMonth = YearMonth.now()

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    Modifier.size(44.dp).clip(NbShape.pill).background(colors.surfaceVariant)
                        .nbClickable { year -= 1 },
                    contentAlignment = Alignment.Center
                ) {
                    Text("‹", fontSize = 26.sp, fontWeight = FontWeight.Medium, color = colors.primary)
                }
                Text("$year 年", fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = colors.text)
                Box(
                    Modifier.size(44.dp).clip(NbShape.pill).background(colors.surfaceVariant)
                        .nbClickable { if (year < thisMonth.year) year += 1 },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "›",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (year < thisMonth.year) colors.primary else colors.subText.copy(alpha = 0.35f)
                    )
                }
            }
        },
        text = {
            Column {
                (0..3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        (1..3).forEach { col ->
                            val month = row * 3 + col
                            val selected = year == initial.year && month == initial.monthValue
                            val future = YearMonth.of(year, month).isAfter(thisMonth)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .padding(4.dp)
                                    .height(44.dp)
                                    .clip(NbShape.button)
                                    .background(if (selected) colors.primary else colors.surfaceVariant)
                                    .nbClickable(enabled = !future) {
                                        onPick(YearMonth.of(year, month))
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "$month 月",
                                    color = when {
                                        future -> colors.subText.copy(alpha = 0.4f)
                                        selected -> colors.onPrimary
                                        else -> colors.text
                                    },
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            NbTextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
