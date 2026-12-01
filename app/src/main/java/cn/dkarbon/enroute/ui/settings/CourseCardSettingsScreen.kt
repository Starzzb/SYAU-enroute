package cn.dkarbon.enroute.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.timetable.TtAxis
import cn.dkarbon.enroute.ui.timetable.TtOverrides
import cn.dkarbon.enroute.ui.timetable.TtPresets
import cn.dkarbon.enroute.ui.timetable.TtSlots

/**
 * 设置 →「课程表卡片」。
 *
 * ## 版面口径（m45，2026-11-30 重做：抽屉式）
 *
 * 主人 2026-11-30：「下方的配置编辑条变成抽屉式的而不是一个页面平铺」。
 *
 *   预览 → 预设 rail → 13 格刻度 → 逐条设置（13 行，名字 + 当前值）→ 三个效果药丸
 *
 * 点哪条轴，底部就升起只属于这一条的抽屉（[AxisDrawerHost]）：里面是这条轴全部取值的
 * 实样，点即生效，上方预览同步变。行头只留一行，展开不再把下面的行往下推。
 *
 * 行头与高亮同源：两边都读 sanitize 之后的生效值 —— 原来「行头写只课名、胶片却亮着三行」
 * 的自相矛盾没有了。
 *
 * 默认值口径不变：老用户升级后什么都不点，课表一个像素不变。
 */
@Composable
fun CourseCardSettingsScreen(
    ui: AppState,
    vm: TimetableViewModel,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val slots = TtPresets.resolve(ui.ttPreset, overridesOf(ui))
    // 当前展开的那条轴：存进 SavedState，切页/旋转回来还是这条
    var openAxis by rememberSaveable { mutableIntStateOf(-1) }
    // 抽屉打开时让根布局的底栏让位（底栏在页面之上，本页压不过它）
    LaunchedEffect(openAxis) { vm.setTtDrawerOpen(openAxis >= 0) }
    DisposableEffect(Unit) { onDispose { vm.setTtDrawerOpen(false) } }
    val overrides = remember(ui) { List(TtAxis.sizes.size) { overrideOf(ui, it) } }
    val axisCount = TtAxis.sizes.size
    // 当前图形配哪几条子轴（[TtAxis.childrenOf]）。不出现而不是置灰 ——
    // 洛伦兹这种「什么都不用配」的图形，配置区就该整块收起。
    val shownAxes = (0 until axisCount).filter { axis ->
        TtAxis.parentOf(axis) < 0 || TtAxis.showsChild(slots.tess, axis)
    }

    AxisDrawerHost(
        openAxis = openAxis,
        slots = slots,
        overrides = overrides,
        onPick = { axis, value -> vm.setTtOverride(axis, value) },
        onDismiss = { openAxis = -1 },
    ) {
        Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            TtPreview(
                slots = slots,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.m),
            )

            PresetRail(selected = ui.ttPreset, onPick = vm::setTtPreset)
            AxisRuler(slots = slots, ui = ui, axes = shownAxes, onDot = { axis ->
                if (!isLocked(axis, slots)) openAxis = axis
            })
            GroupTitle("逐条设置")
            Divider()
            Column(Modifier.fillMaxWidth().background(t.card)) {
                shownAxes.forEachIndexed { i, axis ->
                    key(axis) {
                        AxisRow(
                            axis = axis,
                            value = slots.axisValue(axis),
                            locked = false,
                            child = TtAxis.parentOf(axis) >= 0,
                            onToggle = { openAxis = axis },
                        )
                    }
                    if (i < shownAxes.lastIndex) Divider()
                }
            }
            Divider()

            FxPills(ui = ui, vm = vm)
            Spacer(Modifier.height(Space.xxl))
        }
    }
}

/** 一次性把 15 个覆盖位收成一个 TtOverrides（预览与课表用同一份解析逻辑） */
private fun overridesOf(ui: AppState): TtOverrides = TtOverrides(
    shape = ui.ttOvShape,
    decor = ui.ttOvDecor,
    meta = ui.ttOvMeta,
    badge = ui.ttOvBadge,
    erosion = ui.ttOvErosion,
    motion = ui.ttOvMotion,
    tone = ui.ttOvTone,
    header = ui.ttOvHeader,
    grid = ui.ttOvGrid,
    backdrop = ui.ttOvBackdrop,
    bgMotion = ui.ttOvBgMotion,
    tess = ui.ttOvTess,
    tessMode = ui.ttOvTessMode,
    trail = ui.ttOvTrail,
    density = ui.ttOvDensity,
)

/** 读某条轴「存了什么」（不是生效值）。抽屉用它判断虚线边：存了但被互斥改写 */
private fun overrideOf(ui: AppState, axis: Int): Int = when (axis) {
    TtAxis.SHAPE -> ui.ttOvShape
    TtAxis.DECOR -> ui.ttOvDecor
    TtAxis.META -> ui.ttOvMeta
    TtAxis.BADGE -> ui.ttOvBadge
    TtAxis.EROSION -> ui.ttOvErosion
    TtAxis.MOTION -> ui.ttOvMotion
    TtAxis.TONE -> ui.ttOvTone
    TtAxis.HEADER -> ui.ttOvHeader
    TtAxis.GRID -> ui.ttOvGrid
    TtAxis.BACKDROP -> ui.ttOvBackdrop
    TtAxis.BG_MOTION -> ui.ttOvBgMotion
    TtAxis.TESS -> ui.ttOvTess
    TtAxis.TESS_MODE -> ui.ttOvTessMode
    TtAxis.TRAIL -> ui.ttOvTrail
    TtAxis.DENSITY -> ui.ttOvDensity
    else -> -1
}

/**
 * 子轴在「当前图形没有这一项」时整条锁住：改不动，也不显示当前值（写「—」）。
 *
 * 判据不是「图形关掉了」，而是 [TtAxis.showsChild] ——
 * 莫比乌斯带没有循迹点、洛伦兹什么都没有，硬显示一条点了也没效果的行，
 * 等于让用户在设置页里白点。
 */
private fun isLocked(axis: Int, slots: TtSlots): Boolean =
    TtAxis.parentOf(axis) >= 0 && !TtAxis.showsChild(slots.tess, axis)

/** 预设 rail：每枚是真格子样 + 名字，横向滚动 */
@Composable
private fun PresetRail(selected: Int, onPick: (Int) -> Unit) {
    val t = InkTokens.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.l, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TtPresets.ALL.forEachIndexed { i, preset ->
            val on = selected == i
            Column(
                Modifier.clickable { onPick(i) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .border(
                            if (on) 1.5.dp else 0.75.dp,
                            if (on) t.primary else t.outline,
                            RectangleShape,
                        )
                        .padding(2.dp),
                ) {
                    TtSlotsSample(preset.slots)
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    preset.label,
                    fontSize = 9.5.sp,
                    color = if (on) t.ink else t.inkFaint,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }
}

/**
 * 刻度：一枚点对应一条**当前可见**的轴（[axes]）。
 *
 * 实心 = 这条与当前预设不同（我改过）；空心 = 仍是预设给的值。
 * 触区 26dp（点本身还是 4/5dp），整排不因选中而抖：外框尺寸固定。
 * 只画可见轴而不是全画再置灰：一格对一行，点下去才知道打开的是哪一行。
 */
@Composable
private fun AxisRuler(slots: TtSlots, ui: AppState, axes: List<Int>, onDot: (Int) -> Unit) {
    val t = InkTokens.current
    val presetSlots = TtPresets.of(ui.ttPreset).slots
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (axis in axes) {
            val touched = slots.axisValue(axis) != presetSlots.axisValue(axis)
            val live = TtAxis.parentOf(axis) < 0 || TtAxis.showsChild(slots.tess, axis)
            Box(
                // 26dp 而不是 32dp：轴从 13 条涨到 15 条，32dp×15 会顶到屏幕外
                Modifier.size(26.dp).clickable(enabled = live) { onDot(axis) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(if (touched) 5.dp else 4.dp)
                        .clip(CircleShape)
                        // 锁住的轴连点都淡一档：这一档图形没有它
                        .background(if (touched) t.primary.copy(alpha = if (live) 1f else 0.25f) else Color.Transparent)
                        .then(
                            if (touched) Modifier
                            else Modifier.border(0.75.dp, t.outline.copy(alpha = if (live) 1f else 0.4f), CircleShape),
                        ),
                )
            }
        }
    }
}

/** 分组：逐条设置之前的一行小标题 */
@Composable
private fun GroupTitle(text: String) {
    val t = InkTokens.current
    Text(
        text,
        fontSize = 11.sp,
        color = t.inkFaint,
        modifier = Modifier.fillMaxWidth().padding(start = Space.l, top = 12.dp, bottom = 8.dp),
    )
}

/**
 * 一条轴：只有一行（名字 + 当前值），点开是底部抽屉。
 *
 * 行高 48dp（触区口径）；锁住的行整行淡、点不动、值写「—」。
 */
@Composable
private fun AxisRow(
    axis: Int,
    value: Int,
    locked: Boolean,
    child: Boolean,
    onToggle: () -> Unit,
) {
    val t = InkTokens.current
    val opts = TtAxis.options[axis]
    val label = if (locked) "—" else opts[value.coerceIn(0, opts.lastIndex)]
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(enabled = !locked, onClick = onToggle)
            .padding(start = Space.l + if (child) 16.dp else 0.dp, end = Space.l),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(TtAxis.names[axis], fontSize = 13.sp, color = if (locked) t.inkFaint else t.ink)
        Spacer(Modifier.weight(1f))
        Text(label, fontSize = 11.sp, color = t.inkFaint)
        Spacer(Modifier.width(6.dp))
        // 右端一枚实心小三角：这一行点开是抽屉（形态即说明）
        Box(
            Modifier.size(5.dp).clip(RectangleShape)
                .background(if (locked) t.outline else t.inkFaint),
        )
    }
}

/** 三个随时间的效果：小药丸，亮着 = 开 */
@Composable
private fun FxPills(ui: AppState, vm: TimetableViewModel) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.l, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FxPill("小幽灵", ui.ttCardGhost, vm::setTtCardGhost)
        FxPill("食物图标", ui.ttCardFood, vm::setTtCardFood)
        FxPill("当前课描边", ui.ttCardNowRing, vm::setTtCardNowRing)
    }
}

@Composable
private fun FxPill(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val t = InkTokens.current
    Row(
        Modifier.border(0.75.dp, if (on) t.primary else t.outline, RectangleShape)
            .clickable { onChange(!on) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(9.dp).clip(CircleShape)
                .background(if (on) t.primary else Color.Transparent)
                .then(if (on) Modifier else Modifier.border(0.75.dp, t.outline, CircleShape)),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 10.5.sp, color = if (on) t.ink else t.inkFaint)
    }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().height(0.75.dp).background(InkTokens.current.outline))
}
