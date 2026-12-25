package cn.dkarbon.enroute.ui.auth

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens

/**
 * 账号密码输入行：恢复「边框左边 + 上边黑条」造型。
 *
 * - 左边与上边各画一条 2.5dp 实心 `t.ink` 黑条，直角相交成硬朗的 L 形边框（底部留 1dp `t.rule` 细托线）；
 * - 标签聚焦或有值时上浮到顶黑条下方的左上角（不再盖住黑条），未聚焦落在输入行内；
 * - 背景只用极淡 `t.key`，不再用 10dp 圆角灰块把黑条吃掉。
 */
@Composable
fun InkLoginField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Default,
    enabled: Boolean = true,
) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val floated = focused || value.isNotEmpty()
    val labelY by animateDpAsState(
        targetValue = if (floated) 7.dp else 21.dp,
        animationSpec = tween(180),
        label = "loginLabelY",
    )
    val labelSize by animateFloatAsState(
        targetValue = if (floated) 10.5f else 14f,
        animationSpec = tween(180),
        label = "loginLabelSize",
    )

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        interactionSource = interaction,
        enabled = enabled,
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        textStyle = TextStyle(fontSize = 15.sp, color = t.ink),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .background(if (focused) t.card else t.key.copy(alpha = 0.45f))
            .drawBehind {
                val bar = 2.5.dp.toPx()
                val h = size.height
                val w = size.width
                val half = bar / 2f
                // 左边 + 上边连续实心黑条（直角相交，清晰突出）
                val l = Path().apply {
                    moveTo(half, h)
                    lineTo(half, half)
                    lineTo(w, half)
                }
                drawPath(
                    path = l,
                    color = t.ink,
                    style = Stroke(width = bar, cap = StrokeCap.Square, join = StrokeJoin.Miter),
                )
                // 底边细托线 + 右侧极浅收边
                drawLine(
                    color = t.rule.copy(alpha = 0.55f),
                    start = androidx.compose.ui.geometry.Offset(0f, h - 0.5.dp.toPx()),
                    end = androidx.compose.ui.geometry.Offset(w, h - 0.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
                drawLine(
                    color = t.rule.copy(alpha = 0.28f),
                    start = androidx.compose.ui.geometry.Offset(w - 0.5.dp.toPx(), bar),
                    end = androidx.compose.ui.geometry.Offset(w - 0.5.dp.toPx(), h),
                    strokeWidth = 1.dp.toPx(),
                )
            },
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().height(60.dp)) {
                Box(Modifier.fillMaxWidth().padding(start = 14.dp, top = 29.dp, end = 10.dp)) {
                    inner()
                }
                Text(
                    label,
                    fontSize = labelSize.sp,
                    fontWeight = if (floated) FontWeight.Medium else FontWeight.Normal,
                    color = if (floated) t.ink else t.inkFaint,
                    modifier = Modifier
                        .padding(start = 13.dp)
                        .offset(y = labelY),
                )
            }
        },
    )
}

/** 描边反白按钮：平时 1.5dp 墨框墨字，按下 / 悬停反白（墨底纸字）。 */
@Composable
fun InkOutlineButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val inverted = enabled && (hovered || pressed)
    val borderColor by animateColorAsState(
        targetValue = if (enabled) t.ink else t.outline.copy(alpha = 0.55f),
        animationSpec = tween(140),
        label = "loginBtnBorder",
    )
    val bg by animateColorAsState(
        targetValue = if (!enabled) t.key else if (inverted) t.ink else Color.Transparent,
        animationSpec = tween(120),
        label = "loginBtnBg",
    )
    val fg by animateColorAsState(
        targetValue = if (!enabled) t.inkFaint else if (inverted) t.paper else t.ink,
        animationSpec = tween(120),
        label = "loginBtnFg",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .background(bg, RoundedCornerShape(4.dp))
            .border(1.5.dp, borderColor, RoundedCornerShape(4.dp))
            .clickable(interaction, null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = fg)
    }
}
