package com.xiaot.jizhang.ui.nav

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing

/**
 * 胶囊式底部导航的尺寸与运动参数（v1.5.1）。
 *
 * 为什么单独放在一个纯 Kotlin 对象里？
 *  1. 展宽比例、时长、缓动曲线只在一个地方定义，界面和测试看的是同一套数字；
 *  2. 不用启动界面也能在电脑上的单元测试里验证「进度 → 宽度」「缓动是否自然」；
 *  3. 以后想微调手感（比如觉得 320ms 稍慢），只改这里，不用翻布局代码。
 *
 * 尺寸全部是固定值：胶囊条高 64dp、左右边距固定、中间加号槽固定宽。
 * 选中项只是在这一条固定总宽里把「权重」从 1 平滑加到 1.5，
 * 同一组里的另一个控件同步让出/收回空间，所以整个导航条的外框一像素都不会变。
 */
object PillNavSpec {
    /** 一次选中切换的时长。太短像瞬间跳过去，太长会让连续点击显得拖沓。 */
    const val DURATION_MS = 320

    /** 未选中项占的权重（两个一组中的基准）。 */
    const val IDLE_WEIGHT = 1f

    /** 选中项最终占的权重：比未选中多一半宽度，足够摆下图标 + 两个汉字。 */
    const val SELECTED_WEIGHT = 1.5f

    /** 胶囊条本身的高度（固定，不随选中项变化）。 */
    const val BAR_HEIGHT_DP = 64

    /** 导航项 / 胶囊底的行高。 */
    const val TAB_HEIGHT_DP = 54

    /** 中间「＋」固定占的槽宽；它不参与权重分配，所以永远居中不漂移。 */
    const val PLUS_SLOT_WIDTH_DP = 56

    /** 中间圆形「＋」按钮直径。 */
    const val PLUS_SIZE_DP = 50

    /** 悬浮胶囊距屏幕左右边缘的距离。 */
    const val EDGE_PADDING_DP = 16

    /** 胶囊条内部左右留白。 */
    const val INNER_HORIZONTAL_PADDING_DP = 6

    /** 胶囊条内部上下留白（64 - 5×2 = 54 给导航项）。 */
    const val INNER_VERTICAL_PADDING_DP = 5

    /** 宽屏（平板 / 折叠屏展开）上不把胶囊拉得过分长。 */
    const val MAX_BAR_WIDTH_DP = 480

    /**
     * 自然的「快起慢停」曲线，等价于 CSS 的 cubic-bezier(0.22, 1, 0.36, 1)。
     * 刚点下时立刻有响应，后半段慢慢收住，不是硬邦邦的匀速，也没有回弹晃动。
     */
    val EASE: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** 把动画进度（0=未选中，1=完全选中）换算成 Row 的 weight。 */
    fun weightAt(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return IDLE_WEIGHT + (SELECTED_WEIGHT - IDLE_WEIGHT) * p
    }
}
