package com.xiaot.jizhang.ui.mine

import androidx.compose.foundation.background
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
import kotlinx.coroutines.flow.first

/**
 * ⑤ 我的页 —— PRD 页面 D / 5.7。
 *
 * 只有两个入口：记录（相册）和设置。**这一页不显示任何账目数字。**
 */
@Composable
fun MineScreen(
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val colors = NbTheme.colors

    var photoCount by remember { mutableStateOf(0) }
    var txCount by remember { mutableStateOf(0) }
    var usedDays by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) {
        photoCount = repo.observePhotoCount().first()
        txCount = repo.observeTxCount().first()
        usedDays = repo.usedDays()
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

        Spacer(Modifier.height(24.dp))

        // ---- 底部小字：给你一点成就感 ----
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                "记账 $txCount 笔 · 已用 $usedDays 天",
                color = colors.subText,
                fontSize = 13.sp
            )
        }
    }
}
