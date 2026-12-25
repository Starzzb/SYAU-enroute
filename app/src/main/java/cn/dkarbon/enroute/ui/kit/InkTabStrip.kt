package cn.dkarbon.enroute.ui.kit

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.theme.primaryInk
import kotlin.math.floor

/**
 * 资讯页的账页式标签语言，供底部主导航和页面内切换共用。
 *
 * - 只有文字和短横线：11.5sp，选中 SemiBold + 短横线、未选中 Normal + inkSoft；
 * - 选中项文字和 16×2dp 直角短横线共用语义强调色；普通标签默认取 primaryInk()；
 * - 2dp 间隙恒留，文字与短横线都不做胶囊底、圆角、描边或整行分隔线；
 * - 每条触区高 48dp（非等宽密集行沿用文字宽度；可滚动行至少 48dp 宽），clickable 暴露 Tab 角色、selected 状态与动作描述；
 * - 等宽标签可用 indicatorProgress 跟手平移短横线；非等宽内容行按 12dp 间隔排列，
 *   其中 [scrollable] 可保留横向滚动，窄屏或大字号下不挤压、不换行。
 *
 * [accents] / [badges] 按 [labels] 下标取值，缺失时回落到主题主色 / 无角标。
 * [onLongSelect] 仅用于保留旧调用点已有的长按等价动作，不是新的标签交互。
 */
@Composable
fun InkTabStrip(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accents: List<Color>? = null,
    indicatorProgress: Float? = null,
    badges: List<Int>? = null,
    onClickLabel: ((String) -> String)? = { "切到$it" },
    onLongSelect: ((Int) -> Unit)? = null,
    equalWidth: Boolean = true,
    scrollable: Boolean = false,
) {
    if (labels.isEmpty()) return
    val count = labels.size
    val safeSelected = selectedIndex.coerceIn(0, count - 1)
    val progress = indicatorProgress?.takeIf { equalWidth }
    val anchor = inkTabIndicatorAnchor(progress ?: 0f, count)
    val scrollEnabled = scrollable && !equalWidth
    val scrollState = rememberScrollState()
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val cellWidthPx = with(LocalDensity.current) {
            (maxWidth / count).toPx()
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Space.minTouch)
                .then(if (scrollEnabled) Modifier.horizontalScroll(scrollState) else Modifier),
            horizontalArrangement = if (equalWidth) {
                Arrangement.Start
            } else {
                Arrangement.spacedBy(Space.m)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                val selected = index == safeSelected
                val accent = accents?.getOrNull(index) ?: primaryInk()
                val movingMark = progress != null && index == anchor.index
                val markColor = when {
                    progress != null -> if (movingMark) {
                        accents?.getOrNull(safeSelected) ?: primaryInk()
                    } else {
                        Color.Transparent
                    }
                    selected -> accent
                    else -> Color.Transparent
                }
                val markModifier = if (movingMark) {
                    Modifier.graphicsLayer {
                        translationX = cellWidthPx * anchor.fraction
                    }
                } else {
                    Modifier
                }
                val placement = when {
                    equalWidth -> Modifier.weight(1f).fillMaxHeight()
                    scrollEnabled -> Modifier.height(Space.minTouch).widthIn(min = Space.minTouch)
                    else -> Modifier.height(Space.minTouch)
                }
                val actionLabel = onClickLabel?.invoke(label)
                Box(
                    modifier = placement.inkTabClickable(
                        selected = selected,
                        onClickLabel = actionLabel,
                        onClick = { onSelect(index) },
                        onLongClick = onLongSelect?.let { callback -> { callback(index) } },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    InkTabContent(
                        label = label,
                        selected = selected,
                        accent = accent,
                        badge = (badges?.getOrNull(index) ?: 0).coerceAtLeast(0),
                        markColor = markColor,
                        markModifier = markModifier,
                    )
                }
            }
        }
    }
}

/** 段落标签的纯几何：当前指示条落在哪一栏，以及相对该栏中心前进了多少（0..1）。 */
internal data class InkTabAnchor(val index: Int, val fraction: Float)

internal fun inkTabIndicatorAnchor(progress: Float, count: Int): InkTabAnchor {
    if (count <= 0 || progress.isNaN()) return InkTabAnchor(0, 0f)
    val clamped = progress.coerceIn(0f, (count - 1).toFloat())
    val index = floor(clamped).toInt().coerceIn(0, count - 1)
    return InkTabAnchor(index, (clamped - index).coerceIn(0f, 1f))
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.inkTabClickable(
    selected: Boolean,
    onClickLabel: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
): Modifier = this
    .semantics { this.selected = selected }
    .then(
        if (onLongClick != null) {
            Modifier.combinedClickable(
                onClickLabel = onClickLabel,
                role = Role.Tab,
                onLongClickLabel = onClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
        } else {
            Modifier.clickable(
                onClickLabel = onClickLabel,
                role = Role.Tab,
                onClick = onClick,
            )
        },
    )

@Composable
private fun InkTabContent(
    label: String,
    selected: Boolean,
    accent: Color,
    badge: Int,
    markColor: Color,
    markModifier: Modifier,
) {
    val t = InkTokens.current
    val inkColor = if (selected) accent else t.inkSoft
    val weight = if (selected) FontWeight.SemiBold else FontWeight.Normal
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (badge > 0) {
            BadgedBox(
                badge = {
                    Badge(
                        containerColor = t.primary,
                        contentColor = t.paper,
                    ) {
                        Text(
                            if (badge > 99) "99+" else "$badge",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = NumericFont,
                        )
                    }
                },
            ) {
                InkTabLabel(label, weight, inkColor)
            }
        } else {
            InkTabLabel(label, weight, inkColor)
        }
        Spacer(Modifier.height(2.dp))
        Box(
            Modifier
                .width(16.dp)
                .height(2.dp)
                .then(markModifier)
                .background(markColor),
        )
    }
}

@Composable
private fun InkTabLabel(label: String, weight: FontWeight, color: Color) {
    Text(
        label,
        fontSize = 11.5.sp,
        fontWeight = weight,
        color = color,
        maxLines = 1,
        softWrap = false,
    )
}
