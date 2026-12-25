package cn.dkarbon.enroute.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.Space
import cn.dkarbon.enroute.ui.timetable.TtAxis
import cn.dkarbon.enroute.ui.timetable.TtOverrides
import cn.dkarbon.enroute.ui.timetable.TtPresets
import cn.dkarbon.enroute.ui.timetable.TtSlots
import cn.dkarbon.enroute.ui.timetable.ttPaperTintColor

/** B 方案工作台抽屉三档吸附：收起（只看组件与轴胶囊）/ 半屏（单轴大画廊）/ 展开（大画廊 + 速览） */
private enum class WorkbenchSnap(val fraction: Float, val label: String) {
    LOW(0.25f, "收起"),
    HALF(0.55f, "半屏"),
    FULL(0.82f, "展开"),
}

private enum class WorkbenchTab(val label: String) {
    AXIS("单轴精调"),
    ALL("全部速览"),
}

/**
 * 设置 →「课程表卡片」：B · 底部吸附工作台（2026-12-24 主人选定）。
 *
 * ## 布局
 *   底层：整幅实时课表预览（`fitHeight` 等比收进抽屉上方露出的区域，抽屉升多高预览就缩多高，
 *         改任何一项时课表都在眼前同步变）；
 *   上层：贴底吸附工作台（三档高度 LOW 25% / HALF 55% / FULL 82%，可拖把手、点把手循环或点右上胶囊切档）。
 *
 * ## 选择确认必须有效果
 *   · 所有取值都走 `vm.setTtOverride(axis, value)` → `TtPresets.pickAxis`：目标轴一定写到点选值，
 *     与它互斥的另一条轴当场降到无冲突档，不再出现「点斜纹带后字段永远只课名」「点折角被角点吃掉」。
 *   · 当前精调轴一旦因切换图形而被收起（例如洛伦兹没有轨迹点），`focusAxisAfterChange` 自动退回「图形」轴，
 *     绝不把画廊停在一个已经不可见的轴上。
 *   · 书脊/侵蚀读 `slots.decor == 1` / `slots.erosion != 0` 真值，与 `vm.setTtOverride` 双向同源。
 *   · 停留本页期间 `vm.setTtDrawerOpen(true)` 让根底栏让位，工作台贴到屏幕最底，不被墨洗底栏压住。
 */
@Composable
fun CourseCardSettingsScreen(
    ui: AppState,
    vm: TimetableViewModel,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val t = InkTokens.current
    val slots = remember(ui) { TtPresets.resolve(ui.ttPreset, overridesOf(ui)) }
    val shownAxes = remember(slots.tess) { TtPresets.shownAxes(slots) }

    var snapName by rememberSaveable { mutableStateOf(WorkbenchSnap.HALF.name) }
    var tabName by rememberSaveable { mutableStateOf(WorkbenchTab.AXIS.name) }
    var focusAxis by rememberSaveable { mutableIntStateOf(0) }
    var dragDy by remember { mutableStateOf(0.dp) }

    val snap = WorkbenchSnap.valueOf(snapName)
    val tab = WorkbenchTab.valueOf(tabName)

    // 停留本页期间让根底栏让位（从课表页进入时底栏默认还在），退出恢复
    LaunchedEffect(Unit) { vm.setTtDrawerOpen(true) }
    DisposableEffect(Unit) { onDispose { vm.setTtDrawerOpen(false) } }
    if (onBack != null) {
        BackHandler { onBack.invoke() }
    }

    // 图形切换导致当前精调子轴被收起时，自动落回「图形」轴
    LaunchedEffect(slots.tess, focusAxis) {
        val safe = TtPresets.focusAxisAfterChange(focusAxis, slots)
        if (safe != focusAxis) focusAxis = safe
    }

    val sheetShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    val isDragRef = remember { mutableStateOf(false) }
    val accDragPx = remember { mutableStateOf(0f) }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(ttPaperTintColor(ui.ttCardPaperTint, t.isDark, t.paper)),
    ) {
        val totalH = maxHeight
        val totalPx = with(LocalDensity.current) { totalH.toPx() }
        val scope = rememberCoroutineScope()
        val minHpx = totalPx * 0.20f
        val maxHpx = totalPx * 0.86f
        val sheetHAnim = remember(totalPx) { Animatable(totalPx * snap.fraction) }
        LaunchedEffect(snap, totalPx) {
            // 只有用户点上方「收起/半屏/展开」快捷胶囊时才平滑移动；松手拖拽绝不回弹（draggingSheet 在拖拽结束后不再触发）
            if (!isDragRef.value) sheetHAnim.animateTo(totalPx * snap.fraction, tween(200))
        }
        val currentH: Dp = with(LocalDensity.current) { sheetHAnim.value.toDp() }

            // ── 底层：整屏实时课表预览（抽屉上方完整可见）──
            Box(Modifier.fillMaxSize().padding(top = 52.dp, bottom = (currentH - 8.dp).coerceAtLeast(0.dp))) {
                TtPreview(
                    slots = slots,
                    modifier = Modifier.fillMaxSize(),
                    paperTint = ui.ttCardPaperTint,
                    ghost = ui.ttCardGhost,
                    food = ui.ttCardFood,
                    nowRing = ui.ttCardNowRing,
                    ledger = ui.ttCardLayout == 1,
                    fitHeight = true,
                )
            }

            // ── 上层：底部吸附工作台（外层 Box 叠放：底行钉死在 BottomCenter，内容区固定留出 40dp 底行高度）──
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(currentH)
                    .clip(sheetShape)
                    .background(t.paper)
                    .border(1.dp, t.outline.copy(alpha = 0.55f), sheetShape),
            ) {
              // 抽屉内部固定使用同一套半屏布局，仅靠外层高度裁剪；拖拽途中绝不切换子布局（防卡片重组闪动）
              Column(Modifier.fillMaxSize().padding(bottom = 40.dp)) {
                // 顶条：32dp 大触区把手（原来 14dp 且闭包读旧 currentH 导致松手弹回原档，现已修复）
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .pointerInput(Unit) {
                            var startHpx = 0f
                            detectVerticalDragGestures(
                                onDragStart = { _ ->
                                    isDragRef.value = true
                                    startHpx = sheetHAnim.value
                                    dragDy = 0.dp
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                            // 累计位移直接计算，避免多次 snapTo 之间的并发竞争
                                    accDragPx.value += dragAmount
                                    scope.launch {
                                        sheetHAnim.stop()
                                        sheetHAnim.snapTo((startHpx - accDragPx.value).coerceIn(minHpx, maxHpx))
                                    }
                                },
                                onDragEnd = {
                                    // 自由停位：停在哪就是哪，不吸附、不回弹，也不改 snapName 以免内部布局重排闪动
                                    isDragRef.value = false
                                    accDragPx.value = 0f
                                    dragDy = 0.dp
                                },
                                onDragCancel = {
                                    isDragRef.value = false
                                    accDragPx.value = 0f
                                    dragDy = 0.dp
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(2.dp).background(t.primary))
                        Spacer(Modifier.height(5.dp))
                        Box(
                            Modifier
                                .size(width = 44.dp, height = 5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(t.inkFaint.copy(alpha = 0.65f)),
                        )
                    }
                }

                // 标题/切换行：单轴精调 / 全部速览 + 三档吸附胶囊
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    WorkbenchTab.values().forEach { tb ->
                        val on = tb == tab
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (on) t.ink else t.cardAlt)
                                .clickable { tabName = tb.name; if (snap == WorkbenchSnap.LOW) snapName = WorkbenchSnap.HALF.name }
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        ) {
                            Text(
                                tb.label,
                                fontSize = 11.5.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                color = if (on) t.paper else t.inkSoft,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    WorkbenchSnap.values().forEach { s ->
                        val on = s == snap
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (on) t.primary.copy(alpha = 0.12f) else Color.Transparent)
                                .border(
                                    if (on) 1.dp else 0.75.dp,
                                    if (on) t.primary else t.outline.copy(alpha = 0.5f),
                                    RoundedCornerShape(7.dp),
                                )
                                .clickable {
                                    snapName = s.name
                                    isDragRef.value = false
                                    scope.launch { sheetHAnim.animateTo(totalPx * s.fraction, tween(200)) }
                                }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                s.label,
                                fontSize = 10.5.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                color = if (on) t.ink else t.inkFaint,
                            )
                        }
                    }
                }

                run {
                    // 半屏 / 展开：紧凑预设胶囊 + 五开关 + 底纸色/版式横带
                    PresetCapsuleStrip(
                        selected = ui.ttPreset,
                        onPick = { idx -> vm.setTtPreset(idx) },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 1.dp),
                    )
                    ComponentSwitchStrip(ui = ui, vm = vm, modifier = Modifier.padding(horizontal = 12.dp))
                    PaperAndLayoutStrip(ui = ui, vm = vm, modifier = Modifier.padding(horizontal = 12.dp))

                    Box(Modifier.fillMaxWidth().padding(top = 3.dp).height(0.75.dp).background(t.rule.copy(alpha = 0.4f)))

                    if (tab == WorkbenchTab.AXIS) {
                        SingleAxisGallery(
                            axis = if (focusAxis in shownAxes) focusAxis else (shownAxes.firstOrNull() ?: 0),
                            slots = slots,
                            shownAxes = shownAxes,
                            onFocusAxis = { focusAxis = it },
                            onPick = { axis, value -> vm.setTtOverride(axis, value) },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    } else {
                        AllAxesOverview(
                            slots = slots,
                            shownAxes = shownAxes,
                            onPick = { axis, value -> vm.setTtOverride(axis, value) },
                            onFocusAxis = { axis ->
                                focusAxis = axis
                                tabName = WorkbenchTab.AXIS.name
                            },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }

                }
              }
              run {
                  Row(
                      Modifier
                          .align(Alignment.BottomCenter)
                          .fillMaxWidth()
                          .height(40.dp)
                          .background(t.paper)
                          .padding(horizontal = 13.dp),
                      verticalAlignment = Alignment.CenterVertically,
                  ) {
                      val presetSlots = TtPresets.of(ui.ttPreset).slots
                      val touched = (0 until TtAxis.sizes.size).count { slots.axisValue(it) != presetSlots.axisValue(it) }
                      Text(
                          "${TtPresets.of(ui.ttPreset).label}" + if (touched > 0) " · 已调 $touched 轴" else " · 预设原样",
                          fontSize = 10.5.sp,
                          color = t.inkFaint,
                          maxLines = 1,
                      )
                      Spacer(Modifier.weight(1f))
                      Box(
                          Modifier
                              .clip(RoundedCornerShape(6.dp))
                              .background(t.cardAlt)
                              .clickable {
                                  focusAxis = 0
                                  vm.resetCardSettings()
                              }
                              .padding(horizontal = 12.dp, vertical = 5.dp),
                      ) {
                          Text("恢复默认", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.ink)
                      }
                  }
              }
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

// ── 预设胶囊带（八套风格一次写 15 轴）──
@Composable
private fun PresetCapsuleStrip(selected: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TtPresets.ALL.forEachIndexed { i, preset ->
            val on = selected == i
            Row(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) t.ink else t.cardAlt)
                    .border(1.dp, if (on) t.ink else t.outline.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                    .clickable { onPick(i) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when (preset.slots.tone) {
                                3 -> Color(0xFF3A3530)
                                1 -> t.inkSoft
                                2 -> Color.Transparent
                                else -> t.olive
                            },
                        )
                        .border(0.75.dp, if (on) t.paper else t.outline, CircleShape),
                )
                Text(
                    preset.label,
                    fontSize = 11.5.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) t.paper else t.inkSoft,
                )
            }
        }
    }
}

// ── 五组件快捷开关胶囊（书脊/侵蚀直接映射 slots）──
@Composable
private fun ComponentSwitchStrip(ui: AppState, vm: TimetableViewModel, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    val s = TtPresets.resolve(ui.ttPreset, overridesOf(ui))
    data class Item(val label: String, val on: Boolean, val toggle: () -> Unit)
    val items = listOf(
        Item("书脊", s.decor == 1, { vm.setTtCardSpine(s.decor != 1) }),
        Item("侵蚀", s.erosion != 0, { vm.setTtCardErode(s.erosion == 0) }),
        Item("小幽灵", ui.ttCardGhost, { vm.setTtCardGhost(!ui.ttCardGhost) }),
        Item("食物", ui.ttCardFood, { vm.setTtCardFood(!ui.ttCardFood) }),
        Item("当前描边", ui.ttCardNowRing, { vm.setTtCardNowRing(!ui.ttCardNowRing) }),
    )
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (item.on) t.primary.copy(alpha = 0.08f) else t.cardAlt)
                    .border(1.dp, if (item.on) t.ink else t.outline.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .clickable { item.toggle() }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (item.on) t.olive else t.inkFaint.copy(alpha = 0.4f)),
                )
                Text(
                    item.label,
                    fontSize = 10.5.sp,
                    fontWeight = if (item.on) FontWeight.Bold else FontWeight.Normal,
                    color = if (item.on) t.ink else t.inkFaint,
                )
            }
        }
    }
}

// ── 底纸色 + 快捷版式（纸卡 / 账页）紧凑横带 ──
@Composable
private fun PaperAndLayoutStrip(ui: AppState, vm: TimetableViewModel, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    val tintNames = listOf("默认纸", "暖白", "雾青", "赭石")
    val tintIdx = ui.ttCardPaperTint.coerceIn(0, 3)
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("底纸", fontSize = 10.sp, color = t.inkFaint)
        tintNames.forEachIndexed { i, name ->
            val on = tintIdx == i
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (on) t.ink.copy(alpha = 0.10f) else t.cardAlt)
                    .border(if (on) 1.dp else 0.5.dp, if (on) t.ink else t.outline.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .clickable { vm.setTtCardPaperTint(i) }
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(name, fontSize = 10.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = t.inkSoft)
            }
        }
        Spacer(Modifier.width(4.dp))
        listOf("纸卡" to false, "账页" to true).forEach { (label, isLedger) ->
            val on = (ui.ttCardLayout == 1) == isLedger
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (on) t.ink else t.cardAlt)
                    .clickable { vm.setCardLayoutPreset(ledger = isLedger) }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(label, fontSize = 10.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) t.paper else t.inkSoft)
            }
        }
    }
}

// ── 轴胶囊横带 ──
@Composable
private fun AxisCapsuleRail(
    shownAxes: List<Int>,
    slots: TtSlots,
    focusAxis: Int,
    onPickAxis: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    LazyRow(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(shownAxes, key = { it }) { axis ->
            val on = axis == focusAxis
            val child = TtAxis.parentOf(axis) >= 0
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) t.ink else t.cardAlt)
                    .clickable { onPickAxis(axis) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (child) {
                    Text("└", fontSize = 9.sp, color = if (on) t.paper.copy(alpha = 0.7f) else t.inkFaint)
                }
                Text(
                    TtAxis.names[axis],
                    fontSize = 11.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) t.paper else t.inkSoft,
                )
                Text(
                    TtAxis.options[axis][slots.axisValue(axis).coerceIn(0, TtAxis.options[axis].lastIndex)],
                    fontSize = 9.5.sp,
                    color = if (on) t.paper.copy(alpha = 0.8f) else t.inkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ── 单轴精调：上/下一轴步进 + 轴胶囊 + 大画廊横滑样张 ──
@Composable
private fun SingleAxisGallery(
    axis: Int,
    slots: TtSlots,
    shownAxes: List<Int>,
    onFocusAxis: (Int) -> Unit,
    onPick: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val safeAxis = if (axis in shownAxes) axis else shownAxes.firstOrNull() ?: 0
    val pos = shownAxes.indexOf(safeAxis).coerceAtLeast(0)
    val opts = TtAxis.options[safeAxis]
    val cur = slots.axisValue(safeAxis)
    val cardW = (gallerySampleW(safeAxis) * 0.82f).coerceAtLeast(124.dp) + 16.dp

    Column(modifier.fillMaxWidth()) {
        AxisCapsuleRail(
            shownAxes = shownAxes,
            slots = slots,
            focusAxis = safeAxis,
            onPickAxis = onFocusAxis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        )
        Row(
            Modifier.fillMaxWidth().heightIn(min = 30.dp).padding(horizontal = 14.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                TtAxis.names[safeAxis],
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = t.ink,
            )
            if (TtAxis.parentOf(safeAxis) >= 0) {
                Spacer(Modifier.width(6.dp))
                Text("图形子项", fontSize = 10.sp, color = t.inkFaint)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                opts[cur.coerceIn(0, opts.lastIndex)],
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = t.brick,
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(t.cardAlt)
                    .clickable { onFocusAxis(shownAxes[(pos - 1 + shownAxes.size) % shownAxes.size]) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) { Text("‹ 上一轴", fontSize = 10.5.sp, color = t.inkSoft) }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(t.cardAlt)
                    .clickable { onFocusAxis(shownAxes[(pos + 1) % shownAxes.size]) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) { Text("下一轴 ›", fontSize = 10.5.sp, color = t.inkSoft) }
        }

        // 互斥说明：只在点选会顺带改关联项时，用一行状态短句说明，不做说明书式废话
        val conflictNote = conflictNoteFor(safeAxis, opts, slots)
        if (conflictNote != null) {
            Text(
                conflictNote,
                fontSize = 10.sp,
                color = t.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            )
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(count = opts.size, key = { it }) { v ->
                val on = cur == v
                Column(
                    Modifier
                        .width(cardW)
                        .height(gallerySampleH(safeAxis) + 40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (on) t.primary.copy(alpha = 0.05f) else t.card)
                        .border(
                            if (on) 2.dp else 1.dp,
                            if (on) t.primary else t.outline.copy(alpha = 0.45f),
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onPick(safeAxis, v) }
                        .padding(5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BoxWithConstraints(
                        Modifier
                            .fillMaxWidth()
                            .height(gallerySampleH(safeAxis))
                            .clip(RoundedCornerShape(8.dp))
                            .background(ttPaperTintColor(0, t.isDark, t.paper)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val availW = maxWidth
                        val availH = maxHeight
                        val sc = minOf(1f, (availW / gallerySampleW(safeAxis)), (availH / gallerySampleH(safeAxis))).coerceAtLeast(0.55f)
                        Box(Modifier.size(gallerySampleW(safeAxis) * sc, gallerySampleH(safeAxis) * sc)) {
                            Box(
                                Modifier
                                    .size(gallerySampleW(safeAxis), gallerySampleH(safeAxis))
                                    .graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = TransformOrigin(0f, 0f) },
                            ) {
                                TtAxisSample(axis = safeAxis, value = v, slots = slots, big = true)
                            }
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Row(
                        Modifier.heightIn(min = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            opts[v],
                            fontSize = 11.5.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            color = if (on) t.ink else t.inkSoft,
                            maxLines = 1,
                        )
                        if (on) {
                            Spacer(Modifier.width(4.dp))
                            Text("✓", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = t.primary)
                        }
                    }
                }
            }
        }
    }
}

private fun conflictNoteFor(axis: Int, opts: Array<String>, slots: TtSlots): String? = when (axis) {
    TtAxis.META -> if (slots.badge == 2) "当前角标为「斜纹带」；选其它字段会自动把角标改为「无」，保证字段立即生效" else null
    TtAxis.BADGE -> if (slots.decor == 3 && opts.size > 1) "「折角」与装饰「角点」互斥；选折角会自动关闭角点" else null
    TtAxis.BG_MOTION -> if (slots.backdrop == 0) "底纹当前为「无」：缓移驱动底纹图案，切到横线 / 田垄 / 复相后移动立即可见" else null
    TtAxis.TRAIL -> if (slots.tess !in listOf(2, 3)) null else null
    else -> null
}

// ── 全部速览：LazyColumn 逐轴紧凑实样胶片，点样张即改、点轴头切进单轴精调 ──
@Composable
private fun AllAxesOverview(
    slots: TtSlots,
    shownAxes: List<Int>,
    onPick: (Int, Int) -> Unit,
    onFocusAxis: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 13.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(shownAxes, key = { it }) { axis ->
            key(axis) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(t.cardAlt.copy(alpha = 0.45f))
                        .padding(8.dp),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onFocusAxis(axis) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(TtAxis.names[axis], fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = t.ink)
                        if (TtAxis.parentOf(axis) >= 0) {
                            Spacer(Modifier.width(5.dp))
                            Text("子项", fontSize = 9.5.sp, color = t.inkFaint)
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            TtAxis.options[axis][slots.axisValue(axis).coerceIn(0, TtAxis.options[axis].lastIndex)],
                            fontSize = 11.sp,
                            color = t.brick,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("›", fontSize = 12.sp, color = t.inkFaint)
                    }
                    Spacer(Modifier.height(5.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(TtAxis.options[axis].size, key = { it }) { v ->
                            val on = slots.axisValue(axis) == v
                            Column(
                                Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (on) t.paper else t.card)
                                    .border(
                                        if (on) 1.5.dp else 0.75.dp,
                                        if (on) t.primary else t.outline.copy(alpha = 0.4f),
                                        RoundedCornerShape(7.dp),
                                    )
                                    .clickable { onPick(axis, v) }
                                    .padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.heightIn(min = 26.dp, max = sampleHeightOf(axis)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    TtAxisSample(axis = axis, value = v, slots = slots, big = false)
                                }
                                Text(
                                    TtAxis.options[axis][v],
                                    fontSize = 9.5.sp,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    color = if (on) t.ink else t.inkSoft,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
