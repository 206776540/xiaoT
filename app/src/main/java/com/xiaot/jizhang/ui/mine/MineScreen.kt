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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbCard
import com.xiaot.jizhang.ui.theme.NbTheme
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * ⑤ 我的页 —— PRD 页面 D / 5.7。
 *
 * 只有两个入口：记录（相册）和设置。**这一页不显示任何账目数字。**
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

        // ==================== bug 17 修复 ====================
        // 老代码这里全是 `.first()`，也就是**只取一次快照**：
        // 进过一次「我的」页之后，再怎么记账、加照片，这一页的数字都不会动，
        // 必须杀进程重开才对。改成 collect 之后数据库一变就自动刷新。
        launch {
            repo.observePhotoCount(ledgerId).collect { photoCount = it }
        }
        launch {
            repo.observeStats(ledgerId = ledgerId).collect { s ->
                totalCount = s.totalCount
                totalDays = s.totalDays
                currentStreak = s.currentStreak
                longestStreak = s.longestStreak
            }
        }
        launch {
            repo.observeUsedDays(ledgerId = ledgerId).collect { usedDays = it }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        // ---- 顶部身份区（不登录，就写"本地账本"）----
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("👤", fontSize = 42.sp)
            Spacer(Modifier.height(8.dp))
            Text("本地账本", color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "数据都存在这台手机上",
                color = colors.subText,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        Spacer(Modifier.height(8.dp))

        // ---- 账本（需求 5）----
        NbCard(
            modifier = Modifier.fillMaxWidth(),
            onClick = onOpenLedger
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(ledgerEmoji, fontSize = 22.sp)
                Spacer(Modifier.padding(horizontal = 6.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "账本",
                        color = colors.text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        "当前：$ledgerName",
                        color = colors.subText,
                        fontSize = 12.sp
                    )
                }
                Text("›", color = colors.subText, fontSize = 20.sp)
            }
        }

        Spacer(Modifier.height(12.dp))

        // ---- 记录 ----
        NbCard(
            modifier = Modifier.fillMaxWidth(),
            onClick = onOpenGallery
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📷", fontSize = 22.sp)
                Spacer(Modifier.padding(horizontal = 6.dp))
                Text(
                    "记录",
                    color = colors.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "$photoCount 张",
                    color = colors.subText,
                    fontSize = 14.sp
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // ---- 设置 ----
        NbCard(
            modifier = Modifier.fillMaxWidth(),
            onClick = onOpenSettings
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⚙️", fontSize = 22.sp)
                Spacer(Modifier.padding(horizontal = 6.dp))
                Text(
                    "设置",
                    color = colors.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f)
                )
                Text("›", color = colors.subText, fontSize = 20.sp)
            }
        }

        Spacer(Modifier.height(20.dp))

        // ---- 需求 16：连续打卡 / 记账总天数 / 记账总笔数 ----
        NbCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StatCell("连续打卡", "$currentStreak", "天", colors.primary)
                StatCell("记账总天数", "$totalDays", "天", colors.income)
                StatCell("记账总笔数", "$totalCount", "笔", colors.blue)
            }
        }

        Spacer(Modifier.height(12.dp))

        // ---- 底部小字：最长连续 + 已用天数 ----
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                "最长连续 $longestStreak 天 · 已用 $usedDays 天",
                color = colors.subText,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(20.dp))
    }
}

/** 统计格子：上面数字、下面说明 */
@Composable
private fun StatCell(
    label: String,
    value: String,
    unit: String,
    accent: androidx.compose.ui.graphics.Color
) {
    val colors = NbTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                color = accent,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                unit,
                color = colors.subText,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 2.dp, bottom = 4.dp)
            )
        }
        Text(
            label,
            color = colors.subText,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}
