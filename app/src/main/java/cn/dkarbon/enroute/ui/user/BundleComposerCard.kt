package cn.dkarbon.enroute.ui.user

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.library.LibrarySeatRules
import cn.dkarbon.enroute.library.RemoteSeatJob
import cn.dkarbon.enroute.library.SeatOccupancyRules
import cn.dkarbon.enroute.library.SeatBundleComposer
import cn.dkarbon.enroute.ui.theme.InkTokens
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

private fun bcFmt(min: Int): String = String.format(Locale.ROOT, "%02d:%02d", min / 60, min % 60)
private val bcDateFmt = DateTimeFormatter.ofPattern("M/d E", Locale.CHINA)
private val bcRunFmt = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    Text(
        label, fontSize = 11.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) t.paper else t.ink,
        modifier = modifier.clip(RoundedCornerShape(9.dp)).background(if (selected) t.ink else t.cardAlt)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun WeekdayCell(label: String, on: Boolean, onClick: () -> Unit) {
    val t = InkTokens.current
    Text(
        label, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
        color = if (on) t.paper else t.ink,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (on) t.ink else t.paper)
            .clickable(onClick = onClick).padding(vertical = 8.dp),
        textAlign = TextAlign.Center,
    )
}

private fun formatRuleDurationLabel(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m == 0 -> "${h} 小时"
        h > 0 -> "${h} 小时 ${m} 分"
        else -> "${minutes} 分钟"
    }
}

/**
 * 定时抢座「多日期 / 多时段 / 周期」组合编辑器。
 * 定时抢座与立即预约同样受门户放号窗口、最短/最长时长与开放时段规则约束：
 * 服务器只是受委托方，目标日期可提前多选，执行时刻自动对齐该日期在门户放号窗口内的放号时刻。
 */
@Composable
internal fun BundleComposerCard(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    val context = LocalContext.current
    var showSlotDialog by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    val rule = ui.boardSeats.firstOrNull { it.rule != null }?.rule ?: ui.boardRule
    val minDur = SeatOccupancyRules.minDurationOf(rule)
    val maxDur = SeatOccupancyRules.maxDurationOf(rule)
    val openStart = LibrarySeatRules.hhmmToMinutes(ui.boardOpenStart)
        ?: LibrarySeatRules.continuousOpenRanges(ui.boardOpenTimes).firstOrNull()?.first
        ?: SeatOccupancyRules.DEFAULT_OPEN_START_MINUTE
    val openEnd = LibrarySeatRules.hhmmToMinutes(ui.boardOpenEnd)
        ?: LibrarySeatRules.continuousOpenRanges(ui.boardOpenTimes).lastOrNull()?.let { it.last + 1 }
        ?: (23 * 60 + 30)
    val leadDays = rule?.earliestMinutes?.let { if (it > 0 && it % 1440 == 0) it / 1440 else null } ?: 1

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.cardAlt).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("组合抢座计划", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
        Text(
            "遵循门户规则：开放 ${bcFmt(openStart)}–${bcFmt(openEnd)}" +
                (if (minDur > 0) " · 单次 ${formatRuleDurationLabel(minDur)}–${formatRuleDurationLabel(maxDur)}" else " · 单次最长 ${formatRuleDurationLabel(maxDur)}") +
                " · 可提前约 $leadDays 天（每天 ${bcFmt(openStart)} 放号）",
            fontSize = 10.5.sp, color = t.inkSoft, lineHeight = 15.sp,
        )

        // ── 模式选择 ──
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip("组合兜底 · 任一成功全停", ui.bundleMode == "once", { vm.setBundleMode("once") }, Modifier.weight(1f))
            ModeChip("周期重复 · 每期各抢一次", ui.bundleMode == "repeat", { vm.setBundleMode("repeat") }, Modifier.weight(1f))
        }

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.key.copy(alpha = 0.65f)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (ui.bundleMode == "once") {
                Text(
                    "按所选日期 × 时段组合依次尝试：同一波里前一个时段/座位成功后面不再试；任一波成功，后面的日期全部作废不再执行。",
                    fontSize = 11.sp, color = t.ink, lineHeight = 16.sp,
                )
            } else {
                Text(
                    "按周期重复触发（如每周六、周日或每月 1、15 号）：每一期内部时段/座位按顺序兜底，抢到即结束本期；到下一期自动再抢，直到手动取消。需开启自动续登。",
                    fontSize = 11.sp, color = t.ink, lineHeight = 16.sp,
                )
            }
        }

        // ── 日期 / 周期选择 ──
        if (ui.bundleMode == "once") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("目标日期（可提前多选，到该日放号时才执行）", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.weight(1f))
                Text("＋ 选日期", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.brick,
                    modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(t.paper)
                        .clickable { showDatePicker = true }.padding(horizontal = 10.dp, vertical = 5.dp))
            }
            val today = LocalDate.now()
            // 快捷未来 7 天多选胶囊
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1L..10L).map { today.plusDays(it) }.forEach { d ->
                    val on = d in ui.bundleDates
                    ModeChip(
                        (if (d == today.plusDays(1)) "明天 " else "") + "${d.monthValue}/${d.dayOfMonth}",
                        on, { vm.toggleBundleDate(d) },
                    )
                }
            }
            if (ui.bundleDates.isEmpty()) {
                Text("尚未勾选目标日期，点上方胶囊或「＋ 选日期」添加。", fontSize = 11.sp, color = t.brick)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    ui.bundleDates.sorted().chunked(2).forEach { rowD ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowD.forEach { d ->
                                val runAt = SeatBundleComposer.releaseAlignedRunAt(
                                    d, LocalDateTime.now(), openStartMinute = openStart,
                                    latestMinutes = rule?.latestMinutes, earliestMinutes = rule?.earliestMinutes,
                                    customRunTimeMinute = if (ui.bundleUseCustomRunTime) ui.bundleCustomRunMinute else null,
                                )
                                val autoTag = "执行 ${runAt.monthValue}/${runAt.dayOfMonth} ${bcFmt(runAt.hour * 60 + runAt.minute)}"
                                Row(
                                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(t.paper).padding(horizontal = 9.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(d.format(bcDateFmt), fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.ink)
                                        Text(autoTag, fontSize = 9.5.sp, color = t.inkFaint)
                                    }
                                    Text("×", fontSize = 14.sp, color = t.inkFaint,
                                        modifier = Modifier.clickable { vm.toggleBundleDate(d) }.padding(start = 6.dp))
                                }
                            }
                            if (rowD.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip("按周几（如周末）", ui.repeatKind == "weekly", { vm.setRepeatKind("weekly") }, Modifier.weight(1f))
                ModeChip("按月几号（如 1、15 号）", ui.repeatKind == "monthly", { vm.setRepeatKind("monthly") }, Modifier.weight(1f))
            }
            if (ui.repeatKind == "weekly") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("一" to 1, "二" to 2, "三" to 3, "四" to 4, "五" to 5, "六" to 6, "日" to 7).forEach { (lbl, v) ->
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                            WeekdayCell(lbl, v in ui.repeatWeekdays, { vm.toggleRepeatWeekday(v) })
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    (1..31).toList().chunked(7).forEach { rowNums ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            rowNums.forEach { d ->
                                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                                    WeekdayCell("$d", d in ui.repeatMonthDays, { vm.toggleRepeatMonthDay(d) })
                                }
                            }
                            repeat(7 - rowNums.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                Text("小月没有的日子（如 2 月 31 号）自动跳过，绝不伪造日期。", fontSize = 10.sp, color = t.inkFaint)
            }
        }

        // ── 多时段管理 ──
        Text("参与兜底的预约时段（同一波内按先后顺序尝试）", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 2.dp))
        ui.bundleSlots.forEachIndexed { idx, slot ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(t.paper).padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (idx == 0) "首选" else "备选$idx", fontSize = 11.sp, color = t.inkSoft, modifier = Modifier.width(34.dp))
                Text("${bcFmt(slot.first)}–${bcFmt(slot.second)}", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.weight(1f))
                Text(
                    "改", fontSize = 11.sp, color = t.ink,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(t.cardAlt)
                        .clickable {
                            TimePickerDialog(context, { _, h1, m1 ->
                                TimePickerDialog(context, { _, h2, m2 ->
                                    val nb = h1 * 60 + m1
                                    val ne = if (h2 * 60 + m2 > nb) h2 * 60 + m2 else (nb + 60).coerceAtMost(1439)
                                    vm.removeBundleSlot(idx)
                                    vm.addBundleSlot(nb, ne)
                                }, (slot.first / 60 + 2).coerceAtMost(22), slot.first % 60, true).show()
                            }, slot.first / 60, slot.first % 60, true).show()
                        }.padding(horizontal = 9.dp, vertical = 4.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("×", fontSize = 15.sp, color = t.inkFaint,
                    modifier = Modifier.clickable { vm.removeBundleSlot(idx) }.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
        OutlinedButton(
            onClick = { showSlotDialog = true },
            enabled = ui.bundleSlots.size < 8,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
        ) { Text(if (ui.bundleSlots.size < 8) "＋ 添加一个兜底时段" else "最多 8 个时段", fontSize = 12.sp) }

        // ── 执行时刻策略 ──
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("自定义统一执行时刻", fontSize = 12.sp, color = t.ink)
                Text(
                    if (ui.bundleUseCustomRunTime) "每天在 ${bcFmt(ui.bundleCustomRunMinute)} 触发（须在该日放号窗口内）" else "自动对齐各日期放号时刻前 1 分钟（${bcFmt((openStart - 1).coerceAtLeast(0))}）上线守候放号",
                    fontSize = 10.sp, color = t.inkFaint, lineHeight = 14.sp,
                )
            }
            Text(
                if (ui.bundleUseCustomRunTime) "已开启" else "自动",
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (ui.bundleUseCustomRunTime) t.paper else t.ink,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (ui.bundleUseCustomRunTime) t.ink else t.paper)
                    .clickable { vm.setBundleUseCustomRunTime(!ui.bundleUseCustomRunTime) }.padding(horizontal = 11.dp, vertical = 6.dp),
            )
        }
        if (ui.bundleUseCustomRunTime) {
            Text(
                "执行时刻：${bcFmt(ui.bundleCustomRunMinute)}（点我修改）",
                fontSize = 12.sp, color = t.brick, fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable {
                    TimePickerDialog(context, { _, h, m -> vm.setBundleCustomRunMinute(h * 60 + m) },
                        ui.bundleCustomRunMinute / 60, ui.bundleCustomRunMinute % 60, true).show()
                }.padding(vertical = 4.dp),
            )
        }

        // ── 实时展开预览 ──
        val (bundle, err) = vm.previewBundle()
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.key.copy(alpha = 0.6f)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (err != null) {
                Text(err, fontSize = 11.sp, color = t.brick, lineHeight = 16.sp)
            } else {
                Text(
                    "将生成 ${bundle.waveCount} 个执行波次（共 ${bundle.itemCount} 个时段组合）" +
                        if (ui.bundleMode == "repeat") "，完成一期自动滚到下一期。" else "，任一成功后面全部作废。",
                    fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.ink, lineHeight = 16.sp,
                )
                bundle.items.distinctBy { it.runAt }.take(4).forEach { firstIt ->
                    val sameWaveCount = bundle.items.count { it.runAt == firstIt.runAt }
                    Text(
                        "• ${firstIt.runAt.format(bcRunFmt)} 执行 → 约 ${firstIt.date.monthValue}/${firstIt.date.dayOfMonth}（$sameWaveCount 个时段兜底）",
                        fontSize = 10.5.sp, color = t.inkSoft, lineHeight = 15.sp,
                    )
                }
                if (bundle.waveCount > 4) Text("… 其余 ${bundle.waveCount - 4} 个波次按时间先后顺延", fontSize = 10.sp, color = t.inkFaint)
            }
        }
    }

    if (showSlotDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSlotDialog = false },
            containerColor = t.paper,
            title = { Text("添加兜底时段（${formatRuleDurationLabel(if (minDur > 0) minDur else 120)}–${formatRuleDurationLabel(maxDur)}）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val spanDur = ((minDur.takeIf { it > 0 } ?: 120).let { if (it > maxDur) maxDur else it })
                    val lastH = ((openEnd - spanDur) / 60).coerceAtMost(22)
                    val hourChoices = (6..lastH).toList().ifEmpty { listOf(6) }
                    hourChoices.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { h ->
                                val b = h * 60
                                val e = minOf((b + spanDur).coerceAtMost(openEnd), 23 * 60 + 59)
                                ModeChip("${"%02d".format(h)}:00–${bcFmt(e)}", false, {
                                    vm.addBundleSlot(b, e)
                                    showSlotDialog = false
                                }, Modifier.weight(1f))
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    Text("可选时长按门户规则 ${formatRuleDurationLabel(if (minDur > 0) minDur else 1)}–${formatRuleDurationLabel(maxDur)}；想指定精确分钟？点添加后在新条目上点「改」调整。", fontSize = 10.5.sp, color = t.inkFaint)
                }
            },
            confirmButton = {},
        )
    }

    if (showDatePicker) {
        val today = LocalDate.now()
        val startMonday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDatePicker = false },
            containerColor = t.paper,
            title = { Text("多选目标日期（最多 16 天）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.ink) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("今天起未来 6 周内多选：每个日期自动排在它在门户放号窗口内放出那一天（可提前 $leadDays 天，${bcFmt((openStart - 1).coerceAtLeast(0))} 开抢）。", fontSize = 11.sp, color = t.inkSoft, lineHeight = 15.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("一", "二", "三", "四", "五", "六", "日").forEach { w ->
                            Text(w, fontSize = 10.5.sp, color = t.inkFaint, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                        }
                    }
                    repeat(6) { week ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(7) { dow ->
                                val d = startMonday.plusDays((week * 7 + dow).toLong())
                                val past = d.isBefore(today)
                                val on = d in ui.bundleDates
                                Text(
                                    "${d.dayOfMonth}", fontSize = 11.5.sp,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    color = if (on) t.paper else if (past) t.inkFaint else t.ink,
                                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                        .background(if (on) t.ink else t.cardAlt)
                                        .clickable(enabled = !past && (on || ui.bundleDates.size < 16)) { vm.toggleBundleDate(d) }
                                        .padding(vertical = 8.dp),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showDatePicker = false }) {
                    Text("完成（已选 ${ui.bundleDates.size} 天）", fontSize = 13.sp, color = t.ink)
                }
            },
        )
    }
}

@Composable
internal fun BundleWavesProgressCard(job: RemoteSeatJob) {
    val t = InkTokens.current
    if (job.bundleWaves.isEmpty()) return
    val z = ZoneId.systemDefault()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.cardAlt).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text("执行波次明细", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.weight(1f))
            Text(if (job.bundleMode == "repeat") "周期重复 · 到点自动续排" else "组合兜底 · 任一成功全停", fontSize = 10.5.sp, color = t.inkSoft)
        }
        job.bundleWaves.forEach { w ->
            val label = when (w.status) {
                "success" -> "已成功"
                "exhausted" -> "候选未抢到"
                "skipped" -> "已作废"
                "running" -> "执行中"
                "canceled" -> "已取消"
                "uncertain" -> "结果待核对"
                else -> "待执行"
            }
            val color = when (w.status) {
                "success" -> t.olive
                "running" -> t.primary
                "exhausted", "uncertain" -> t.brick
                else -> t.inkSoft
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    val at = if (w.runAt > 0) Instant.ofEpochMilli(w.runAt).atZone(z).format(bcRunFmt) else "—"
                    Text("${w.index + 1}. $at 触发", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = if (w.status == "skipped") t.inkFaint else t.ink)
                    val targets = w.items.map { it ->
                        val d = runCatching { LocalDate.parse(it.date, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()
                        val ds = d?.let { "${it.monthValue}/${it.dayOfMonth}" } ?: it.date.takeLast(4)
                        val b = runCatching { LocalTimeOrRaw(it.beginTime) }.getOrDefault(it.beginTime.takeLast(8).dropLast(3))
                        val e = LocalTimeOrRaw(it.endTime)
                        "$ds $b–$e"
                    }.distinct().joinToString(" / ")
                    Text(targets.ifBlank { "计划目标读取中" }, fontSize = 10.5.sp, color = t.inkFaint, lineHeight = 15.sp)
                }
                Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = color)
            }
        }
    }
}

private fun LocalTimeOrRaw(s: String): String {
    val parts = s.split(" ")
    val t = parts.lastOrNull().orEmpty()
    return if (t.length >= 5) t.substring(0, 5) else s
}
