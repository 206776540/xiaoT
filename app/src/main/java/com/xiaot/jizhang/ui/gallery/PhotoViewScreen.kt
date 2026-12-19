package com.xiaot.jizhang.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TransactionEntity
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbButton
import com.xiaot.jizhang.ui.components.NbTopBar
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.Money
import com.xiaot.jizhang.util.PhotoStore
import java.time.LocalDate
import kotlinx.coroutines.flow.collect

/**
 * 照片大图页 —— PRD 页面 G / 验收 H1-H4。
 *
 * H4 要求「左右滑动切换上一张 / 下一张」，所以这里用 HorizontalPager，
 * 整个相册做成可滑动的页，进入时定位到点进来的那一张。
 */
@Composable
fun PhotoViewScreen(
    txId: Long,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val context = LocalContext.current
    val photoStore = remember { PhotoStore(context) }
    val colors = NbTheme.colors

    var pages by remember { mutableStateOf<List<TransactionEntity>>(emptyList()) }
    var categories by remember { mutableStateOf<Map<Long, CategoryEntity>>(emptyMap()) }
    var ready by remember { mutableStateOf(false) }

    LaunchedEffect(txId) {
        val lid = repo.currentLedgerId()
        val exp = repo.categories(TxType.EXPENSE)
        val inc = repo.categories(TxType.INCOME)
        categories = (exp + inc).associateBy { it.id }

        // ==================== bug 17 修复 ====================
        // 老代码 `.first()` 只取一次快照，左右滑动时如果照片列表在别处变了，
        // 这里还停留在旧列表上（可能翻到一张已经被删掉的照片）。
        // 换成 collect，列表跟着数据库走。
        repo.observeWithPhoto(lid).collect { list ->
            pages = list
            ready = true
        }
    }

    val startIndex = remember(pages, txId) {
        pages.indexOfFirst { it.id == txId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(
        initialPage = startIndex,
        pageCount = { pages.size }
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        NbTopBar(title = "照片", onBack = onBack)

        if (!ready) return@Column

        if (pages.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("这笔账已经不在啦", color = colors.subText)
            }
            return@Column
        }

        // ==================== 大图区（可左右滑）====================
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            pageSpacing = 8.dp
        ) { page ->
            val tx = pages[page]
            val file = photoStore.fileOf(tx.photoName)
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                if (file != null && file.exists()) {
                    AsyncImage(
                        model = file,
                        contentDescription = "账目照片",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("照片文件找不到了", color = colors.danger)
                }
            }
        }

        // ==================== 当前这一张的账目信息 ====================
        val current = pages.getOrNull(pagerState.currentPage)
        if (current != null) {
            val category = categories[current.categoryId]
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(colors.card)
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(category?.emoji ?: "📦", fontSize = 22.sp)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text(
                        (category?.name ?: "未知") +
                            if (current.note.isNotBlank()) " · ${current.note}" else "",
                        color = colors.text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        DateUtils.formatMonthDayWeek(LocalDate.ofEpochDay(current.dateEpochDay)),
                        color = colors.subText,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        Money.formatCents(current.amountCents),
                        color = if (current.type == TxType.INCOME.name) colors.income else colors.expense,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                Spacer(Modifier.height(12.dp))
                NbButton(
                    text = "编辑这笔账",
                    onClick = { onEdit(current.id) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (pages.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "第 ${pagerState.currentPage + 1} / ${pages.size} 张 · 左右滑动看更多",
                        color = colors.subText,
                        fontSize = 12.sp,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
