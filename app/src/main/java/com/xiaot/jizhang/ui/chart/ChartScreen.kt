package com.xiaot.jizhang.ui.chart

import com.xiaot.jizhang.ui.components.nbClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.data.dao.DaySum
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbCard
import com.xiaot.jizhang.ui.components.NbEmptyState
import com.xiaot.jizhang.ui.components.NbSegmented
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.Money
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.flow.combine

/**
 * ② 图表页。
 *
 * 需求：PRD 5.3 / 验收 E1-E8
 * 三块内容：折线趋势、环形占比、支出排行榜。图全部用 Canvas 自己画。
 */
@Composable
fun ChartScreen(modifier: Modifier = Modifier) {
    val repo = Graph.repository
    val colors = NbTheme.colors

    var periodType by remember { mutableStateOf(PeriodType.WEEK) }
    var monthStartDay by remember { mutableStateOf(com.xiaot.jizhang.util.MonthCycle.DEFAULT_START_DAY) }
    var ledgerId by remember { mutableStateOf(1L) }
    var period by remember { mutableStateOf(ChartRange.of(PeriodType.WEEK, LocalDate.now())) }
    var isIncome by remember { mutableStateOf(false) }
    var data by remember { mutableStateOf<ChartData?>(null) }
    var categories by remember { mutableStateOf<Map<Long, CategoryEntity>>(emptyMap()) }
    var tappedIndex by remember { mutableStateOf<Int?>(null) }
    var tappedTop by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    val today = remember { LocalDate.now() }

    // 需求 6：读「每月开始日」，月视图要按记账周期走
    LaunchedEffect(Unit) {
        monthStartDay = repo.monthStartDay()
        ledgerId = repo.currentLedgerId()
    }

    LaunchedEffect(Unit) {
        val all = repo.categories(TxType.EXPENSE) + repo.categories(TxType.INCOME)
        categories = all.associateBy { it.id }
    }

    // v1.4.5：原来的写法是「只查一次」（sumByDay 快照 + sumByCategory.first()），
    // 而且建图时如果分类表还没读完，分类会一直显示成「未知」。
    // 现在两个查询都改成 Flow，并且把 categories 也作为 key：分类读完、账目有任何增删改都会自动重算。
    LaunchedEffect(period, isIncome, ledgerId, categories) {
        val type = if (isIncome) TxType.INCOME else TxType.EXPENSE
        combine(
            repo.observeSumByDay(type, period.start, period.end, ledgerId),
            repo.observeSumByCategory(type, period.start, period.end, ledgerId)
        ) { daySums, catSums -> ChartDataBuilder.build(period, daySums, catSums, categories) }
            .collect { built ->
                data = built
                tappedIndex = null
            }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
    ) {
        // ==================== 周期 + 方向切换 ====================
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                NbSegmented(
                    options = listOf("周", "月", "年"),
                    selectedIndex = periodType.ordinal,
                    onSelect = { idx ->
                        val t = PeriodType.values()[idx]
                        periodType = t
                        period = ChartRange.of(t, today, monthStartDay)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                NbSegmented(
                    options = listOf("支出", "收入"),
                    selectedIndex = if (isIncome) 1 else 0,
                    onSelect = { isIncome = it == 1 },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // ==================== 当前周期，可左右翻 ====================
        Row(
            Modifier
                .fillMaxWidth()
                .clip(NbShape.button)
                .background(colors.card)
                .border(Nb.BorderWidth, colors.border, NbShape.button)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "◀",
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = colors.text,
                modifier = Modifier
                    .nbClickable {
                        period = ChartRange.previous(period, monthStartDay)
                        tappedIndex = null
                    }
                    .padding(horizontal = 10.dp)
            )
            Text(
                ChartRange.label(period, monthStartDay),
                color = colors.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            val canNext = ChartRange.canGoNext(period, today, monthStartDay)
            Text(
                "▶",
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (canNext) colors.text else colors.subText.copy(alpha = 0.35f),
                modifier = Modifier
                    .nbClickable(enabled = canNext) {
                        period = ChartRange.next(period, today, monthStartDay)
                        tappedIndex = null
                    }
                    .padding(horizontal = 10.dp)
            )
        }

        Spacer(Modifier.height(12.dp))

        val d = data
        if (d == null || !d.hasData) {
            NbCard(Modifier.fillMaxWidth()) {
                NbEmptyState(
                    title = "这个周期还没有数据",
                    subtitle = "换个周期看看，或者先去记一笔"
                )
            }
            return@Column
        }

        // ==================== 总额 + 日均 ====================
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(if (isIncome) "总收入" else "总支出", color = colors.subText, fontSize = 12.sp)
                Text(
                    Money.formatCents(d.totalCents),
                    color = if (isIncome) colors.income else colors.expense,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Column(Modifier.weight(1f)) {
                Text("日均", color = colors.subText, fontSize = 12.sp)
                Text(
                    Money.formatCents(d.dailyAverageCents),
                    color = colors.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // ==================== 折线图 ====================
        NbCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp)
        ) {
            Column {
                Text("趋势", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(6.dp))
                LineChart(
                    points = d.trend,
                    lineColor = if (isIncome) colors.income else colors.primary,
                    axisColor = colors.border,
                    onTapPoint = { index ->
                        tappedIndex = index
                        val day = d.trend[index].date
                        tappedTop = emptyList()
                        // 气泡里的最大 3 笔由外部异步取，这里先用当天总额
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                )
                // 点某天的小气泡
                tappedIndex?.let { idx ->
                    val p = d.trend.getOrNull(idx)
                    if (p != null) {
                        Spacer(Modifier.height(8.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.primary)
                                .padding(8.dp)
                        ) {
                            Text(
                                DateUtils.formatMonthDay(p.date) + "  " +
                                    (if (isIncome) "收入 " else "支出 ") + Money.formatCents(p.cents),
                                color = colors.text,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            if (tappedTop.isNotEmpty()) {
                                tappedTop.forEach { (name, cents) ->
                                    Text(
                                        "$name  ${Money.formatCents(cents)}",
                                        color = colors.text,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // ==================== 环形图 + 图例 ====================
        NbCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp)
        ) {
            Column {
                Text("占比", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DonutChart(
                        shares = d.shares,
                        totalCents = d.totalCents,
                        colors = listOf(colors.primary, colors.income, colors.blue, colors.pink, colors.danger),
                        centerText = Money.formatCents(d.totalCents),
                        centerColor = colors.text,
                        strokeColor = colors.border,
                        modifier = Modifier
                            .size(140.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        d.shares.take(6).forEachIndexed { i, s ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier
                                        .size(12.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(
                                            listOf(colors.primary, colors.income, colors.blue, colors.pink, colors.danger)[i % 5]
                                        )
                                        .border(1.dp, colors.border, RoundedCornerShape(3.dp))
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    s.name,
                                    color = colors.text,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    s.percentText,
                                    color = colors.subText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // ==================== 排行榜 ====================
        NbCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp)
        ) {
            Column {
                Text(
                    if (isIncome) "收入排行" else "支出排行",
                    color = colors.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.height(6.dp))
                d.shares.forEach { s ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.emoji, fontSize = 16.sp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            s.name,
                            color = colors.text,
                            fontSize = 13.sp,
                            modifier = Modifier.width(52.dp)
                        )
                        Text(
                            s.percentText,
                            color = colors.subText,
                            fontSize = 12.sp,
                            modifier = Modifier.width(38.dp)
                        )
                        // 横条
                        Box(
                            Modifier
                                .weight(1f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.card)
                                .border(1.5.dp, colors.border, RoundedCornerShape(4.dp))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(s.fraction.coerceIn(0f, 1f))
                                    .height(16.dp)
                                    .background(if (isIncome) colors.income else colors.primary)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            Money.formatCents(s.cents),
                            color = colors.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }
}

/** 折线图：黑框 + 折线 + 圆点，点某天回调下标 */
@Composable
private fun LineChart(
    points: List<TrendPoint>,
    lineColor: Color,
    axisColor: Color,
    onTapPoint: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (points.isEmpty()) return
    val maxV = points.maxOf { it.cents }.coerceAtLeast(1L)
    val labels = remember(points) { pickLabels(points) }

    Canvas(
        modifier = modifier.pointerInput(points) {
            detectTapGestures { offset ->
                // 找到离点击位置最近的点
                val w = size.width.toFloat()
                val step = if (points.size > 1) w / (points.size - 1) else w
                val idx = ((offset.x / step).toInt()).coerceIn(0, points.size - 1)
                onTapPoint(idx)
            }
        }
    ) {
        val w = size.width
        val h = size.height
        val bottomPad = 26f
        val topPad = 10f
        val chartH = h - bottomPad - topPad

        // 基线
        drawLine(
            color = axisColor.copy(alpha = 0.35f),
            start = Offset(0f, topPad + chartH),
            end = Offset(w, topPad + chartH),
            strokeWidth = 2f
        )

        if (points.size < 2) return@Canvas
        val step = w / (points.size - 1)
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = step * i
            val y = topPad + chartH - (p.cents.toFloat() / maxV.toFloat()) * chartH
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        // 折线（粗一点，符合新粗野风）
        drawPath(path, color = lineColor, style = Stroke(width = 6f, cap = StrokeCap.Round))

        // 数据点
        points.forEachIndexed { i, p ->
            val x = step * i
            val y = topPad + chartH - (p.cents.toFloat() / maxV.toFloat()) * chartH
            if (p.cents > 0L) {
                drawCircle(color = axisColor, radius = 7f, center = Offset(x, y))
                drawCircle(color = lineColor, radius = 4f, center = Offset(x, y))
            }
        }
    }

    // 横轴文字（用 Compose 文本，避免 Canvas 画字的兼容问题）
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
    ) {
        labels.forEach { label ->
            Text(
                label,
                color = NbTheme.colors.subText,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

/** 横轴只标 4~5 个刻度，避免挤成一团 */
internal fun pickLabels(points: List<TrendPoint>): List<String> {
    if (points.isEmpty()) return emptyList()
    if (points.size <= 5) {
        return points.map { DateUtils.formatMonthDay(it.date).replace("月", "/").replace("日", "") }
    }
    val want = 4
    val out = ArrayList<String>()
    val step = (points.size - 1).toFloat() / (want - 1).toFloat()
    for (i in 0 until want) {
        val idx = Math.round(step * i).coerceIn(0, points.size - 1)
        out.add(DateUtils.formatMonthDay(points[idx].date).replace("月", "/").replace("日", ""))
    }
    return out
}

/** 环形图 */
@Composable
private fun DonutChart(
    shares: List<CategoryShare>,
    totalCents: Long,
    colors: List<Color>,
    centerText: String,
    centerColor: Color,
    strokeColor: Color,
    modifier: Modifier = Modifier
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.26f
            val inset = stroke / 2f + 6f
            val arcSize = androidx.compose.ui.geometry.Size(
                size.width - inset * 2,
                size.height - inset * 2
            )
            val topLeft = Offset(inset, inset)
            var startAngle = -90f
            shares.forEachIndexed { i, s ->
                val sweep = s.fraction * 360f
                if (sweep > 0f) {
                    drawArc(
                        color = colors[i % colors.size],
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Butt)
                    )
                    startAngle += sweep
                }
            }
            // 外圈黑描边（新粗野风）
            drawArc(
                color = strokeColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = 2f)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("合计", color = centerColor.copy(alpha = 0.6f), fontSize = 10.sp)
            Text(centerText, color = centerColor, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}
