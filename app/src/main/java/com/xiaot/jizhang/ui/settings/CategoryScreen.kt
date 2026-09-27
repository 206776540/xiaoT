package com.xiaot.jizhang.ui.settings

import com.xiaot.jizhang.ui.components.nbClickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbButton
import com.xiaot.jizhang.ui.components.NbDivider
import com.xiaot.jizhang.ui.components.NbSegmented
import com.xiaot.jizhang.ui.components.NbTopBar
import com.xiaot.jizhang.ui.theme.NbTheme
import kotlinx.coroutines.launch

/** 可选图标（内置图标库，PRD 5.9） */
val EMOJI_LIBRARY = listOf(
    "🍚", "🛒", "🚌", "🏠", "🎮", "💊", "📚", "🧻",
    "👕", "📱", "🎁", "📦", "🍜", "☕", "🍎", "🐶",
    "✈️", "🚗", "💡", "💧", "🏥", "💄", "🎬", "⚽",
    "💰", "🏆", "💼", "🧧", "📈", "🎓", "🛠️", "❤️"
)

/**
 * 分类管理 —— PRD 5.9 / 验收 J1-J6。
 *
 * 【最关键的一条】删除有账目的分类时，**只改归属，绝不删账目**。
 */
@Composable
fun CategoryScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val scope = rememberCoroutineScope()
    val colors = NbTheme.colors

    var type by remember { mutableStateOf(TxType.EXPENSE) }
    var list by remember { mutableStateOf<List<CategoryEntity>>(emptyList()) }
    var editing by remember { mutableStateOf<CategoryEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleteAffected by remember { mutableStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        list = repo.categories(type)
    }

    LaunchedEffect(type) { reload() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        NbTopBar(title = "分类管理", onBack = onBack)

        Box(Modifier.padding(16.dp)) {
            NbSegmented(
                options = listOf("支出", "收入"),
                selectedIndex = if (type == TxType.EXPENSE) 0 else 1,
                onSelect = { type = if (it == 0) TxType.EXPENSE else TxType.INCOME },
                modifier = Modifier.fillMaxWidth()
            )
        }

        toast?.let {
            Text(
                it,
                color = colors.income,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }

        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            itemsIndexed(list, key = { _, c -> c.id }) { index, c ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.bg)
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(c.emoji, fontSize = 22.sp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        c.name,
                        color = colors.text,
                        fontSize = 16.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (c.isBuiltIn) {
                        Text("内置", color = colors.subText, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                    }
                    // 排序：内置分类也允许调顺序
                    Text(
                        "▲",
                        fontSize = 13.sp,
                        color = if (index > 0) colors.text else colors.subText.copy(alpha = 0.3f),
                        modifier = Modifier
                            .nbClickable(enabled = index > 0) {
                                scope.launch { repo.moveCategory(c.id, index - 1); reload() }
                            }
                            .padding(horizontal = 6.dp)
                    )
                    Text(
                        "▼",
                        fontSize = 13.sp,
                        color = if (index < list.size - 1) colors.text else colors.subText.copy(alpha = 0.3f),
                        modifier = Modifier
                            .nbClickable(enabled = index < list.size - 1) {
                                scope.launch { repo.moveCategory(c.id, index + 1); reload() }
                            }
                            .padding(horizontal = 6.dp)
                    )
                    Text(
                        "✏️",
                        fontSize = 15.sp,
                        modifier = Modifier
                            .nbClickable { editing = c }
                            .padding(horizontal = 6.dp)
                    )
                    Text(
                        "🗑",
                        fontSize = 15.sp,
                        color = if (c.isBuiltIn) colors.subText.copy(alpha = 0.35f) else colors.danger,
                        modifier = Modifier
                            .nbClickable(enabled = !c.isBuiltIn) {
                                scope.launch {
                                    deleteAffected = repo.countByCategory(c.id)
                                    pendingDelete = c
                                }
                            }
                            .padding(horizontal = 6.dp)
                    )
                }
                NbDivider()
            }

            item {
                Spacer(Modifier.height(16.dp))
                NbButton(
                    text = "＋ 添加分类",
                    onClick = { adding = true },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // ---- 新增 / 编辑 ----
    if (adding || editing != null) {
        CategoryEditDialog(
            initial = editing,
            onDismiss = { adding = false; editing = null },
            onSave = { name, emoji ->
                scope.launch {
                    val e = editing
                    if (e == null) repo.addCategory(name, emoji, type)
                    else repo.renameCategory(e.id, name, emoji)
                    adding = false
                    editing = null
                    reload()
                }
            }
        )
    }

    // ---- 删除确认 ----
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除「${target.name}」？", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    if (deleteAffected > 0)
                        "这个分类下有 $deleteAffected 笔账。删掉后这些账目会变成「其他」，金额和条数都不会变。"
                    else "这个分类下还没有账目，可以直接删掉。"
                )
            },
            confirmButton = {
                NbTextButton(onClick = {
                    scope.launch {
                        val affected = repo.deleteCategory(target.id)
                        toast = if (affected > 0) "已删除，$affected 笔账目改到了「其他」" else "已删除"
                        pendingDelete = null
                        reload()
                    }
                }) { Text("确定删除", color = colors.danger) }
            },
            dismissButton = {
                NbTextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun CategoryEditDialog(
    initial: CategoryEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    val colors = NbTheme.colors
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var emoji by remember { mutableStateOf(initial?.emoji ?: EMOJI_LIBRARY.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initial == null) "添加分类" else "编辑分类", fontWeight = FontWeight.ExtraBold)
        },
        text = {
            Column {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(2.dp, colors.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (name.isEmpty()) Text("分类名字", color = colors.subText, fontSize = 14.sp)
                    BasicTextField(
                        value = name,
                        onValueChange = { if (it.length <= 6) name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 14.sp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("选个图标", color = colors.subText, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                // 图标网格
                Column {
                    EMOJI_LIBRARY.chunked(8).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            row.forEach { e ->
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .padding(2.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (e == emoji) colors.primary else colors.card)
                                        .border(2.dp, colors.border, RoundedCornerShape(8.dp))
                                        .nbClickable { emoji = e },
                                    contentAlignment = Alignment.Center
                                ) { Text(e, fontSize = 16.sp) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            NbTextButton(
                onClick = { if (name.isNotBlank()) onSave(name.trim(), emoji) },
                enabled = name.isNotBlank()
            ) { Text("保存") }
        },
        dismissButton = { NbTextButton(onClick = onDismiss) { Text("取消") } }
    )
}
