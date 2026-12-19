package com.xiaot.jizhang.ui.nav

import com.xiaot.jizhang.ui.components.nbClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.xiaot.jizhang.ui.ai.AiSettingsScreen
import com.xiaot.jizhang.ui.budget.BudgetScreen
import com.xiaot.jizhang.ui.calendar.CalendarScreen
import com.xiaot.jizhang.ui.chart.ChartScreen
import com.xiaot.jizhang.ui.detail.DetailScreen
import com.xiaot.jizhang.ui.gallery.GalleryScreen
import com.xiaot.jizhang.ui.gallery.PhotoViewScreen
import com.xiaot.jizhang.ui.mine.MineScreen
import com.xiaot.jizhang.ui.record.RecordScreen
import com.xiaot.jizhang.ui.search.SearchScreen
import com.xiaot.jizhang.ui.settings.CategoryScreen
import com.xiaot.jizhang.ui.settings.LedgerScreen
import com.xiaot.jizhang.ui.settings.SettingsScreen
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme

/** 路由名 */
object Routes {
    const val DETAIL = "detail"
    const val CHART = "chart"
    const val BUDGET = "budget"
    const val MINE = "mine"
    const val RECORD = "record"
    const val RECORD_EDIT = "record_edit/{id}"
    const val RECORD_DATE = "record_date/{day}"
    const val GALLERY = "gallery"
    const val PHOTO = "photo/{id}"
    const val SETTINGS = "settings"
    const val CATEGORY = "category"
    const val LEDGER = "ledger"
    const val CALENDAR = "calendar"
    const val SEARCH = "search"

    /** 需求 19：AI 记账设置（服务商 / 接口地址 / 模型名 / API Key） */
    const val AI_SETTINGS = "ai_settings"

    fun recordEdit(id: Long) = "record_edit/$id"

    /** 日历页「补记」用：带着日期打开记账页（需求 7） */
    fun recordForDate(epochDay: Long) = "record_date/$epochDay"

    fun photo(id: Long) = "photo/$id"

    /** 4 个主干页（会显示底部导航） */
    val mainRoutes = setOf(DETAIL, CHART, BUDGET, MINE)
}

/**
 * 底部 5 格导航（PRD 2.4）：
 *   明细 ｜ 图表 ｜ ＋ ｜ 预算 ｜ 我的
 *
 * ＋ 不是页面，是打开记账页的按钮；记账页也不在导航里。
 */
@Composable
fun AppNav(navController: NavHostController = rememberNavController()) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in Routes.mainRoutes

    Scaffold(
        containerColor = NbTheme.colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (showBottomBar) {
                NbBottomBar(
                    currentRoute = currentRoute,
                    onSelect = { route -> navController.switchTab(route) },
                    onAdd = { navController.navigate(Routes.RECORD) }
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.DETAIL,   // 默认落在明细页（PRD A5）
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable(Routes.DETAIL) {
                DetailScreen(
                    onEdit = { id -> navController.navigate(Routes.recordEdit(id)) },
                    onOpenLedger = { navController.navigate(Routes.LEDGER) },
                    onOpenCalendar = { navController.navigate(Routes.CALENDAR) },
                    onOpenSearch = { navController.navigate(Routes.SEARCH) },
                    onOpenAiSettings = { navController.navigate(Routes.AI_SETTINGS) }
                )
            }
            composable(Routes.CHART) { ChartScreen() }
            composable(Routes.BUDGET) { BudgetScreen() }
            composable(Routes.MINE) {
                MineScreen(
                    onOpenGallery = { navController.navigate(Routes.GALLERY) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenLedger = { navController.navigate(Routes.LEDGER) }
                )
            }
            composable(Routes.RECORD) {
                RecordScreen(onClose = { navController.popBackStack() })
            }
            composable(
                route = Routes.RECORD_EDIT,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) { entry ->
                val id = entry.arguments?.getLong("id") ?: 0L
                RecordScreen(onClose = { navController.popBackStack() }, editId = id)
            }
            composable(Routes.GALLERY) {
                GalleryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenPhoto = { id -> navController.navigate(Routes.photo(id)) }
                )
            }
            composable(
                route = Routes.PHOTO,
                arguments = listOf(navArgument("id") { type = NavType.LongType })
            ) { entry ->
                val id = entry.arguments?.getLong("id") ?: 0L
                PhotoViewScreen(
                    txId = id,
                    onBack = { navController.popBackStack() },
                    onEdit = { txId -> navController.navigate(Routes.recordEdit(txId)) }
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenCategories = { navController.navigate(Routes.CATEGORY) },
                    onOpenAiSettings = { navController.navigate(Routes.AI_SETTINGS) }
                )
            }
            composable(Routes.AI_SETTINGS) {
                AiSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.CATEGORY) {
                CategoryScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.LEDGER) {
                LedgerScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.CALENDAR) {
                CalendarScreen(
                    onBack = { navController.popBackStack() },
                    onEditTransaction = { id -> navController.navigate(Routes.recordEdit(id)) },
                    onAddForDate = { day -> navController.navigate(Routes.recordForDate(day)) }
                )
            }
            composable(
                route = Routes.RECORD_DATE,
                arguments = listOf(navArgument("day") { type = NavType.LongType })
            ) { entry ->
                val day = entry.arguments?.getLong("day") ?: 0L
                RecordScreen(
                    onClose = { navController.popBackStack() },
                    initialDateEpochDay = day
                )
            }
            composable(Routes.SEARCH) {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onEditTransaction = { id -> navController.navigate(Routes.recordEdit(id)) }
                )
            }
        }
    }
}

/**
 * 切 Tab：保存当前 Tab 状态、恢复目标 Tab 状态。
 * 这样明细页滚到一半切走再切回来，位置还在（PRD 2.4 切换原则 / 验收 A7）。
 */
private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun NbBottomBar(
    currentRoute: String?,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit
) {
    val colors = NbTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.card)
    ) {
        // 顶上一条 3 粗黑线，把导航和内容分开
        Box(
            Modifier
                .fillMaxWidth()
                .height(Nb.BorderWidth)
                .background(colors.border)
        )
        Row(
            Modifier
                .fillMaxWidth()
                .height(66.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            BarItem("明细", "📋", currentRoute == Routes.DETAIL, { onSelect(Routes.DETAIL) }, Modifier.weight(1f))
            BarItem("图表", "📊", currentRoute == Routes.CHART, { onSelect(Routes.CHART) }, Modifier.weight(1f))
            PlusButton(onAdd, Modifier.weight(1f))
            BarItem("预算", "🎯", currentRoute == Routes.BUDGET, { onSelect(Routes.BUDGET) }, Modifier.weight(1f))
            BarItem("我的", "👤", currentRoute == Routes.MINE, { onSelect(Routes.MINE) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun BarItem(
    label: String,
    emoji: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = NbTheme.colors
    Column(
        modifier = modifier
            .nbClickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) colors.primary else Color.Transparent)
                .then(
                    if (selected) {
                        Modifier.border(2.dp, colors.border, RoundedCornerShape(8.dp))
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(emoji, fontSize = 16.sp)
        }
        Text(
            label,
            color = colors.text,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Normal
        )
    }
}

/** 正中间的亮黄圆形大按钮（唯一的记账入口） */
@Composable
private fun PlusButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = NbTheme.colors
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(60.dp)
                .clip(RoundedCornerShape(50))
                .background(colors.primary)
                .border(Nb.BorderWidth, colors.border, RoundedCornerShape(50))
                .nbClickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "＋",
                color = colors.text,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

/** 给还没做完的页面用的占位内容 */
@Composable
fun PlaceholderScreen(title: String, hint: String, modifier: Modifier = Modifier) {
    val colors = NbTheme.colors
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = colors.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                hint,
                color = colors.subText,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 10.dp)
            )
        }
    }
}
