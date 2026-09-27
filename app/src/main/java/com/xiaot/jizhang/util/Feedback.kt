package com.xiaot.jizhang.util

/**
 * 声音 + 震动的统一出口（需求 1 / 需求 18）。
 *
 * 【为什么要包一层】音效和震动永远是成对出现的：按一个键，既要有声音也要有震动。
 * 如果每个界面各写两行（`SoundPlayer.playKey()` + `Haptics.playKey()`），
 * 早晚会有人只加了一行 —— 事实上「按键有声音但没震动」就是这么来的。
 * 收成一个 [Feedback.key] 之后，想漏也漏不掉。
 *
 * 两个开关仍然是分开的（设置页各有一个），这里只负责"一起发出去"。
 */
object Feedback {

    /**
     * 按了一下键（数字键、分类格子、日期按钮……）。
     *
     * @return 声音有没有真的发出去。震动是异步的，不在这里的返回值里
     */
    fun key(): Boolean {
        val ok = SoundPlayer.playKey()
        Haptics.playKey()
        return ok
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
