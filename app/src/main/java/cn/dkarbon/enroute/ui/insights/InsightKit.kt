package cn.dkarbon.enroute.ui.insights

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space
import kotlin.math.roundToInt

/** 学业细览共用的纸面组件：标签、空态、错误态、按钮都只取 InkTokens。 */

@Composable
internal fun InsightTabs(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val safeSelected = selected.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val cell = maxWidth / labels.size.coerceAtLeast(1)
        val slide by animateDpAsState(
            targetValue = cell * safeSelected.toFloat(),
            animationSpec = tween(240),
            label = "insightTabInk",
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .drawBehind {
                    drawLine(
                        color = t.rule.copy(alpha = 0.28f),
                        start = Offset(0f, size.height - 0.5f),
                        end = Offset(size.width, size.height - 0.5f),
                        strokeWidth = 1.dp.toPx(),
                    )
                },
        ) {
            Row(Modifier.fillMaxSize()) {
                labels.forEachIndexed { index, label ->
                    val on = index == safeSelected
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onSelect(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = 0.04.em,
                            color = if (on) t.ink else t.inkFaint,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            Box(
                Modifier
                    .padding(start = 0.dp)
                    .offset(x = slide, y = 0.dp)
                    .width(cell)
                    .height(46.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    Modifier
                        .width(22.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(t.brick),
                )
            }
        }
    }
}

@Composable
internal fun InsightRefreshAction(
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Box(
        modifier
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = !loading, onClick = onClick)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = t.brick,
                strokeWidth = 1.6.dp,
            )
        } else {
            Text(
                text = "刷新",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.04.em,
                color = t.brick,
            )
        }
    }
}

@Composable
internal fun InsightNotice(
    text: String,
    modifier: Modifier = Modifier,
    tone: Color = InkTokens.current.brick,
) {
    if (text.isBlank()) return
    val t = InkTokens.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tone.copy(alpha = 0.075f))
            .drawBehind {
                drawLine(
                    color = tone.copy(alpha = 0.8f),
                    start = Offset(0.8.dp.toPx(), 7.dp.toPx()),
                    end = Offset(0.8.dp.toPx(), size.height - 7.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                )
            }
            .padding(start = 13.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = text,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            color = tone,
        )
    }
}

@Composable
internal fun InsightSectionHead(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String = "",
) {
    val t = InkTokens.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.045.em,
            color = t.ink,
        )
        if (trailing.isNotBlank()) {
            Text(
                text = trailing,
                fontSize = 10.2.sp,
                color = t.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun InsightPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val t = InkTokens.current
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(shape)
            .background(if (enabled) t.ink else t.ink.copy(alpha = 0.32f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.06.em,
            color = t.paper,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun InsightSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(shape)
            .border(1.dp, t.outline.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = t.inkSoft,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun InsightLoading(
    text: String,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 54.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            color = t.brick,
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.height(16.dp))
        Text(text, fontSize = 12.sp, color = t.inkFaint, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun InsightEmpty(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    positive: Boolean = false,
    glyph: String = if (positive) "✓" else "—",
) {
    val t = InkTokens.current
    val tone = if (positive) t.olive else t.inkFaint
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 26.dp, vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .border(1.3.dp, tone.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = glyph,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = tone,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.04.em,
            color = t.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = detail,
            fontSize = 11.5.sp,
            lineHeight = 18.sp,
            color = t.inkFaint,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun InsightProblem(
    title: String,
    reason: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    retryLabel: String = "重试",
) {
    val t = InkTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 42.dp, bottom = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .border(1.4.dp, t.brick.copy(alpha = 0.72f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("!", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = t.brick)
        }
        Spacer(Modifier.height(15.dp))
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.035.em,
            color = t.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = reason,
            fontSize = 11.8.sp,
            lineHeight = 18.5.sp,
            color = t.inkSoft,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        InsightPrimaryButton(text = retryLabel, onClick = onRetry, modifier = Modifier.fillMaxWidth())
    }
}

/** 底部说明条：折角小标签样式，不抢正文。 */
@Composable
internal fun InsightMethodNote(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = title,
            fontSize = 10.2.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.03.em,
            color = t.inkSoft,
        )
        Text(
            text = detail,
            modifier = Modifier.weight(1f),
            fontSize = 10.6.sp,
            lineHeight = 16.5.sp,
            color = t.inkFaint,
        )
    }
}

/** 组名前的细标记。 */
@Composable
internal fun InsightRule(modifier: Modifier = Modifier, color: Color? = null, height: Dp = 1.dp) {
    val t = InkTokens.current
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(color ?: t.rule.copy(alpha = 0.24f)),
    )
}

@Composable
internal fun InsightRowScopeDot(text: String, color: Color) {
    Text("·", color = color.copy(alpha = 0.55f), fontSize = 10.sp)
}

internal fun Color.alphaCopy(value: Float): Color = copy(alpha = alpha * value)
