package com.xiaot.jizhang.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.xiaot.jizhang.util.Feedback

/**
 * 统一的「点一下就出声 + 震一下」（需求 1 / 需求 18）。
 *
 * ==================== 为什么要做成修饰符 ====================
 *
 * 用户要的是「所有按键都有音效和震动」。全 App 有一百多处可点的地方，
 * 靠一个个手写 `Feedback.key()` 加，**必然会漏**（事实上第一版就漏了几乎全部，
 * 只有数字键盘有声音）。
 *
 * 所以改成一个和 `Modifier.clickable` 长得一模一样的替代品：
 * 把 `.clickable` 换成 `.nbClickable` 就自动带上反馈。
 * 好处有两个：
 *  1. 换起来是机械替换，不会漏；
 *  2. 以后新写的按钮，只要用 `.nbClickable`（或者用 [NbSurface] / [NbButton]
 *     这些组件，它们内部已经走这条路），**自动就有反馈**，不用记着加。
 *
 * 为了防漏，`NbClickableAuditTest` 会扫源码：
 * 除了本文件，`ui/` 下不允许再出现裸的 `.clickable(`。
 */
fun Modifier.nbClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit
): Modifier = this.clickable(
    enabled = enabled,
    onClickLabel = onClickLabel,
    role = role,
    onClick = {
        Feedback.key()
        onClick()
    }
)

/**
 * 带自定义 [interactionSource] 的版本。
 *
 * [NbSurface] 要用它来驱动"按下时整体右下移"的动画，
 * 所以不能换成上面那个不带 interactionSource 的重载。
 */
fun Modifier.nbClickable(
    interactionSource: MutableInteractionSource?,
    indication: Indication?,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit
): Modifier = this.clickable(
    interactionSource = interactionSource,
    indication = indication,
    enabled = enabled,
    onClickLabel = onClickLabel,
    role = role,
    onClick = {
        Feedback.key()
        onClick()
    }
)

/** 长按版本（明细页的长按删除）。反馈只在**按下**时出，长按触发时从简 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.nbCombinedClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = this.combinedClickable(
    enabled = enabled,
    onClickLabel = onClickLabel,
    role = role,
    onLongClickLabel = onLongClickLabel,
    onLongClick = onLongClick,
    onDoubleClick = onDoubleClick,
    onClick = {
        Feedback.key()
        onClick()
    }
)

/**
 * 弹窗里的文字按钮。
 *
 * 各个对话框原来用的是 Material3 的 `TextButton`，它不是粗野风组件，
 * 也不出反馈。全 App 二十多个弹窗按钮，靠手写同样会漏，所以也收成一个组件。
 */
@Composable
fun NbTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    TextButton(
        onClick = {
            Feedback.key()
            onClick()
        },
        modifier = modifier,
        enabled = enabled,
        content = content
    )
}
