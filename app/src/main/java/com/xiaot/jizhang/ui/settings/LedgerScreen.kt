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
import androidx.compose.foundation.lazy.items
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
import com.xiaot.jizhang.data.LedgerEntity
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbButton
import com.xiaot.jizhang.ui.components.NbCard
import com.xiaot.jizhang.ui.components.NbDivider
import com.xiaot.jizhang.ui.components.NbTopBar
import com.xiaot.jizhang.ui.theme.NbTheme
import kotlinx.coroutines.launch

/** 账本可选图标 */
val LEDGER_EMOJI = listOf(
    "📒", "🏠", "✈️", "🔨", "🎓", "💼", "🎁", "🚗",
    "🍜", "👶", "🐶", "💍", "🏥", "🎮", "📚", "🛠️"
)

/**
 * 账本管理（需求 5：分账本，独立场景）。
 *
 * 每个账本的账目、预算、统计都是隔离的，比如「日常」和「装修」各记各的。
 */
@Composable
fun LedgerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val scope = rememberCoroutineScope()
    val colors = NbTheme.colors

    var ledgers by remember { mutableStateOf<List<LedgerEntity>>(emptyList()) }
    var counts by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
    var currentId by remember { mutableStateOf(1L) }
    var editing by remember { mutableStateOf<LedgerEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<LedgerEntity?>(null) }
    var deleteCount by remember { mutableStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        ledgers = repo.ledgers()
        currentId = repo.currentLedgerId()
        counts = ledgers.associate { it.id to repo.countInLedger(it.id) }
    }

    LaunchedEffect(Unit) { reload() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        NbTopBar(title = "账本", onBack = onBack)

        toast?.let {
            Text(
                it,
                color = colors.income,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
        }

        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            item {
                Text(
                    "点一下即可切换。每个账本的账目、预算和统计互不干扰。",
                    color = colors.subText,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 10.dp)
                )
            }
            items(ledgers, key = { it.id }) { l ->
                val isCurrent = l.id == currentId
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isCurrent) colors.primary else colors.card)
                        .border(
                            if (isCurrent) 3.dp else 1.5.dp,
                            colors.border,
                            RoundedCornerShape(12.dp)
                        )
                        .nbClickable {
                            scope.launch {
                                repo.setCurrentLedger(l.id)
                                reload()
                                toast = "已切换到「${l.name}」"
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(l.emoji, fontSize = 22.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                l.name,
                                color = colors.text,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            if (l.isDefault) {
                                Spacer(Modifier.width(8.dp))
                                Text("默认", color = colors.subText, fontSize = 11.sp)
                            }
                            if (isCurrent) {
                                Spacer(Modifier.width(8.dp))
                                Text("✓ 当前", color = colors.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            "${counts[l.id] ?: 0} 笔账",
                            color = colors.subText,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        "✏️",
                        fontSize = 15.sp,
                        modifier = Modifier
                            .nbClickable { editing = l }
                            .padding(horizontal = 6.dp)
                    )
                    if (!l.isDefault) {
                        Text(
                            "🗑",
                            fontSize = 15.sp,
                            color = colors.danger,
                            modifier = Modifier
                                .nbClickable {
                                    scope.launch {
                                        deleteCount = repo.countInLedger(l.id)
                                        pendingDelete = l
                                    }
                                }
                                .padding(horizontal = 6.dp)
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(16.dp))
                NbButton(
                    text = "＋ 新建账本",
                    onClick = { adding = true },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // ---- 新建 / 改名 ----
    if (adding || editing != null) {
        LedgerEditDialog(
            initial = editing,
            onDismiss = { adding = false; editing = null },
            onSave = { name, emoji ->
                scope.launch {
                    val e = editing
                    if (e == null) {
                        val id = repo.addLedger(name, emoji)
                        repo.setCurrentLedger(id)
                        toast = "已新建并切换到「$name」"
                    } else {
                        repo.renameLedger(e.id, name, emoji)
                    }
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
                    if (deleteCount > 0)
                        "这个账本下有 $deleteCount 笔账。删掉后它们会搬到默认账本「日常」，金额和条数都不会变。"
                    else "这个账本还没有账目，可以直接删掉。"
                )
            },
            confirmButton = {
                NbTextButton(onClick = {
                    scope.launch {
                        val moved = repo.deleteLedger(target.id)
                        toast = if (moved > 0) "已删除，$moved 笔账目搬到了「日常」" else "已删除"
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
private fun LedgerEditDialog(
    initial: LedgerEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    val colors = NbTheme.colors
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var emoji by remember { mutableStateOf(initial?.emoji ?: LEDGER_EMOJI.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建账本" else "编辑账本", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column {
                Text("账本名字", color = colors.subText, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(2.dp, colors.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (name.isEmpty()) Text("比如：装修、旅行、宝宝", color = colors.subText, fontSize = 14.sp)
                    BasicTextField(
                        value = name,
                        onValueChange = { if (it.length <= 8) name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 14.sp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text("选个图标", color = colors.subText, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                LEDGER_EMOJI.chunked(8).forEach { row ->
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
