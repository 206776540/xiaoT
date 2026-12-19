package com.xiaot.jizhang.ui.nav

import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.1 胶囊式底部导航：运动参数 + 源码接线。
 *
 * 这些测试不依赖手机或模拟器：权重、时长、缓动曲线都是纯数学；
 * 最后几条读真实源码，防止以后有人把动画改回瞬间换尺寸或者把加号也塞进权重分配。
 */
class PillNavSpecTest {

    private fun navSource(): String {
        var dir: File? = File(".").absoluteFile
        val relative = "src/main/java/com/xiaot/jizhang/ui/nav/AppNav.kt"
        while (dir != null) {
            val fromModule = File(dir, relative)
            if (fromModule.isFile) return fromModule.readText()
            val fromRepoRoot = File(dir, "app/$relative")
            if (fromRepoRoot.isFile) return fromRepoRoot.readText()
            dir = dir.parentFile
        }
        error("找不到 AppNav.kt")
    }

    // ==================== 权重：展宽多少 ====================

    @Test
    fun `未选中是基准权重_完全选中比未选中宽一半`() {
        assertEquals(1f, PillNavSpec.IDLE_WEIGHT, 0f)
        assertEquals(1.5f, PillNavSpec.SELECTED_WEIGHT, 0f)
        assertEquals(1f, PillNavSpec.weightAt(0f), 0f)
        assertEquals(1.5f, PillNavSpec.weightAt(1f), 0f)
    }

    @Test
    fun `权重随进度连续增大_中间值没有突然跳变`() {
        var previous = Float.NEGATIVE_INFINITY
        var p = 0f
        while (p <= 1f) {
            val w = PillNavSpec.weightAt(p)
            assertTrue("进度 $p 的权重应大于上一帧", w > previous || p == 0f)
            assertTrue(w in PillNavSpec.IDLE_WEIGHT..PillNavSpec.SELECTED_WEIGHT)
            previous = w
            p += 0.05f
        }
        assertEquals(1.25f, PillNavSpec.weightAt(0.5f), 0.0001f)
    }

    @Test
    fun `进度越界会被夹住_来回快速点击不会算出负宽度`() {
        assertEquals(1f, PillNavSpec.weightAt(-3f), 0f)
        assertEquals(1.5f, PillNavSpec.weightAt(7f), 0f)
        assertEquals(1f, PillNavSpec.weightAt(-0.01f), 0f)
    }

    @Test
    fun `同一组两个位置的总权重恒定_选中项变宽时邻居同步让出空间`() {
        // 左组（或右组）永远是「一个选中/过渡中 + 一个对应进度」，两位置权重之和在整个动画里恒定。
        // 这正是 Row 总宽稳定、只有位置平滑移动的数学原因。
        var p = 0f
        while (p <= 1f) {
            val selectedSide = PillNavSpec.weightAt(p) + PillNavSpec.weightAt(1f - p)
            assertEquals(2.5f, selectedSide, 0.0001f)
            p += 0.1f
        }
    }

    // ==================== 缓动：自然不僵硬 ====================

    @Test
    fun `缓动曲线起点和终点准确`() {
        assertEquals(0f, PillNavSpec.EASE.transform(0f), 0.0001f)
        assertEquals(1f, PillNavSpec.EASE.transform(1f), 0.0001f)
    }

    @Test
    fun `缓动是快起慢停_不是匀速直线`() {
        val quarter = PillNavSpec.EASE.transform(0.25f)
        val half = PillNavSpec.EASE.transform(0.5f)
        val threeQuarters = PillNavSpec.EASE.transform(0.75f)
        // 前 1/4 时间已经走过大半路程：点下去马上有反馈。
        assertTrue("前四分之一应明显快于匀速，实际 $quarter", quarter > 0.25f)
        assertTrue(half > 0.5f)
        assertTrue(threeQuarters > 0.75f)
        // 越到后面每秒走过的路程越少：柔和收尾，不回弹。
        val firstQuarter = quarter
        val secondQuarter = half - quarter
        val thirdQuarter = threeQuarters - half
        val lastQuarter = 1f - threeQuarters
        assertTrue(firstQuarter > secondQuarter)
        assertTrue(secondQuarter > thirdQuarter)
        assertTrue(thirdQuarter > lastQuarter)
        assertTrue("不应是匀速", abs(half - 0.5f) > 0.01f)
    }

    @Test
    fun `缓动函数在全程单调递增_不会来回抖动`() {
        var previous = -1f
        var t = 0f
        while (t <= 1f) {
            val v = PillNavSpec.EASE.transform(t)
            assertTrue("t=$t 时值 $v 不应小于上一帧 $previous", v >= previous)
            assertTrue(v in 0f..1f)
            previous = v
            t += 0.02f
        }
    }

    @Test
    fun `动画时长适中_不是瞬间跳变也不拖沓`() {
        assertEquals(320, PillNavSpec.DURATION_MS)
        assertTrue(PillNavSpec.DURATION_MS in 240..400)
    }

    // ==================== 外框尺寸：整体稳定 ====================

    @Test
    fun `外框高度和内部行高是固定常数_不随选中态变化`() {
        assertEquals(64, PillNavSpec.BAR_HEIGHT_DP)
        assertEquals(54, PillNavSpec.TAB_HEIGHT_DP)
        assertEquals(
            "上下留白 + 导航行高应正好等于胶囊总高",
            PillNavSpec.BAR_HEIGHT_DP,
            PillNavSpec.TAB_HEIGHT_DP + PillNavSpec.INNER_VERTICAL_PADDING_DP * 2
        )
    }

    @Test
    fun `加号有独立固定槽宽_比按钮本身略宽留出呼吸空间`() {
        assertEquals(56, PillNavSpec.PLUS_SLOT_WIDTH_DP)
        assertEquals(50, PillNavSpec.PLUS_SIZE_DP)
        assertTrue(PillNavSpec.PLUS_SIZE_DP < PillNavSpec.PLUS_SLOT_WIDTH_DP)
        assertTrue(PillNavSpec.PLUS_SIZE_DP >= 48)
    }

    @Test
    fun `边距和最大宽度适合手机也照顾宽屏`() {
        assertEquals(16, PillNavSpec.EDGE_PADDING_DP)
        assertEquals(480, PillNavSpec.MAX_BAR_WIDTH_DP)
        assertTrue(PillNavSpec.MAX_BAR_WIDTH_DP > 360)
    }

    // ==================== 源码接线：防止以后改坏 ====================

    @Test
    fun `同一个动画进度同时驱动展宽权重和文字淡入`() {
        val src = navSource()
        assertTrue(src.contains("val progress by animateFloatAsState("))
        assertTrue(src.contains("targetValue = if (isSelected) 1f else 0f"))
        assertTrue(src.contains("animationSpec = tween(durationMillis = PillNavSpec.DURATION_MS, easing = PillNavSpec.EASE)"))
        assertTrue(src.contains(".weight(PillNavSpec.weightAt(progress))"))
        assertTrue(src.contains("alpha = progress.coerceIn(0f, 1f)"))
        // 宽度不能写死成两个互斥的 dp（那样会瞬间跳），必须是连续权重。
        assertFalse(src.contains("if (isSelected) 84.dp else 48.dp"))
    }

    @Test
    fun `左右两组分开排版_中间加号固定槽宽不参与权重`() {
        val src = navSource()
        val groups = Regex("Modifier\\.weight\\(1f\\)\\.fillMaxHeight\\(\\)").findAll(src).count()
        assertEquals("应有左右两个等宽分组", 2, groups)
        assertTrue(src.contains("PlusButton(onAdd, Modifier.width(PillNavSpec.PLUS_SLOT_WIDTH_DP.dp).fillMaxHeight())"))
        assertFalse("加号不能再被 weight 分配，否则选中左右不同项时圆心会漂移", src.contains("PlusButton(onAdd, Modifier.weight(1f))"))
    }

    @Test
    fun `胶囊条有固定高度_圆角裁剪和主题色阴影`() {
        val src = navSource()
        assertTrue(src.contains(".height(PillNavSpec.BAR_HEIGHT_DP.dp)"))
        assertTrue(src.contains(".clip(NbShape.pill)"))
        assertTrue(src.contains(".background(colors.card)"))
        assertTrue(src.contains(".border(1.dp, colors.border, NbShape.pill)"))
        assertTrue(src.contains(".shadow("))
        assertFalse("旧的贴底白色长条已经换掉", src.contains(".height(68.dp)"))
    }

    @Test
    fun `选中态用主题语义色_不硬编码颜色`() {
        val src = navSource()
        assertTrue(src.contains("lerp(colors.card, colors.primaryContainer, progress)"))
        assertTrue(src.contains("lerp(colors.subText, colors.onPrimaryContainer, progress)"))
        assertTrue(src.contains("labelColor = colors.onPrimaryContainer"))
    }

    @Test
    fun `未选中时只显示居中的图标_选中时才长出文字`() {
        val src = navSource()
        assertTrue(src.contains("private fun ExpandingTabContent("))
        assertTrue(src.contains("val expandedPart = ((gapPx + labelPlaceable.width) * p).roundToInt()"))
        assertTrue(src.contains("layout(width, height)"))
        // 文字和图标不再上下堆叠成旧版两行。
        assertFalse(src.contains("private fun BarItem("))
        assertFalse(src.contains("size(width = 46.dp, height = 28.dp)"))
    }

    @Test
    fun `点击仍有按键反馈并能被无障碍识别为选中的标签页`() {
        val src = navSource()
        assertTrue(src.contains(".nbClickable(role = Role.Tab, onClick = onClick)"))
        assertTrue(src.contains(".semantics { selected = isSelected }"))
        assertTrue(src.contains(".nbClickable(role = Role.Button, onClick = onClick)"))
    }

    @Test
    fun `文字使用主题字重且字号不低于设计系统下限`() {
        val src = navSource()
        assertTrue(src.contains("fontSize = 12.sp"))
        assertTrue(src.contains("fontWeight = FontWeight.SemiBold"))
        assertTrue(src.contains("maxLines = 1"))
        assertFalse(src.contains("fontSize = 10.sp"))
    }
}
