package com.xiaot.jizhang.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTextSize
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.ui.theme.NbType

/**
 * 「晨雾青 · 柔光账本」基础容器：细边、柔影，按下缩放 0.98。
 *
 * 旧版的粗黑框、硬阴影和右下位移已经全部移除；名字保留是为了兼容页面调用。
 * 阴影由 elevation 软阴影实现，因此不需要外层再预留 padding 去「放硬阴影」。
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
    pressedBackground: Color? = null,
    shadowColor: Color = NbTheme.colors.shadow,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = NbTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    val pressed = onClick != null && isPressed && enabled
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "nbScale"
    )
    val baseElevation = when {
        shadowOffset <= 0.dp -> 0.dp
        shadowOffset >= Nb.ShadowOffset -> 4.dp
        else -> 1.dp
    }
    val elevation by animateDpAsState(
        targetValue = if (pressed) 1.dp else baseElevation,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "nbElevation"
    )
    val fill = when {
        !enabled -> colors.surfaceVariant
        pressed -> pressedBackground ?: background
        else -> background
    }
    val subtle = background == colors.card || background == colors.surfaceVariant || background == colors.bg
    val outline = if (subtle) colors.border else Color.Transparent
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (baseElevation > 0.dp) Modifier.shadow(
                    elevation = elevation,
                    shape = shape,
                    clip = false,
                    ambientColor = shadowColor,
                    spotColor = shadowColor
                ) else Modifier
            )
            .clip(shape)
            .background(fill)
            .border(Nb.BorderWidth, outline, shape)
            .then(
                if (onClick != null) {
                    Modifier.nbClickable(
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

/** 主按钮：松石青实底、白字、圆角 14、柔和青影；禁用时浅灰绿底 + 灰字。 */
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
    val soft = bg == colors.accent || bg == colors.card || bg == colors.surfaceVariant ||
        bg == colors.warningContainer || bg == colors.primaryContainer || bg == colors.warning
    val fg = contentColor ?: if (background == null || soft) {
        if (background == null) colors.onPrimary else colors.text
    } else colors.onPrimary
    NbSurface(
        modifier = modifier,
        shape = NbShape.button,
        background = if (enabled) bg else colors.surfaceVariant,
        shadowOffset = if (enabled) 6.dp else 0.dp,
        shadowColor = if (bg == colors.primary) colors.primary.copy(alpha = 0.24f) else colors.shadow,
        enabled = enabled,
        onClick = if (enabled) onClick else null,
        pressedBackground = if (bg == colors.primary) colors.primaryDark else bg
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = if (enabled) fg else colors.subText.copy(alpha = 0.7f),
                fontSize = fontSize.sp,
                lineHeight = (fontSize + 7).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** 普通白卡：圆角 20、内边距 20、细边 + 柔和阴影。 */
@Composable
fun NbCard(
    modifier: Modifier = Modifier,
    shape: Shape = NbShape.card,
    background: Color = NbTheme.colors.card,
    shadowOffset: Dp = Nb.ShadowOffset,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(20.dp),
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

/** 胶囊小标签：浅青底深青字最常用，也可传入浅杏/浅绿/浅红底。 */
@Composable
fun NbTag(
    text: String,
    modifier: Modifier = Modifier,
    background: Color = NbTheme.colors.primaryContainer,
    color: Color = NbTheme.colors.onPrimaryContainer
) {
    Box(
        modifier = modifier
            .clip(NbShape.pill)
            .background(background)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = color, fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** 圆形图标按钮：48dp 触控区，浅灰绿底，取代旧版无底色的 emoji 热区。 */
@Composable
fun NbIconButton(
    symbol: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = NbTheme.colors.surfaceVariant,
    symbolColor: Color = NbTheme.colors.text,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(background)
            .nbClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(symbol, color = symbolColor.copy(alpha = if (enabled) 1f else 0.35f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 深松石青渐变核心数据卡：一屏最多一张，用于月度概览、预算核心数据。 */
@Composable
fun NbHeroCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(24.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = NbTheme.colors
    val shape = NbShape.hero
    val brush = Brush.linearGradient(listOf(colors.heroStart, colors.heroEnd))
    Column(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = shape,
                clip = false,
                ambientColor = colors.heroStart.copy(alpha = 0.35f),
                spotColor = colors.heroStart.copy(alpha = 0.35f)
            )
            .clip(shape)
            .background(brush)
            .padding(contentPadding),
        content = content
    )
}

/** 区块标题：18/26 SemiBold，可在右侧放「查看全部」等文字按钮。 */
@Composable
fun NbSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val colors = NbTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.text, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) {
                Text(subtitle, color = colors.subText, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        trailing?.invoke(this)
    }
}

/** 柔和新版开关：胶囊轨道，打开时松石青，关闭时浅灰绿；白色圆点柔和滑动。 */
@Composable
fun NbSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = NbTheme.colors
    val trackW = 50.dp
    val trackH = 30.dp
    val knob = 24.dp
    val knobX by animateDpAsState(
        targetValue = if (checked) trackW - knob - 3.dp else 3.dp,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "nbKnob"
    )
    // 外圈是 52×48dp 的点击热区；里面 50×30dp 的胶囊才是看到的轨道。
    Box(
        modifier = modifier
            .size(width = 52.dp, height = 48.dp)
            .nbClickable(enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(width = trackW, height = trackH)
                .clip(NbShape.pill)
                .background(if (checked) colors.primary else colors.surfaceVariant)
                .border(1.dp, if (checked) Color.Transparent else colors.outline.copy(alpha = 0.45f), NbShape.pill)
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = knobX)
                    .size(knob)
                    .shadow(1.dp, CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

/** 开关行：左边文字、右边开关。 */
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
            .heightIn(min = 52.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            color = NbTheme.colors.text,
            fontSize = 15.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        NbSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** 细胶囊进度条：浅灰绿轨道 + 松石青填充；超支时变红色。默认高 10dp。 */
@Composable
fun NbProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    barHeight: Dp = 10.dp
) {
    val colors = NbTheme.colors
    val fraction = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
            .clip(NbShape.pill)
            .background(if (danger) colors.dangerContainer else colors.surfaceVariant)
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .clip(NbShape.pill)
                .background(if (danger) colors.danger else colors.primary)
        )
    }
}

/** 页面标题栏：画布底色、墨色 26/34 标题、44dp 圆形返回按钮，去掉旧版整条亮黄 + 黑框。 */
@Composable
fun NbTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    background: Color = NbTheme.colors.bg,
    trailing: @Composable (() -> Unit)? = null
) {
    val colors = NbTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .padding(start = if (onBack != null) 12.dp else 20.dp, end = 20.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            NbIconButton(symbol = "←", onClick = onBack)
            Box(Modifier.width(12.dp))
        }
        Text(
            text = title,
            color = colors.text,
            fontSize = NbTextSize.title.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/** 分段切换：浅灰绿胶囊容器，选中项白底/浅青底 + 松石青文字，不再有黑描边。 */
@Composable
fun NbSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    activeBackground: Color? = null
) {
    val colors = NbTheme.colors
    val shape = NbShape.button
    Box(
        modifier = modifier
            .clip(NbShape.button)
            .background(colors.surfaceVariant)
            .padding(4.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, label ->
                val active = index == selectedIndex
                val activeBg = activeBackground ?: colors.card
                val strong = activeBg == colors.primary || activeBg == colors.primaryDark || activeBg == colors.primaryDeep
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .then(
                            if (active) Modifier.shadow(1.dp, shape, clip = false) else Modifier
                        )
                        .clip(shape)
                        .background(if (active) activeBg else Color.Transparent)
                        .nbClickable { onSelect(index) }
                        .padding(vertical = 11.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = when {
                            active && strong -> colors.onPrimary
                            active -> colors.primary
                            else -> colors.subText
                        },
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** 分类格子：未选是透明背景 + 浅灰绿圆角图标底；选中是浅青底 + 1.5dp 松石青描边。 */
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
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .then(
                if (selected) Modifier.border(1.5.dp, colors.primary, NbShape.cell) else Modifier
            )
            .nbClickable(onClick = onClick)
            .padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(NbShape.input)
                .background(if (selected) colors.card else colors.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(emoji, fontSize = 21.sp)
        }
        Text(
            name,
            color = if (selected) colors.onPrimaryContainer else colors.text,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(top = 5.dp)
        )
    }
}

/** 空状态：温和的次文字，留白充足。 */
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
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(colors.surfaceVariant),
            contentAlignment = Alignment.Center
        ) { Text("📭", fontSize = 20.sp) }
        Text(
            title,
            color = colors.text,
            fontSize = 15.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 14.dp)
        )
        if (subtitle != null) {
            Text(
                subtitle,
                color = colors.hint,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/** 细实线分隔（替换旧版黑色粗线）。 */
@Composable
fun NbDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(NbTheme.colors.border)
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
    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(background)
            .nbClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 固定宽度占位（让 Row 里的元素对齐） */
@Composable
fun NbFixedWidth(width: Dp, content: @Composable () -> Unit) {
    Box(Modifier.width(width)) { content() }
}
