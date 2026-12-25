package cn.dkarbon.enroute.ui.settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.timetable.TtAxis
import cn.dkarbon.enroute.ui.timetable.TtPresets
import cn.dkarbon.enroute.ui.timetable.TtSlots

/**
 * 单条轴的编辑抽屉（2026-11-30）。
 *
 * ## 为什么是抽屉而不是整页平铺
 *
 * 原来十三条轴 13×44dp 平铺，整页约 1400dp：改一条要上下滚，正在改的那条永远不与预览同屏；
 * 展开一条会把下面的行整体往下推约 80dp，连点两次会落到相邻轴上。
 * 现在点哪条就从底部只升起这一条：抽屉里只有这条轴的实样胶片，点即生效，
 * 预览在抽屉上方同步变。
 *
 * ## 互斥怎么表达（不写一个字）
 *
 * 一枚样张三种边：
 *   · 主色实边 = 当前**生效**值（比的是 sanitize 之后的值，所以「角标=折角 被装饰=角点吃掉」
 *     时行头与高亮一定一致 —— 原来行头读 sanitize 后、高亮读原始覆盖位，会自相矛盾）；
 *   · 虚线边  = 我存了这个值，但被互斥改写成了别的；
 *   · 斜纹罩  = 点下去也会被换掉（不是「不可用」，是「选了也白选」）。
 */
@Composable
internal fun AxisDrawerHost(
    openAxis: Int,
    slots: TtSlots,
    overrides: List<Int>,
    onPick: (axis: Int, value: Int) -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        content()
        if (openAxis >= 0) {
            // 底栏（根布局的 Scaffold bottomBar）在这层之上，本页压不过它；
            // 所以打开抽屉时把 `ui.ttDrawerOpen` 置真让底栏让位（见 CourseCardSettingsScreen），
            // 这里只管把遮罩与面板画满这一页。
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x52000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            val enter = remember { slideInVertically(tween(220)) { it } }
            AnimatedVisibility(
                visible = true,
                enter = enter,
                exit = slideOutVertically(tween(180)) { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                key(openAxis) {
                    AxisDrawer(
                        axis = openAxis,
                        slots = slots,
                        override = overrides.getOrElse(openAxis) { -1 },
                        onPick = { v -> onPick(openAxis, v) },
                    )
                }
            }
        }
    }
}

/** 底部抽屉本体：顶部色条 + 把手 + 标题行 + 横向实样带 */
@Composable
private fun AxisDrawer(
    axis: Int,
    slots: TtSlots,
    override: Int,
    onPick: (Int) -> Unit,
) {
    val t = InkTokens.current
    val effective = TtPresets.axisValue(slots, axis)
    val name = TtAxis.names[axis]
    val opts = TtAxis.options[axis]
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RectangleShape)
            .background(t.paper)
            .navigationBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(t.primary))
        Box(
            Modifier
                .padding(top = 8.dp, bottom = 4.dp)
                .size(width = 36.dp, height = 3.dp)
                .background(t.outline, RectangleShape)
                .align(Alignment.CenterHorizontally),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = t.ink)
            Spacer(Modifier.weight(1f))
            Text(opts[effective.coerceIn(0, opts.lastIndex)], fontSize = 11.sp, color = t.primary)
        }
        // 用 LazyRow 而不是 Row + horizontalScroll：轴的最长一档是 6 条（驱动方式），
        // 每条样张自己带一条 withFrameNanos 帧循环，一次性组合就是 6~7 个 Canvas 同时 60fps 重绘。
        // Lazy 只组合看得见的三四条，滚出去的直接停掉。
        LazyRow(
            Modifier.fillMaxWidth().padding(horizontal = Space.l),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(count = opts.size, key = { it }) { v ->
                AxisOption(axis, v, slots, effective, override, onPick)
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

/** 一枚取值：实样 + 三态边（实边=生效 / 虚线=存了被改写 / 斜纹罩=选了也白选）+ 名字 */
@Composable
private fun AxisOption(
    axis: Int,
    value: Int,
    slots: TtSlots,
    effective: Int,
    stored: Int,
    onPick: (Int) -> Unit,
) {
    val t = InkTokens.current
    val applies = TtPresets.optionApplies(slots, axis, value)
    val on = effective == value
    val ghost = !on && stored == value
    val w = sampleWidthOf(axis)
    Column(
        Modifier
            .width(w + 8.dp + 4.dp)
            .clickable { onPick(value) }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .then(
                    if (ghost) {
                        Modifier.border(1.dp, t.inkFaint, RectangleShape)
                    } else {
                        Modifier.border(
                            if (on) 1.5.dp else 0.75.dp,
                            if (on) t.primary else t.outline,
                            RectangleShape,
                        )
                    },
                )
                .padding(2.dp),
        ) {
            TtAxisSample(
                axis = axis,
                value = value,
                slots = slots,
                modifier = Modifier
                    .width(w)
                    .height(sampleHeightOf(axis))
                    // 冲突项仍盖极淡斜纹提示「选它会顺带改一下关联项」，但绝不拦点、绝不点了没反应
                    .then(if (applies) Modifier else Modifier.hatchOverlay(alpha = 0.35f)),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            TtAxis.options[axis][value],
            fontSize = 9.5.sp,
            color = when {
                on -> t.ink
                applies -> t.inkFaint
                else -> t.inkFaint.copy(alpha = 0.6f)
            },
            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

/** 极淡斜纹：提示选这档会顺带把冲突的另一方降到无冲突档（可点、点了必生效） */
private fun Modifier.hatchOverlay(alpha: Float = 0.22f): Modifier = drawWithContent {
    drawContent()
    val step = 8.dp.toPx()
    val w = size.width
    val h = size.height
    val p = Path().apply {
        var x = -h
        while (x < w + h) {
            moveTo(x, 0f)
            lineTo(x + h, h)
            x += step
        }
    }
    drawPath(p, Color.White.copy(alpha = alpha))
}