package cn.dkarbon.enroute.ui.user

import android.annotation.SuppressLint
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.dkarbon.enroute.library.AreaBoard
import cn.dkarbon.enroute.library.CaptchaImage
import cn.dkarbon.enroute.library.LibraryRecord
import cn.dkarbon.enroute.library.LibraryFloorPlanLayout
import cn.dkarbon.enroute.library.LibraryReservation
import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.RemoteSeatJob
import cn.dkarbon.enroute.library.RemoteSeatState
import cn.dkarbon.enroute.library.RunState
import cn.dkarbon.enroute.library.SeatArea
import cn.dkarbon.enroute.library.SeatAvailability
import cn.dkarbon.enroute.library.SeatNotice
import cn.dkarbon.enroute.library.SeatBuilding
import cn.dkarbon.enroute.library.floorPlanShortLabel
import cn.dkarbon.enroute.ui.theme.InkTokens
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

private val portalHomeUrl = "http://58.154.100.28/#/ic/home"
private val portalHost = "58.154.100.28"
private val libraryTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val libraryDay = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)
private val libraryWeekday = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun localDateLabel(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)) + " " +
        libraryWeekday[date.dayOfWeek.value - 1]

private fun timeLabel(minutes: Int): String = "%02d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60)

private fun LibrarySeat.displayLabel(): String =
    label.trim().ifBlank { devName.trim() }.ifBlank { devSn.trim() }.ifBlank { "座位 ${id}" }

private fun candidateMayBeChecked(seat: LibrarySeat): Boolean =
    !seat.onlyView && seat.availability != SeatAvailability.UNAVAILABLE &&
        seat.availability != SeatAvailability.ON_SITE_ONLY

@Composable
fun LibrarySeatsPage(
    modifier: Modifier = Modifier,
    vm: LibrarySeatsViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val t = InkTokens.current
    LaunchedEffect(Unit) { vm.enter() }

    Box(modifier.fillMaxSize().background(t.paper)) {
        Column(Modifier.fillMaxSize()) {
            LibraryStatusStrip(ui, vm)
            LibraryTabBar(ui.tab, vm::selectTab)
            when (ui.tab) {
                LibraryTab.Seats -> LibrarySeatsTab(ui, vm)
                LibraryTab.Reservations -> LibraryReservationsTab(ui, vm)
                LibraryTab.Credits -> LibraryCreditsTab(ui, vm)
                LibraryTab.Help -> LibraryHelpTab(ui, vm)
                LibraryTab.Feedback -> LibraryFeedbackTab(ui, vm)
                LibraryTab.About -> LibraryAboutTab(ui, vm)
            }
        }
        if (ui.loginVisible) {
            PortalLoginDialog(
                onDismiss = vm::dismissLogin,
                onSession = vm::acceptPortalSession,
            )
        }
        if (ui.runVisible && ui.run != null) {
            LibraryRunDialog(ui, vm)
        }
        if (ui.remoteDialogVisible) {
            LibraryRemoteDialog(ui, vm)
        }
    }
}

@Composable
private fun LibraryStatusStrip(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(t.olive))
            Spacer(Modifier.width(7.dp))
            Text("图书馆座位预约", fontSize = 12.sp, color = t.inkSoft, modifier = Modifier.weight(1f))
            if (ui.homeLoading) {
                CircularProgressIndicator(Modifier.size(14.dp), color = t.inkFaint, strokeWidth = 1.5.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                "刷新", fontSize = 12.sp, color = if (ui.homeLoading) t.inkFaint else t.ink,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !ui.homeLoading) {
                    vm.loadOverview()
                }.padding(horizontal = 6.dp, vertical = 5.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.Bottom) {
            Text("实时余座", color = t.inkFaint, fontSize = 10.sp, modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.width(9.dp))
            val available = ui.overview?.available
            Text(
                available?.let { NumberFormat.getIntegerInstance(Locale.CHINA).format(it) } ?: "—",
                fontSize = 27.sp, fontWeight = FontWeight.Bold, color = t.ink,
                fontFamily = FontFamily.SansSerif,
            )
            Spacer(Modifier.width(5.dp))
            Text("可用", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(bottom = 5.dp))
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ui.sessionUsable) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(t.olive))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "已连接" + ui.displayName.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty(),
                        fontSize = 11.sp, color = t.inkSoft,
                    )
                    Text(
                        "退出", fontSize = 11.sp, color = t.inkFaint,
                        modifier = Modifier.padding(start = 9.dp).clip(RoundedCornerShape(6.dp))
                            .clickable(onClickLabel = "清除本机图书馆登录") { vm.forgetLogin() }
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                    )
                } else {
                    Text(
                        if (ui.sessionExpired) "会话已过期" else "未登录",
                        fontSize = 11.sp, color = if (ui.sessionExpired) t.brick else t.inkFaint,
                    )
                    Text(
                        if (ui.sessionExpired) "重新登录" else "登录门户",
                        fontSize = 11.sp, fontWeight = FontWeight.Medium, color = t.ink,
                        modifier = Modifier.padding(start = 8.dp)
                            .border(1.dp, t.rule.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                            .clip(RoundedCornerShape(9.dp)).clickable(onClick = vm::openLogin)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (ui.homeMsg.isNotBlank() && ui.overview == null) {
            Text(ui.homeMsg, color = t.brick, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
        if (ui.banner.isNotBlank()) {
            Row(
                Modifier.fillMaxWidth().padding(top = 7.dp).clip(RoundedCornerShape(8.dp))
                    .background(t.cardAlt).padding(start = 10.dp, end = 3.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ui.banner, fontSize = 11.sp, color = t.inkSoft, modifier = Modifier.weight(1f))
                Text(
                    "×", fontSize = 17.sp, color = t.inkFaint,
                    modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "关闭提示", onClick = vm::clearBanner)
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun LibraryTabBar(selectedTab: LibraryTab, onSelect: (LibraryTab) -> Unit) {
    val t = InkTokens.current
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            LibraryTab.entries.forEach { tab ->
                val active = tab == selectedTab
                Column(
                    Modifier.weight(1f)
                        .semantics { role = Role.Tab; selected = active }
                        .clip(RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp))
                        .clickable(onClickLabel = tab.label, role = Role.Tab) { onSelect(tab) }
                        .padding(top = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        tab.label, fontSize = 13.sp, color = if (active) t.ink else t.inkFaint,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Spacer(Modifier.height(7.dp))
                    Box(
                        Modifier.width(22.dp).height(2.dp).clip(RoundedCornerShape(1.dp))
                            .background(if (active) t.ink else Color.Transparent),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(t.rule.copy(alpha = 0.28f)))
    }
}

@Composable
private fun LibrarySeatsTab(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    val context = LocalContext.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        item(key = "date") {
            LibraryDatePicker(ui.date, vm::selectDate)
        }
        item(key = "area-title") {
            Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("场馆区域", fontSize = 12.sp, color = t.inkSoft, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                if (ui.areaId != null) {
                    Text(
                        "刷新座位", fontSize = 11.sp, color = if (ui.areaLoading) t.inkFaint else t.ink,
                        modifier = Modifier.clip(RoundedCornerShape(7.dp))
                            .clickable(enabled = !ui.areaLoading, onClick = vm::refreshArea)
                            .padding(horizontal = 5.dp, vertical = 4.dp),
                    )
                }
            }
        }
        val overview = ui.overview
        if (overview == null) {
            item(key = "overview-loading") {
                if (ui.homeLoading) {
                    Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = t.inkFaint, strokeWidth = 1.5.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在读取公开场馆信息…", fontSize = 12.sp, color = t.inkFaint)
                    }
                } else {
                    LibraryReadProblem(ui.homeMsg.ifBlank { "场馆信息暂缺" }, vm::loadOverview)
                }
            }
        } else if (overview.buildings.isEmpty()) {
            item(key = "no-buildings") {
                Text("门户没有返回可选的场馆区域。", fontSize = 12.sp, color = t.inkFaint, modifier = Modifier.padding(vertical = 10.dp))
            }
        } else {
            item(key = "floor-plan-schematic") {
                LibraryFloorPlan(
                    buildings = overview.buildings,
                    selectedAreaId = ui.areaId,
                    onSelect = { area -> vm.selectArea(area.id, area.name) },
                )
            }
        }
        item(key = "board") {
            when {
                ui.areaLoading -> Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(17.dp), color = t.inkFaint, strokeWidth = 1.4.dp)
                    Spacer(Modifier.width(9.dp))
                    Text("正在读取实时座位…", fontSize = 12.sp, color = t.inkFaint)
                }
                ui.areaMsg.isNotBlank() -> Column {
                    Text(ui.areaMsg, fontSize = 12.sp, color = if (ui.sessionUsable || ui.areaId == null) t.inkSoft else t.brick)
                    if (ui.areaId != null && ui.sessionUsable) {
                        Text("重试", fontSize = 12.sp, color = t.ink, modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = vm::refreshArea).padding(5.dp))
                    }
                }
                ui.boardSeats.isNotEmpty() -> {
                    Text(
                        "${ui.areaName.ifBlank { "所选区域" }}  ·  ${localDateLabel(ui.date)}",
                        fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 7.dp, bottom = 2.dp),
                    )
                }
                else -> Text("选择区域后读取实时座位；标为“待校验”的座位需逐个通过预约前检查。", fontSize = 11.sp, color = t.inkFaint, lineHeight = 17.sp)
            }
        }
        if (ui.boardSeats.isNotEmpty()) {
            item(key = "seat-grid") {
                LibrarySeatGrid(ui.boardSeats, ui.selectedSeats.map { it.id }.toSet(), vm::toggleCandidate)
            }
            item(key = "legend") {
                Text(
                    "已选 ${ui.selectedSeats.size} 个候选 · 最终可预约状态以提交前校验为准",
                    fontSize = 11.sp, color = t.inkFaint, lineHeight = 16.sp,
                )
            }
        }
        item(key = "booking-settings") {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(t.rule.copy(alpha = 0.28f)))
                Text("预约时段", fontSize = 12.sp, color = t.inkSoft, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LibraryTimeField("开始时间", timeLabel(ui.beginMinutes), Modifier.weight(1f)) {
                        TimePickerDialog(context, { _, h, m -> vm.setBeginMinutes(h * 60 + m) }, ui.beginMinutes / 60, ui.beginMinutes % 60, true).show()
                    }
                    LibraryTimeField("结束时间", timeLabel(ui.endMinutes), Modifier.weight(1f)) {
                        TimePickerDialog(context, { _, h, m -> vm.setEndMinutes(h * 60 + m) }, ui.endMinutes / 60, ui.endMinutes % 60, true).show()
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("本机自动识别验证码", fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.Medium)
                        Text(
                            "离线模型在手机本地识别并提交，不上传图片；每个候选遇验证码拒绝最多换图重试三次，其他拒绝换下一座。",
                            fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    Switch(checked = ui.autoCaptcha, onCheckedChange = vm::setAutoCaptcha)
                }
                Text(
                    localDateLabel(ui.date) + "  " + timeLabel(ui.beginMinutes) + "–" + timeLabel(ui.endMinutes),
                    fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 8.dp),
                )
                if (ui.selectedSeats.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        ui.selectedSeats.forEach { seat ->
                            Row(
                                Modifier.clip(RoundedCornerShape(16.dp)).border(1.dp, t.rule.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                    .clickable(onClickLabel = "移出候选 ${seat.displayLabel()}") { vm.toggleCandidate(seat) }
                                    .padding(start = 11.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(seat.displayLabel(), fontSize = 11.sp, color = t.ink)
                                Spacer(Modifier.width(5.dp))
                                Text("×", fontSize = 14.sp, color = t.inkFaint)
                            }
                        }
                    }
                }
                Button(
                    onClick = vm::startQueue,
                    enabled = ui.selectedSeats.isNotEmpty() && !ui.areaLoading,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = t.ink, contentColor = t.paper, disabledContainerColor = t.cardAlt, disabledContentColor = t.inkFaint),
                ) {
                    Text(
                        if (ui.selectedSeats.isEmpty()) "开始逐个预约" else "开始逐个预约（${ui.selectedSeats.size} 个候选）",
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    "按选择顺序逐一尝试，当前座位成功即停止。自动识别只为同一候选换图重试，最终结果以门户答复为准。",
                    fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 8.dp),
                )
                Box(Modifier.fillMaxWidth().padding(top = 18.dp).height(1.dp).background(t.rule.copy(alpha = 0.28f)))
                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("关 App 后定时抢座", fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.Medium)
                        Text(
                            if (ui.remoteHasTicket) "本机已加密保存一份托管任务凭据。可查看状态或取消。"
                            else "由托管服务器在设定时刻执行同一组候选方案；开始前会单独征得你的知情同意。",
                            fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
                OutlinedButton(
                    onClick = vm::openRemoteDialog,
                    enabled = ui.sessionUsable,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = t.ink, disabledContentColor = t.inkFaint),
                    border = BorderStroke(1.dp, if (ui.sessionUsable) t.rule.copy(alpha = 0.68f) else t.rule.copy(alpha = 0.3f)),
                ) {
                    Text(
                        when {
                            !ui.sessionUsable -> "关 App 后定时抢座（需先登录）"
                            ui.remoteHasTicket -> "查看 / 管理托管任务"
                            else -> "关 App 后定时抢座"
                        },
                        fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryRemoteDialog(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    val context = LocalContext.current
    var pendingCancel by remember { mutableStateOf(false) }
    val job = ui.remoteJob
    val hasBlockingTicket = ui.remoteHasTicket && job?.state?.terminal != true
    val checkedAt = ui.remoteLastCheckedAt?.let {
        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
    }
    AlertDialog(
        onDismissRequest = vm::dismissRemoteDialog,
        containerColor = t.paper,
        titleContentColor = t.ink,
        textContentColor = t.inkSoft,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("关 App 后定时抢座", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
                Spacer(Modifier.weight(1f))
                if (ui.remoteBusy) CircularProgressIndicator(Modifier.size(16.dp), color = t.inkFaint, strokeWidth = 1.6.dp)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                if (ui.remoteHasTicket) {
                    LibraryRemoteJobPanel(ui, job, checkedAt, vm::refreshRemoteJob, onCancel = { pendingCancel = true })
                    Spacer(Modifier.height(10.dp))
                }
                if (!ui.remoteHasTicket || job?.state?.terminal == true) {
                    Text("本机未保存图书馆密码", fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.SemiBold)
                    Text(
                        "这里只使用刚才通过学校统一认证得到的当前门户会话令牌。刷新余座或重新打开 App 不会自动登录；会话过期后需要重新认证并另建任务。",
                        fontSize = 11.sp, color = t.inkSoft, lineHeight = 17.sp, modifier = Modifier.padding(top = 3.dp),
                    )
                    Text("设定执行时刻", fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 13.dp, bottom = 7.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LibraryTimeField("执行日期", localDateLabel(ui.remoteRunDate), Modifier.weight(1f)) {
                            if (!ui.remoteBusy) {
                                val picked = Calendar.getInstance().apply {
                                    set(ui.remoteRunDate.year, ui.remoteRunDate.monthValue - 1, ui.remoteRunDate.dayOfMonth)
                                }
                                val now = System.currentTimeMillis()
                                DatePickerDialog(context, { _, year, month, day ->
                                    vm.setRemoteRunDate(LocalDate.of(year, month + 1, day))
                                }, picked.get(Calendar.YEAR), picked.get(Calendar.MONTH), picked.get(Calendar.DAY_OF_MONTH)).also { picker ->
                                    picker.datePicker.minDate = now - 1_000L
                                    picker.datePicker.maxDate = now + 7L * 24 * 60 * 60 * 1000
                                }.show()
                            }
                        }
                        LibraryTimeField("执行时刻", timeLabel(ui.remoteRunMinutes), Modifier.weight(1f)) {
                            if (!ui.remoteBusy) {
                                TimePickerDialog(context, { _, hour, minute ->
                                    vm.setRemoteRunMinutes(hour * 60 + minute)
                                }, ui.remoteRunMinutes / 60, ui.remoteRunMinutes % 60, true).show()
                            }
                        }
                    }
                    Text(
                        "执行：${ui.remoteRunDate.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))} ${timeLabel(ui.remoteRunMinutes)}" +
                            " · 预约：${localDateLabel(ui.date)} ${timeLabel(ui.beginMinutes)}–${timeLabel(ui.endMinutes)}" +
                            " · 候选 ${ui.selectedSeats.size} 个",
                        fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 7.dp),
                    )
                    Text(
                        ui.selectedSeats.joinToString(" → ") { it.displayLabel() }.ifBlank { "尚未选择候选座位" },
                        fontSize = 11.sp, color = t.inkSoft, lineHeight = 16.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    PrivacyDisclosureCard()
                    Row(
                        Modifier.fillMaxWidth().padding(top = 11.dp).clip(RoundedCornerShape(9.dp))
                            .clickable(enabled = !ui.remoteBusy, onClickLabel = "切换知情同意") { vm.setRemoteConsent(!ui.remoteConsent) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = ui.remoteConsent,
                            onCheckedChange = { if (!ui.remoteBusy) vm.setRemoteConsent(it) },
                            enabled = !ui.remoteBusy,
                            colors = CheckboxDefaults.colors(checkedColor = t.ink, checkmarkColor = t.paper, uncheckedColor = t.inkSoft),
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            "我已知悉上述数据与保管边界，同意把当前会话令牌和本次预约计划交给托管服务器。",
                            fontSize = 11.sp, color = t.ink, lineHeight = 17.sp, modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (ui.remoteMsg.isNotBlank()) {
                    Text(
                        ui.remoteMsg,
                        fontSize = 11.sp, color = if (ui.remoteBusy) t.inkSoft else t.ink, lineHeight = 17.sp,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(8.dp))
                            .background(t.cardAlt).padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            if (!hasBlockingTicket) {
                TextButton(
                    onClick = vm::createRemoteJob,
                    enabled = !ui.remoteBusy && ui.remoteConsent && ui.sessionUsable,
                ) {
                    Text(if (ui.remoteJob?.state?.terminal == true) "建立新任务" else "建立托管任务", color = if (ui.remoteConsent && !ui.remoteBusy) t.ink else t.inkFaint, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !ui.remoteBusy, onClick = vm::dismissRemoteDialog) { Text("关闭", color = t.inkSoft) }
        },
    )
    if (pendingCancel) {
        AlertDialog(
            onDismissRequest = { if (!ui.remoteBusy) pendingCancel = false },
            containerColor = t.paper,
            title = { Text("取消服务器上的托管任务？", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = t.ink) },
            text = {
                Text(
                    "取消只阻止尚未发送的后续尝试，不能撤回已经到图书馆门户的预约或提交中的请求。请随后以门户预约记录为准。",
                    fontSize = 13.sp, lineHeight = 20.sp, color = t.inkSoft,
                )
            },
            confirmButton = {
                TextButton(enabled = !ui.remoteBusy, onClick = { pendingCancel = false; vm.cancelRemoteJob() }) {
                    Text("确认取消托管", color = t.brick, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = { TextButton(enabled = !ui.remoteBusy, onClick = { pendingCancel = false }) { Text("保留", color = t.ink) } },
        )
    }
}

@Composable
private fun LibraryRemoteJobPanel(
    ui: LibraryUiState,
    job: RemoteSeatJob?,
    checkedAt: String?,
    onRefresh: () -> Unit,
    onCancel: () -> Unit,
) {
    val t = InkTokens.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.cardAlt).padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(if (job?.state == RemoteSeatState.Success) t.olive else if (job?.state?.terminal == true) t.brick else t.ink))
            Spacer(Modifier.width(7.dp))
            Text(job?.state?.label ?: "托管任务状态待读取", fontSize = 13.sp, color = t.ink, fontWeight = FontWeight.SemiBold)
            if (checkedAt != null) {
                Spacer(Modifier.width(7.dp))
                Text("核对于 $checkedAt", fontSize = 9.sp, color = t.inkFaint)
            }
        }
        if (job != null) {
            if (job.runAt > 0L) {
                Text(
                    "设定执行 " + Instant.ofEpochMilli(job.runAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M月d日 HH:mm")),
                    fontSize = 11.sp, color = t.inkSoft, modifier = Modifier.padding(top = 5.dp),
                )
            }
            if (job.currentIndex != null || job.total != null) {
                val total = job.total
                val done = job.currentIndex?.let { if (total != null) "${it + 1}/$total" else "${it + 1}" } ?: "—"
                Text("当前尝试 $done", fontSize = 11.sp, color = t.inkSoft, modifier = Modifier.padding(top = 3.dp))
            }
            if (job.message.isNotBlank()) {
                Text(job.message, fontSize = 11.sp, color = t.inkSoft, lineHeight = 17.sp, modifier = Modifier.padding(top = 5.dp))
            }
            job.attempts.takeLast(8).forEach { attempt ->
                Text("· ${attempt.summary}", fontSize = 10.sp, color = t.inkFaint, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
            }
            Text(
                if (job.state.terminal) "任务已停止；结果以门户预约记录为准。" else "此时仍由服务器持有解密后的会话令牌与计划；可随时取消。",
                fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 6.dp),
            )
        } else {
            Text("请刷新状态，确认任务是否已经建立。刷新前不要重复创建。", fontSize = 11.sp, color = t.inkSoft, lineHeight = 17.sp, modifier = Modifier.padding(top = 5.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.End) {
            TextButton(enabled = !ui.remoteBusy, onClick = onRefresh) { Text("刷新状态", fontSize = 12.sp, color = t.ink) }
            if (job?.state?.terminal != true) {
                TextButton(enabled = !ui.remoteBusy, onClick = onCancel) { Text("取消托管", fontSize = 12.sp, color = t.brick) }
            }
        }
    }
}

@Composable
private fun PrivacyDisclosureCard() {
    val t = InkTokens.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.cardAlt).padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Text("离开手机的资料", fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.SemiBold)
        Text(
            "· 当前图书馆门户会话令牌与账号编号（令牌等同临时登录凭据）\n" +
                "· 候选座位号、预约日期时段、设定的执行时间\n" +
                "· 学校 CAS 密码、图书馆密码不会上传，也不保存在本机",
            fontSize = 10.sp, color = t.inkSoft, lineHeight = 16.sp, modifier = Modifier.padding(top = 3.dp),
        )
        Text("两层加密，服务器可解", fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 9.dp))
        Text(
            "传输由 HTTPS 保护；请求另外用固定校验的托管服务 RSA-3072 公钥和临时 AES-256-GCM 密钥加封，响应使用本次一次性派生的密钥校验解密。托管服务器是唯一持私钥方可解密、在执行时代你访问学校门户的一方，所以这不是服务器也看不懂的端到端加密。持久化任务资料以密文保存；任务凭据不写入普通日志。",
            fontSize = 10.sp, color = t.inkSoft, lineHeight = 16.sp, modifier = Modifier.padding(top = 3.dp),
        )
        Text("你的控制与限制", fontSize = 12.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 9.dp))
        Text(
            "手机仅以 AndroidKeyStore 密钥加密保存托管凭据，可查看、刷新或取消；退出登录会先尝试取消托管，无法确认取消时会保留本机登录供你重试。手机断网或关机不影响已建任务，但托管服务器、校园门户或网络不可用会导致失败。会话过期不能自动续登；取消不能撤回已经到达门户的申请，最终结果只认门户记录。",
            fontSize = 10.sp, color = t.inkSoft, lineHeight = 16.sp, modifier = Modifier.padding(top = 3.dp),
        )
    }
}

@Composable
private fun LibraryDatePicker(selected: LocalDate, onSelect: (LocalDate) -> Unit) {
    val t = InkTokens.current
    val today = remember { LocalDate.now() }
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(selected.format(libraryDay), fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("预约日期", fontSize = 10.sp, color = t.inkFaint)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            (0L..6L).forEach { offset ->
                val date = today.plusDays(offset)
                val active = date == selected
                Column(
                    Modifier.width(49.dp).clip(RoundedCornerShape(11.dp))
                        .background(if (active) t.ink else t.paper)
                        .border(1.dp, if (active) t.ink else t.rule.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
                        .semantics { role = Role.Tab; this.selected = active }
                        .clickable(onClickLabel = localDateLabel(date)) { onSelect(date) }
                        .padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(if (offset == 0L) "今天" else libraryWeekday[date.dayOfWeek.value - 1], fontSize = 9.sp, color = if (active) t.paper.copy(alpha = 0.78f) else t.inkFaint)
                    Text(date.dayOfMonth.toString(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (active) t.paper else t.ink, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

/**
 * Schematic selection map: every area returned by the portal sits on one lowercase-n path.
 * It is intentionally not a measured floor plan; positions are replaceable when real ones exist.
 */
@Composable
private fun LibraryFloorPlan(
    buildings: List<SeatBuilding>,
    selectedAreaId: Long?,
    onSelect: (SeatArea) -> Unit,
) {
    val t = InkTokens.current
    val spots = remember(buildings) { LibraryFloorPlanLayout.arrange(buildings) }
    val corridor = remember(spots) { LibraryFloorPlanLayout.corridorPolyline() }
    val planHeight = LibraryFloorPlanLayout.preferredHeightDp(spots).dp
    val archCount = spots.count { it.onArch }
    val title = buildings.map { it.name.ifBlank { "场馆 ${it.id}" } }.joinToString(" / ")
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("楼层平面示意", fontSize = 12.sp, color = t.inkSoft, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("${spots.size} 区 · n 形占位", fontSize = 10.sp, color = t.inkFaint)
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(planHeight).clip(RoundedCornerShape(16.dp))
                .background(t.cardAlt.copy(alpha = 0.55f))
                .border(1.dp, t.rule.copy(alpha = 0.32f), RoundedCornerShape(16.dp))
                .semantics { contentDescription = "图书馆区域示意平面：${spots.joinToString("、") { it.buildingName + it.area.name }}" },
        ) {
            Canvas(Modifier.matchParentSize()) {
                val path = Path()
                corridor.forEachIndexed { index, (x, y) ->
                    if (index == 0) path.moveTo(x * size.width, y * size.height)
                    else path.lineTo(x * size.width, y * size.height)
                }
                drawPath(
                    path,
                    color = t.rule.copy(alpha = 0.38f),
                    style = Stroke(width = 22.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawPath(
                    path,
                    color = t.inkFaint.copy(alpha = 0.38f),
                    style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            spots.forEach { spot ->
                val selected = spot.area.id == selectedAreaId
                val width = if (spot.onArch && archCount > 5) 38.dp else 50.dp
                val height = 29.dp
                val left = (maxWidth * spot.x - width / 2).coerceIn(0.dp, maxWidth - width)
                val top = (planHeight * spot.y - height / 2).coerceIn(0.dp, planHeight - height)
                val short = remember(spot.area.name, spot.buildingName) {
                    floorPlanShortLabel(spot.area, spot.buildingName)
                }
                val fullName = spot.buildingName.ifBlank { "场馆 ${spot.buildingId}" } +
                    " · " + spot.area.name.ifBlank { "区域 ${spot.area.id}" }
                Box(
                    Modifier.offset(x = left, y = top).width(width).height(height)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) t.ink else t.paper)
                        .border(
                            if (selected) 1.5.dp else 1.dp,
                            if (selected) t.ink else t.rule.copy(alpha = 0.62f),
                            RoundedCornerShape(9.dp),
                        )
                        .semantics {
                            role = Role.Tab
                            this.selected = selected
                            contentDescription = "选择$fullName" + (spot.area.remain?.let { "，余 $it" } ?: "，余量暂缺")
                        }
                        .clickable(onClickLabel = "选择区域 $fullName") { onSelect(spot.area) }
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        short,
                        fontSize = if (width <= 40.dp) 8.sp else 9.sp,
                        color = if (selected) t.paper else t.ink,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "布局占位，非实测比例 · $title",
                fontSize = 9.sp, color = t.inkFaint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            uiSelectedAreaSummary(spots, selectedAreaId)?.let { selected ->
                Spacer(Modifier.width(6.dp))
                Text(selected, fontSize = 9.sp, color = t.olive, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

private fun uiSelectedAreaSummary(spots: List<cn.dkarbon.enroute.library.FloorPlanSpot>, selectedAreaId: Long?): String? {
    val selected = spots.firstOrNull { it.area.id == selectedAreaId } ?: return null
    return selected.area.remain?.let { "余 $it" } ?: "余量暂缺"
}

@Composable
private fun LibrarySeatGrid(seats: List<LibrarySeat>, selectedIds: Set<Long>, onToggle: (LibrarySeat) -> Unit) {
    val t = InkTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        seats.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { seat ->
                    val enabled = candidateMayBeChecked(seat)
                    val chosen = seat.id in selectedIds
                    val bg = if (chosen) t.ink else if (enabled) t.paper else t.cardAlt
                    val fg = if (chosen) t.paper else if (enabled) t.ink else t.inkFaint
                    Column(
                        Modifier.weight(1f).heightIn(min = 54.dp).clip(RoundedCornerShape(11.dp)).background(bg)
                            .border(
                                1.dp,
                                when {
                                    chosen -> t.ink
                                    enabled -> t.rule.copy(alpha = 0.55f)
                                    else -> t.rule.copy(alpha = 0.22f)
                                },
                                RoundedCornerShape(11.dp),
                            )
                            .semantics { role = Role.Checkbox; this.selected = chosen }
                            .clickable(enabled = enabled, onClickLabel = (if (chosen) "移出候选 " else "选为候选 ") + seat.displayLabel()) { onToggle(seat) }
                            .padding(horizontal = 7.dp, vertical = 8.dp),
                    ) {
                        Text(seat.displayLabel(), fontSize = 11.sp, color = fg, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            when {
                                chosen -> "已选"
                                seat.availability == SeatAvailability.ON_SITE_ONLY -> "仅现场"
                                seat.availability == SeatAvailability.UNAVAILABLE -> "不可用"
                                else -> "待校验"
                            },
                            fontSize = 9.sp, color = if (chosen) t.paper.copy(alpha = 0.8f) else t.inkFaint, maxLines = 1,
                        )
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LibraryTimeField(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = InkTokens.current
    Column(
        modifier.clip(RoundedCornerShape(11.dp)).border(1.dp, t.rule.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
            .clickable(onClickLabel = "修改$label") { onClick() }.padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(label, fontSize = 9.sp, color = t.inkFaint)
        Text(value, fontSize = 17.sp, color = t.ink, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun LibraryReadProblem(message: String, onRetry: () -> Unit) {
    val t = InkTokens.current
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(message, fontSize = 12.sp, color = t.inkSoft, lineHeight = 18.sp)
        Text("重试", fontSize = 12.sp, color = t.ink, modifier = Modifier.padding(top = 5.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = onRetry).padding(horizontal = 7.dp, vertical = 5.dp))
    }
}

@Composable
private fun LibraryReservationsTab(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    var pendingCancel by remember { mutableStateOf<LibraryReservation?>(null) }
    var pendingUseAction by remember { mutableStateOf<Pair<LibraryReservation, String>?>(null) }
    pendingCancel?.let { record ->
        AlertDialog(
            onDismissRequest = { if (!ui.actionBusy) pendingCancel = null },
            containerColor = t.paper, titleContentColor = t.ink, textContentColor = t.inkSoft,
            title = { Text("取消这次预约？", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "${record.title ?: record.roomName ?: "图书馆座位"}\n${record.devName ?: "座位暂缺"} · ${record.resvBeginTime ?: record.startTime ?: "时间暂缺"}–${record.resvEndTime ?: record.endTime ?: "暂缺"}\n\n请求会直接提交到学校图书馆门户，是否可取消及结果以服务端为准。",
                    fontSize = 13.sp, lineHeight = 20.sp,
                )
            },
            confirmButton = {
                TextButton(enabled = !ui.actionBusy, onClick = { val record = pendingCancel; pendingCancel = null; if (record != null) vm.cancelReservation(record) }) {
                    Text("确认取消", color = t.brick, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = { TextButton(enabled = !ui.actionBusy, onClick = { pendingCancel = null }) { Text("保留", color = t.ink) } },
        )
    }
    pendingUseAction?.let { (record, action) ->
        val title = when (action) {
            "leave" -> "暂离座位？"
            "earlyEnd" -> "提前结束本次预约？"
            else -> "签离并结束本次使用？"
        }
        AlertDialog(
            onDismissRequest = { if (!ui.actionBusy) pendingUseAction = null },
            containerColor = t.paper, titleContentColor = t.ink, textContentColor = t.inkSoft,
            title = { Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "${record.title ?: record.roomName ?: "图书馆座位"}\n${record.devName ?: "座位暂缺"}\n\n请求会直接提交到学校图书馆门户，是否允许及最终结果以服务端为准。",
                    fontSize = 13.sp, lineHeight = 20.sp,
                )
            },
            confirmButton = {
                TextButton(enabled = !ui.actionBusy, onClick = {
                    pendingUseAction = null
                    when (action) {
                        "leave" -> vm.tempLeave(record)
                        "earlyEnd" -> vm.earlyEnd(record)
                        else -> vm.endReserve(record)
                    }
                }) { Text("确认提交", color = t.ink, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(enabled = !ui.actionBusy, onClick = { pendingUseAction = null }) { Text("返回", color = t.inkSoft) } },
        )
    }
    ui.renewalRecord?.let { record ->
        AlertDialog(
            onDismissRequest = vm::dismissRenewal,
            containerColor = t.paper, titleContentColor = t.ink, textContentColor = t.inkSoft,
            title = { Text("延长使用时间", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text("${record.title ?: record.roomName ?: "图书馆座位"} · ${record.devName ?: "座位暂缺"}", fontSize = 12.sp, lineHeight = 18.sp)
                    val quote = ui.renewalQuote
                    when {
                        ui.renewalLoading && quote == null -> LibraryBusy("正在读取可选时长…")
                        quote == null -> {
                            Text(ui.renewalMsg.ifBlank { "暂未取得续时选项" }, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(top = 9.dp))
                            TextButton(onClick = { vm.dismissRenewal(); vm.openRenewal(record) }, enabled = !ui.renewalLoading) { Text("重新读取", color = t.ink) }
                        }
                        else -> {
                            if (ui.renewalMsg.isNotBlank()) Text(ui.renewalMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(top = 7.dp, bottom = 4.dp))
                            Text("选择门户返回的续时时长（分钟）；提交结果以服务端为准。", fontSize = 11.sp, color = t.inkFaint, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                            Column(Modifier.fillMaxWidth().heightIn(max = 230.dp).verticalScroll(rememberScrollState()).padding(top = 6.dp)) {
                                quote.options.forEach { duration ->
                                    OutlinedButton(
                                        onClick = { vm.confirmRenewal(duration) }, enabled = !ui.renewalLoading,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                        shape = RoundedCornerShape(9.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = t.ink, disabledContentColor = t.inkFaint),
                                        border = BorderStroke(1.dp, t.rule.copy(alpha = 0.45f)),
                                    ) { Text("$duration 分钟", fontSize = 13.sp) }
                                }
                            }
                            if (ui.renewalLoading) LibraryBusy("正在提交续时请求…")
                        }
                    }
                }
            },
            confirmButton = { TextButton(enabled = !ui.renewalLoading, onClick = vm::dismissRenewal) { Text("关闭", color = t.ink) } },
        )
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp).navigationBarsPadding()) {
        LibrarySectionHeader("我的预约", if (ui.reservationsTotal != null) "共 ${ui.reservationsTotal} 条" else "") { vm.loadReservations() }
        if (ui.reservationsActionMsg.isNotBlank()) {
            Text(ui.reservationsActionMsg, fontSize = 12.sp, color = if (ui.actionBusy) t.inkSoft else t.ink, lineHeight = 18.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 7.dp).clip(RoundedCornerShape(8.dp)).background(t.cardAlt).padding(10.dp))
        }
        if (ui.actionBusy) LinearProgressIndicator(Modifier.fillMaxWidth().height(1.dp), color = t.ink, trackColor = t.cardAlt)
        when {
            !ui.sessionUsable -> {
                LibraryGate(if (ui.sessionExpired) "门户会话已过期，重新登录后可查看预约。" else "登录图书馆门户后可查看和管理自己的预约。", vm::openLogin)
            }
            ui.reservationsLoading && ui.reservations == null -> LibraryBusy("正在读取预约记录…")
            ui.reservationsMsg.isNotBlank() && ui.reservations == null -> LibraryReadProblem(ui.reservationsMsg, vm::loadReservations)
            ui.reservations.isNullOrEmpty() -> {
                if (ui.reservationsMsg.isNotBlank()) Text(ui.reservationsMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(bottom = 8.dp))
                Text("暂无预约记录", fontSize = 15.sp, color = t.inkSoft, modifier = Modifier.padding(top = 28.dp))
                Text("仅显示图书馆门户当前返回的记录。", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 7.dp))
            }
            else -> {
                if (ui.reservationsLoading) LinearProgressIndicator(Modifier.fillMaxWidth().height(1.dp), color = t.ink, trackColor = t.cardAlt)
                if (ui.reservationsMsg.isNotBlank()) Text(ui.reservationsMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(bottom = 7.dp))
                ui.reservations.orEmpty().forEach { record ->
                    LibraryReservationCard(
                        record = record, ui = ui, vm = vm,
                        onCancel = { pendingCancel = record },
                        onUseAction = { action -> pendingUseAction = record to action },
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun LibrarySectionHeader(title: String, trailer: String, onRefresh: () -> Unit) {
    val t = InkTokens.current
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 15.sp, color = t.ink, fontWeight = FontWeight.SemiBold)
        if (trailer.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(trailer, fontSize = 10.sp, color = t.inkFaint)
        }
        Spacer(Modifier.weight(1f))
        Text("刷新", fontSize = 12.sp, color = t.ink, modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable(onClick = onRefresh).padding(horizontal = 6.dp, vertical = 5.dp))
    }
}

@Composable
private fun LibraryGate(message: String, onLogin: () -> Unit) {
    val t = InkTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 26.dp).clip(RoundedCornerShape(13.dp)).background(t.cardAlt).padding(16.dp)) {
        Text(message, fontSize = 13.sp, color = t.inkSoft, lineHeight = 20.sp)
        OutlinedButton(onClick = onLogin, modifier = Modifier.padding(top = 12.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = t.ink), border = BorderStroke(1.dp, t.rule.copy(alpha = 0.55f)), shape = RoundedCornerShape(10.dp)) {
            Text("登录门户", fontSize = 13.sp)
        }
    }
}

@Composable
private fun LibraryBusy(message: String) {
    val t = InkTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 26.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(17.dp), color = t.inkFaint, strokeWidth = 1.4.dp)
        Spacer(Modifier.width(9.dp))
        Text(message, fontSize = 12.sp, color = t.inkFaint)
    }
}

@Composable
private fun LibraryReservationCard(
    record: LibraryReservation,
    ui: LibraryUiState,
    vm: LibrarySeatsViewModel,
    onCancel: () -> Unit,
    onUseAction: (String) -> Unit,
) {
    val t = InkTokens.current
    val busy = ui.actionBusy || ui.renewalLoading
    val active = record.statusText.contains("生效中") || vm.canTempLeaveOrSignOff(record)
    Surface(color = t.cardAlt, shape = RoundedCornerShape(13.dp), border = BorderStroke(1.dp, t.rule.copy(alpha = 0.23f))) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(record.title?.takeIf(String::isNotBlank) ?: record.roomName?.takeIf(String::isNotBlank) ?: "预约记录", fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                Text(record.statusText, fontSize = 10.sp, color = if (active) t.olive else t.inkSoft, modifier = Modifier.clip(RoundedCornerShape(6.dp)).border(1.dp, if (active) t.olive.copy(alpha = 0.55f) else t.rule.copy(alpha = 0.38f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp))
            }
            val place = listOfNotNull(record.roomName?.takeIf(String::isNotBlank), record.devName?.takeIf(String::isNotBlank)).distinct().joinToString(" · ")
            if (place.isNotBlank()) Text(place, fontSize = 12.sp, color = t.inkSoft, modifier = Modifier.padding(top = 7.dp))
            val begin = record.resvBeginTime?.takeIf(String::isNotBlank) ?: record.startTime?.takeIf(String::isNotBlank)
            val end = record.resvEndTime?.takeIf(String::isNotBlank) ?: record.endTime?.takeIf(String::isNotBlank)
            Text("${begin ?: "暂缺"}  →  ${end ?: "暂缺"}", fontSize = 11.sp, color = t.inkSoft, modifier = Modifier.padding(top = 6.dp))
            record.gmtCreate?.takeIf(String::isNotBlank)?.let { Text("创建 $it", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(top = 4.dp)) }
            val showLeave = vm.canTempLeaveOrSignOff(record)
            val showRenew = vm.canRenew(record)
            val showEarlyEnd = vm.canEarlyEnd(record)
            val showCancel = record.canRequestCancel && !record.statusText.contains("已完成") && !record.statusText.contains("违约") && !record.statusText.contains("审核未通过")
            if (!ui.sessionUsable) {
                Text("重新登录后可操作此预约。", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(top = 7.dp))
            } else if (showLeave || showRenew || showEarlyEnd || showCancel) {
                Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (showLeave) TextButton(enabled = !busy, onClick = { onUseAction("leave") }, colors = ButtonDefaults.textButtonColors(contentColor = t.ink)) { Text("暂离", fontSize = 12.sp) }
                    if (showRenew) TextButton(enabled = !busy, onClick = { vm.openRenewal(record) }, colors = ButtonDefaults.textButtonColors(contentColor = t.ink)) { Text("续时", fontSize = 12.sp) }
                    if (showEarlyEnd) TextButton(enabled = !busy, onClick = { onUseAction("earlyEnd") }, colors = ButtonDefaults.textButtonColors(contentColor = t.inkSoft)) { Text("提前结束", fontSize = 12.sp) }
                    if (record.resvId != null && record.resvId > 0L && (showLeave || showRenew)) {
                        TextButton(enabled = !busy, onClick = { onUseAction("signOff") }, colors = ButtonDefaults.textButtonColors(contentColor = t.inkSoft)) { Text("签离", fontSize = 12.sp) }
                    }
                    if (showCancel) TextButton(enabled = !busy, onClick = onCancel, colors = ButtonDefaults.textButtonColors(contentColor = t.brick)) { Text("取消预约", fontSize = 12.sp) }
                }
            } else {
                Text("此记录当前没有可用的预约操作。", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(top = 7.dp))
            }
        }
    }
}

@Composable
private fun LibraryCreditsTab(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp).navigationBarsPadding()) {
        LibrarySectionHeader("信用记录", ui.creditsTotal?.let { "共 $it 条" }.orEmpty()) {
            vm.loadCredits()
            vm.loadCreditSurplus()
        }
        when {
            !ui.sessionUsable -> LibraryGate(if (ui.sessionExpired) "门户会话已过期，重新登录后可读取自己的信用记录。" else "登录图书馆门户后可读取自己的信用记录。", vm::openLogin)
            else -> {
                Text("可用余量", fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 7.dp))
                when {
                    ui.creditSurplusLoading && ui.creditSurplus == null -> LibraryBusy("正在读取信用余量…")
                    ui.creditSurplus == null -> LibraryReadProblem(ui.creditSurplusMsg.ifBlank { "暂未读到信用余量" }, vm::loadCreditSurplus)
                    else -> {
                        if (ui.creditSurplusMsg.isNotBlank()) Text(ui.creditSurplusMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(bottom = 6.dp))
                        if (ui.creditSurplus.lines.isEmpty()) Text("门户返回了空的余量字段", fontSize = 12.sp, color = t.inkFaint, modifier = Modifier.padding(bottom = 5.dp))
                        else Surface(color = t.cardAlt, shape = RoundedCornerShape(11.dp), border = BorderStroke(1.dp, t.rule.copy(alpha = 0.23f))) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp)) {
                                ui.creditSurplus.lines.forEach { (key, value) ->
                                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                        Text(key, fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.weight(0.42f))
                                        Text(value, fontSize = 12.sp, color = t.inkSoft, modifier = Modifier.weight(0.58f))
                                    }
                                }
                            }
                        }
                        Text("以上为门户返回的字段名和原值。", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(top = 5.dp, bottom = 15.dp))
                    }
                }
                Text("信用明细", fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 5.dp, bottom = 7.dp))
                when {
                    ui.creditsLoading && ui.credits == null -> LibraryBusy("正在读取信用记录…")
                    ui.creditsMsg.isNotBlank() && ui.credits == null -> LibraryReadProblem(ui.creditsMsg, vm::loadCredits)
                    ui.credits.isNullOrEmpty() -> {
                        if (ui.creditsMsg.isNotBlank()) Text(ui.creditsMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(bottom = 8.dp))
                        Text("暂无信用记录", fontSize = 15.sp, color = t.inkSoft, modifier = Modifier.padding(top = 14.dp))
                        Text("门户返回空列表；没有记录不等于信用分为满分。", fontSize = 11.sp, color = t.inkFaint, lineHeight = 17.sp, modifier = Modifier.padding(top = 7.dp))
                    }
                    else -> {
                if (ui.creditsLoading) LinearProgressIndicator(Modifier.fillMaxWidth().height(1.dp), color = t.ink, trackColor = t.cardAlt)
                if (ui.creditsMsg.isNotBlank()) Text(ui.creditsMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(bottom = 7.dp))
                ui.credits.orEmpty().forEach { record ->
                    LibraryRecordCard(record)
                    Spacer(Modifier.height(9.dp))
                }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryRecordCard(record: LibraryRecord) {
    val t = InkTokens.current
    Surface(color = t.cardAlt, shape = RoundedCornerShape(11.dp), border = BorderStroke(1.dp, t.rule.copy(alpha = 0.23f))) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp)) {
            Text(record.title, fontSize = 13.sp, color = t.ink, fontWeight = FontWeight.Medium)
            record.lines.forEach { (key, value) ->
                Row(Modifier.fillMaxWidth().padding(top = 5.dp)) {
                    Text(key, fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.width(82.dp))
                    Text(value, fontSize = 11.sp, color = t.inkSoft, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LibraryHelpTab(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp).navigationBarsPadding()) {
        LibrarySectionHeader("使用帮助", ui.help?.size?.let { "共 $it 节" }.orEmpty(), vm::loadHelp)
        when {
            !ui.sessionUsable -> LibraryGate(if (ui.sessionExpired) "门户会话已过期，重新登录后可读取使用帮助。" else "登录图书馆门户后可读取完整使用帮助。", vm::openLogin)
            ui.helpLoading && ui.help == null -> LibraryBusy("正在读取使用帮助…")
            ui.help == null -> LibraryReadProblem(ui.helpMsg.ifBlank { "使用帮助暂缺" }, vm::loadHelp)
            ui.help.isEmpty() -> {
                Text("暂无使用帮助", fontSize = 15.sp, color = t.inkSoft, modifier = Modifier.padding(top = 24.dp))
                Text("门户返回的说明列表为空。", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 7.dp))
            }
            else -> {
                if (ui.helpLoading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 8.dp).height(1.dp), color = t.ink, trackColor = t.cardAlt)
                if (ui.helpMsg.isNotBlank()) Text(ui.helpMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(bottom = 8.dp))
                ui.help.forEach { section ->
                    Surface(
                        color = t.cardAlt, shape = RoundedCornerShape(13.dp),
                        border = BorderStroke(1.dp, t.rule.copy(alpha = 0.23f)),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                            section.category?.takeIf(String::isNotBlank)?.let {
                                Text(it, fontSize = 10.sp, color = t.olive, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 5.dp))
                            }
                            Text(section.body, fontSize = 13.sp, color = t.inkSoft, lineHeight = 21.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryFeedbackTab(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    var draft by remember(ui.feedbackDraftReset) { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp).navigationBarsPadding()) {
        LibrarySectionHeader("我的反馈", ui.ownFeedback?.total?.let { "共 $it 条" }.orEmpty(), vm::loadOwnFeedback)
        if (ui.feedbackActionMsg.isNotBlank()) {
            Text(
                ui.feedbackActionMsg, fontSize = 12.sp,
                color = if (ui.feedbackBusy) t.inkSoft else t.ink, lineHeight = 18.sp,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(8.dp))
                    .background(t.cardAlt).padding(horizontal = 10.dp, vertical = 7.dp),
            )
        }
        when {
            !ui.sessionUsable -> LibraryGate(if (ui.sessionExpired) "门户会话已过期，重新登录后可查看和提交反馈。" else "登录图书馆门户后可查看自己的反馈并提交新反馈。", vm::openLogin)
            else -> {
                if (ui.feedbackBusy || ui.ownFeedbackLoading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 8.dp).height(1.dp), color = t.ink, trackColor = t.cardAlt)
                val page = ui.ownFeedback
                when {
                    page == null && ui.ownFeedbackLoading -> LibraryBusy("正在读取我的反馈…")
                    page == null -> LibraryReadProblem(ui.ownFeedbackMsg.ifBlank { "我的反馈暂缺" }, vm::loadOwnFeedback)
                    page.items.isEmpty() -> {
                        if (ui.ownFeedbackMsg.isNotBlank()) Text(ui.ownFeedbackMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(bottom = 7.dp))
                        Text("暂无反馈记录", fontSize = 13.sp, color = t.inkFaint, modifier = Modifier.padding(vertical = 5.dp))
                    }
                    else -> {
                        if (ui.ownFeedbackMsg.isNotBlank()) Text(ui.ownFeedbackMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(bottom = 7.dp))
                        page.items.forEach { item ->
                            Surface(
                                color = t.cardAlt, shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, t.rule.copy(alpha = 0.23f)),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        item.gmtCreate?.takeIf(String::isNotBlank)?.let {
                                            Text(it, fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.weight(1f))
                                        } ?: Text("日期暂缺", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.weight(1f))
                                        if (item.unread == true) {
                                            Box(Modifier.size(6.dp).clip(CircleShape).background(t.brick))
                                            Spacer(Modifier.width(5.dp))
                                            Text("有回复提示", fontSize = 10.sp, color = t.inkSoft)
                                        }
                                    }
                                    Text(item.content, fontSize = 13.sp, color = t.ink, lineHeight = 20.sp, modifier = Modifier.padding(top = 5.dp))
                                    val reply = item.reply?.takeIf(String::isNotBlank)
                                    if (reply != null) {
                                        Box(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(8.dp)).background(t.paper.copy(alpha = 0.6f)).padding(9.dp)) {
                                            Column {
                                                Text("回复", fontSize = 10.sp, color = t.inkFaint)
                                                Text(reply, fontSize = 12.sp, color = t.inkSoft, lineHeight = 18.sp, modifier = Modifier.padding(top = 3.dp))
                                            }
                                        }
                                    }
                                    if (item.unread == true && item.uuid.isNotBlank()) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            TextButton(enabled = !ui.feedbackBusy, onClick = { vm.markFeedbackRead(item) }) {
                                                Text("标记已读", fontSize = 12.sp, color = t.ink)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (ui.ownFeedbackLoading) LibraryBusy("正在刷新反馈…")
                    }
                }
                Text("提交反馈", fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 7.dp))
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it.take(1000) },
                    modifier = Modifier.fillMaxWidth(), enabled = !ui.feedbackBusy,
                    placeholder = { Text("填写需要图书馆处理的问题…", fontSize = 13.sp) },
                    minLines = 3, maxLines = 6,
                    shape = RoundedCornerShape(11.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${draft.length} / 1000", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.weight(1f))
                    Button(
                        onClick = { vm.submitFeedback(draft) },
                        enabled = draft.isNotBlank() && !ui.feedbackBusy,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = t.ink, contentColor = t.paper),
                    ) { Text(if (ui.feedbackBusy) "正在提交…" else "提交反馈", fontSize = 13.sp) }
                }
                Text("反馈内容会提交给学校图书馆门户；是否受理及回复以门户记录为准。", fontSize = 10.sp, color = t.inkFaint, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }

        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp).height(1.dp).background(t.rule.copy(alpha = 0.28f)))
        if (ui.sessionUsable) {
            LibraryContactEditor(ui, vm)
        } else {
            Text("个人联系资料", fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 5.dp))
            Text("登录后可读取门户登记的手机号与邮箱。", fontSize = 12.sp, color = t.inkFaint, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun LibraryContactEditor(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    val details = ui.contact
    LibrarySectionHeader("个人联系资料", if (details == null) "" else "来自门户", vm::loadContactDetails)
    if (ui.contactActionMsg.isNotBlank()) {
        Text(
            ui.contactActionMsg, fontSize = 12.sp, color = if (ui.contactBusy) t.inkSoft else t.ink,
            lineHeight = 18.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(8.dp))
                .background(t.cardAlt).padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
    when {
        ui.contactLoading && details == null -> LibraryBusy("正在读取联系资料…")
        details == null -> LibraryReadProblem(ui.contactMsg.ifBlank { "联系资料暂缺" }, vm::loadContactDetails)
        else -> {
            if (ui.contactBusy || ui.contactLoading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 8.dp).height(1.dp), color = t.ink, trackColor = t.cardAlt)
            if (ui.contactMsg.isNotBlank()) Text(ui.contactMsg, fontSize = 12.sp, color = t.brick, modifier = Modifier.padding(bottom = 7.dp))
            var phone by remember(details.handPhone, ui.contact) { mutableStateOf(details.handPhone.orEmpty()) }
            var email by remember(details.email, ui.contact) { mutableStateOf(details.email.orEmpty()) }
            Text("手机号", fontSize = 11.sp, color = t.inkFaint)
            OutlinedTextField(
                value = phone, onValueChange = { phone = it.take(32) }, modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
                enabled = !ui.contactBusy, singleLine = true, shape = RoundedCornerShape(10.dp),
                placeholder = { Text(details.handPhone ?: "门户未登记", fontSize = 13.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(enabled = !ui.contactBusy && phone.isNotBlank() && phone != details.handPhone, onClick = { vm.updateContact("handPhone", phone.trim()) }) {
                    Text("保存手机号", fontSize = 12.sp, color = t.ink)
                }
            }
            Text("邮箱", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 3.dp))
            OutlinedTextField(
                value = email, onValueChange = { email = it.take(120) }, modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
                enabled = !ui.contactBusy, singleLine = true, shape = RoundedCornerShape(10.dp),
                placeholder = { Text(details.email ?: "门户未登记", fontSize = 13.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("修改会直接提交到门户登记资料，结果以服务端为准。", fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.weight(1f))
                TextButton(enabled = !ui.contactBusy && email.isNotBlank() && email != details.email, onClick = { vm.updateContact("email", email.trim()) }) {
                    Text("保存邮箱", fontSize = 12.sp, color = t.ink)
                }
            }
        }
    }
}

@Composable
private fun LibraryAboutTab(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    val overview = ui.overview
    var openedNotice by remember { mutableStateOf<SeatNotice?>(null) }
    if (overview == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding()) {
            if (ui.homeLoading) LibraryBusy("正在读取图书馆公开信息…") else LibraryReadProblem(ui.homeMsg.ifBlank { "公开信息暂缺" }, vm::loadOverview)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "about-head") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(overview.title.ifBlank { "图书馆座位预约" }, fontSize = 17.sp, color = t.ink, fontWeight = FontWeight.SemiBold)
                    Text("学校图书馆门户 · 公开信息", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(top = 4.dp))
                }
                Text("刷新", fontSize = 12.sp, color = t.ink, modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable(onClick = vm::loadOverview).padding(6.dp))
            }
        }
        if (ui.homeMsg.isNotBlank()) item(key = "about-refresh-msg") { Text(ui.homeMsg, fontSize = 11.sp, color = t.brick) }
        overview.homeText?.takeIf(String::isNotBlank)?.let { text ->
            item(key = "home-text") { LibraryAboutText("预约说明", text) }
        }
        overview.aboutText?.takeIf(String::isNotBlank)?.let { text ->
            item(key = "about-text") { LibraryAboutText("场馆简介", text) }
        }
        item(key = "notice-title") { LibraryAboutHeading("公告", overview.announcements.size) }
        if (overview.announcements.isEmpty()) item(key = "notice-empty") { Text("暂无公告", fontSize = 12.sp, color = t.inkFaint) }
        items(overview.announcements, key = { "notice-${it.uuid}-${it.title.hashCode()}" }) { notice ->
            val readable = notice.contentPlain?.isNotBlank() == true
            Column(Modifier.fillMaxWidth().then(if (readable) Modifier.clip(RoundedCornerShape(8.dp)).clickable { openedNotice = notice } else Modifier).padding(vertical = 7.dp)) {
                Text(notice.title.ifBlank { "公告标题暂缺" }, fontSize = 13.sp, color = t.ink, lineHeight = 19.sp)
                Text(listOfNotNull(notice.gmtCreate?.takeIf(String::isNotBlank), if (readable) "查看正文" else "正文暂缺").joinToString(" · "), fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(top = 3.dp))
            }
        }
        item(key = "faq-title") { LibraryAboutHeading("常见问题", overview.faqs.size) }
        if (overview.faqs.isEmpty()) item(key = "faq-empty") { Text("暂无常见问题", fontSize = 12.sp, color = t.inkFaint) }
        items(overview.faqs.size, key = { "faq-$it" }) { index -> LibraryRecordCard(overview.faqs[index]) }
        item(key = "feedback-title") { LibraryAboutHeading("公开反馈", overview.publicFeedback.size) }
        if (overview.publicFeedback.isEmpty()) item(key = "feedback-empty") { Text("暂无公开反馈", fontSize = 12.sp, color = t.inkFaint) }
        items(overview.publicFeedback.size, key = { "feedback-$it" }) { index -> LibraryRecordCard(overview.publicFeedback[index]) }
        item(key = "about-foot") {
            Text("信息来自图书馆门户公开接口；本页不代替学校门户，成功与否以服务端记录为准。", fontSize = 10.sp, color = t.inkFaint, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
    openedNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { openedNotice = null },
            containerColor = t.paper,
            titleContentColor = t.ink,
            textContentColor = t.inkSoft,
            title = { Text(notice.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp) },
            text = {
                Column {
                    notice.gmtCreate?.let { Text(it, fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(bottom = 10.dp)) }
                    Text(
                        notice.contentPlain.orEmpty(),
                        fontSize = 13.sp,
                        lineHeight = 22.sp,
                        modifier = Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { openedNotice = null }) { Text("关闭", color = t.ink) } },
        )
    }
}

@Composable
private fun LibraryAboutHeading(title: String, count: Int) {
    val t = InkTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(7.dp))
        Text(count.toString(), fontSize = 10.sp, color = t.inkFaint)
    }
    Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(1.dp).background(t.rule.copy(alpha = 0.23f)))
}

@Composable
private fun LibraryAboutText(title: String, text: String) {
    val t = InkTokens.current
    Column(Modifier.fillMaxWidth()) {
        Text(title, fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 7.dp))
        Text(text, fontSize = 12.sp, color = t.inkSoft, lineHeight = 20.sp)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PortalLoginDialog(onDismiss: () -> Unit, onSession: (String) -> Unit) {
    val t = InkTokens.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    DisposableEffect(Unit) {
        onDispose {
            handler.removeCallbacksAndMessages(null)
            val view = webView
            webView = null
            runCatching {
                view?.stopLoading()
                view?.removeAllViews()
                (view?.parent as? ViewGroup)?.removeView(view)
                view?.destroy()
            }
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = t.paper) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("登录图书馆门户", fontSize = 17.sp, color = t.ink, fontWeight = FontWeight.SemiBold)
                        Text("通过学校统一身份认证；本应用只保存门户会话令牌，不保存密码。", fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 3.dp))
                    }
                    TextButton(onClick = onDismiss, colors = ButtonDefaults.textButtonColors(contentColor = t.ink)) { Text("关闭", fontSize = 13.sp) }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(t.rule.copy(alpha = 0.25f)))
                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    factory = { context ->
                        WebView(context).apply {
                            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.setSupportMultipleWindows(false)
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            setBackgroundColor(android.graphics.Color.WHITE)
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String?) {
                                    if (url?.contains(portalHost) != true) return
                                    val poll = object : Runnable {
                                        override fun run() {
                                            val current = webView ?: return
                                            runCatching {
                                                current.evaluateJavascript(
                                                    "(function(){try{return sessionStorage.getItem('userInfo')||''}catch(e){return ''}})()",
                                                ) { value ->
                                                    if (!value.isNullOrBlank() && value != "null" && value != "\"\"" && value != "\"null\"") {
                                                        onSession(value)
                                                    }
                                                }
                                            }
                                            handler.postDelayed(this, 800)
                                        }
                                    }
                                    handler.removeCallbacksAndMessages(null)
                                    handler.postDelayed(poll, 650)
                                }
                            }
                            webView = this
                            loadUrl(portalHomeUrl)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun LibraryRunDialog(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    val state = ui.run ?: return
    val seat = when (state) {
        is RunState.Preparing -> state.seat
        is RunState.AwaitingCaptcha -> state.seat
        is RunState.Submitting -> state.seat
        is RunState.Success -> state.seat
        is RunState.Uncertain -> state.seat
        else -> null
    }
    val index = when (state) {
        is RunState.Preparing -> state.index
        is RunState.AwaitingCaptcha -> state.index
        is RunState.Submitting -> state.index
        is RunState.Success -> state.index
        is RunState.Uncertain -> state.index
        else -> null
    }
    val total = ui.selectedSeats.size.coerceAtLeast((index ?: 0) + 1)
    val terminal = state is RunState.Success || state is RunState.Exhausted || state is RunState.Stopped || state is RunState.SessionExpired || state is RunState.Uncertain
    val awaiting = state as? RunState.AwaitingCaptcha
    var captchaInput by remember(
        awaiting?.index, awaiting?.seat?.id, awaiting?.captcha?.bytes?.contentHashCode(),
    ) { mutableStateOf("") }
    val title = when (state) {
        RunState.Idle -> "准备预约"
        is RunState.Preparing -> "准备第 ${state.index + 1} 个候选"
        is RunState.AwaitingCaptcha -> "输入图形验证码"
        is RunState.Submitting -> "正在提交预约"
        is RunState.Success -> "预约已被接受"
        RunState.Exhausted -> "候选已尝试完"
        RunState.Stopped -> "已停止"
        RunState.SessionExpired -> "会话已过期，流程已暂停"
        is RunState.Uncertain -> "预约结果尚未确认"
    }
    AlertDialog(
        onDismissRequest = { if (terminal) vm.dismissRunResult() },
        containerColor = t.paper, titleContentColor = t.ink, textContentColor = t.inkSoft,
        title = { Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                when (state) {
                    RunState.Idle, is RunState.Preparing -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = t.inkSoft, strokeWidth = 1.5.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("${seat?.displayLabel().orEmpty()} · 第 ${(index ?: 0) + 1} 个 / 共 $total 个", fontSize = 13.sp, color = t.ink)
                        }
                        Text("先校验预约条件，再获取仅供本次使用的验证码。", fontSize = 11.sp, color = t.inkFaint, lineHeight = 17.sp, modifier = Modifier.padding(top = 10.dp))
                    }
                    is RunState.AwaitingCaptcha -> {
                        Text("${state.seat.displayLabel()}  ·  第 ${state.index + 1} 个 / 共 $total 个", fontSize = 13.sp, color = t.ink, fontWeight = FontWeight.Medium)
                        Text("${localDateLabel(ui.date)}  ${timeLabel(ui.beginMinutes)}–${timeLabel(ui.endMinutes)}", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 4.dp))
                        LibraryCaptchaImage(state.captcha)
                        OutlinedTextField(
                            value = captchaInput,
                            onValueChange = { raw ->
                                val filtered = raw.uppercase(Locale.ROOT).filter { it in 'A'..'Z' || it in '0'..'9' }.take(4)
                                captchaInput = filtered
                                if (ui.banner.isNotBlank()) vm.clearBanner()
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                            label = { Text("4 位验证码", fontSize = 12.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
                        )
                        Text(
                            if (ui.autoCaptcha) "本机正在离线识别并自动提交；若停留在此，可直接输入图中字符。每张图只提交一次，未通过会换图，每个候选最多重试三次。"
                            else "每个候选使用一张新验证码，只提交一次。自动识别已关闭，请手动输入图中字符。",
                            fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 7.dp),
                        )
                        if (ui.banner.isNotBlank()) Text(ui.banner, fontSize = 11.sp, color = t.brick, modifier = Modifier.padding(top = 6.dp))
                    }
                    is RunState.Submitting -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = t.inkSoft, strokeWidth = 1.5.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("${state.seat.displayLabel()} · 第 ${state.index + 1} 个 / 共 $total 个", fontSize = 13.sp, color = t.ink)
                        }
                        Text("本次验证码已提交，正在等待门户明确答复。请勿重复提交。", fontSize = 11.sp, color = t.inkFaint, lineHeight = 17.sp, modifier = Modifier.padding(top = 10.dp))
                    }
                    is RunState.Success -> {
                        Text("${state.seat.displayLabel()}  ·  ${localDateLabel(ui.date)} ${timeLabel(ui.beginMinutes)}–${timeLabel(ui.endMinutes)}", fontSize = 13.sp, color = t.ink, fontWeight = FontWeight.Medium, lineHeight = 19.sp)
                        Text(state.outcome.message.ifBlank { "门户已接受本次预约" }, fontSize = 12.sp, color = t.inkSoft, lineHeight = 18.sp, modifier = Modifier.padding(top = 9.dp))
                        Text("后续流程已停止。「我的预约」将重新读取记录，以服务端结果为准。", fontSize = 11.sp, color = t.inkFaint, lineHeight = 17.sp, modifier = Modifier.padding(top = 7.dp))
                    }
                    RunState.Exhausted -> {
                        Text("已按顺序尝试全部 $total 个候选，本次未获得预约。", fontSize = 13.sp, color = t.ink, lineHeight = 20.sp)
                        ui.runFailure?.takeIf(String::isNotBlank)?.let { Text("最后一次拒绝：$it", fontSize = 11.sp, color = t.inkSoft, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp)) }
                        Text("可刷新余座后重新选择候选，或调整预约时段。", fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 7.dp))
                    }
                    RunState.Stopped -> Text("本次流程已停止，后续候选不会继续请求，也不会再提交验证码。", fontSize = 13.sp, color = t.inkSoft, lineHeight = 20.sp)
                    RunState.SessionExpired -> Text("门户没有接受当前登录会话。请重新登录后再决定是否开始新的尝试；会话失效不会被计作这个座位预约失败。", fontSize = 13.sp, color = t.inkSoft, lineHeight = 20.sp)
                    is RunState.Uncertain -> {
                        Text("${state.seat.displayLabel()} · 第 ${state.index + 1} 个 / 共 $total 个", fontSize = 13.sp, color = t.ink, fontWeight = FontWeight.Medium)
                        Text(state.message?.takeIf(String::isNotBlank) ?: "未能确认最近一次请求的结果。", fontSize = 12.sp, color = t.inkSoft, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp))
                        Text("为避免重复预约，流程已暂停，不会自动切换下一个座位。请先刷新“我的预约”核对。", fontSize = 11.sp, color = t.brick, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            when (state) {
                is RunState.AwaitingCaptcha -> {
                    TextButton(
                        enabled = captchaInput.length == 4,
                        onClick = {
                            val raw = captchaInput
                            captchaInput = ""
                            vm.submitCaptcha(raw)
                        },
                    ) { Text("提交本次尝试", color = if (captchaInput.length == 4) t.ink else t.inkFaint, fontWeight = FontWeight.SemiBold) }
                }
                RunState.Idle, is RunState.Preparing, is RunState.Submitting -> Unit
                RunState.SessionExpired -> TextButton(onClick = { vm.dismissRunResult(); vm.openLogin() }) { Text("重新登录", color = t.ink, fontWeight = FontWeight.SemiBold) }
                is RunState.Uncertain -> TextButton(onClick = { vm.dismissRunResult(); vm.selectTab(LibraryTab.Reservations); vm.loadReservations() }) { Text("去我的预约核对", color = t.ink, fontWeight = FontWeight.SemiBold) }
                else -> TextButton(onClick = vm::dismissRunResult) { Text("完成", color = t.ink, fontWeight = FontWeight.SemiBold) }
            }
        },
        dismissButton = {
            when (state) {
                RunState.Idle, is RunState.Preparing, is RunState.AwaitingCaptcha, is RunState.Submitting -> {
                    if (state !is RunState.Submitting) {
                        TextButton(onClick = vm::stopQueue) { Text("停止", color = t.inkSoft) }
                    }
                }
                RunState.SessionExpired, is RunState.Uncertain -> TextButton(onClick = vm::dismissRunResult) { Text("关闭", color = t.inkSoft) }
                else -> Unit
            }
        },
    )
}

@Composable
private fun LibraryCaptchaImage(captcha: CaptchaImage) {
    val t = InkTokens.current
    val bitmap = remember(captcha) { runCatching { BitmapFactory.decodeByteArray(captcha.bytes, 0, captcha.bytes.size) }.getOrNull() }
    Box(
        Modifier.fillMaxWidth().padding(top = 10.dp).height(62.dp).clip(RoundedCornerShape(10.dp)).background(Color.White)
            .border(1.dp, t.rule.copy(alpha = 0.32f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "门户返回的图形验证码",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxHeight().padding(horizontal = 14.dp),
            )
        } else {
            Text("验证码图像无法显示，请停止后重试", fontSize = 11.sp, color = t.brick)
        }
    }
}
