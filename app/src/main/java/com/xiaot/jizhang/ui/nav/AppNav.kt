package com.xiaot.jizhang.ui.nav

import com.xiaot.jizhang.ui.components.nbClickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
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
import kotlin.math.roundToInt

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
    // v1.5.1 胶囊式底部导航：悬浮的白色胶囊底，外框宽高固定。
    // 选中项在同一组里用动画权重「展宽」，同组相邻项同步让位；中间加号不参与分配，始终居中。
    Box(
        Modifier
            .fillMaxWidth()
            .padding(
                start = PillNavSpec.EDGE_PADDING_DP.dp,
                end = PillNavSpec.EDGE_PADDING_DP.dp,
                top = 6.dp,
                bottom = 8.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier
                .widthIn(max = PillNavSpec.MAX_BAR_WIDTH_DP.dp)
                .fillMaxWidth()
                .height(PillNavSpec.BAR_HEIGHT_DP.dp)
                .shadow(
                    elevation = 12.dp,
                    shape = NbShape.pill,
                    clip = false,
                    ambientColor = colors.primary.copy(alpha = if (colors.isDark) 0.10f else 0.16f),
                    spotColor = colors.primary.copy(alpha = if (colors.isDark) 0.08f else 0.12f)
                )
                .clip(NbShape.pill)
                .background(colors.card)
                .border(1.dp, colors.border, NbShape.pill)
                .padding(
                    horizontal = PillNavSpec.INNER_HORIZONTAL_PADDING_DP.dp,
                    vertical = PillNavSpec.INNER_VERTICAL_PADDING_DP.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左右各占一半宽度，各自内部再做权重动画：两半始终一样宽，中间加号的圆心不会移动。
            Row(
                Modifier.weight(1f).fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PillTabItem("明细", NbNavIcon.LIST, currentRoute == Routes.DETAIL) { onSelect(Routes.DETAIL) }
                PillTabItem("图表", NbNavIcon.CHART, currentRoute == Routes.CHART) { onSelect(Routes.CHART) }
            }
            PlusButton(onAdd, Modifier.width(PillNavSpec.PLUS_SLOT_WIDTH_DP.dp).fillMaxHeight())
            Row(
                Modifier.weight(1f).fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PillTabItem("预算", NbNavIcon.WALLET, currentRoute == Routes.BUDGET) { onSelect(Routes.BUDGET) }
                PillTabItem("我的", NbNavIcon.USER, currentRoute == Routes.MINE) { onSelect(Routes.MINE) }
            }
        }
    }
}

private enum class NbNavIcon { LIST, CHART, WALLET, USER, PLUS }

/** 用 Canvas 画一套统一的圆端线性图标，不再用 emoji 充当底部主导航图标。 */
@Composable
private fun NbNavGlyph(kind: NbNavIcon, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            NbNavIcon.LIST -> {
                for (i in 0..2) {
                    val y = w * (0.26f + i * 0.24f)
                    drawLine(tint, Offset(w * 0.17f, y), Offset(w * 0.23f, y), strokeWidth = stroke.width, cap = StrokeCap.Round)
                    drawLine(tint, Offset(w * 0.38f, y), Offset(w * 0.84f, y), strokeWidth = stroke.width, cap = StrokeCap.Round)
                }
            }
            NbNavIcon.CHART -> {
                drawLine(tint, Offset(w * 0.24f, w * 0.78f), Offset(w * 0.24f, w * 0.52f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.5f, w * 0.78f), Offset(w * 0.5f, w * 0.22f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.76f, w * 0.78f), Offset(w * 0.76f, w * 0.4f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            NbNavIcon.WALLET -> {
                drawRoundRect(tint, Offset(w * 0.1f, w * 0.2f), Size(w * 0.8f, w * 0.62f), CornerRadius(w * 0.17f), style = stroke)
                drawLine(tint, Offset(w * 0.6f, w * 0.51f), Offset(w * 0.9f, w * 0.51f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            NbNavIcon.USER -> {
                drawCircle(tint, radius = w * 0.19f, center = Offset(w * 0.5f, w * 0.32f), style = stroke)
                drawArc(tint, startAngle = 200f, sweepAngle = 140f, useCenter = false, topLeft = Offset(w * 0.14f, w * 0.48f), size = Size(w * 0.72f, w * 0.64f), style = stroke)
            }
            NbNavIcon.PLUS -> {
                drawLine(tint, Offset(w * 0.5f, w * 0.2f), Offset(w * 0.5f, w * 0.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.2f, w * 0.5f), Offset(w * 0.8f, w * 0.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun RowScope.PillTabItem(
    label: String,
    icon: NbNavIcon,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colors = NbTheme.colors
    // 同一个 0..1 进度同时驱动三件事：权重（宽度）、胶囊底色、图标颜色和文字淡入。
    // 用 animateFloatAsState 而不是自己记目标宽度，连续快速点击时它会从当前帧的中间值平滑接过去，不会跳。
    val progress by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(durationMillis = PillNavSpec.DURATION_MS, easing = PillNavSpec.EASE),
        label = "pillTab_$label"
    )
    val background = lerp(colors.card, colors.primaryContainer, progress)
    val tint = lerp(colors.subText, colors.onPrimaryContainer, progress)

    Box(
        modifier = Modifier
            .weight(PillNavSpec.weightAt(progress))
            .fillMaxHeight()
            .padding(horizontal = 2.dp)
            .clip(NbShape.pill)
            .background(background)
            .border(1.dp, colors.primary.copy(alpha = 0.20f * progress), NbShape.pill)
            .nbClickable(role = Role.Tab, onClick = onClick)
            .semantics { selected = isSelected },
        contentAlignment = Alignment.Center
    ) {
        ExpandingTabContent(
            icon = icon,
            label,
            progress = progress,
            tint = tint,
            labelColor = colors.onPrimaryContainer
        )
    }
}

/**
 * 选中项内部的内容：未选中时只有图标、居中；选中后图标略微左移，右边平滑让出位置并淡入文字。
 *
 * 为什么不用 if(selected) Text(...)？那会让文字在点击瞬间突然出现、被还没展宽的胶囊裁掉一半。
 * 这里在测量阶段按同一个进度计算：图标 + 间距 + 文字占的总宽从「只有图标」连续长到完整宽度，
 * 整组内容始终水平居中；文字透明度也跟随进度，所以是「长出来」而不是「弹出来」。
 */
@Composable
private fun ExpandingTabContent(
    icon: NbNavIcon,
    label: String,
    progress: Float,
    tint: Color,
    labelColor: Color
) {
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            NbNavGlyph(icon, tint, Modifier.size(22.dp))
            Text(
                text = label,
                color = labelColor,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.graphicsLayer { alpha = progress.coerceIn(0f, 1f) }
            )
        }
    ) { measurables, constraints ->
        val iconPlaceable = measurables[0].measure(Constraints())
        val labelPlaceable = measurables[1].measure(Constraints())
        val p = progress.coerceIn(0f, 1f)
        val gapPx = 5.dp.roundToPx()
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val expandedPart = ((gapPx + labelPlaceable.width) * p).roundToInt()
        val startX = ((width - iconPlaceable.width - expandedPart) / 2).coerceAtLeast(0)
        val iconY = (height - iconPlaceable.height) / 2
        val labelX = startX + iconPlaceable.width + (gapPx * p).roundToInt()
        val labelY = (height - labelPlaceable.height) / 2
        layout(width, height) {
            iconPlaceable.placeRelative(startX, iconY)
            labelPlaceable.placeRelative(labelX, labelY)
        }
    }
}

/** 正中间的松石青圆形大按钮（唯一的记账入口），带柔和青影。 */
@Composable
private fun PlusButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = NbTheme.colors
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(PillNavSpec.PLUS_SIZE_DP.dp)
                .shadow(6.dp, CircleShape, clip = false, ambientColor = colors.primary.copy(alpha = 0.32f), spotColor = colors.primary.copy(alpha = 0.26f))
                .clip(CircleShape)
                .background(colors.primary)
                .nbClickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            NbNavGlyph(NbNavIcon.PLUS, colors.onPrimary, Modifier.size(22.dp))
        }
    }
}

/** 给还没做完的页面用的占位内容 */
@Composable
fun PlaceholderScreen(title: String, hint: String, modifier: Modifier = Modifier) {
    val colors = NbTheme.colors
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = colors.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Text(
                hint,
                color = colors.subText,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 10.dp)
            )
        }
    }
}
