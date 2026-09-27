package com.xiaot.jizhang.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTextSize
import com.xiaot.jizhang.ui.theme.NbTheme

/**
 * 新粗野风基础容器：粗黑描边 + 实心硬阴影，按下时整体右下移、阴影归零。
 *
 * 这是整套视觉的地基，其他组件都建在它上面。
 *
 * @param pressed 外部控制的按下态（用于「保存成功黄闪」这类外部触发）
 * @param onClick 传了就可点，会自动接管按下态
 */
@Composable
fun NbSurface(
    modifier: Modifier = Modifier,
    shape: Shape = NbShape.button,
    background: Color = NbTheme.colors.card,
    shadowOffset: Dp = Nb.ShadowOffset,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val colors = NbTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val pressed = onClick != null && isPressed && enabled

    // 快、脆、线性，不要弹簧回弹（PRD 附录 A.5）
    val spec = tween<Dp>(durationMillis = 120, easing = LinearEasing)
    val shift by animateDpAsState(if (pressed) shadowOffset else 0.dp, spec, label = "nbShift")
    val shadow by animateDpAsState(if (pressed) 0.dp else shadowOffset, spec, label = "nbShadow")

    // 外层 padding 预留出阴影的位置，避免被裁掉
    Box(
        modifier = modifier.padding(end = shadowOffset, bottom = shadowOffset)
    ) {
        // 硬阴影层：实心、不模糊
        Box(
            Modifier
                .matchParentSize()
                .offset(x = shadow, y = shadow)
                .clip(shape)
                .background(colors.shadow)
        )

        // 主体层
        Box(
            modifier = Modifier
                .offset(x = shift, y = shift)
                .clip(shape)
                .background(background)
                .border(Nb.BorderWidth, colors.border, shape)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = interaction,
                            indication = null,
                            enabled = enabled,
                            onClick = onClick
                        )
                    } else Modifier
                )
                .padding(contentPadding),
            content = content
        )
    }
}

/** 粗野风按钮 */
@Composable
fun NbButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color? = null,
    contentColor: Color? = null,
    fontSize: Int = NbTextSize.button
) {
    val colors = NbTheme.colors
    val bg = background ?: colors.primary
    val fg = contentColor ?: colors.text
    NbSurface(
        modifier = modifier,
        shape = NbShape.button,
        background = if (enabled) bg else bg.copy(alpha = 0.4f),
        enabled = enabled,
        onClick = if (enabled) onClick else null
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = if (enabled) fg else fg.copy(alpha = 0.5f),
                fontSize = fontSize.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

/** 粗野风卡片 */
@Composable
fun NbCard(
    modifier: Modifier = Modifier,
    shape: Shape = NbShape.card,
    background: Color = NbTheme.colors.card,
    shadowOffset: Dp = Nb.ShadowOffset,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    NbSurface(
        modifier = modifier,
        shape = shape,
        background = background,
        shadowOffset = shadowOffset,
        onClick = onClick,
        contentPadding = contentPadding,
        content = content
    )
}

/** 粗野风开关：黑框轨道 + 黑色方块把手，打开时轨道变亮黄 */
@Composable
fun NbSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = NbTheme.colors
    val trackW = 58.dp
    val trackH = 34.dp
    val knob = 24.dp
    val knobX by animateDpAsState(
        targetValue = if (checked) trackW - knob - 5.dp else 5.dp,
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "nbKnob"
    )
    Box(
        modifier = modifier
            .size(width = trackW, height = trackH)
            .clip(NbShape.pill)
            .background(if (checked) colors.primary else colors.card)
            .border(Nb.BorderWidth, colors.border, NbShape.pill)
            .clickable(enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .offset(x = knobX)
                .size(knob)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.border)
        )
    }
}

/** 粗野风开关行：左边文字、右边开关 */
@Composable
fun NbSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            color = NbTheme.colors.text,
            fontSize = NbTextSize.body.sp,
            fontWeight = FontWeight.Medium
        )
        NbSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 粗野风进度条。超支时填充变红（PRD 5.4） */
@Composable
fun NbProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    barHeight: Dp = 30.dp
) {
    val colors = NbTheme.colors
    val fraction = progress.coerceIn(0f, 1f)
    NbSurface(
        modifier = modifier,
        shape = NbShape.pill,
        background = colors.card
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(barHeight)
                .clip(NbShape.pill)
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(if (danger) colors.danger else colors.primary)
            )
        }
    }
}

/** 页面顶部标题栏（粗野风：亮黄底 + 底部粗黑线） */
@Composable
fun NbTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    background: Color = NbTheme.colors.primary,
    trailing: @Composable (() -> Unit)? = null
) {
    val colors = NbTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .border(width = Nb.BorderWidth, color = colors.border, shape = RoundedCornerShape(0.dp))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                Text(
                    "←",
                    color = colors.text,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .clickable { onBack() }
                        .padding(horizontal = 4.dp)
                )
            }
            Text(
                text = title,
                color = colors.text,
                fontSize = NbTextSize.title.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.weight(1f)
            )
            trailing?.invoke()
        }
    }
}

/** 一字排开的分段切换（如「支出 / 收入」「周 / 月 / 年」） */
@Composable
fun NbSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    activeBackground: Color = NbTheme.colors.primary
) {
    val colors = NbTheme.colors
    NbSurface(
        modifier = modifier,
        shape = NbShape.button,
        background = colors.card,
        contentPadding = PaddingValues(4.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, label ->
                val active = index == selectedIndex
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) activeBackground else Color.Transparent)
                        .then(
                            if (active) Modifier.border(
                                Nb.BorderWidth - 1.dp, colors.border, RoundedCornerShape(8.dp)
                            ) else Modifier
                        )
                        .clickable { onSelect(index) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = colors.text,
                        fontSize = 15.sp,
                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

/** 分类格子（记账页九宫格用）：选中变亮黄 + 带描边 */
@Composable
fun NbCategoryCell(
    emoji: String,
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = NbTheme.colors
    Column(
        modifier = modifier
            .clip(NbShape.cell)
            .background(if (selected) colors.primary else Color.Transparent)
            .then(
                if (selected) Modifier.border(Nb.BorderWidth, colors.border, NbShape.cell)
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(emoji, fontSize = 26.sp)
        Text(
            name,
            color = colors.text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

/** 只有一行小字的分隔提示（空状态用） */
@Composable
fun NbEmptyState(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    val colors = NbTheme.colors
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            title,
            color = colors.subText,
            fontSize = NbTextSize.body.sp,
            fontWeight = FontWeight.Bold
        )
        if (subtitle != null) {
            Text(
                subtitle,
                color = colors.subText,
                fontSize = NbTextSize.caption.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

/** 一条细黑线分隔（明细列表用，PRD 附录 A.4：列表行不加框） */
@Composable
fun NbDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(NbTheme.colors.border.copy(alpha = 0.25f))
    )
}

/** 占位用：宽度撑满的透明间隔 */
@Composable
fun NbSpacerH(height: Dp) {
    Box(Modifier.height(height))
}

/** 小图标按钮（用于相册缩略图右上角的小 ✕ 等） */
@Composable
fun NbMiniButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = NbTheme.colors.danger
) {
    val colors = NbTheme.colors
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(RoundedCornerShape(50))
            .background(background)
            .border(2.dp, colors.border, RoundedCornerShape(50))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text("✕", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** 固定宽度占位（让 Row 里的元素对齐） */
@Composable
fun NbFixedWidth(width: Dp, content: @Composable () -> Unit) {
    Box(Modifier.width(width)) { content() }
}
