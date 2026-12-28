package cn.dkarbon.enroute.ui.user

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.SeatBusySpan
import cn.dkarbon.enroute.library.SeatMapTone
import cn.dkarbon.enroute.library.SeatOccupancyRules
import cn.dkarbon.enroute.library.SeatOccupancyTimeline
import cn.dkarbon.enroute.ui.theme.InkTokens
import java.time.LocalDate

/**
 * 座位分时占用详情浮层（2026-12-28）：
 * - 顶部显示座位号、区域、所选日期与当前起止时段；
 * - 中间是源站 `SeatTimeBar` 同型的全天比例时间轴（06:30–23:30），叠加当前所选时段蓝/砖红框与「当前时刻」竖线；
 * - 下方原样列出源站 `resvInfo` 返回的每一段：时间段 + 状态（使用中/已预约/暂离中）+ 姓名 + 学号 + 主题（有则显示）；
 * - 空档快捷按钮（≥ 最短时长）：点一下把当前时段切到该空档（单次最长不超过 5 小时）；
 * - 底部主按钮：一键加入候选（现场不可约时按钮禁用并说明原因，但可一键切去定时或加入定时候选）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SeatOccupancyDetailHost(vm: LibrarySeatsViewModel) {
    val seat by vm.seatDetailSeat.collectAsState()
    val cur by vm.ui.collectAsState()
    val target = seat ?: return
    val t = InkTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val timeline = vm.currentSeatDetailTimeline() ?: return
    val liveSeat = cur.boardSeats.firstOrNull { it.id == target.id } ?: target
    val isTimedMode = cur.timedSeatVisible || cur.tab == LibraryTab.TimedSeat
    val isChosen = if (isTimedMode) cur.timedSelectedSeats.any { it.id == target.id } else cur.selectedSeats.any { it.id == target.id }
    val canJoin = if (isTimedMode) liveSeat.timedCandidateEligible else liveSeat.candidateSelectable

    ModalBottomSheet(
        onDismissRequest = { vm.dismissSeatDetail() },
        sheetState = sheetState,
        containerColor = t.paper,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
                .testTag("SeatOccupancyDetailSheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ── 标题行 ──
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val seatLabel = liveSeat.label.ifBlank { liveSeat.devName.ifBlank { "#${liveSeat.id}" } }
                    Text("座位 $seatLabel", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = t.ink)
                    val areaText = liveSeat.raw["roomName"] ?: cur.areaName
                    Text(
                        "$areaText · ${sheetDateLabel(timeline.date)} ${timeline.date.monthValue}/${timeline.date.dayOfMonth} · 开放 ${SeatOccupancyRules.fmtMin(timeline.envelopeStart)}–${SeatOccupancyRules.fmtMin(timeline.envelopeEnd)}",
                        fontSize = 11.5.sp, color = t.inkSoft, modifier = Modifier.padding(top = 3.dp),
                    )
                }
                val toneLabel = when (liveSeat.mapToneOverride ?: SeatMapTone.UNKNOWN) {
                    SeatMapTone.OPEN_HINT -> "当前时段空闲"
                    SeatMapTone.PARTIAL_HINT -> "当前时段部分可用"
                    SeatMapTone.OCCUPIED_HINT -> "当前时段有占用"
                    else -> "当前不可选"
                }
                val toneColor = when (liveSeat.mapToneOverride) {
                    SeatMapTone.OPEN_HINT, SeatMapTone.PARTIAL_HINT -> t.olive
                    SeatMapTone.OCCUPIED_HINT -> t.brick
                    else -> t.inkFaint
                }
                Text(
                    toneLabel, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = toneColor,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(t.cardAlt).padding(horizontal = 9.dp, vertical = 5.dp),
                )
            }

            // ── 当前所选时段摘要 ──
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.cardAlt).padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("当前时段", fontSize = 11.sp, color = t.inkFaint)
                Spacer(Modifier.width(8.dp))
                Text("${fmtHm(cur.beginMinutes)}–${fmtHm(cur.endMinutes)}（${fmtDuration(cur.beginMinutes, cur.endMinutes)}）", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.weight(1f))
                val minD = SeatOccupancyRules.minDurationOf(liveSeat.rule ?: cur.boardRule)
                val maxD = SeatOccupancyRules.maxDurationOf(liveSeat.rule ?: cur.boardRule)
                Text("规则 ${minD}分–${maxD}分", fontSize = 10.5.sp, color = t.inkSoft)
            }

            // ── 全天比例时间轴（源站 SeatTimeBar 同构） ──
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.cardAlt.copy(alpha = 0.6f)).padding(12.dp)) {
                Text("分时占用时间轴（绿框为当前所选时段）", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.inkSoft)
                Spacer(Modifier.height(8.dp))
                OccupancyBar(
                    timeline = timeline,
                    selectedStart = cur.beginMinutes,
                    selectedEnd = cur.endMinutes,
                )
                Spacer(Modifier.height(6.dp))
                val e0 = SeatOccupancyRules.fmtMin(timeline.envelopeStart)
                val e1 = SeatOccupancyRules.fmtMin(timeline.envelopeEnd)
                Row(Modifier.fillMaxWidth()) {
                    Text(e0, fontSize = 9.5.sp, color = t.inkFaint)
                    Spacer(Modifier.weight(1f))
                    val mid = (timeline.envelopeStart + timeline.envelopeEnd) / 2
                    Text(SeatOccupancyRules.fmtMin(mid), fontSize = 9.5.sp, color = t.inkFaint)
                    Spacer(Modifier.weight(1f))
                    Text(e1, fontSize = 9.5.sp, color = t.inkFaint)
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SheetLegendDot(t.brick.copy(alpha = 0.75f), "已约/使用中")
                    SheetLegendDot(t.card, "空闲开放")
                    SheetLegendDot(t.olive.copy(alpha = 0.2f), "当前所选")
                }
            }

            // ── 快捷空档填入 ──
            if (timeline.bookableFreeSpans.isNotEmpty()) {
                Text("可约空档（点一下填入，单次最长不超过 ${SeatOccupancyRules.maxDurationOf(liveSeat.rule ?: cur.boardRule)} 分钟）", fontSize = 11.sp, color = t.inkSoft, fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    val maxD = SeatOccupancyRules.maxDurationOf(liveSeat.rule ?: cur.boardRule)
                    timeline.bookableFreeSpans.forEach { f ->
                        val spanEnd = minOf(f.endMinute, f.startMinute + maxD)
                        Text(
                            "${SeatOccupancyRules.fmtMin(f.startMinute)}–${SeatOccupancyRules.fmtMin(spanEnd)}",
                            fontSize = 11.5.sp, color = t.ink,
                            modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(t.key)
                                .clickable {
                                    vm.applySlotFromDetail(f.startMinute, spanEnd, liveSeat)
                                }.padding(horizontal = 11.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            // ── 原样占用明细（源站 resvInfo 未结束记录） ──
                val hasAnyName = timeline.allRecords.any { !it.personName.isNullOrBlank() }
                Text(
                    if (hasAnyName) "占用明细（源站实时返回 ${timeline.allRecords.size} 段未结束预约）"
                    else "占用明细（源站实时返回 ${timeline.allRecords.size} 段；当前图书馆设置不公开预约人姓名）",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.padding(top = 2.dp),
                )
            if (timeline.allRecords.isEmpty()) {
                Text(
                    if (liveSeat.onlyView || !liveSeat.timedCandidateEligible) "该座位为不开放或仅现场类型，今日无普通预约记录。"
                    else "这一天当前没有任何未结束的预约记录，全段开放（${SeatOccupancyRules.fmtMin(timeline.envelopeStart)}–${SeatOccupancyRules.fmtMin(timeline.envelopeEnd)}）。",
                    fontSize = 12.sp, color = t.inkSoft, lineHeight = 18.sp,
                )
            } else {
                timeline.allRecords.forEachIndexed { i, span ->
                    BusyRecordCard(i = i, span = span)
                }
            }

            // 已结束记录（只列折叠摘要，避免刷屏，但可展开看原样字段）
            if (timeline.finishedRecords.isNotEmpty()) {
                var showFinished by remember { mutableStateOf(false) }
                Text(
                    if (showFinished) "收起今日已结束预约（${timeline.finishedRecords.size}）"
                    else "查看今日已结束的历史预约（${timeline.finishedRecords.size} 段） ›",
                    fontSize = 11.sp, color = t.inkSoft,
                    modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(t.cardAlt)
                        .clickable { showFinished = !showFinished }.padding(horizontal = 10.dp, vertical = 6.dp),
                )
                if (showFinished) {
                    timeline.finishedRecords.forEachIndexed { i, span ->
                        BusyRecordCard(i = i, span = span, dimmed = true)
                    }
                }
            }

            Text("数据来自图书馆门户实时只读接口；姓名/学号若源站返回则原样展示，仅本次显示在内存，不写缓存。", fontSize = 10.sp, color = t.inkFaint, lineHeight = 14.sp)

            // ── 底部动作按钮（短文案不折行） ──
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { vm.dismissSeatDetail() },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                ) { Text("关闭", fontSize = 13.sp, maxLines = 1) }

                Button(
                    onClick = {
                        vm.toggleSeatDetailForCurrentMode(liveSeat)
                        vm.dismissSeatDetail()
                    },
                    enabled = isTimedMode && canJoin || !isTimedMode && canJoin,
                    modifier = Modifier.weight(3f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isChosen) t.cardAlt else t.ink,
                        contentColor = if (isChosen) t.ink else t.paper,
                        disabledContainerColor = t.cardAlt, disabledContentColor = t.inkFaint,
                    ),
                ) {
                    Text(
                        when {
                            isChosen -> "移出已选候选"
                            canJoin && isTimedMode -> "加入定时候选"
                            canJoin -> "加入候选"
                            !isTimedMode && liveSeat.timedCandidateEligible -> "当前时段已占用"
                            else -> "不支持线上预约"
                        },
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }

            // 现场不可约但可定时预点时，给一个明确的「加入定时预点」次按钮
            if (!isTimedMode && !canJoin && liveSeat.timedCandidateEligible) {
                val alreadyTimed = cur.timedSelectedSeats.any { it.id == liveSeat.id }
                TextButton(
                    onClick = {
                        // 加入定时专属候选列表（不切换到定时页也能先加进去）
                        if (!alreadyTimed) vm.toggleTimedCandidate(liveSeat)
                    },
                    enabled = !alreadyTimed && cur.timedSelectedSeats.size < 12 || alreadyTimed,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (alreadyTimed) "已加入定时抢座候选（到「定时抢座」页可调整顺序）" else "把它加入「定时抢座」预点候选 →",
                        fontSize = 12.sp, color = t.ink,
                    )
                }
            }
        }
    }
}

private fun sheetDateLabel(d: LocalDate): String {
    val today = LocalDate.now()
    return when (d) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        today.minusDays(1) -> "昨天"
        else -> ""
    }.let { if (it.isBlank()) "" else "$it " }.trimEnd().let { if (it.isEmpty()) "" else it }
}

@Composable
private fun SheetLegendDot(color: Color, label: String) {
    val t = InkTokens.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.sp, color = t.inkSoft)
    }
}

@Composable
private fun BusyRecordCard(i: Int, span: SeatBusySpan, dimmed: Boolean = false) {
    val t = InkTokens.current
    val tagColor = when (span.label) {
        "使用中" -> t.brick
        "暂离中" -> t.amber
        else -> t.inkSoft
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (dimmed) t.paper else t.cardAlt)
            .border(0.75.dp, t.rule.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${SeatOccupancyRules.fmtMin(span.startMinute)}–${SeatOccupancyRules.fmtMin(span.endMinute)}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (dimmed) t.inkFaint else t.ink, modifier = Modifier.weight(1f))
            Text(span.label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (dimmed) t.inkFaint else tagColor)
        }
        val hasPerson = !span.personName.isNullOrBlank() || !span.loginNo.isNullOrBlank()
        Text(
            buildString {
                if (hasPerson) {
                    append(span.displayPerson)
                    if (span.isOwn) append("（我）")
                } else {
                    append(if (span.isOwn) "我的预约" else "预约人已隐藏")
                }
                span.topic?.let { append(" · 主题：").append(it) }
                append(" · 时长 ${span.durationMinutes} 分钟")
            },
            fontSize = 11.5.sp, color = if (dimmed) t.inkFaint else t.ink, lineHeight = 17.sp,
        )
    }
}

@Composable
private fun OccupancyBar(timeline: SeatOccupancyTimeline, selectedStart: Int, selectedEnd: Int) {
    val t = InkTokens.current
    val envS = timeline.envelopeStart.toFloat()
    val total = timeline.envelopeMinutes.toFloat().coerceAtLeast(1f)
    val nowMin = java.time.LocalDateTime.now().let { if (it.toLocalDate() == timeline.date) it.hour * 60 + it.minute else null }
    Canvas(Modifier.fillMaxWidth().height(42.dp)) {
        val w = size.width
        val h = size.height
        val barTop = 4.dp.toPx()
        val barH = 24.dp.toPx()
        // 底色开放段（浅灰白卡色）
        drawRoundRect(t.paper, Offset(0f, barTop), Size(w, barH), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
        // 非开放时段（包络外）不需要画；若有多段 openSpans 间隔，画细斜纹示意关闭（简单浅灰竖条）
        for (sp in timeline.busySpans) {
            val l = ((sp.startMinute - envS) / total * w).coerceIn(0f, w)
            val r = ((sp.endMinute - envS) / total * w).coerceIn(0f, w)
            if (r > l) drawRect(t.brick.copy(alpha = 0.78f), Offset(l, barTop), Size(r - l, barH))
        }
        // 当前所选时段框（绿框，与占用重叠一眼可见）
        val selL = ((selectedStart - envS) / total * w).coerceIn(0f, w)
        val selR = ((selectedEnd - envS) / total * w).coerceIn(0f, w)
        if (selR > selL) {
            drawRect(t.olive.copy(alpha = 0.18f), Offset(selL, barTop), Size(selR - selL, barH))
            drawRect(t.olive, Offset(selL, barTop), Size(selR - selL, 2.2.dp.toPx()))
            drawRect(t.olive, Offset(selL, barTop + barH - 2.2.dp.toPx()), Size(selR - selL, 2.2.dp.toPx()))
        }
        if (nowMin != null) {
            val nx = ((nowMin - envS) / total * w).coerceIn(0f, w)
            drawLine(t.ink, Offset(nx, 0f), Offset(nx, barTop + barH + 4.dp.toPx()), strokeWidth = 1.5.dp.toPx())
        }
    }
}
