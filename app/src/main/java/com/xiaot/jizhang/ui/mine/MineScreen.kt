package com.xiaot.jizhang.ui.mine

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbCard
import com.xiaot.jizhang.ui.components.NbDivider
import com.xiaot.jizhang.ui.components.NbHeroCard
import com.xiaot.jizhang.ui.components.nbClickable
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * ⑤ 我的页 —— 「晨雾青 · 柔光账本」风格。
 * 保留原有本地身份、账本、记录、设置入口与统计逻辑，只调整视觉与排版。
 */
@Composable
fun MineScreen(
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLedger: () -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val colors = NbTheme.colors

    var photoCount by remember { mutableStateOf(0) }
    var totalCount by remember { mutableStateOf(0) }
    var totalDays by remember { mutableStateOf(0) }
    var currentStreak by remember { mutableStateOf(0) }
    var longestStreak by remember { mutableStateOf(0) }
    var usedDays by remember { mutableStateOf(0) }
    var ledgerId by remember { mutableStateOf(1L) }
    var ledgerName by remember { mutableStateOf("日常") }
    var ledgerEmoji by remember { mutableStateOf("📒") }

    LaunchedEffect(Unit) {
        ledgerId = repo.currentLedgerId()
        repo.currentLedger()?.let { ledgerName = it.name; ledgerEmoji = it.emoji }

        // bug 17 修复：持续 collect，记账 / 加照片后这里自动刷新
        launch { repo.observePhotoCount(ledgerId).collect { photoCount = it } }
        // v1.5.2：总笔数直接订阅数据库 COUNT(*)（和上面照片数同一套响应式做法）。
        // 撤销 / 删除 / 清空后由 Room 主动推新值，不再顺带等其他统计把整张日期表读回来再算。
        launch { repo.observeTxCount(ledgerId).collect { totalCount = it } }
        launch {
            repo.observeStats(ledgerId = ledgerId).collect { s ->
                totalDays = s.totalDays
                currentStreak = s.currentStreak
                longestStreak = s.longestStreak
            }
        }
        launch { repo.observeUsedDays(ledgerId = ledgerId).collect { usedDays = it } }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Text("我的", color = colors.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
        Spacer(Modifier.height(14.dp))

        // ---- 顶部身份区（不登录：本地账本）----
        NbHeroCard(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(NbShape.pill)
                        .background(Color.White.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) { Text("T", color = colors.onHero, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("本地账本", color = colors.onHero, fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(3.dp))
                    Text("数据只保存在这台手机里", color = colors.onHeroMuted, fontSize = 12.sp, lineHeight = 18.sp)
                    Spacer(Modifier.height(2.dp))
                    Text("当前账本 · $ledgerName $ledgerEmoji", color = colors.onHero, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // ---- 记录沉淀（需求 16）----
        NbCard(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 18.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StatCell("连续打卡", "$currentStreak", "天", colors.primary)
                StatCell("记账总天数", "$totalDays", "天", colors.income)
                StatCell("记账总笔数", "$totalCount", "笔", colors.blue)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "最长连续 $longestStreak 天  ·  已坚持记录 $usedDays 天",
            color = colors.subText,
            fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )

        Spacer(Modifier.height(18.dp))
        Text("账本与设置", color = colors.subText, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        NbCard(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Column {
                MineRow(glyph = "账", title = "账本", subtitle = "当前：$ledgerName", onClick = onOpenLedger)
                NbDivider(Modifier.padding(horizontal = 16.dp))
                MineRow(glyph = "照", title = "记录", subtitle = "带照片的账目都在这里", trailing = "$photoCount 张", onClick = onOpenGallery)
                NbDivider(Modifier.padding(horizontal = 16.dp))
                MineRow(glyph = "设", title = "设置", subtitle = "主题、音效、导出与安全", onClick = onOpenSettings)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("小T记账  ·  轻一点，记清楚", color = colors.hint, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(16.dp))
    }
}

/** 列表菜单行：左侧柔色小图标 + 标题说明 + 右侧数值与箭头。 */
@Composable
private fun MineRow(glyph: String, title: String, subtitle: String, trailing: String? = null, onClick: () -> Unit) {
    val colors = NbTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .nbClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).clip(NbShape.button).background(colors.primaryContainer),
            contentAlignment = Alignment.Center
        ) { Text(glyph, color = colors.primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.text, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = colors.subText, fontSize = 12.sp, lineHeight = 18.sp)
        }
        if (trailing != null) {
            Text(trailing, color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),)
            Spacer(Modifier.width(4.dp))
        }
        Text("›", color = colors.hint, fontSize = 22.sp, fontWeight = FontWeight.Medium)
    }
}

/** 统计格子：上面数字、下面说明 */
@Composable
private fun StatCell(label: String, value: String, unit: String, accent: Color) {
    val colors = NbTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = accent, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),)
            Text(unit, color = colors.subText, fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp, bottom = 5.dp))
        }
        Text(label, color = colors.subText, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 3.dp))
    }
}
