package cn.dkarbon.enroute.ui.user

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.dkarbon.enroute.library.RemoteSeatJob
import cn.dkarbon.enroute.library.RemoteSeatProgress
import cn.dkarbon.enroute.library.RemoteSeatState
import cn.dkarbon.enroute.library.RemoteSeatStep
import cn.dkarbon.enroute.ui.theme.InkTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import kotlinx.coroutines.launch
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val tsDayFmt = DateTimeFormatter.ofPattern("MM月dd日")
private val tsFullDayFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val tsTimeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val tsClockFmt = DateTimeFormatter.ofPattern("HH:mm:ss")

private fun tsHm(minutes: Int): String = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)

@Composable
private fun tsColor(state: String): Color {
    val t = InkTokens.current
    return when (state) {
        "ok" -> t.olive
        "active" -> t.primary
        "fail" -> t.brick
        "unknown" -> t.amber
        "skip" -> t.inkFaint
        else -> t.rule
    }
}

/**
 * 独立「定时抢座」子页：
 * 设置态（计划摘要 + 时间关系 + 三格图说 + 底部主按钮）→「原理与授权」浮层 →
 * 进度态（状态主角 + 六步时间线 + 服务器逐步回报 + 逐座尝试 + 刷新/取消）。
 */
@Composable
fun TimedSeatPage(
    ui: LibraryUiState,
    vm: LibrarySeatsViewModel,
    onOpenReservations: (() -> Unit)? = null,
) {
    val t = InkTokens.current
    val context = LocalContext.current
    val job = ui.remoteJob
    val activeJob = job != null && job.state.terminal.not()
    val hasTicket = ui.remoteHasTicket
    // 只有拿到服务器真实回报的 job 才进入进度态；仅有本机残留 ticket（未核到任务或任务已过期被清理）
    // 时留在可编辑设置态，避免「空进度页 + 取消任务按钮」挡住选座。
    val showProgress = !ui.remoteEditingPlan && job != null
    var pendingCancel by remember { mutableStateOf(false) }
    var showRawSteps by remember { mutableStateOf(false) }

    val candidateScroll = rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(hasTicket, job?.id) {
        if (hasTicket && job == null) vm.refreshRemoteJob()
    }

    LaunchedEffect(ui.sessionUsable) {
        if (ui.sessionUsable) vm.ensureTimedAreaLoaded()
    }

    // 任务未到终态且本页打开时自动每 5 秒拉一次服务器真实回报
    LaunchedEffect(ui.timedSeatVisible, activeJob, job?.id) {
        if (!ui.timedSeatVisible || !activeJob) return@LaunchedEffect
        while (isActive) {
            delay(5_000L)
            vm.refreshRemoteJob()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(t.paper)
            .navigationBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // ── 顶部状态条（外层已有统一 SubHeader「定时抢座」，这里不重复标题/返回）──
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when {
                        showProgress -> RemoteSeatProgress.headline(job)
                        else -> "到点由服务器代抢 · 手机关机也执行"
                    },
                    fontSize = 12.sp, color = t.inkSoft, modifier = Modifier.weight(1f),
                )
                Text(
                    if (ui.remoteBusy) "读取中…" else "刷新回报",
                    fontSize = 12.sp, color = t.ink,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(t.cardAlt)
                        .clickable(enabled = !ui.remoteBusy) {
                            if (hasTicket) vm.refreshRemoteJob() else vm.loadOverview()
                        }.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.rule.copy(alpha = 0.28f)))

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(candidateScroll)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // ── 登录状态胶囊 ──
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.cardAlt)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(7.dp).clip(CircleShape)
                            .background(when {
                                ui.sessionUsable -> t.olive
                                ui.sessionConnecting -> t.amber
                                else -> t.inkFaint
                            }),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            ui.sessionUsable -> "已连接图书馆门户" + ui.displayName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                            ui.sessionConnecting -> "正在使用统一身份凭据登录门户…"
                            else -> "未登录图书馆门户"
                        },
                        fontSize = 12.sp, color = t.ink, modifier = Modifier.weight(1f),
                    )
                    if (!ui.sessionUsable && !ui.sessionConnecting) {
                        Text(
                            "登录", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.ink,
                            modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(t.key)
                                .clickable { vm.openLogin() }.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                if (showProgress) {
                    TimedSeatStatusHero(job)
                    TimedSeatPlanSummary(ui, vm, job)
                    TimedSeatTimeline(job)
                    TimedSeatSeatList(ui, job)
                    TimedSeatServerFeed(job, expanded = showRawSteps, onToggle = { showRawSteps = !showRawSteps })
                    if (ui.remoteMsg.isNotBlank()) {
                        Text(
                            ui.remoteMsg, fontSize = 11.5.sp, lineHeight = 18.sp, color = t.inkSoft,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.cardAlt).padding(10.dp),
                        )
                    }
                    Text(
                        "已核对于 " + (ui.remoteLastCheckedAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(tsClockFmt) } ?: "—") +
                            "。预约是未来事件，现在看到的是计划与已发生的执行回报，不代表未来一定预约成功。",
                        fontSize = 10.sp, lineHeight = 15.sp, color = t.inkFaint,
                    )
                    Spacer(Modifier.height(6.dp))
                } else {
                    // ── 设置态 ──
                    TimedSeatSetupCard(ui, vm, context, onScrollToCandidates = {
                        scope.launch { candidateScroll.animateScrollTo(Int.MAX_VALUE / 2) }
                    })
                    TimedSeatPrincipleCards()

                    if (ui.remoteMsg.isNotBlank()) {
                        Text(
                            ui.remoteMsg, fontSize = 11.5.sp, lineHeight = 18.sp, color = t.brick,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.cardAlt).padding(10.dp),
                        )
                    }
                    Spacer(Modifier.height(64.dp))
                }
            }

            // ── 底部固定操作区 ──
            Surface(color = t.paper, shadowElevation = 6.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    if (!showProgress) {
                        Text(
                            if (ui.timedSelectedSeats.isEmpty()) "尚未选定时候选座位" else "已选 ${ui.timedSelectedSeats.size} 个候选：" + ui.timedSelectedSeats.joinToString("、") { it.label.ifBlank { it.devName } },
                            fontSize = 11.sp, color = if (ui.timedSelectedSeats.isEmpty()) t.brick else t.inkSoft,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        )
                    }
                    if (!showProgress) {
                        Button(
                            onClick = vm::openRemoteConsentSheet,
                            enabled = !ui.remoteBusy,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = t.ink, contentColor = t.paper, disabledContainerColor = t.cardAlt, disabledContentColor = t.inkFaint),
                        ) {
                            Text("开始定时抢座", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        if (job?.state?.terminal == true) {
                            Button(
                                onClick = vm::resetTimedSeatForNewPlan,
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = t.ink, contentColor = t.paper),
                            ) { Text("＋ 新建定时抢座计划", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold) }
                            Spacer(Modifier.height(8.dp))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (hasTicket) vm.refreshRemoteJob() else vm.loadOverview()
                                },
                                enabled = !ui.remoteBusy,
                                modifier = Modifier.weight(1f).height(46.dp),
                                shape = RoundedCornerShape(11.dp),
                            ) { Text("刷新回报", fontSize = 13.sp, color = t.ink) }
                            when {
                                job == null && hasTicket -> OutlinedButton(
                                    onClick = { pendingCancel = true },
                                    enabled = !ui.remoteBusy,
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(11.dp),
                                ) { Text("取消任务", fontSize = 13.sp, color = t.brick) }
                                job != null && !job.state.terminal -> OutlinedButton(
                                    onClick = { pendingCancel = true },
                                    enabled = !ui.remoteBusy,
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(11.dp),
                                    border = BorderStroke(1.dp, t.brick.copy(alpha = 0.45f)),
                                ) { Text("取消任务", fontSize = 13.sp, color = t.brick) }
                                job?.state == RemoteSeatState.Uncertain || job?.state == RemoteSeatState.Success -> OutlinedButton(
                                    onClick = {
                                        if (onOpenReservations != null) {
                                            vm.closeTimedSeat()
                                            onOpenReservations()
                                        } else {
                                            vm.closeTimedSeat()
                                            vm.selectTab(LibraryTab.Reservations)
                                            vm.loadReservations()
                                        }
                                    },
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(11.dp),
                                ) { Text("核对预约记录", fontSize = 13.sp, color = t.ink) }
                                else -> OutlinedButton(
                                    onClick = vm::refreshRemoteJob,
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(11.dp),
                                ) { Text("同步服务器记录", fontSize = 13.sp, color = t.ink) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (ui.remoteDialogVisible) {
        TimedSeatConsentDialog(ui, vm)
    }

    if (pendingCancel) {
        AlertDialog(
            onDismissRequest = { if (!ui.remoteBusy) pendingCancel = false },
            containerColor = t.paper,
            shape = RoundedCornerShape(16.dp),
            title = { Text("取消这条定时抢座？", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = t.ink) },
            text = {
                Text(
                    "服务器将停止尚未发出的预约尝试。若取消前请求已经到达图书馆门户并被接受，本操作不能撤回，请到「我的预约」核对。",
                    fontSize = 12.5.sp, lineHeight = 19.sp, color = t.inkSoft,
                )
            },
            confirmButton = {
                TextButton(enabled = !ui.remoteBusy, onClick = { pendingCancel = false; vm.cancelRemoteJob() }) {
                    Text("确认取消", color = t.brick, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(enabled = !ui.remoteBusy, onClick = { pendingCancel = false }) {
                    Text("继续保留", color = t.ink)
                }
            },
        )
    }
}

@Composable
private fun TimedSeatStatusHero(job: RemoteSeatJob?) {
    val t = InkTokens.current
    val stateKey = when (job?.state) {
        RemoteSeatState.Success -> "ok"
        RemoteSeatState.Running, RemoteSeatState.Retrying -> "active"
        RemoteSeatState.Uncertain -> "unknown"
        RemoteSeatState.Exhausted, RemoteSeatState.SessionExpired, RemoteSeatState.Error -> "fail"
        else -> "skip"
    }
    val accent = tsColor(stateKey)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.cardAlt)
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(8.dp))
            Text(RemoteSeatProgress.headline(job), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.weight(1f))
            if (job != null) {
                Text(job.state.label, fontSize = 10.5.sp, color = accent, fontWeight = FontWeight.Medium)
            }
        }
        Text(
            RemoteSeatProgress.subline(job),
            fontSize = 11.5.sp, lineHeight = 17.sp, color = t.inkSoft, modifier = Modifier.padding(top = 7.dp),
        )
        if (job != null && job.runAt > 0L) {
            Text(
                "执行时刻：" + Instant.ofEpochMilli(job.runAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) +
                    (job.currentIndex?.let { idx -> "  ·  当前候选 ${idx + 1}/${job.total ?: "—"}" } ?: "") +
                    (job.activeTimeLabel.takeIf { it.isNotBlank() && job.state != null && !job.state.terminal }?.let { "  ·  ${it}时段" } ?: "") +
                    (if (job.windowPollCount > 0) "  ·  已查座 ${job.windowPollCount} 次" else ""),
                fontSize = 10.5.sp, color = t.inkFaint, modifier = Modifier.padding(top = 6.dp), fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun TimedSeatPlanSummary(ui: LibraryUiState, vm: LibrarySeatsViewModel, job: RemoteSeatJob? = null) {
    val t = InkTokens.current
    val planText = remember(vm, ui.date, ui.beginMinutes, ui.endMinutes, job?.planDate, job?.planBeginTime) {
        if (!job?.planDate.isNullOrBlank() && job.planBeginTime.length >= 16 && job.planEndTime.length >= 16) {
            "${job.planDate.take(4)}-${job.planDate.drop(4).take(2)}-${job.planDate.drop(6)}  ${job.planBeginTime.drop(11).take(5)}–${job.planEndTime.drop(11).take(5)}"
        } else {
            "${ui.date.format(tsDayFmt)}  ${tsHm(ui.beginMinutes)}–${tsHm(ui.endMinutes)}"
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.key).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row {
            Text("预约目标", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.width(62.dp))
            Text(
                "${ui.areaName.ifBlank { "所选场馆" }} · $planText",
                fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
            )
        }
        Row {
            Text("候选顺序", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.width(62.dp))
            Text(
                ui.timedSelectedSeats.joinToString(" → ") { it.label.ifBlank { it.devName.ifBlank { "#${it.id}" } } }.ifBlank { "见服务器计划" },
                fontSize = 12.sp, color = t.ink, modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TimedSeatTimeline(job: RemoteSeatJob?) {
    val t = InkTokens.current
    val phases = remember(job) { RemoteSeatProgress.phases(job) }
    Column(Modifier.fillMaxWidth()) {
        Text("执行六步 · 服务器回报", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.inkSoft, modifier = Modifier.padding(bottom = 7.dp))
        phases.forEachIndexed { index, item ->
            val accent = tsColor(item.state)
            Row(Modifier.fillMaxWidth()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(24.dp)) {
                    Box(
                        Modifier.size(20.dp).clip(CircleShape)
                            .background(if (item.state == "ok") accent else if (item.state == "active") accent.copy(alpha = 0.16f) else t.cardAlt)
                            .border(1.dp, accent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            when (item.state) {
                                "ok" -> "✓"
                                "fail" -> "×"
                                "unknown" -> "?"
                                "active" -> "…"
                                else -> "${index + 1}"
                            },
                            fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            color = if (item.state == "ok") t.paper else accent,
                        )
                    }
                    if (index < phases.lastIndex) {
                        Box(Modifier.width(1.dp).height(26.dp).background(t.rule.copy(alpha = 0.4f)))
                    }
                }
                Column(Modifier.weight(1f).padding(start = 4.dp, bottom = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (item.state == "wait") t.inkSoft else t.ink, modifier = Modifier.weight(1f))
                        Text(item.statusLabel, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = accent)
                    }
                    val extra = item.seatId?.let { " · 座位 #$it" }.orEmpty() + (item.at?.let { " · " + Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(tsClockFmt) }.orEmpty())
                    Text(item.detail + extra, fontSize = 11.sp, color = t.inkFaint, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

@Composable
private fun TimedSeatSeatList(ui: LibraryUiState, job: RemoteSeatJob?) {
    val t = InkTokens.current
    val fromSteps = job?.steps.orEmpty().mapNotNull { it.seatId }.filter { it > 0 }.distinct()
    val candidateIds = ui.timedSelectedSeats.map { it.id }.ifEmpty {
        job?.candidateIds.orEmpty().ifEmpty { fromSteps }
    }
    val labels = ui.timedSelectedSeats.associate { it.id to it.label.ifBlank { it.devName.ifBlank { "座位 ${it.id}" } } }
    Column(Modifier.fillMaxWidth()) {
        Text("候选座位结果", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.inkSoft, modifier = Modifier.padding(bottom = 6.dp))
        if (candidateIds.isEmpty() && job?.attempts.isNullOrEmpty()) {
            Text("候选座位号保存在加密任务计划中；可在选座页选好候选后再建任务。", fontSize = 11.sp, color = t.inkFaint)
        } else {
            val relevant = job?.attempts.orEmpty()
            candidateIds.forEach { id ->
                val list = relevant.filter { it.seatId == id }
                val accepted = list.any { it.outcome == "accepted" }
                val label = labels[id] ?: "座位 #$id"
                val statusText = when {
                    accepted -> "已预约（门户接受）"
                    job?.state == RemoteSeatState.Scheduled -> "未开始"
                    list.isEmpty() && job?.state?.terminal != true -> "等待尝试"
                    list.isEmpty() -> "未尝试（任务已停止）"
                    else -> list.takeLast(2).joinToString(" / ") { it.summary.substringAfter(" · ") }
                }
                val color = if (accepted) t.olive else if (list.isNotEmpty()) t.inkSoft else t.inkFaint
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(8.dp)).background(t.key).padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.weight(1f))
                    Text(statusText, fontSize = 10.5.sp, color = color)
                }
            }
        }
    }
}

@Composable
private fun TimedSeatServerFeed(job: RemoteSeatJob?, expanded: Boolean, onToggle: () -> Unit) {
    val t = InkTokens.current
    val steps = job?.steps.orEmpty()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(t.cardAlt).padding(11.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "展开或收起服务器原始步骤回报", onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
            Text("服务器逐步回报（${steps.size} 条）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = t.ink, modifier = Modifier.weight(1f))
            Text(if (expanded) "收起" else "展开全部", fontSize = 11.sp, color = t.inkSoft)
        }
        if (steps.isEmpty()) {
            Text(
                if (job == null) "尚无任务。建立任务后，服务器每次真实执行都会回写步骤状态。"
                else "服务器未返回 steps（可能尚未到执行阶段或旧版服务）；上方进度按状态保守显示，不伪造成功。",
                fontSize = 10.5.sp, lineHeight = 15.sp, color = t.inkFaint, modifier = Modifier.padding(top = 6.dp),
            )
        } else {
            val shown = if (expanded) steps.asReversed() else steps.takeLast(8).asReversed()
            shown.forEach { s ->
                val col = tsColor(
                    when (s.status) {
                        "ok" -> "ok"
                        "running" -> "active"
                        "failed" -> "fail"
                        "uncertain" -> "unknown"
                        else -> "skip"
                    },
                )
                Column(Modifier.fillMaxWidth().padding(top = 7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(RemoteSeatProgress.stepLabel(s.step), fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.weight(1f))
                        Text(RemoteSeatProgress.statusLabel(s.status), fontSize = 10.5.sp, color = col, fontWeight = FontWeight.Medium)
                    }
                    val timeText = s.at?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(tsClockFmt) + " · " }.orEmpty()
                    val seatText = s.seatId?.let { "座位 #$it · " }.orEmpty()
                    Text(
                        "$timeText$seatText${RemoteSeatProgress.detailLabel(s.detail).ifBlank { s.detail ?: s.status }}",
                        fontSize = 10.sp, color = t.inkFaint, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimedSeatSetupCard(ui: LibraryUiState, vm: LibrarySeatsViewModel, context: android.content.Context, onScrollToCandidates: () -> Unit = {}) {
    val t = InkTokens.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(t.cardAlt).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("抢座计划", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = t.ink)

        Row(Modifier.fillMaxWidth()) {
            Text("预约场馆", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.width(58.dp))
            Text(ui.areaName.ifBlank { "未选择场馆" }, fontSize = 12.sp, color = t.ink, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth()) {
            Text("候选座位", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.width(58.dp))
            Text(
                ui.timedSelectedSeats.joinToString(" → ") { it.label.ifBlank { it.devName.ifBlank { "#${it.id}" } } }.ifBlank { "在下方定时选座图点选后在此出现" },
                fontSize = 12.sp, color = if (ui.timedSelectedSeats.isEmpty()) t.brick else t.ink, modifier = Modifier.weight(1f), lineHeight = 18.sp,
            )
        }

        Text("首选时段 · 日期与起止", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryTimeField("开始时间", tsHm(ui.beginMinutes), Modifier.weight(1f)) {
                val picked = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, ui.beginMinutes / 60); set(Calendar.MINUTE, ui.beginMinutes % 60) }
                TimePickerDialog(context, { _, h, m -> vm.setBeginMinutes(h * 60 + m) }, picked.get(Calendar.HOUR_OF_DAY), picked.get(Calendar.MINUTE), true).show()
            }
            LibraryTimeField("结束时间", tsHm(ui.endMinutes), Modifier.weight(1f)) {
                val picked = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, ui.endMinutes / 60); set(Calendar.MINUTE, ui.endMinutes % 60) }
                TimePickerDialog(context, { _, h, m -> vm.setEndMinutes(h * 60 + m) }, picked.get(Calendar.HOUR_OF_DAY), picked.get(Calendar.MINUTE), true).show()
            }
        }

        Text("定时执行时刻（到点由服务器代执行）", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryTimeField("执行日期", ui.remoteRunDate.format(tsDayFmt), Modifier.weight(1f)) {
                if (!ui.remoteBusy) {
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
            }
            LibraryTimeField("执行时刻", tsHm(ui.remoteRunMinutes), Modifier.weight(1f)) {
                if (!ui.remoteBusy) {
                    TimePickerDialog(context, { _, h, m -> vm.setRemoteRunMinutes(h * 60 + m) }, ui.remoteRunMinutes / 60, ui.remoteRunMinutes % 60, true).show()
                }
            }
        }

        Text("首选与备选时段（按时长依次尝试）", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 4.dp))
        BackupSlotsEditor(ui = ui, vm = vm)

        if (ui.slotReason.isNotBlank()) {
            Text(ui.slotReason, fontSize = 11.sp, color = t.brick, lineHeight = 16.sp)
        } else {
            Text(
                "预约时段 ${tsHm(ui.beginMinutes)}–${tsHm(ui.endMinutes)} 需符合门户最短/最长与冻结规则；执行时刻须在 7 天内且早于预约结束。",
                fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp,
            )
        }
        OutlinedButton(
            onClick = onScrollToCandidates,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
        ) { Text("↓ 到下方选座图点选座位（当前占用或未放号也可预点）", fontSize = 12.sp, color = t.ink) }
        TimedSeatCandidatePicker(ui, vm)
    }
}

@Composable
private fun TimedSeatCandidatePicker(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    val buildings = ui.overview?.buildings.orEmpty()
    val chosen = ui.timedSelectedSeats
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("定时选座（当前占用也可预点）", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = t.ink, modifier = Modifier.weight(1f))
            Text(
                if (ui.areaLoading) "读取中…" else "刷新实时图",
                fontSize = 11.sp, color = t.inkSoft,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(t.key).clickable(enabled = !ui.areaLoading) {
                    if (ui.areaId != null) vm.refreshArea() else vm.loadOverview()
                }.padding(horizontal = 8.dp, vertical = 5.dp),
            )
        }
        Text(
            "未来时段到点才放号：此刻被占用或尚未放号的座位都能预点（绿底为可预点），只有「仅现场/未开放」不可选；切日期不会清空已选。",
            fontSize = 10.5.sp, color = t.inkFaint, lineHeight = 16.sp,
        )
        if (buildings.isNotEmpty()) {
            val currentB = buildings.firstOrNull { b -> b.areas.any { it.id == ui.areaId } } ?: buildings.first()
            Row(
                Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                buildings.forEach { b ->
                    val sel = b.id == currentB.id
                    Text(
                        b.name.replace("图书馆", ""), fontSize = 11.sp, maxLines = 1,
                        color = if (sel) t.paper else t.ink,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (sel) t.ink else t.key)
                            .clickable { b.areas.firstOrNull()?.let { a -> vm.selectArea(a.id, a.name, forTimed = true) } }.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            if (currentB.areas.size > 1) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    currentB.areas.forEach { a ->
                        val sel = a.id == ui.areaId
                        Text(
                            "${a.name} 空${a.remain ?: "—"}", fontSize = 10.5.sp, maxLines = 1,
                            color = if (sel) t.paper else t.inkSoft,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (sel) t.ink else t.cardAlt)
                                .clickable { vm.selectArea(a.id, a.name, forTimed = true) }.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        // 首选想约日期快捷选择（今天/明天/后天，未开放日期交给门户规则判定）
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0L, 1L, 2L, 3L).map { java.time.LocalDate.now().plusDays(it) }.forEach { d ->
                val sel = ui.date == d
                val label = when (d) {
                    java.time.LocalDate.now() -> "今天 ${d.monthValue}/${d.dayOfMonth}"
                    java.time.LocalDate.now().plusDays(1) -> "明天 ${d.monthValue}/${d.dayOfMonth}"
                    else -> "${d.monthValue}/${d.dayOfMonth}"
                }
                Text(
                    label, fontSize = 11.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (sel) t.paper else t.ink,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .background(if (sel) t.ink else t.cardAlt)
                        .clickable(enabled = !ui.areaLoading) { vm.selectTimedDate(d) }.padding(vertical = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }

        if (ui.boardSeats.isEmpty()) {
            Text(
                if (ui.areaId == null) "先选择上方场馆区域读取座位图。" else (ui.areaMsg.ifBlank { "正在准备座位图…" }),
                fontSize = 11.sp, color = t.inkFaint, lineHeight = 16.sp,
            )
        } else {
            val artwork = when {
                ui.seatBackground != null -> LibrarySeatBackground.Ready(ui.seatBackground)
                ui.seatBackgroundLoading -> LibrarySeatBackground.Loading()
                else -> LibrarySeatBackground.Absent
            }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.key.copy(alpha = 0.45f))) {
                LibrarySeatMap(
                    seats = ui.boardSeats,
                    selectedIds = chosen.map { it.id }.toSet(),
                    selectedOrder = chosen.map { it.id },
                    background = artwork,
                    onToggle = vm::toggleTimedCandidate,
                    canSelect = { it.timedCandidateEligible },
                    modifier = Modifier.fillMaxWidth().padding(4.dp),
                )
            }
            val eligibleCount = ui.boardSeats.count { it.timedCandidateEligible }
            Text("可选（非「不开放/仅现场」）共 $eligibleCount 个 · 已选 ${chosen.size} 个（下方为全部编号列表，按点选先后尝试）", fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp)
            // 全量可选座位网格（不截断 48 个），当前占用也能点
            ui.boardSeats.filter { it.timedCandidateEligible || chosen.any { s -> s.id == it.id } }
                .chunked(4).forEach { rowSeats ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowSeats.forEach { seat ->
                        val isSel = chosen.any { it.id == seat.id }
                        val seq = chosen.indexOfFirst { it.id == seat.id }.let { if (it >= 0) it + 1 else null }
                        val nm = seat.label.ifBlank { seat.devName }.ifBlank { "#${seat.id}" }
                        Text(
                            (seq?.let { "$it·" } ?: "") + nm,
                            fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSel) t.paper else t.ink,
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(7.dp))
                                .background(if (isSel) t.ink else t.cardAlt)
                                .clickable { vm.toggleTimedCandidate(seat) }.padding(horizontal = 4.dp, vertical = 7.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                    repeat(4 - rowSeats.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun TimedSeatPrincipleCards() {
    val t = InkTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val items = listOf(
                "到点执行" to "服务器代跑\n关 App 也执行",
                "逐步回报" to "每一步成败\n服务器如实回传",
                "门户为准" to "成功只看门户\n未来结果不预断",
            )
            items.forEach { (title, sub) ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(t.key).padding(vertical = 10.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(title, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
                    Text(sub, fontSize = 9.5.sp, color = t.inkFaint, lineHeight = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Text("本应用扩展功能，非图书馆门户原生功能。", fontSize = 10.sp, color = t.inkFaint)
    }
}

/**
 * 「原理与知情同意」浮层：点击「开始定时抢座」后先弹出，说明原理与数据边界；
 * 勾选主同意（及可选续登）后点击「同意并开始」才真正向服务器创建任务。
 */
@Composable
internal fun TimedSeatConsentDialog(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    Dialog(
        onDismissRequest = vm::dismissRemoteDialog,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)), contentAlignment = Alignment.BottomCenter) {
            Surface(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = t.paper,
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("定时抢座 · 原理与授权", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = t.ink, modifier = Modifier.weight(1f))
                        TextButton(onClick = vm::dismissRemoteDialog, enabled = !ui.remoteBusy) { Text("取消", fontSize = 13.sp, color = t.inkSoft) }
                    }
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // 六步原理横排节点图
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.key).padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("到点后服务器替你做什么", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
                            val steps = listOf(
                                "1. 核验会话" to "先确认你的门户登录态有效",
                                "2. 读取余座" to "查询所选场馆当时实时余座",
                                "3. 规则校验" to "按候选顺序检查该座能否预约",
                                "4. 图形验证码" to "服务器识别验证码（最多 3 次）",
                                "5. 提交预约" to "向门户提交当前候选座位",
                                "6. 以门户为准" to "只有门户明确接受才算成功",
                            )
                            steps.forEach { (a, b) ->
                                Row(Modifier.fillMaxWidth()) {
                                    Text(a, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.width(92.dp))
                                    Text(b, fontSize = 11.sp, color = t.inkSoft, modifier = Modifier.weight(1f))
                                }
                            }
                        }

                        Text(
                            "预约是未来时刻才发生的事：点下「同意并开始」只登记计划，此刻不会预约未来时段；执行时每步成败会回报到本页。",
                            fontSize = 11.5.sp, lineHeight = 17.sp, color = t.brick,
                        )

                        Text(
                            "离开手机的资料：当前门户会话令牌、门户会话 Cookie（门户同时校验二者，与令牌同级）与账号编号、候选座位与计划时刻（密码仅在你单独勾选自动续登后才上传）。内层请求用 RSA-OAEP-SHA256 + AES-256-GCM 加封；服务器执行时必须解密这些信息以代你访问门户，非零知识加密。",
                            fontSize = 10.5.sp, lineHeight = 16.sp, color = t.inkSoft,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(t.cardAlt).padding(10.dp),
                        )

                        Text(
                            "预约目标：${ui.areaName.ifBlank { "未选场馆" }} · ${ui.date} ${tsHm(ui.beginMinutes)}–${tsHm(ui.endMinutes)}",
                            fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = t.ink,
                        )
                        if (ui.timedSelectedSeats.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(t.key).padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("本次候选", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.width(62.dp))
                                Text(
                                    ui.timedSelectedSeats.joinToString(" → ") { it.label.ifBlank { it.devName.ifBlank { "#${it.id}" } } },
                                    fontSize = 12.sp, fontWeight = FontWeight.Medium, color = t.ink, modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            Text(
                                "尚未选择候选座位：请点「去选座位」回到上一页在候选座位区点选后，再点「开始定时抢座」。",
                                fontSize = 11.sp, lineHeight = 16.sp, color = t.brick,
                            )
                        }

                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = !ui.remoteBusy) { vm.setRemoteConsent(!ui.remoteConsent) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Checkbox(
                                checked = ui.remoteConsent,
                                onCheckedChange = { if (!ui.remoteBusy) vm.setRemoteConsent(it) },
                                enabled = !ui.remoteBusy,
                                colors = CheckboxDefaults.colors(checkedColor = t.ink, checkmarkColor = t.paper),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "我已了解原理、数据离开手机的范围与风险，同意把当前会话令牌和本次计划交给托管服务器执行。",
                                fontSize = 11.5.sp, lineHeight = 17.sp, color = t.ink, modifier = Modifier.weight(1f).padding(top = 11.dp),
                            )
                        }

                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = !ui.remoteBusy && ui.remoteConsent) { vm.setRemoteReloginConsent(!ui.remoteReloginConsent) }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Checkbox(
                                checked = ui.remoteReloginConsent,
                                onCheckedChange = { if (!ui.remoteBusy) vm.setRemoteReloginConsent(it) },
                                enabled = !ui.remoteBusy && ui.remoteConsent,
                                colors = CheckboxDefaults.colors(checkedColor = t.ink, checkmarkColor = t.paper),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "（可选）额外授权服务器在令牌失效时用本机统一身份账号密码续登（最多 3 次）。勾选后密码才会随任务加密上传。",
                                fontSize = 11.sp, lineHeight = 16.sp, color = if (ui.remoteConsent) t.inkSoft else t.inkFaint, modifier = Modifier.weight(1f).padding(top = 11.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Surface(color = t.paper, shadowElevation = 4.dp) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                            if (ui.remoteMsg.isNotBlank()) {
                                Text(ui.remoteMsg, fontSize = 11.sp, lineHeight = 16.sp, color = t.brick, modifier = Modifier.padding(bottom = 7.dp))
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (ui.timedSelectedSeats.isEmpty()) {
                                    OutlinedButton(
                                        onClick = { vm.dismissRemoteDialog() },
                                        modifier = Modifier.weight(1f).height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                    ) { Text("回页面点选座位", fontSize = 12.5.sp, color = t.ink) }
                                }
                                Button(
                                    onClick = {
                                        if (ui.timedSelectedSeats.isEmpty()) {
                                            vm.openRemoteConsentRefuse("请先点「回页面点选座位」，在定时选座图里点选至少一个座位后再提交")
                                        } else {
                                            vm.createRemoteJob()
                                        }
                                    },
                                    enabled = ui.remoteConsent && !ui.remoteBusy && ui.sessionUsable,
                                    modifier = Modifier.weight(2f).height(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = t.ink, contentColor = t.paper, disabledContainerColor = t.cardAlt, disabledContentColor = t.inkFaint),
                                ) {
                                    Text(if (ui.remoteBusy) "正在建立任务…" else "同意并开始", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
