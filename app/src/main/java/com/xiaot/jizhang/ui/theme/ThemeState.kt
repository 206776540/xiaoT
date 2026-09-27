package com.xiaot.jizhang.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 全局主题状态。
 *
 * 设置页改了主题要立刻全 App 生效，所以放在这里由 MainActivity 观察。
 * 第一版只有一个开关，用简单的全局状态就够，不需要引状态管理框架。
 */
object ThemeState {
    var mode: ThemeMode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    fun set(newMode: ThemeMode) {
        mode = newMode
    }

    /** 从数据库读出来的字符串 */
    fun fromString(value: String?): ThemeMode = when (value?.uppercase()) {
        "LIGHT" -> ThemeMode.LIGHT
        "DARK" -> ThemeMode.DARK
        else -> ThemeMode.SYSTEM
    }

    fun toStringValue(mode: ThemeMode): String = mode.name
}
