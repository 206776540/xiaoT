package com.xiaot.jizhang.ui.gallery

import com.xiaot.jizhang.ui.components.nbClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TransactionEntity
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbEmptyState
import com.xiaot.jizhang.ui.components.NbTopBar
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.Money
import com.xiaot.jizhang.util.PhotoStore
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.collect

/**
 * 记录（相册）页 —— PRD 页面 F / 验收 G1-G5。
 *
 * 形态是**照片墙**：每张照片下面带日期和金额，按日期倒序。
 */
@Composable
fun GalleryScreen(
    onBack: () -> Unit,
    onOpenPhoto: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val context = LocalContext.current
    val photoStore = remember { PhotoStore(context) }
    val colors = NbTheme.colors

    var items by remember { mutableStateOf<List<TransactionEntity>>(emptyList()) }
    var categories by remember { mutableStateOf<Map<Long, CategoryEntity>>(emptyMap()) }

    LaunchedEffect(Unit) {
        val lid = repo.currentLedgerId()
        val all = repo.categories(TxType.EXPENSE) + repo.categories(TxType.INCOME)
        categories = all.associateBy { it.id }

        // ==================== bug 17 修复 ====================
        // 老代码是 `.first()`，只取一次快照。
        // 结果就是：在这一页待着的时候，别处新增/删除了带照片的账目，照片墙一动不动。
        // 换成 collect，Room 一有变化就重新推一次。
        repo.observeWithPhoto(lid).collect { items = it }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        NbTopBar(title = "记录", onBack = onBack)

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                NbEmptyState(
                    title = "还没有带照片的账目",
                    subtitle = "记账时点 📷 就能拍照"
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items, key = { it.id }) { tx ->
                    PhotoCell(
                        tx = tx,
                        file = photoStore.fileOf(tx.photoName),
                        categoryName = categories[tx.categoryId]?.name ?: "未知",
                        onClick = { onOpenPhoto(tx.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoCell(
    tx: TransactionEntity,
    file: File?,
    categoryName: String,
    onClick: () -> Unit
) {
    val colors = NbTheme.colors
    val date = LocalDate.ofEpochDay(tx.dateEpochDay)
    Column(
        Modifier
            .fillMaxWidth()
            .nbClickable(onClick = onClick)
    ) {
        // 照片套黑框 + 硬阴影（新粗野风「中等粗野」）
        Box(
            Modifier
                .fillMaxWidth()
                .padding(end = Nb.ShadowOffsetLight, bottom = Nb.ShadowOffsetLight)
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .padding(start = Nb.ShadowOffsetLight, top = Nb.ShadowOffsetLight)
                    .clip(NbShape.cell)
                    .background(colors.shadow)
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(NbShape.cell)
                    .background(colors.card)
                    .border(Nb.BorderWidth, colors.border, NbShape.cell)
            ) {
                if (file != null && file.exists()) {
                    AsyncImage(
                        model = file,
                        contentDescription = categoryName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("照片不见了", color = colors.subText, fontSize = 12.sp)
                    }
                }
            }
        }
        // 日期 + 金额
        Text(
            DateUtils.formatMonthDay(date),
            color = colors.subText,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 6.dp)
        )
        Text(
            Money.formatWithSymbol(tx.amountCents),
            color = if (tx.type == TxType.INCOME.name) colors.income else colors.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            categoryName,
            color = colors.subText,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}
