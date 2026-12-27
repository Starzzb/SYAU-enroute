package cn.dkarbon.enroute.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import androidx.compose.ui.platform.LocalContext
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.timetable.ttPaperTintColor
import cn.dkarbon.enroute.ui.settings.TtSlotsSample

/** B 方案工作台抽屉三档吸附：收起（只看组件与轴胶囊）/ 半屏（单轴大画廊）/ 展开（大画廊 + 速览） */
private enum class WorkbenchSnap(val fraction: Float, val label: String) {
    LOW(0.25f, "收起"),
    HALF(0.55f, "半屏"),
    FULL(0.82f, "展开"),
}

private enum class WorkbenchTab(val label: String) {
    AXIS("按轴精调"),
    QUICK("外观预设"),
    ALL("全部"),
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
@OptIn(ExperimentalLayoutApi::class)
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
    val tab = runCatching { WorkbenchTab.valueOf(tabName) }.getOrDefault(WorkbenchTab.AXIS)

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

    Column(
        modifier
            .fillMaxSize()
            .background(t.paper),
    ) {
        // ── 独立固定顶栏：永不与预览或抽屉重叠；返回与恢复默认常驻右上 ──
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(t.paper)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                    .clickable { (onBack ?: { vm.setTtDrawerOpen(false) })() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = t.ink, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(4.dp))
            Text("课程表卡片", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = t.ink)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(t.cardAlt)
                    .clickable {
                        focusAxis = 0
                        vm.resetCardSettings()
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("恢复默认", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.ink)
            }
        }
        Box(Modifier.fillMaxWidth().height(0.75.dp).background(t.rule.copy(alpha = 0.6f)))

        BoxWithConstraints(
            Modifier.fillMaxWidth().weight(1f).background(ttPaperTintColor(ui.ttCardPaperTint, t.isDark, t.paper)),
        ) {
            val totalH = maxHeight
            val totalPx = with(LocalDensity.current) { totalH.toPx() }
            val scope = rememberCoroutineScope()
            val minHpx = totalPx * 0.20f
            val maxHpx = totalPx * 0.86f
            var heightPx by remember(totalPx) { mutableFloatStateOf(totalPx * snap.fraction) }
            val animJob = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

            fun animateSheetTo(targetPx: Float, durationMs: Int = 180) {
                animJob.value?.cancel()
                val startPx = heightPx
                if (kotlin.math.abs(startPx - targetPx) < 0.5f) {
                    heightPx = targetPx
                    return
                }
                animJob.value = scope.launch {
                    val anim = Animatable(startPx)
                    anim.animateTo(targetPx.coerceIn(minHpx, maxHpx), tween(durationMs)) {
                        heightPx = value
                    }
                    heightPx = targetPx.coerceIn(minHpx, maxHpx)
                }
            }

            LaunchedEffect(snap, totalPx) {
                if (!isDragRef.value) animateSheetTo(totalPx * snap.fraction, 220)
            }
            val currentH: Dp = with(LocalDensity.current) { heightPx.toDp() }

            // ── 上半区：流式实时预览（占抽屉上方全部空间，严格夹在顶栏与抽屉之间）──
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .height((totalH - currentH).coerceAtLeast(96.dp))
                    .clipToBounds(),
            ) {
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

            // ── 下层：底部工作台抽屉（钉在 BottomCenter，高度自由拖停）──
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(currentH)
                    .clip(sheetShape)
                    .background(t.paper)
                    .border(1.dp, t.outline.copy(alpha = 0.45f), sheetShape),
            ) {
                Column(Modifier.fillMaxSize()) {
                    // 把手（40dp 触区，保留已验证的窗口坐标拖拽逻辑）
                    val handleBoxOriginY = remember { mutableFloatStateOf(0f) }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .onGloballyPositioned { handleBoxOriginY.floatValue = it.positionInWindow().y }
                            .testTag("WorkbenchDragHandle")
                            .pointerInput(totalPx, minHpx, maxHpx) {
                                val velocityTracker = VelocityTracker()
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    animJob.value?.cancel()
                                    isDragRef.value = true
                                    velocityTracker.resetTracking()
                                    val startWinY = down.position.y + handleBoxOriginY.floatValue
                                    var lastWinY = startWinY
                                    velocityTracker.addPosition(down.uptimeMillis, Offset(0f, startWinY))
                                    val startHeightPx = heightPx
                                    var dragging = false
                                    val pointerId = down.id
                                    val touchSlop = viewConfiguration.touchSlop
                                    while (true) {
                                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Main)
                                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                        if (!change.pressed) break
                                        val curWinY = change.position.y + handleBoxOriginY.floatValue
                                        val totalDy = curWinY - startWinY
                                        if (!dragging) {
                                            if (kotlin.math.abs(totalDy) >= touchSlop) {
                                                dragging = true
                                                val compensated = if (totalDy < 0) totalDy + touchSlop else totalDy - touchSlop
                                                heightPx = (startHeightPx - compensated).coerceIn(minHpx, maxHpx)
                                                change.consume()
                                            }
                                        } else {
                                            val dyWin = curWinY - lastWinY
                                            heightPx = (heightPx - dyWin).coerceIn(minHpx, maxHpx)
                                            change.consume()
                                        }
                                        lastWinY = curWinY
                                        velocityTracker.addPosition(change.uptimeMillis, Offset(0f, curWinY))
                                    }
                                    val releaseH = heightPx
                                    val vy = velocityTracker.calculateVelocity().y
                                    isDragRef.value = false
                                    val settleTarget = workbenchSettleTarget(releaseH, vy, totalPx)
                                    animateSheetTo(settleTarget, 150)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(t.primary.copy(alpha = 0.8f)))
                            Spacer(Modifier.height(6.dp))
                            Box(
                                Modifier
                                    .size(width = 40.dp, height = 4.5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(t.inkFaint.copy(alpha = 0.6f)),
                            )
                        }
                    }

                    // 主控制行：左三段模式切换（按轴精调 / 外观预设 / 全部）+ 右三档小胶囊（清爽分区）
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(t.cardAlt)
                                .padding(2.dp),
                        ) {
                            WorkbenchTab.values().forEach { tb ->
                                val on = tab == tb
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (on) t.ink else Color.Transparent)
                                        .clickable { tabName = tb.name }
                                        .padding(horizontal = 11.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        tb.label,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                        color = if (on) t.paper else t.inkSoft,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        WorkbenchSnap.values().forEach { s ->
                            val on = snap == s
                            Box(
                                Modifier
                                    .padding(start = 4.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (on) t.card else Color.Transparent)
                                    .border(1.dp, if (on) t.ink else t.rule.copy(alpha = 0.6f), RoundedCornerShape(7.dp))
                                    .clickable {
                                        isDragRef.value = false
                                        if (snapName != s.name) snapName = s.name else animateSheetTo(totalPx * s.fraction, 200)
                                    }
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    s.label,
                                    fontSize = 10.sp,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    color = if (on) t.ink else t.inkFaint,
                                )
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(0.75.dp).background(t.rule.copy(alpha = 0.45f)))

                    // 主体：单轴与外观预设内部自管纵向滚动；全部速览用 LazyColumn
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        when (tab) {
                            WorkbenchTab.QUICK -> AppearancePresetPanel(
                                ui = ui,
                                vm = vm,
                                slots = slots,
                                modifier = Modifier.fillMaxSize(),
                            )
                            WorkbenchTab.AXIS -> SingleAxisPanel(
                                slots = slots,
                                shownAxes = shownAxes,
                                focusAxis = if (focusAxis in shownAxes) focusAxis else (shownAxes.firstOrNull() ?: 0),
                                onFocusAxis = { focusAxis = it },
                                onPick = { axis, value -> vm.setTtOverride(axis, value) },
                                modifier = Modifier.fillMaxSize(),
                            )
                            WorkbenchTab.ALL -> AllAxesOverview(
                                slots = slots,
                                shownAxes = shownAxes,
                                onPick = { axis, value -> vm.setTtOverride(axis, value) },
                                onFocusAxis = { axis ->
                                    focusAxis = axis
                                    tabName = WorkbenchTab.AXIS.name
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    // 底部状态条：当前预设 + 已调轴数
                    val presetSlots = TtPresets.of(ui.ttPreset).slots
                    val touched = (0 until TtAxis.sizes.size).count { slots.axisValue(it) != presetSlots.axisValue(it) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${TtPresets.of(ui.ttPreset).label} · " + if (touched > 0) "已调 $touched 轴" else "预设原样",
                            fontSize = 10.5.sp,
                            color = t.inkFaint,
                        )
                        Spacer(Modifier.weight(1f))
                        Text("已调 $touched / ${TtAxis.sizes.size} 轴", fontSize = 10.sp, color = t.inkFaint)
                    }
                }
            }
        }
    }
}

// ───────────────────────── 外观预设面板（分组卡片，不堆横排胶囊）─────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearancePresetPanel(
    ui: AppState,
    vm: TimetableViewModel,
    slots: TtSlots,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    // 外部预设码输入框：点「导出当前」会把当前整套参数写成可读的 key=value 码填进来供主人改
    var codeInput by rememberSaveable { mutableStateOf("") }
    var codeMsg by remember { mutableStateOf("") }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text("内置风格预设 · 12 套", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = t.inkFaint, modifier = Modifier.padding(vertical = 4.dp))
        // 12 套预设：每行 3 张「带实样缩略图」的卡，图案差异直接看得见
        TtPresets.ALL.chunked(3).forEach { rowItems ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { preset ->
                    val idx = TtPresets.ALL.indexOf(preset)
                    val on = ui.ttPreset == idx
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (on) t.ink else t.card)
                            .border(1.dp, if (on) t.ink else t.rule.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                            .clickable {
                                codeMsg = ""
                                vm.setTtPreset(idx)
                            }
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // 预设实样：直接渲染该套槽位的一个真课格缩略，形状/装饰/质地/底色全在
                        Box(
                            Modifier
                                .size(width = 54.dp, height = 40.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (on) t.paper.copy(alpha = 0.92f) else t.paper),
                            contentAlignment = Alignment.Center,
                        ) {
                            TtSlotsSample(preset.slots)
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            preset.label,
                            fontSize = 12.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            color = if (on) t.paper else t.ink,
                        )
                    }
                }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        // 当前选中预设的一句话性格说明
        Text(
            TtPresets.of(ui.ttPreset).note,
            fontSize = 10.5.sp,
            color = t.inkFaint,
            modifier = Modifier.padding(bottom = 8.dp),
        )

        Spacer(Modifier.height(4.dp))
        Text("外部预设 · 自定义码", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = t.inkFaint, modifier = Modifier.padding(vertical = 4.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(t.card)
                .border(1.dp, t.rule.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                "码格式：enr1 shape=6 decor=7 tex=1 …（16 个键=值，缺省键取默认，越界自动收档）",
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = t.inkFaint,
                modifier = Modifier.padding(bottom = 8.dp),
            )

            // 已保存的「我的样式」：一键套用或删除
            if (ui.customTtPresetCode.isNotBlank()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(t.primary.copy(alpha = 0.10f))
                        .border(1.dp, t.primary.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier.weight(1f).clickable {
                            val ok = vm.applyCustomTtPresetCode(ui.customTtPresetCode)
                            codeMsg = if (ok) "已套用保存的「我的样式」" else "保存的预设码无法解析"
                        },
                    ) {
                        Text("我的样式（已保存）", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = t.ink)
                        Text("点这里套用到课表", fontSize = 10.sp, color = t.inkFaint)
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .clickable { vm.clearCustomPresetCode(); codeMsg = "已删除保存的外部预设" }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("删除", fontSize = 11.sp, color = t.brick)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            androidx.compose.material3.OutlinedTextField(
                value = codeInput,
                onValueChange = { codeInput = it; codeMsg = "" },
                modifier = Modifier.fillMaxWidth(),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = t.ink, fontFamily = NumericFont),
                minLines = 2,
                maxLines = 4,
                placeholder = { Text("粘贴 enr1 预设码，或点下方「导出当前」后改键值", fontSize = 11.sp) },
            )
            if (codeMsg.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(codeMsg, fontSize = 10.5.sp, color = if (codeMsg.startsWith("已") || codeMsg.startsWith("已复制")) t.olive else t.brick)
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PresetMiniButton("应用码") {
                    val ok = vm.applyCustomTtPresetCode(codeInput)
                    codeMsg = if (ok) "已应用外部预设码" else "码无法识别：需以 enr1 开头并含 key=value"
                }
                PresetMiniButton("导出当前") {
                    codeInput = vm.exportCustomTtPresetCode()
                    codeMsg = "已导出当前 16 轴取值，可直接改数字再点「应用码」"
                }
                PresetMiniButton("复制码") {
                    val text = if (codeInput.isBlank()) vm.exportCustomTtPresetCode() else codeInput
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
                    codeMsg = "已复制到剪贴板"
                }
                PresetMiniButton("存为我的预设", primary = true) {
                    vm.saveCurrentAsCustomPreset()
                    codeInput = vm.exportCustomTtPresetCode()
                    codeMsg = "已把当前样式保存为「我的样式」"
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("底纸与版式", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = t.inkFaint, modifier = Modifier.padding(vertical = 4.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(t.card)
                .border(1.dp, t.rule.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("底纸", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.width(42.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val tintNames = listOf("默认纸", "暖白", "雾青", "赭石")
                    val tintColors = listOf(Color(0xFFF5F2EC), Color(0xFFF4EFE6), Color(0xFFE9F0F0), Color(0xFFF3EDE2))
                    tintNames.forEachIndexed { i, name ->
                        val on = ui.ttCardPaperTint == i
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (on) t.primary.copy(alpha = 0.12f) else t.cardAlt)
                                .border(if (on) 1.dp else 0.dp, if (on) t.ink else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable { vm.setTtCardPaperTint(i) }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(tintColors[i]).border(0.75.dp, t.rule, CircleShape))
                            Spacer(Modifier.width(4.dp))
                            Text(name, fontSize = 10.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) t.ink else t.inkSoft)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("版式", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.width(42.dp))
                Row(Modifier.clip(RoundedCornerShape(8.dp)).background(t.cardAlt).padding(2.dp)) {
                    listOf("纸卡" to false, "账页" to true).forEach { (label, isLedger) ->
                        val on = (ui.ttCardLayout == 1) == isLedger
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (on) t.ink else Color.Transparent)
                                .clickable { vm.setCardLayoutPreset(ledger = isLedger) }
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) t.paper else t.inkSoft)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("细节开关", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = t.inkFaint, modifier = Modifier.padding(vertical = 4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        ) {
            data class Sw(val label: String, val on: Boolean, val toggle: () -> Unit)
            val items = listOf(
                Sw("书脊", slots.decor == 1) { vm.setTtCardSpine(slots.decor != 1) },
                Sw("侵蚀", slots.erosion != 0) { vm.setTtCardErode(slots.erosion == 0) },
                Sw("小幽灵", ui.ttCardGhost) { vm.setTtCardGhost(!ui.ttCardGhost) },
                Sw("食物", ui.ttCardFood) { vm.setTtCardFood(!ui.ttCardFood) },
                Sw("当前描边", ui.ttCardNowRing) { vm.setTtCardNowRing(!ui.ttCardNowRing) },
            )
            items.forEach { item ->
                Row(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (item.on) t.card else t.cardAlt)
                        .border(1.dp, if (item.on) t.olive else t.rule.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .clickable { item.toggle() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier.size(7.dp).clip(CircleShape)
                            .background(if (item.on) t.olive else t.inkFaint.copy(alpha = 0.4f)),
                    )
                    Text(
                        item.label,
                        fontSize = 11.5.sp,
                        fontWeight = if (item.on) FontWeight.Bold else FontWeight.Normal,
                        color = if (item.on) t.ink else t.inkFaint,
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetMiniButton(text: String, primary: Boolean = false, onClick: () -> Unit) {
    val t = InkTokens.current
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (primary) t.ink else t.cardAlt)
            .border(1.dp, if (primary) t.ink else t.rule.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(text, fontSize = 11.sp, fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium, color = if (primary) t.paper else t.ink)
    }
}

private fun conflictNoteFor(axis: Int, opts: Array<String>, slots: TtSlots): String? = when (axis) {    TtAxis.META -> if (slots.badge == 2) "当前角标为「斜纹带」；选其它字段会自动把角标改为「无」，保证字段立即生效" else null
    TtAxis.BADGE -> if (slots.decor == 3 && opts.size > 1) "「折角」与装饰「角点」互斥；选折角会自动关闭角点" else null
    TtAxis.BG_MOTION -> if (slots.backdrop == 0) "底纹当前为「无」：缓移驱动底纹图案，切到横线 / 田垄 / 复相后移动立即可见" else null
    else -> null
}

// ───────────────────────── 单轴精调面板（轴选择 + 3列换行样张，不重复三处切轴控件）─────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingleAxisPanel(
    slots: TtSlots,
    shownAxes: List<Int>,
    focusAxis: Int,
    onFocusAxis: (Int) -> Unit,
    onPick: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val safeAxis = if (focusAxis in shownAxes) focusAxis else shownAxes.firstOrNull() ?: 0
    val opts = TtAxis.options[safeAxis]
    val cur = slots.axisValue(safeAxis).coerceIn(0, opts.lastIndex)

    Column(modifier.fillMaxSize()) {
        // 上半：紧凑可换行轴选择胶囊（只放轴名 + 当前短值，选中态墨色块）
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            shownAxes.forEach { axis ->
                val on = axis == safeAxis
                val child = TtAxis.parentOf(axis) >= 0
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (on) t.ink else t.cardAlt)
                        .clickable { onFocusAxis(axis) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        (if (child) "└" else "") + TtAxis.names[axis],
                        fontSize = 11.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        color = if (on) t.paper else t.inkSoft,
                    )
                    Text(
                        TtAxis.options[axis][slots.axisValue(axis).coerceIn(0, TtAxis.options[axis].lastIndex)],
                        fontSize = 9.5.sp,
                        color = if (on) t.paper.copy(alpha = 0.75f) else t.inkFaint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 52.dp),
                    )
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(0.75.dp).background(t.rule.copy(alpha = 0.4f)).padding(horizontal = 14.dp))

        // 下半：当前轴样张（每行 3 个固定网格，纵向往下滑，不用横滑）
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                Text(TtAxis.names[safeAxis], fontSize = 14.sp, fontWeight = FontWeight.Bold, color = t.ink)
                Spacer(Modifier.width(8.dp))
                Text(opts[cur], fontSize = 12.sp, fontWeight = FontWeight.Bold, color = t.brick)
                Spacer(Modifier.weight(1f))
                Text("${opts.size} 个选项 · 点选即改", fontSize = 10.sp, color = t.inkFaint)
            }

            val conflictNote = conflictNoteFor(safeAxis, opts, slots)
            if (conflictNote != null) {
                Text(conflictNote, fontSize = 10.sp, color = t.inkFaint, lineHeight = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
            }

            opts.indices.toList().chunked(3).forEach { rowVals ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    rowVals.forEach { v ->
                        val on = cur == v
                        val sampleH = (gallerySampleH(safeAxis) * 1.05f).coerceIn(78.dp, 122.dp)
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (on) t.primary.copy(alpha = 0.05f) else t.card)
                                .border(if (on) 2.dp else 1.dp, if (on) t.primary else t.rule.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                .clickable { onPick(safeAxis, v) }
                                .padding(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BoxWithConstraints(
                                Modifier
                                    .fillMaxWidth()
                                    .height(sampleH)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(ttPaperTintColor(0, t.isDark, t.paper)),
                                contentAlignment = Alignment.Center,
                            ) {
                                val sc = minOf(1f, maxWidth / gallerySampleW(safeAxis), maxHeight / gallerySampleH(safeAxis)).coerceAtLeast(0.35f)
                                Box(
                                    Modifier
                                        .size(gallerySampleW(safeAxis) * sc, gallerySampleH(safeAxis) * sc)
                                        .graphicsLayer { scaleX = sc; scaleY = sc },
                                ) {
                                    TtAxisSample(axis = safeAxis, value = v, slots = slots, big = true)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                opts[v] + if (on) " ✓" else "",
                                fontSize = 11.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                color = if (on) t.ink else t.inkSoft,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(3 - rowVals.size) { Spacer(Modifier.weight(1f)) }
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
    tex = ui.ttOvTex,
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
    TtAxis.TEX -> ui.ttOvTex
    else -> -1
}

// ── 预设胶囊带（八套风格一次写 15 轴）──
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


// ───────────────────────── 工作台抽屉拖拽纯逻辑（单测锁定）─────────────────────────

internal val WORKBENCH_PRESET_FRACTIONS = floatArrayOf(0.25f, 0.55f, 0.82f)

internal fun workbenchNearestPresetFraction(fraction: Float): Float =
    WORKBENCH_PRESET_FRACTIONS.minByOrNull { kotlin.math.abs(it - fraction) } ?: 0.55f

/**
 * 计算抽屉松手后的目标像素高度。
 * 规则：
 * - 甩动速度够快（向上速度 > 1100px/s 表示往上甩，向下反之）且未出边界：向甩动方向最近档吸附；
 * - 否则看当前位置是否落在某档 ±4% 容差内：在容差内微吸附，容差外**原地自由停位**；
 * - 无论哪条分支，返回结果相对松手位置的变化幅度有界，**绝不回到拖拽起点**。
 */
internal fun workbenchSettleTarget(
    releaseHeightPx: Float,
    velocityY: Float,
    totalPx: Float,
    minFraction: Float = 0.20f,
    maxFraction: Float = 0.86f,
): Float {
    if (totalPx <= 0f) return releaseHeightPx
    val minH = totalPx * minFraction
    val maxH = totalPx * maxFraction
    val clamped = releaseHeightPx.coerceIn(minH, maxH)
    val fraction = clamped / totalPx

    // 快速甩动：优先落到甩动方向上的下/上一档，或保持当前趋势档
    if (velocityY <= -1100f) {
        // 往上甩：抽屉变高，找比当前档更高一档（若已接近顶档则到 FULL）
        val higher = WORKBENCH_PRESET_FRACTIONS.firstOrNull { it * totalPx > clamped + totalPx * 0.03f }
            ?: WORKBENCH_PRESET_FRACTIONS.last()
        return (higher * totalPx).coerceIn(minH, maxH)
    }
    if (velocityY >= 1100f) {
        // 往下甩：抽屉变矮，找比当前档更低一档
        val lower = WORKBENCH_PRESET_FRACTIONS.lastOrNull { it * totalPx < clamped - totalPx * 0.03f }
            ?: WORKBENCH_PRESET_FRACTIONS.first()
        return (lower * totalPx).coerceIn(minH, maxH)
    }

    // 慢速/松手：靠近档位 4% 容差内微吸附，否则原地停（不再强制吸附回最近档导致大跨度回拉）
    val nearest = WORKBENCH_PRESET_FRACTIONS.minByOrNull { kotlin.math.abs(it - fraction) }
    if (nearest != null && kotlin.math.abs(nearest - fraction) <= 0.04f) {
        return (nearest * totalPx).coerceIn(minH, maxH)
    }
    return clamped
}

