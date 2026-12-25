package cn.dkarbon.enroute.ui.user

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.library.SeatArea
import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.SeatMapTone
import cn.dkarbon.enroute.ui.kit.InkTinyLoader
import cn.dkarbon.enroute.ui.theme.InkTokens
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

/**
 * 方案 B（全幅沉浸图面 + 底部抽屉）的「选座」主舞台。
 *
 * 与旧 LazyColumn 长表单的区别：
 * - 座位图是首屏主角（顶部只留薄顶栏、微索引页签、悬浮条件胶囊和左侧楼层窄轨）；
 * - 条件、规则、区域只在底部浮层里改，不在主舞台常驻占据半屏；
 * - 底部抽屉内「现场预约」与「定时抢座」是两套独立内容，不共用主按钮、不混排说明。
 */
@Composable
internal fun LibrarySeatImmersiveView(
    ui: LibraryUiState,
    vm: LibrarySeatsViewModel,
    onOpenTimedSeat: (() -> Unit)?,
    onSelectTab: (LibraryTab) -> Unit,
) {
    val t = InkTokens.current
    val context = LocalContext.current
    var dockMode by rememberSaveable { mutableStateOf("manual") } // manual | timed
    var showConditionSheet by remember { mutableStateOf(false) }
    var showAreaSheet by remember { mutableStateOf(false) }
    var showLegend by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    var dragExtraDp by remember { mutableStateOf(0f) }
    var draggingDock by remember { mutableStateOf(false) }
    // 抽屉展开时基础高度，拖动把手额外增加（0~180dp）连续调节；收起把手时回到 0
    var dockExpandDp by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0f) }
    val dockExtraAnim by animateDpAsState(
        targetValue = if (draggingDock) (dockExpandDp + dragExtraDp).coerceIn(0f, 220f).dp else dockExpandDp.dp,
        animationSpec = tween(180),
        label = "libraryDockExtraH",
    )

    // 从建筑物名称里提取紧凑楼层轨标签，如「图书馆二楼」→「2F」或原名前两字
    val buildings = ui.overview?.buildings.orEmpty()
    val currentBuilding = buildings.firstOrNull { b -> b.areas.any { it.id == ui.areaId } }
        ?: buildings.firstOrNull()
    fun shortFloorName(raw: String): String {
        val cn = mapOf('一' to "1", '二' to "2", '两' to "2", '三' to "3", '四' to "4", '五' to "5", '六' to "6")
        for ((k, v) in cn) if (raw.contains(k)) return "${v}F"
        val digits = raw.filter { it.isDigit() }.take(2)
        return if (digits.isNotEmpty()) "${digits}F" else raw.take(2)
    }

    Column(Modifier.fillMaxSize().background(t.paper)) {
        // ── 薄顶栏（46–52dp）：眉题 + 当前区域 + 余座徽章 + 连接点 + 刷新 ──
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("图书馆座位", fontSize = 10.sp, color = t.inkFaint)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        ui.areaName.ifBlank { "选择区域" },
                        fontSize = 16.sp, fontWeight = FontWeight.Bold, color = t.ink, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { showAreaSheet = true },
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("▾", fontSize = 11.sp, color = t.inkSoft,
                        modifier = Modifier.clickable { showAreaSheet = true }.padding(2.dp))
                }
            }
            // 余座徽章：当前区域 remainCount（没有则全馆余座）
            val areaObj = currentBuilding?.areas?.firstOrNull { it.id == ui.areaId }
            val remain = areaObj?.remain ?: ui.overview?.available
            if (remain != null) {
                Box(
                    Modifier.clip(RoundedCornerShape(20.dp)).background(t.cardAlt).padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text("空 $remain", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.inkSoft)
                }
                Spacer(Modifier.width(6.dp))
            }
            Box(Modifier.size(7.dp).clip(CircleShape).background(when {
                ui.sessionUsable -> t.olive
                ui.sessionConnecting -> t.amber
                else -> t.inkFaint
            }))
            Spacer(Modifier.width(10.dp))
            Text(
                if (ui.areaLoading) "…" else "↻",
                fontSize = 18.sp, color = t.ink,
                modifier = Modifier.clip(CircleShape).clickable(enabled = !ui.areaLoading) { vm.refreshArea() }.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }

        // ── 6 个微索引页签（文字 + 2dp 短横线，28–34dp 高，不带胶囊底）──
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val primaryTabs = listOf(LibraryTab.Seats, LibraryTab.TimedSeat, LibraryTab.Reservations, LibraryTab.Credits, LibraryTab.More)
            primaryTabs.forEach { tab ->
                val active = ui.tab == tab || (tab == LibraryTab.More && ui.tab in listOf(LibraryTab.Help, LibraryTab.Feedback, LibraryTab.About))
                Column(
                    Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(6.dp)).clickable { onSelectTab(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        tab.label, fontSize = 11.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) t.ink else t.inkFaint,
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.width(14.dp).height(2.dp).background(if (active) t.ink else Color.Transparent))
                }
            }
        }

        // ── 图面主舞台 + 底部吸附抽屉 ──
        Box(Modifier.fillMaxWidth().weight(1f)) {
            // 座位图全幅铺底（可纵向滚动以容纳完整区域图）
            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 46.dp, end = 8.dp, top = 54.dp, bottom = if (dockMode == "timed") 16.dp else 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 当前楼层下的区域小胶囊横排（紧凑，不占块）
                if (currentBuilding != null && currentBuilding.areas.size > 1) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        currentBuilding.areas.forEach { a ->
                            val sel = a.id == ui.areaId
                            Row(
                                Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) t.ink else t.cardAlt.copy(alpha = 0.7f))
                                    .clickable { vm.selectArea(a.id, a.name) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    a.name.replace("图书馆", "").take(4),
                                    fontSize = 10.5.sp,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (sel) t.paper else t.inkSoft,
                                    maxLines = 1,
                                )
                                a.remain?.let { r ->
                                    Spacer(Modifier.width(3.dp))
                                    Text("$r", fontSize = 9.5.sp, color = if (sel) t.paper.copy(alpha = 0.8f) else t.inkFaint)
                                }
                            }
                        }
                    }
                }

                when {
                    ui.areaLoading -> Row(
                        Modifier.fillMaxWidth().height(260.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        InkTinyLoader()
                        Spacer(Modifier.width(10.dp))
                        Text("正在读取实时座位…", fontSize = 12.sp, color = t.inkFaint)
                    }
                    ui.areaMsg.isNotBlank() && ui.boardSeats.isEmpty() -> Column(
                        Modifier.fillMaxWidth().height(260.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(ui.areaMsg, fontSize = 12.sp, color = if (ui.sessionUsable) t.inkSoft else t.brick)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "重试", fontSize = 12.sp, color = t.ink,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(t.cardAlt).clickable(onClick = vm::refreshArea).padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                    ui.boardSeats.isNotEmpty() -> {
                        val artwork = when {
                            ui.seatBackground != null -> LibrarySeatBackground.Ready(ui.seatBackground)
                            ui.seatBackgroundLoading -> LibrarySeatBackground.Loading()
                            else -> LibrarySeatBackground.Absent
                        }
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.key.copy(alpha = 0.45f)),
                        ) {
                            LibrarySeatMap(
                                seats = ui.boardSeats,
                                selectedIds = ui.selectedSeats.map { it.id }.toSet(),
                                selectedOrder = ui.selectedSeats.map { it.id },
                                background = artwork,
                                onToggle = vm::toggleCandidate,
                                canSelect = { it.candidateSelectable },
                                modifier = Modifier.fillMaxWidth().padding(6.dp),
                            )
                        }
                    }
                    else -> Box(
                        Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(14.dp)).background(t.key.copy(alpha = 0.4f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(if (ui.overview == null && !ui.homeLoading) ui.homeMsg.ifBlank { "场馆信息暂缺" } else "正在准备座位图…", fontSize = 12.sp, color = t.inkFaint)
                    }
                }

                // 一行精简图例（不写字段解释段落）
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LegendDot(t.olive, "空闲")
                    LegendDot(t.amber, "暂离/半空闲")
                    LegendDot(t.amber.copy(alpha = 0.45f), "占用")
                    LegendDot(t.inkFaint.copy(alpha = 0.4f), "不可选")
                    LegendDot(t.ink, "已选 ${ui.selectedSeats.size}")
                }
                if (slotHintLine(ui).isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(slotHintLine(ui), fontSize = 10.sp, color = if (ui.slotReason.isNotBlank()) t.brick else t.inkFaint, lineHeight = 15.sp)
                }
            }

            // 顶部悬浮条件胶囊（浮在座位图上方）
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .padding(start = 54.dp, end = 10.dp, top = 2.dp)
                    .shadow(4.dp, RoundedCornerShape(22.dp), clip = false)
                    .clip(RoundedCornerShape(22.dp)).background(t.paper)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    conditionDateText(ui.date),
                    fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = t.ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1.05f).clip(RoundedCornerShape(14.dp)).clickable { showConditionSheet = true }.padding(horizontal = 6.dp, vertical = 6.dp),
                )
                Box(Modifier.width(1.dp).height(14.dp).background(t.rule.copy(alpha = 0.4f)))
                Text(
                    "${fmtHm(ui.beginMinutes)}–${fmtHm(ui.endMinutes)}",
                    fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = t.ink,
                    maxLines = 1,
                    modifier = Modifier.weight(1.15f).clip(RoundedCornerShape(14.dp)).clickable { showConditionSheet = true }.padding(horizontal = 6.dp, vertical = 6.dp),
                )
                Box(Modifier.width(1.dp).height(14.dp).background(t.rule.copy(alpha = 0.4f)))
                Text(
                    "条件", fontSize = 11.sp, color = t.inkSoft,
                    modifier = Modifier.weight(0.55f).clip(RoundedCornerShape(14.dp)).clickable { showConditionSheet = true }.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }

            // 左侧楼层窄轨（2F–5F 窄圆片）
            if (buildings.isNotEmpty()) {
                Column(
                    Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 62.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    buildings.forEach { b ->
                        val sel = currentBuilding?.id == b.id
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (sel) t.ink else t.paper)
                                .border(1.dp, if (sel) t.ink else t.rule.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .clickable {
                                    val first = b.areas.firstOrNull()
                                    if (first != null && b.id != currentBuilding?.id) vm.selectArea(first.id, first.name)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                shortFloorName(b.name),
                                fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                color = if (sel) t.paper else t.inkSoft,
                            )
                        }
                    }
                }
            }
        }

        // ── 底部吸附抽屉（不属于 LazyColumn，常驻贴底；可展开半抽屉）──
        Column(
            Modifier.fillMaxWidth()
                .shadow(10.dp, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp), clip = false)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(t.paper),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(Unit) {
                        var accPx = 0f
                        detectVerticalDragGestures(
                            onDragStart = { accPx = 0f; draggingDock = true },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                accPx += dragAmount
                                dragExtraDp = -accPx / density.density
                            },
                            onDragEnd = {
                                val next = (dockExpandDp + dragExtraDp).coerceIn(0f, 220f)
                                dockExpandDp = next
                                dragExtraDp = 0f
                                draggingDock = false
                                vm.setSeatDockExpanded(next > 24f)
                            },
                            onDragCancel = { dragExtraDp = 0f; draggingDock = false },
                        )
                    }
                    .clickable {
                        val nextExpanded = !ui.seatDockExpanded
                        dockExpandDp = if (nextExpanded) 60f else 0f
                        vm.setSeatDockExpanded(nextExpanded)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(38.dp).height(4.5.dp).clip(CircleShape).background(t.inkFaint.copy(alpha = 0.45f)))
            }
            // 二级业务切换：现场预约 / 定时抢座（同一抽屉内切两套内容，不共用主按钮）
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(36.dp)
                    .clip(RoundedCornerShape(10.dp)).background(t.cardAlt).padding(3.dp),
            ) {
                listOf("manual" to "现场预约", "timed" to "定时抢座").forEach { (key, label) ->
                    val on = dockMode == key
                    Box(
                        Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(8.dp))
                            .background(if (on) t.ink else Color.Transparent)
                            .clickable {
                                dockMode = key
                                if (key == "manual") vm.setSeatDockExpanded(false)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label, fontSize = 12.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) t.paper else t.inkSoft,
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = dockMode == "manual",
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(120)),
            ) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    // 半展开：候选座位胶囊列表（可 × 移除，显示先后顺序）
                    if (ui.seatDockExpanded || dockExtraAnim > 4.dp) {
                        androidx.compose.foundation.layout.Box(
                            Modifier.fillMaxWidth().heightIn(min = 0.dp, max = (120.dp + dockExtraAnim))
                        ) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            if (ui.selectedSeats.isNotEmpty()) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ui.selectedSeats.forEachIndexed { i, seat ->
                                        Row(
                                            Modifier.clip(RoundedCornerShape(12.dp)).background(t.key).clickable { vm.toggleCandidate(seat) }.padding(horizontal = 9.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text("${i + 1} ${seat.displayLabel()}", fontSize = 11.sp, color = t.ink)
                                            Spacer(Modifier.width(4.dp))
                                            Text("×", fontSize = 12.sp, color = t.inkFaint)
                                        }
                                    }
                                }
                            } else {
                                Text("座位图按当前时段着色；点选空闲座位加入候选，按点击先后逐个尝试。", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(vertical = 6.dp))
                            }
                            if (ui.banner.isNotBlank()) {
                                Text(ui.banner, fontSize = 10.5.sp, color = t.brick, lineHeight = 15.sp, modifier = Modifier.padding(bottom = 4.dp))
                            }
                        }
                        }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            if (ui.selectedSeats.isEmpty()) vm.setSeatDockExpanded(true)
                            else vm.startQueue()
                        },
                        enabled = !ui.areaLoading && (ui.selectedSeats.isEmpty() || ui.slotReason.isBlank()),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = t.ink, contentColor = t.paper, disabledContainerColor = t.cardAlt, disabledContentColor = t.inkFaint),
                    ) {
                        Text(
                            when {
                                ui.selectedSeats.isEmpty() -> "先点选座位（当前 0 个候选）"
                                !ui.seatDockExpanded -> "已选 ${ui.selectedSeats.size} 个候选 · 去预约 →"
                                else -> "开始逐个预约（${ui.selectedSeats.size} 个候选）"
                            },
                            fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("按顺序逐个尝试 · 需手动输入验证码", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.weight(1f))
                        Text(
                            if (ui.seatDockExpanded) "收起 ▾" else "明细 ▴",
                            fontSize = 10.5.sp, color = t.inkSoft,
                            modifier = Modifier.clickable { vm.setSeatDockExpanded(!ui.seatDockExpanded) }.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = dockMode == "timed",
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(120)),
            ) {
                Column(
                    Modifier.fillMaxWidth().heightIn(min = (180.dp + dockExtraAnim), max = (360.dp + dockExtraAnim)).verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 定时抢座抽屉：只讲约哪天、几点执行、首选/备选多久、抢哪几个座
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("云端抢座计划", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.weight(1f))
                        Text(
                            "独立进度页 ›", fontSize = 11.sp, color = t.inkSoft,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                                vm.openTimedSeat()
                                onOpenTimedSeat?.invoke()
                            }.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }

                    // 执行时刻行（任意可选）
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LibraryTimeField("执行日期", ui.remoteRunDate.format(DateTimeFormatter.ofPattern("MM/dd")), Modifier.weight(1f)) {
                            val cal = Calendar.getInstance().apply { set(ui.remoteRunDate.year, ui.remoteRunDate.monthValue - 1, ui.remoteRunDate.dayOfMonth) }
                            val now = System.currentTimeMillis()
                            DatePickerDialog(
                                context, { _, y, m, d -> vm.setRemoteRunDate(LocalDate.of(y, m + 1, d)) },
                                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH),
                            ).apply {
                                datePicker.minDate = now - 1_000L
                                datePicker.maxDate = now + 7L * 24 * 60 * 60 * 1_000L
                            }.show()
                        }
                        val effectiveRunMin = runCatching {
                            val rdt = ui.remoteRunDate.atTime(ui.remoteRunMinutes / 60, ui.remoteRunMinutes % 60)
                            if (rdt.isAfter(java.time.LocalDateTime.now().plusMinutes(1))) ui.remoteRunMinutes
                            else {
                                val s = java.time.LocalDateTime.now().plusMinutes(3)
                                if (s.toLocalDate() == ui.remoteRunDate) s.hour * 60 + s.minute else ui.remoteRunMinutes
                            }
                        }.getOrDefault(ui.remoteRunMinutes)
                        LibraryTimeField("执行时刻（任意可选）", fmtHm(effectiveRunMin), Modifier.weight(1f)) {
                            TimePickerDialog(context, { _, h, m -> vm.setRemoteRunMinutes(h * 60 + m) }, effectiveRunMin / 60, effectiveRunMin % 60, true).show()
                        }
                    }

                    BackupSlotsEditor(ui = ui, vm = vm, compact = true)

                    Text(
                        "候选 ${ui.selectedSeats.size} 座：" + (ui.selectedSeats.joinToString(" → ") { it.displayLabel() }.ifBlank { "在上方座位图点选，或去独立页挑选" }),
                        fontSize = 11.sp, color = if (ui.selectedSeats.isEmpty()) t.brick else t.ink, lineHeight = 16.sp,
                    )
                    Text(
                        "登录态失效且勾选续登时自动重登；放号未开或网络抖动会在窗口内自动重试。",
                        fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp,
                    )
                    if (ui.remoteMsg.isNotBlank()) {
                        Text(ui.remoteMsg, fontSize = 10.5.sp, color = t.inkSoft, lineHeight = 15.sp)
                    }
                    Button(
                        onClick = vm::openRemoteConsentSheet,
                        enabled = !ui.remoteBusy,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = t.ink, contentColor = t.paper, disabledContainerColor = t.cardAlt, disabledContentColor = t.inkFaint),
                    ) {
                        Text("开始定时抢座", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    // 若从抽屉触发了「开始定时抢座」，同意授权浮层挂在 LibrarySeatsPage 根部（下面在 Page 层补渲染）
    if (ui.remoteDialogVisible && onOpenTimedSeat != null) {
        TimedSeatConsentDialog(ui = ui, vm = vm)
    }

    if (showConditionSheet) {
        LibraryConditionSheet(ui = ui, vm = vm, onDismiss = { showConditionSheet = false })
    }
    if (showAreaSheet) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showAreaSheet = false },
            containerColor = t.paper,
            title = { Text("选择场馆区域", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink) },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                    buildings.forEach { b ->
                        Text(b.name, fontSize = 12.sp, color = t.inkFaint, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                        FlowAreaRow(b.areas, ui.areaId) { area ->
                            vm.selectArea(area.id, area.name)
                            showAreaSheet = false
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    val t = InkTokens.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.sp, color = t.inkSoft, maxLines = 1)
    }
}

private fun conditionDateText(d: LocalDate): String {
    val today = LocalDate.now()
    val prefix = when (d) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        else -> ""
    }
    val s = d.format(DateTimeFormatter.ofPattern("MM/dd"))
    return if (prefix.isNotEmpty()) "$prefix $s" else s
}

private fun slotHintLine(ui: LibraryUiState): String = if (ui.slotReason.isNotBlank()) ui.slotReason else ""

@Composable
private fun FlowAreaRow(areas: List<SeatArea>, selectedId: Long?, onPick: (SeatArea) -> Unit) {
    val t = InkTokens.current
    areas.chunked(3).forEach { rowItems ->
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            rowItems.forEach { a ->
                val sel = a.id == selectedId
                Text(
                    a.name.replace("图书馆", ""),
                    fontSize = 11.sp, color = if (sel) t.paper else t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .background(if (sel) t.ink else t.cardAlt)
                        .clickable { onPick(a) }.padding(vertical = 9.dp, horizontal = 6.dp),
                )
            }
            repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** 条件浮层：日期（按门户可约窗口）、合法开始/结束点、区域与规则说明全收在这里 */
@Composable
private fun LibraryConditionSheet(ui: LibraryUiState, vm: LibrarySeatsViewModel, onDismiss: () -> Unit) {
    val t = InkTokens.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = t.paper,
        shape = RoundedCornerShape(20.dp),
        title = { Text("日期与预约时段", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 500.dp).verticalScroll(rememberScrollState())) {
                Text("可选日期（按门户规则计算，未开放日期不可选）", fontSize = 11.sp, color = t.inkFaint)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    vm.reservableDates().forEach { d ->
                        val sel = d == ui.date
                        Text(
                            conditionDateText(d),
                            fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) t.paper else t.ink,
                            modifier = Modifier.clip(RoundedCornerShape(9.dp))
                                .background(if (sel) t.ink else t.cardAlt)
                                .clickable { vm.selectDate(d) }.padding(horizontal = 11.dp, vertical = 8.dp),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("开始时间", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(bottom = 6.dp))
                TimeChipGrid(options = ui.slotPlan.startOptions, selected = ui.beginMinutes, onPick = { vm.setBeginMinutes(it) })
                Spacer(Modifier.height(10.dp))
                Text("结束时间", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(bottom = 6.dp))
                TimeChipGrid(options = ui.slotPlan.endOptions, selected = ui.endMinutes, onPick = { vm.setEndMinutes(it) })
                Spacer(Modifier.height(12.dp))
                val rule = ui.boardRule
                val summary = buildList {
                    if (!ui.boardOpenStart.isNullOrBlank() && !ui.boardOpenEnd.isNullOrBlank()) add("开馆 ${ui.boardOpenStart}–${ui.boardOpenEnd}")
                    rule?.minResvMinutes?.let { add("最短 ${fmtDuration(0, it)}") }
                    rule?.maxResvMinutes?.takeIf { it > 0 }?.let { add("最长 ${fmtDuration(0, it)}") }
                }.joinToString(" · ")
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.key.copy(alpha = 0.65f)).padding(10.dp)) {
                    Text(summary.ifBlank { "时段规则由门户实时下发" }, fontSize = 11.sp, color = t.inkSoft)
                }
                if (ui.slotReason.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(ui.slotReason, fontSize = 11.sp, color = t.brick)
                }
            }
        },
        confirmButton = {
            Text(
                "确定 ${conditionDateText(ui.date)} ${fmtHm(ui.beginMinutes)}–${fmtHm(ui.endMinutes)}",
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.paper,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(t.ink).clickable(onClick = onDismiss).padding(horizontal = 14.dp, vertical = 10.dp),
            )
        },
    )
}

@Composable
private fun TimeChipGrid(options: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    val t = InkTokens.current
    if (options.isEmpty()) {
        Text("当前日期没有可选时间点", fontSize = 11.sp, color = t.inkFaint)
        return
    }
    options.chunked(4).forEach { rowItems ->
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            rowItems.forEach { m ->
                val sel = m == selected
                Text(
                    fmtHm(m), fontSize = 11.5.sp, color = if (sel) t.paper else t.ink,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .background(if (sel) t.ink else t.cardAlt)
                        .clickable { onPick(m) }.padding(vertical = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private fun LibrarySeat.displayLabel(): String =
    label.ifBlank { devName.ifBlank { "#$id" } }
