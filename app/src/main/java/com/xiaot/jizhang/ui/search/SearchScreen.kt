package com.xiaot.jizhang.ui.search

import com.xiaot.jizhang.ui.components.nbClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.data.TransactionEntity
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbEmptyState
import com.xiaot.jizhang.ui.components.NbSegmented
import com.xiaot.jizhang.ui.components.NbTopBar
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.Money
import com.xiaot.jizhang.util.SearchQueryParser
import java.time.LocalDate
import kotlinx.coroutines.delay

/**
 * 搜索页（需求 9）。
 *
 * 能搜：备注、分类名、金额。
 * 搜的是**整个账本的历史**，不只是当前账期 —— 找一笔几个月前的账很正常。
 * 纯数字的输入会同时当金额处理：搜 "28" 既找 28.00 元的账，也找备注里写了 28 的账。
 */
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onEditTransaction: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val colors = NbTheme.colors

    var input by remember { mutableStateOf("") }
    var filterIndex by remember { mutableStateOf(0) }
    var results by remember { mutableStateOf<List<TransactionEntity>>(emptyList()) }
    var totalHits by remember { mutableStateOf(0) }
    var categories by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var ledgerId by remember { mutableStateOf(1L) }
    var searched by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        ledgerId = repo.currentLedgerId()
        val all = repo.categories(TxType.EXPENSE) + repo.categories(TxType.INCOME)
        categories = all.associate { it.id to it.name }
    }

    // 边打边搜。加一点点延迟，避免每按一个字母就查一次库
    LaunchedEffect(input, filterIndex, ledgerId) {
        val q = SearchQueryParser.parse(input)
        if (q.isEmpty) {
            results = emptyList()
            totalHits = 0
            searched = false
            return@LaunchedEffect
        }
        delay(180)
        val type = when (filterIndex) {
            1 -> TxType.EXPENSE
            2 -> TxType.INCOME
            else -> null
        }
        results = repo.search(q, type, ledgerId)
        totalHits = repo.searchCount(q, type, ledgerId)
        searched = true
    }

    val income = remember(results) {
        results.filter { it.type == TxType.INCOME.name }.sumOf { it.amountCents }
    }
    val expense = remember(results) {
        results.filter { it.type == TxType.EXPENSE.name }.sumOf { it.amountCents }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        NbTopBar(title = "搜索", onBack = onBack)

        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            // ==================== 输入框（粗野风：黑框 + 硬阴影）====================
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(NbShape.button)
                    .background(colors.card)
                    .border(Nb.BorderWidth, colors.border, NbShape.button)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🔍", fontSize = 15.sp)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (input.isEmpty()) {
                        Text(
                            "搜备注、分类名或金额",
                            color = colors.subText,
                            fontSize = 15.sp
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = colors.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (input.isNotEmpty()) {
                    Text(
                        "✕",
                        color = colors.subText,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .nbClickable { input = "" }
                            .padding(horizontal = 6.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            NbSegmented(
                options = listOf("全部", "支出", "收入"),
                selectedIndex = filterIndex,
                onSelect = { filterIndex = it },
                modifier = Modifier.fillMaxWidth()
            )

            // ==================== 命中统计 ====================
            if (searched) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "找到 $totalHits 笔",
                        color = colors.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "支出 " + Money.formatCents(expense) + "  收入 " + Money.formatCents(income),
                        color = colors.subText,
                        fontSize = 12.sp
                    )
                }
                if (totalHits > results.size) {
                    Text(
                        "结果太多，只列出最近的 ${results.size} 笔",
                        color = colors.subText,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // ==================== 结果 ====================
        when {
            input.isBlank() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                NbEmptyState(
                    title = "输入点什么开始找",
                    subtitle = "备注、分类名、金额都能搜。比如「午饭」「餐饮」「28」"
                )
            }

            results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                NbEmptyState(
                    title = "没找到相关的账",
                    subtitle = "换个词试试，或者去掉金额里的小数点"
                )
            }

            else -> LazyColumn(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
            ) {
                items(results, key = { it.id }) { tx ->
                    ResultRow(
                        tx = tx,
                        categoryName = categories[tx.categoryId] ?: "未知分类",
                        onClick = { onEditTransaction(tx.id) }
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(colors.border.copy(alpha = 0.15f))
                    )
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
private fun ResultRow(
    tx: TransactionEntity,
    categoryName: String,
    onClick: () -> Unit
) {
    val colors = NbTheme.colors
    val isIncome = tx.type == TxType.INCOME.name
    val date = LocalDate.ofEpochDay(tx.dateEpochDay)
    Row(
        Modifier
            .fillMaxWidth()
            .nbClickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    categoryName,
                    color = colors.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    DateUtils.formatMonthDay(date),
                    color = colors.subText,
                    fontSize = 11.sp
                )
                if (tx.photoName != null) {
                    Spacer(Modifier.width(6.dp))
                    Text("📷", fontSize = 11.sp)
                }
            }
            if (tx.note.isNotBlank()) {
                Text(
                    tx.note,
                    color = colors.subText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        Text(
            Money.formatSigned(tx.amountCents, isIncome),
            color = if (isIncome) colors.income else colors.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}
