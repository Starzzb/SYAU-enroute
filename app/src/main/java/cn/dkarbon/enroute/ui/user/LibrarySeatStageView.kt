package cn.dkarbon.enroute.ui.user

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.SeatMapTone
import cn.dkarbon.enroute.library.SeatMapFrame
import cn.dkarbon.enroute.library.fitSeatMapFrame
import cn.dkarbon.enroute.ui.kit.InkTinyLoader
import cn.dkarbon.enroute.ui.motion.enrRegisterTabSource
import cn.dkarbon.enroute.ui.theme.InkTokens
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 方案 A：大图主舞台 + 极简选座托盘（2026-12-25 主人选定）。
 *
 * 原则：
 * - 只保留外层「‹ 图书馆座位」顶栏，页内不再重复标题、不再叠 5 个一级页签；
 * - 楼层与分区合并成双层导航带；图面占据完整剩余高度，支持双指缩放与拖拽平移；
 * - 空闲可约座位用直觉鲜明的绿色，已占用/不可约用低对比浅灰弱化；
 * - 图下固定如实提示「仅为选座选项示意，不代表真实位置，真实位置日后推出」；
 * - 底部不做可拖抽屉、不混排「定时抢座」表单，只有候选托盘与一颗主按钮；定时抢座入口放条件行右侧。
 */
@Composable
internal fun LibrarySeatStageView(
    ui: LibraryUiState,
    vm: LibrarySeatsViewModel,
    onOpenTimedSeat: (() -> Unit)?,
) {
    val t = InkTokens.current
    var showConditionDialog by remember { mutableStateOf(false) }
    var showRecordsMenu by remember { mutableStateOf(false) }
    var showAreaDialog by remember { mutableStateOf(false) }

    val buildings = ui.overview?.buildings.orEmpty()
    val currentBuilding = buildings.firstOrNull { b -> b.areas.any { it.id == ui.areaId } }
        ?: buildings.firstOrNull()

    fun shortFloorName(raw: String): String {
        val cn = mapOf('一' to "1", '二' to "2", '两' to "2", '三' to "3", '四' to "4", '五' to "5", '六' to "6")
        for ((k, v) in cn) if (raw.contains(k)) return "${v}F"
        val digits = raw.filter { it.isDigit() }.take(2)
        return if (digits.isNotEmpty()) "${digits}F" else raw.take(2)
    }

    fun shortAreaName(raw: String): String =
        raw.replace("图书馆", "").trim().ifBlank { raw }

    Column(Modifier.fillMaxSize().background(t.paper)) {
        // ── 时段条件行：时段胶囊 + 定时抢座独立入口 + 记录与规则菜单 ──
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(t.card)
                    .border(1.dp, t.rule.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                    .clickable { showConditionDialog = true }
                    .padding(start = 10.dp, top = 7.dp, end = 10.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stageDateText(ui.date), fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.inkSoft)
                Spacer(Modifier.width(6.dp))
                Text("${fmtHm(ui.beginMinutes)}–${fmtHm(ui.endMinutes)}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = t.ink)
                Spacer(Modifier.width(3.dp))
                Text("▾", fontSize = 9.sp, color = t.inkFaint)
            }
            Box(
                Modifier
                    .enrRegisterTabSource("定时抢座", cn.dkarbon.enroute.ui.motion.LocalEnrTabAnchors.current)
                    .clip(RoundedCornerShape(9.dp))
                    .background(t.cardAlt)
                    .clickable {
                        if (onOpenTimedSeat != null) onOpenTimedSeat() else vm.openTimedSeat()
                    }
                    .padding(start = 9.dp, top = 7.dp, end = 9.dp, bottom = 7.dp),
            ) {
                Text(if (ui.remoteHasTicket) "抢座进度 ›" else "定时抢座 ›", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.ink)
            }
            Spacer(Modifier.weight(1f))
            Text(
                "记录与规则",
                fontSize = 11.sp,
                color = t.inkSoft,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showRecordsMenu = true }
                    .padding(start = 6.dp, top = 7.dp, end = 6.dp, bottom = 7.dp),
            )
        }

        if (ui.banner.isNotBlank()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, top = 0.dp, end = 14.dp, bottom = 4.dp)
                    .clip(RoundedCornerShape(9.dp)).background(t.cardAlt)
                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ui.banner, fontSize = 11.sp, color = t.brick, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "×", fontSize = 16.sp, color = t.inkFaint,
                    modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "关闭提示", onClick = vm::clearBanner).padding(horizontal = 8.dp),
                )
            }
        }

        // ── 楼层与分区双层导航带 ──
        Column(
            Modifier
                .fillMaxWidth()
                .background(t.card)
                .border(width = 0.75.dp, color = t.rule.copy(alpha = 0.6f))
                .padding(start = 12.dp, top = 6.dp, end = 12.dp, bottom = 6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    buildings.forEach { b ->
                        val selected = currentBuilding?.id == b.id
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) t.ink else Color.Transparent)
                                .clickable {
                                    val first = b.areas.firstOrNull()
                                    if (first != null && b.id != currentBuilding?.id) vm.selectArea(first.id, first.name)
                                }
                                .padding(start = 11.dp, top = 5.dp, end = 11.dp, bottom = 5.dp),
                        ) {
                            Text(
                                shortFloorName(b.name),
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) t.paper else t.inkFaint,
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                // 色点图例常驻右端（不占用单独一整行文字）
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(t.olive))
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(t.olive.copy(alpha = 0.30f)).border(1.dp, t.olive, RoundedCornerShape(2.dp)))
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(t.cardAlt).border(1.dp, t.rule, RoundedCornerShape(2.dp)))
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(t.ink))
                    Text("图例", fontSize = 10.sp, color = t.inkFaint,
                        modifier = Modifier.clickable { showAreaDialog = true }.padding(start = 2.dp))
                }
            }
            if (currentBuilding != null && currentBuilding.areas.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    currentBuilding.areas.forEach { a ->
                        val on = a.id == ui.areaId
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (on) t.ink else t.cardAlt.copy(alpha = 0.75f))
                                .clickable { vm.selectArea(a.id, a.name) }
                                .padding(start = 10.dp, top = 5.dp, end = 10.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                shortAreaName(a.name),
                                fontSize = 11.5.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                color = if (on) t.paper else t.inkSoft,
                            )
                            a.remain?.let { r ->
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "$r",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (on) t.paper.copy(alpha = 0.85f) else t.olive,
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── 图面主舞台（占满剩余高度）──
        Column(Modifier.fillMaxWidth().weight(1f).padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 8.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(t.card)
                    .border(1.dp, t.rule.copy(alpha = 0.85f), RoundedCornerShape(14.dp)),
            ) {
                when {
                    ui.areaLoading && ui.boardSeats.isEmpty() -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        InkTinyLoader()
                        Spacer(Modifier.height(8.dp))
                        Text("正在读取实时座位…", fontSize = 12.sp, color = t.inkFaint)
                    }
                    ui.areaMsg.isNotBlank() && ui.boardSeats.isEmpty() -> Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(ui.areaMsg, fontSize = 12.sp, color = if (ui.sessionUsable) t.inkSoft else t.brick)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "重试", fontSize = 12.sp, color = t.ink,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(t.cardAlt)
                                .clickable(onClick = vm::refreshArea).padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 6.dp),
                        )
                    }
                    ui.boardSeats.isNotEmpty() -> {
                        ZoomableSeatMap(
                            seats = ui.boardSeats,
                            selectedIds = ui.selectedSeats.map { it.id },
                            areaTitle = shortAreaName(ui.areaName),
                            areaRemain = currentBuilding?.areas?.firstOrNull { it.id == ui.areaId }?.remain,
                            background = ui.seatBackground,
                            loadingOverlay = ui.areaLoading,
                            onToggle = vm::openSeatDetail,
                        )
                    }
                    else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("正在准备座位图…", fontSize = 12.sp, color = t.inkFaint)
                    }
                }
            }

            // 主人指定提示：明确告诉用户排布仅为选座选项示意，真实位置日后推出
            Text(
                "排布仅为选座选项示意，不代表真实位置 · 真实位置日后推出",
                fontSize = 10.5.sp,
                color = t.inkFaint,
                modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 2.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }

        // ── 极简选座托盘（无把手、不拖抽屉、不混排定时表单）──
        Column(
            Modifier
                .fillMaxWidth()
                .background(t.card)
                .border(width = 1.dp, color = t.rule.copy(alpha = 0.7f))
                .padding(start = 14.dp, top = 8.dp, end = 14.dp, bottom = 10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).heightIn(min = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (ui.selectedSeats.isEmpty()) {
                    Text(
                        "绿色为当前可约座位，点选即可加入候选",
                        fontSize = 11.sp,
                        color = t.inkFaint,
                    )
                } else {
                    ui.selectedSeats.forEachIndexed { i, seat ->
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(t.cardAlt)
                                .clickable { vm.toggleCandidate(seat) }
                                .padding(start = 9.dp, top = 4.dp, end = 9.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${i + 1}·${seatStageLabel(seat)}", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.ink)
                            Spacer(Modifier.width(4.dp))
                            Text("×", fontSize = 11.sp, color = t.inkFaint)
                        }
                    }
                }
            }

            Spacer(Modifier.height(7.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val hasSelected = ui.selectedSeats.isNotEmpty()
                Button(
                    onClick = {
                        if (!hasSelected) {
                            val picked = recommendLibrarySeats(ui.boardSeats, desiredCount = 6, seed = 0)
                            vm.setRecommendedSeats(picked)
                        } else if (!ui.slotReason.isBlank()) {
                            showConditionDialog = true
                        } else {
                            vm.startQueue()
                        }
                    },
                    enabled = !ui.areaLoading,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = t.ink, contentColor = t.paper,
                        disabledContainerColor = t.cardAlt, disabledContentColor = t.inkFaint,
                    ),
                ) {
                    Text(
                        when {
                            ui.slotReason.isNotBlank() -> "时段不符规则 · 点我调整"
                            !hasSelected -> "✦ 帮我挑空座"
                            else -> "预约这 ${ui.selectedSeats.size} 座"
                        },
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (hasSelected) {
                    Button(
                        onClick = { vm.clearSelectedSeats() },
                        modifier = Modifier.height(46.dp),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = t.cardAlt, contentColor = t.ink),
                    ) {
                        Text("清空", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }

    if (showConditionDialog) {
        StageConditionDialog(ui = ui, vm = vm, onDismiss = { showConditionDialog = false })
    }

    if (showAreaDialog) {
        // 图例说明浮层（只解释颜色，不用说明书长文）
        AlertDialog(
            onDismissRequest = { showAreaDialog = false },
            containerColor = t.paper,
            title = { Text("座位颜色", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LegendLine(t.olive, t.olive, filled = true, label = "纯绿实心：当前时段空闲可约")
                    LegendLine(t.olive.copy(alpha = 0.3f), t.olive, filled = false, label = "浅绿底：部分时段可约（门户黄色规则）")
                    LegendLine(t.cardAlt, t.rule, filled = false, label = "浅灰：已占用 / 不开放 / 仅现场")
                    LegendLine(t.ink, t.ink, filled = true, label = "墨黑 + 角标号：已选候选及其尝试顺序")
                }
            },
            confirmButton = { TextButton(onClick = { showAreaDialog = false }) { Text("知道了", color = t.ink) } },
        )
    }

    if (showRecordsMenu) {
        AlertDialog(
            onDismissRequest = { showRecordsMenu = false },
            containerColor = t.paper,
            title = { Text("记录与规则", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "预约记录与签到" to LibraryTab.Reservations,
                        "信用分与规则" to LibraryTab.Credits,
                        "帮助、反馈与关于" to LibraryTab.More,
                    ).forEach { (label, targetTab) ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(t.cardAlt).clickable {
                                    showRecordsMenu = false
                                    vm.selectTab(targetTab)
                                }.padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 12.dp),
                        ) {
                            Text(label, fontSize = 13.sp, color = t.ink)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRecordsMenu = false }) { Text("关闭", color = t.ink) } },
        )
    }
}

@Composable
private fun LegendLine(fill: Color, border: Color, filled: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(14.dp).clip(RoundedCornerShape(3.dp))
                .background(fill)
                .border(1.2.dp, border, RoundedCornerShape(3.dp)),
        )
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 12.sp, color = InkTokens.current.inkSoft)
    }
}

private fun stageDateText(d: LocalDate): String {
    val today = LocalDate.now()
    return when (d) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        today.plusDays(2) -> "后天"
        else -> "${d.monthValue}/${d.dayOfMonth}"
    }
}

private fun seatStageLabel(seat: LibrarySeat): String =
    seat.label.trim().ifBlank { seat.devName.trim().ifBlank { seat.devSn.trim() } }

@Composable
private fun ZoomableSeatMap(
    seats: List<LibrarySeat>,
    selectedIds: List<Long>,
    areaTitle: String,
    areaRemain: Int?,
    background: androidx.compose.ui.graphics.ImageBitmap?,
    loadingOverlay: Boolean,
    onToggle: (LibrarySeat) -> Unit,
) {
    val t = InkTokens.current
    val density = LocalDensity.current
    val placed = remember(seats) { seats.filter { it.coordinate?.isValid == true } }
    val unplaced = remember(seats) { seats.filter { it.coordinate?.isValid != true } }

    var scale by remember(seats, areaTitle) { mutableFloatStateOf(1f) }
    var offsetX by remember(seats, areaTitle) { mutableFloatStateOf(0f) }
    var offsetY by remember(seats, areaTitle) { mutableFloatStateOf(0f) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(areaTitle.ifBlank { "座位图" }, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = t.ink)
            if (areaRemain != null) {
                Spacer(Modifier.width(6.dp))
                Text("空 $areaRemain", fontSize = 11.sp, color = t.olive, fontWeight = FontWeight.Medium)
            }
            if (loadingOverlay) {
                Spacer(Modifier.width(6.dp))
                Text("刷新中…", fontSize = 10.sp, color = t.inkFaint)
            }
            Spacer(Modifier.weight(1f))
            // 缩放控制组：－ / 当前倍率（点击复位） / ＋
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).background(t.cardAlt),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(30.dp).clickable {
                        scale = (scale / 1.25f).coerceIn(0.8f, 4f)
                        if (scale <= 1.01f) { offsetX = 0f; offsetY = 0f }
                    },
                    contentAlignment = Alignment.Center,
                ) { Text("−", fontSize = 15.sp, color = t.ink) }
                Text(
                    "${(scale * 100).roundToInt()}%",
                    fontSize = 10.5.sp, color = t.inkSoft,
                    modifier = Modifier.clickable { scale = 1f; offsetX = 0f; offsetY = 0f }.padding(horizontal = 4.dp),
                )
                Box(
                    Modifier.size(30.dp).clickable {
                        scale = (scale * 1.25f).coerceIn(0.8f, 4f)
                    },
                    contentAlignment = Alignment.Center,
                ) { Text("＋", fontSize = 15.sp, color = t.ink) }
            }
        }

        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .padding(start = 4.dp, top = 0.dp, end = 4.dp, bottom = 4.dp),
        ) {
            val cw = constraints.maxWidth.toFloat()
            val ch = constraints.maxHeight.toFloat()
            val ratio = background?.let { it.width.toFloat() / it.height.toFloat().coerceAtLeast(1f) } ?: 1.85f
            val baseFrame = remember(cw, ch, ratio) { fitSeatMapFrame(cw, ch, ratio) }
            val mapDimen = remember(placed) { computeSeatPillSize(placed, baseFrame.width, baseFrame.height) }
            val pw = mapDimen.first
            val ph = mapDimen.second

            // 约束平移边界：放大后才允许明显拖动，且至少保留一块图面在视口内
            fun clampPan(x: Float, y: Float, sc: Float): Offset {
                val maxX = (baseFrame.width * (sc - 1f) / 2f + cw * 0.22f).coerceAtLeast(0f)
                val maxY = (baseFrame.height * (sc - 1f) / 2f + ch * 0.22f).coerceAtLeast(0f)
                return Offset(x.coerceIn(-maxX, maxX), y.coerceIn(-maxY, maxY))
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(cw, ch, baseFrame, pw, ph) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(0.8f, 4f)
                            // 围绕双指中心缩放：变换公式 screen = center + scale*(local-center) + offset
                            val center = Offset(cw / 2f, ch / 2f)
                            val ratioS = nextScale / scale
                            val relCentroid = centroid - center
                            val newOffset = (offsetX - relCentroid.x * (ratioS - 1f) + pan.x) to
                                (offsetY - relCentroid.y * (ratioS - 1f) + pan.y)
                            scale = nextScale
                            val clamped = clampPan(newOffset.first, newOffset.second, nextScale)
                            offsetX = clamped.x
                            offsetY = clamped.y
                        }
                    }
                    .pointerInput(cw, ch, scale, offsetX, offsetY, placed, selectedIds) {
                        detectTapGestures { tap ->
                            // 将屏幕点击坐标逆变换回未缩放图面坐标系
                            val center = Offset(cw / 2f, ch / 2f)
                            val ux = center.x + (tap.x - center.x - offsetX) / scale
                            val uy = center.y + (tap.y - center.y - offsetY) / scale
                            var best: LibrarySeat? = null
                            var bestDist = Float.MAX_VALUE
                            val hitHalfW = pw * 0.62f + 6.dp.toPx()
                            val hitHalfH = ph * 0.62f + 6.dp.toPx()
                            for (s in placed) {
                                val c = s.coordinate ?: continue
                                val sx = baseFrame.left + baseFrame.width * (c.xPercent / 100.0).toFloat()
                                val sy = baseFrame.top + baseFrame.height * (c.yPercent / 100.0).toFloat()
                                val dx = kotlin.math.abs(ux - sx)
                                val dy = kotlin.math.abs(uy - sy)
                                if (dx <= hitHalfW && dy <= hitHalfH) {
                                    val d = dx * dx + dy * dy
                                    if (d < bestDist) { bestDist = d; best = s }
                                }
                            }
                            best?.let(onToggle)
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxSize().semantics {
                    contentDescription = "图书馆选座示意图，可双指放大拖动，共 ${seats.size} 个座位"
                }) {
                    val center = Offset(cw / 2f, ch / 2f)
                    // 以画布中心做缩放与平移变换绘制
                    translate(left = center.x + offsetX, top = center.y + offsetY) {
                        scale(scale, pivot = Offset.Zero) {
                            translate(left = -center.x, top = -center.y) {
                                drawStageBackdrop(background, baseFrame, t)
                                val ordered = placed.sortedBy { if (it.id in selectedIds) 1 else 0 }
                                ordered.forEach { s ->
                                    val c = s.coordinate ?: return@forEach
                                    val sx = baseFrame.left + baseFrame.width * (c.xPercent / 100.0).toFloat()
                                    val sy = baseFrame.top + baseFrame.height * (c.yPercent / 100.0).toFloat()
                                    val selIdx = selectedIds.indexOf(s.id).let { if (it >= 0) it + 1 else 0 }
                                    drawSeatPill(s, selIdx, Offset(sx, sy), pw, ph, t, density.density)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (unplaced.isNotEmpty()) {
            // 无坐标座位在图外兜底排列（不塞进 0,0 坐标）
            Column(Modifier.fillMaxWidth().padding(start = 8.dp, top = 0.dp, end = 8.dp, bottom = 4.dp)) {
                Text("${unplaced.size} 个座位无坐标，单列如下：", fontSize = 10.sp, color = t.inkFaint)
            }
        }
    }
}

private fun computeSeatPillSize(placed: List<LibrarySeat>, frameW: Float, frameH: Float): Pair<Float, Float> {
    if (placed.isEmpty()) return 36f to 24f
    val xs = placed.mapNotNull { it.coordinate?.xPercent }.distinct().sorted()
    val ys = placed.mapNotNull { it.coordinate?.yPercent }.distinct().sorted()
    var minDx = Float.MAX_VALUE
    for (i in 1 until xs.size) { val d = (xs[i] - xs[i - 1]).toFloat(); if (d > 0.3f && d < minDx) minDx = d }
    var minDy = Float.MAX_VALUE
    for (i in 1 until ys.size) { val d = (ys[i] - ys[i - 1]).toFloat(); if (d > 0.3f && d < minDy) minDy = d }
    val wByX = if (minDx.isFinite()) frameW * (minDx / 100f) * 0.86f else frameW * 0.05f
    val hByY = if (minDy.isFinite()) frameH * (minDy / 100f) * 0.78f else frameH * 0.07f
    val w = wByX.coerceIn(22f, 68f)
    // 注意：coerceIn 的 max 必须 >= min（曾因 w*0.72=14.4 < 15f 触发崩溃），先保证上限不小于下限
    val hMax = maxOf(16f, w * 0.74f)
    val h = hByY.coerceIn(16f, hMax)
    return w to h
}

private fun DrawScope.drawStageBackdrop(
    background: androidx.compose.ui.graphics.ImageBitmap?,
    frame: SeatMapFrame,
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
) {
    if (!frame.isValid) return
    if (background != null) {
        val dw = max(1, frame.width.roundToInt())
        val dh = max(1, frame.height.roundToInt())
        drawImage(
            image = background,
            dstOffset = IntOffset(frame.left.roundToInt(), frame.top.roundToInt()),
            dstSize = IntSize(dw, dh),
            filterQuality = FilterQuality.Medium,
        )
    } else {
        // 无馆方底图时只画干净的纸面底，不画假网格误导真实位置
        drawRoundRect(
            color = t.cardAlt.copy(alpha = 0.42f),
            topLeft = Offset(frame.left, frame.top),
            size = Size(frame.width, frame.height),
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
        )
    }
}

private fun DrawScope.drawSeatPill(
    seat: LibrarySeat,
    selIdx: Int,
    center: Offset,
    pw: Float,
    ph: Float,
    t: cn.dkarbon.enroute.ui.theme.InkTokenSet,
    density: Float,
) {
    val selected = selIdx > 0
    val eligible = seat.candidateSelectable
    val isOpen = seat.mapTone == SeatMapTone.OPEN_HINT

    val fill: Color
    val border: Color
    val textColor: Color
    when {
        selected -> {
            fill = t.ink; border = t.ink; textColor = t.paper
        }
        isOpen && eligible -> {
            // 纯空闲：鲜明实心绿，白字，直觉一眼可辨
            fill = t.olive
            border = t.olive
            textColor = Color.White
        }
        eligible -> {
            // 部分可约 / 中性可约：浅绿底深绿字
            fill = t.olive.copy(alpha = 0.22f)
            border = t.olive.copy(alpha = 0.65f)
            textColor = t.olive
        }
        else -> {
            // 占用/不可约：浅灰弱化，低存在感
            fill = t.cardAlt.copy(alpha = 0.78f)
            border = t.rule.copy(alpha = 0.45f)
            textColor = t.inkFaint.copy(alpha = 0.58f)
        }
    }

    val rect = Rect(Offset(center.x - pw / 2f, center.y - ph / 2f), Size(pw, ph))
    val path = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(ph * 0.26f, ph * 0.26f))) }
    drawPath(path, color = fill)
    drawPath(path, color = border, style = Stroke(width = (if (selected) 1.6f else 1f) * density))

    val raw = seatStageLabel(seat)
    val short = raw.takeLast(3)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = (ph * 0.46f).coerceAtLeast(7f * density)
    }
    var ts = paint.textSize
    val maxW = pw - 4f * density
    while (paint.measureText(short) > maxW && ts > 5.5f * density) {
        ts *= 0.92f
        paint.textSize = ts
    }
    paint.color = textColor.toArgb()
    val baseline = center.y - (paint.ascent() + paint.descent()) / 2f
    drawContext.canvas.nativeCanvas.drawText(short, center.x, baseline, paint)

    if (selected) {
        val r = (ph * 0.28f).coerceAtLeast(7f * density)
        val bx = center.x + pw / 2f
        val by = center.y - ph / 2f
        drawCircle(t.brick, r, Offset(bx, by))
        val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = (r * 1.15f).coerceAtLeast(8f * density)
            color = android.graphics.Color.WHITE
            typeface = Typeface.DEFAULT_BOLD
        }
        drawContext.canvas.nativeCanvas.drawText("$selIdx", bx, by - (bp.ascent() + bp.descent()) / 2f, bp)
    }
}

@Composable
private fun StageConditionDialog(ui: LibraryUiState, vm: LibrarySeatsViewModel, onDismiss: () -> Unit) {
    val t = InkTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = t.paper,
        shape = RoundedCornerShape(20.dp),
        title = { Text("日期与预约时段", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 500.dp).verticalScroll(rememberScrollState())) {
                Text("日期", fontSize = 11.sp, color = t.inkFaint)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    vm.reservableDates().forEach { d ->
                        val sel = d == ui.date
                        Text(
                            stageDateText(d) + " ${d.monthValue}/${d.dayOfMonth}",
                            fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) t.paper else t.ink,
                            modifier = Modifier.clip(RoundedCornerShape(9.dp))
                                .background(if (sel) t.ink else t.cardAlt)
                                .clickable { vm.selectDate(d) }.padding(start = 11.dp, top = 8.dp, end = 11.dp, bottom = 8.dp),
                        )
                    }
                }
                Text("开始时间", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(bottom = 6.dp))
                StageTimeGrid(ui.slotPlan.startOptions, ui.beginMinutes) { vm.setBeginMinutes(it) }
                Spacer(Modifier.height(8.dp))
                Text("结束时间", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(bottom = 6.dp))
                StageTimeGrid(ui.slotPlan.endOptions, ui.endMinutes) { vm.setEndMinutes(it) }
                if (ui.slotReason.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(ui.slotReason, fontSize = 11.sp, color = t.brick, lineHeight = 16.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = t.ink)
            }
        },
    )
}

@Composable
private fun StageTimeGrid(options: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    val t = InkTokens.current
    options.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { m ->
                val sel = m == selected
                Text(
                    fmtHm(m), fontSize = 11.5.sp,
                    color = if (sel) t.paper else t.ink,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .background(if (sel) t.ink else t.cardAlt)
                        .clickable { onPick(m) }.padding(vertical = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
