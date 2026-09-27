package com.xiaot.jizhang.util

/**
 * 声音 + 震动的统一出口（需求 1 / 需求 18）。
 *
 * 【为什么要包一层】音效和震动永远是成对出现的：按一个键，既要有声音也要有震动。
 * 如果每个界面各写两行（`SoundPlayer.playKey()` + `Haptics.playKey()`），
 * 早晚会有人只加了一行 —— 事实上第一版就是几乎每一处都漏了，
 * 只有数字键盘有声音，别的按钮全是哑的。
 *
 * 现在全 App 的按钮都走 [com.xiaot.jizhang.ui.components.nbClickable]，
 * 它内部调的就是这里的 [key]。想漏也漏不掉。
 *
 * 两个开关仍然是分开的（设置页各有一个），这里只负责"一起发出去"。
 */
object Feedback {

    /**
     * 两次按键反馈之间的最小间隔（毫秒）。
     *
     * 【为什么要节流】反馈现在做在组件层，理论上一次点击只会触发一次。
     * 但嵌套的点击区、或者以后有人不小心多接了一层，
     * 就会出现"按一下响两声"——听起来像坏了。
     * 25ms 比人手连点快得多（人最快也就 80~100ms 一下），
     * 所以它只会挡掉重复触发，不会影响正常操作。
     */
    private const val MIN_INTERVAL_MS = 25L

    /** 当前时间（毫秒）。抽成变量是为了让测试能控制时间，不用真的等 */
    internal var clock: () -> Long = { System.nanoTime() / 1_000_000L }

    /**
     * 上一次按键的时间；从来没按过就是 null。
     *
     * 【为什么用 null 而不是 Long.MIN_VALUE 当哨兵】
     * 用 MIN_VALUE 的话，`now - MIN_VALUE` 会**溢出成负数**，
     * 于是"从没按过"反而被判成"刚按过"，第一次按键就被节流挡掉了 —— 一点声音都没有。
     * 这个坑是 FeedbackTest 抓出来的。
     */
    private var lastKeyAt: Long? = null

    /**
     * 按了一下键。
     *
     * @return 声音有没有真的发出去。被节流挡掉、或者被开关关掉都返回 false
     */
    fun key(): Boolean {
        val now = clock()
        val last = lastKeyAt
        if (last != null && now - last < MIN_INTERVAL_MS) return false
        lastKeyAt = now
        val ok = SoundPlayer.playKey()
        Haptics.playKey()
        return ok
    }

    /** 测试用：把节流状态清掉，免得用例之间互相影响 */
    internal fun resetThrottle() {
        lastKeyAt = null
    }

    /** 记账成功 */
    fun saved(): Boolean {
        val ok = SoundPlayer.playSaved()
        Haptics.playSaved()
        return ok
    }

    /** 删除了一笔 */
    fun deleted(): Boolean {
        val ok = SoundPlayer.playDeleted()
        Haptics.playDeleted()
        return ok
    }

    /** 校验失败 / 操作不合法 */
    fun error(): Boolean {
        val ok = SoundPlayer.playError()
        Haptics.playError()
        return ok
    }
}
