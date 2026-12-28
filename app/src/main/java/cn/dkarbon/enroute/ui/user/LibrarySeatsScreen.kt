package cn.dkarbon.enroute.ui.user

import android.annotation.SuppressLint
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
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
import cn.dkarbon.enroute.library.LibraryReservation
import cn.dkarbon.enroute.library.LibrarySessionCapture
import cn.dkarbon.enroute.library.LibrarySeat
import cn.dkarbon.enroute.library.RemoteSeatJob
import cn.dkarbon.enroute.library.RemoteSeatState
import cn.dkarbon.enroute.library.RunState
import cn.dkarbon.enroute.library.SeatArea
import cn.dkarbon.enroute.library.SeatAvailability
import cn.dkarbon.enroute.library.SeatNotice
import cn.dkarbon.enroute.library.SeatBuilding
import cn.dkarbon.enroute.library.SeatMapTone
import cn.dkarbon.enroute.ui.kit.InkTabStrip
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
private val libraryTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val libraryDay = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)
private val libraryWeekday = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun localDateLabel(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)) + " " +
        libraryWeekday[date.dayOfWeek.value - 1]

private fun timeLabel(minutes: Int): String = "%02d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60)

private fun LibrarySeat.displayLabel(): String =
    label.trim().ifBlank { devName.trim() }.ifBlank { devSn.trim() }.ifBlank { "座位 ${id}" }

private fun candidateMayBeChecked(seat: LibrarySeat): Boolean = seat.candidateSelectable

@Composable
fun LibrarySeatsPage(
    modifier: Modifier = Modifier,
    vm: LibrarySeatsViewModel = viewModel(),
    onOpenTimedSeat: (() -> Unit)? = null,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val t = InkTokens.current
    LaunchedEffect(Unit) { vm.enter() }
    val tabRegistry = remember { cn.dkarbon.enroute.ui.motion.EnrTabAnchorRegistry() }

    androidx.compose.runtime.CompositionLocalProvider(
        cn.dkarbon.enroute.ui.motion.LocalEnrTabAnchors provides tabRegistry,
    ) {
    Box(modifier.fillMaxSize().background(t.paper)) {
        Column(Modifier.fillMaxSize()) {
            if (ui.tab != LibraryTab.Seats) {
                Row(
                    Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(when {
                        ui.sessionUsable -> t.olive
                        ui.sessionConnecting -> t.amber
                        else -> t.inkFaint
                    }))
                    Spacer(Modifier.width(5.dp))
                    Text(if (ui.sessionUsable) "已连接" else "未连接", fontSize = 11.sp, color = t.inkFaint)
                }
            }
            // 统一常驻子标签栏（T081 D 承物转场）：切到任何子标签时栏本身不卸载，点击的 tab 绝不消失
            LibraryTabBar(ui.tab, vm::selectTab)
            androidx.compose.animation.AnimatedContent(
                targetState = ui.tab,
                modifier = Modifier.fillMaxWidth().weight(1f),
                transitionSpec = { cn.dkarbon.enroute.ui.motion.enrSharedTabContentTransform() },
                label = "libSubTabSwitch",
            ) { targetTab ->
                Column(Modifier.fillMaxSize()) {
                    if (targetTab != LibraryTab.Seats) {
                        // D 承物落点徽章：与栏内同名 tab 配对，飞行胶囊落在这里
                        cn.dkarbon.enroute.ui.motion.EnrSubTabLandingBadge(label = targetTab.label)
                    }
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        when (targetTab) {
                            LibraryTab.Seats -> LibrarySeatStageView(ui = ui, vm = vm, onOpenTimedSeat = onOpenTimedSeat)
                            LibraryTab.TimedSeat -> TimedSeatTabPage(ui, vm)
                            LibraryTab.Reservations -> LibraryReservationsTab(ui, vm)
                            LibraryTab.Credits -> LibraryCreditsTab(ui, vm)
                            LibraryTab.More -> LibraryMoreTab(ui, vm)
                            LibraryTab.Help -> LibraryHelpTab(ui, vm)
                            LibraryTab.Feedback -> LibraryFeedbackTab(ui, vm)
                            LibraryTab.About -> LibraryAboutTab(ui, vm)
                        }
                    }
                }
            }
        }
        // 飞行胶囊层放最上层（覆盖在页面内容之上，绝不中途消失）
        cn.dkarbon.enroute.ui.motion.EnrTabFlightOverlay(
            registry = tabRegistry,
            activeLabel = ui.tab.label,
            modifier = Modifier.matchParentSize(),
        )
        SeatOccupancyDetailHost(vm)
        if (ui.loginVisible) {
            PortalLoginDialog(
                onDismiss = vm::dismissLogin,
                onSession = vm::acceptPortalSession,
                onCookies = vm::acceptPortalCookies,
            )
        }
        if (ui.runVisible && ui.run != null) {
            LibraryRunDialog(ui, vm)
        }
        if (ui.timedSeatVisible && onOpenTimedSeat == null) {
            androidx.activity.compose.BackHandler(onBack = vm::closeTimedSeat)
            TimedSeatPage(ui = ui, vm = vm)
        }
    }
    }  // CompositionLocalProvider(LocalEnrTabAnchors)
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
                } else if (ui.sessionConnecting) {
                    CircularProgressIndicator(Modifier.size(13.dp), color = t.inkFaint, strokeWidth = 1.4.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("统一身份登录中…", fontSize = 11.sp, color = t.inkSoft)
                } else {
                    Text(
                        if (ui.sessionExpired) "会话已过期" else "未登录",
                        fontSize = 11.sp, color = if (ui.sessionExpired) t.brick else t.inkFaint,
                    )
                    Text(
                        if (ui.sessionExpired) "手动重登" else "手动登录",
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

private val PRIMARY_LIBRARY_TABS = listOf(
    LibraryTab.Seats, LibraryTab.TimedSeat, LibraryTab.Reservations, LibraryTab.Credits, LibraryTab.More,
)

@Composable
private fun LibraryTabBar(selectedTab: LibraryTab, onSelect: (LibraryTab) -> Unit) {
    val tabs = PRIMARY_LIBRARY_TABS
    val activeTab = if (selectedTab in listOf(LibraryTab.Help, LibraryTab.Feedback, LibraryTab.About)) LibraryTab.More else selectedTab
    cn.dkarbon.enroute.ui.motion.EnrSharedTabStrip(
        labels = tabs.map { it.label },
        selectedIndex = tabs.indexOf(activeTab).coerceAtLeast(0),
        onSelect = { index -> onSelect(tabs[index]) },
        modifier = Modifier.padding(horizontal = 10.dp),
        equalWidth = true,
    )
}

@Composable
private fun LibrarySeatsTab(ui: LibraryUiState, vm: LibrarySeatsViewModel, onOpenTimedSeat: (() -> Unit)? = null) {
    val t = InkTokens.current
    var pickingSlot by remember { mutableStateOf<String?>(null) }
    val slotReason = ui.slotReason
    if (pickingSlot != null) {
        val isBegin = pickingSlot == "begin"
        LibrarySlotOptionsDialog(
            title = if (isBegin) "选择开始时间" else "选择结束时间",
            options = if (isBegin) ui.slotPlan.startOptions else ui.slotPlan.endOptions,
            selected = if (isBegin) ui.beginMinutes else ui.endMinutes,
            onPick = { value ->
                if (isBegin) vm.setBeginMinutes(value) else vm.setEndMinutes(value)
                pickingSlot = null
            },
            onDismiss = { pickingSlot = null },
        )
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        item(key = "date") {
            LibraryDatePicker(ui.date, vm.reservableDates(), vm::selectDate)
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
            item(key = "floor-selector") {
                LibraryFloorSelector(
                    buildings = overview.buildings,
                    selectedAreaId = ui.areaId,
                    onSelect = { area -> vm.selectArea(area.id, area.name) },
                )
            }
        }
        item(key = "booking-settings") {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(t.rule.copy(alpha = 0.28f)))
                Text("预约时段", fontSize = 12.sp, color = t.inkSoft, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LibraryTimeField("开始时间", timeLabel(ui.beginMinutes), Modifier.weight(1f)) {
                        pickingSlot = "begin"
                    }
                    LibraryTimeField("结束时间", timeLabel(ui.endMinutes), Modifier.weight(1f)) {
                        pickingSlot = "end"
                    }
                }
                val rule = ui.boardRule
                val summary = buildList {
                    if (rule != null && ui.boardOpenStart != null && ui.boardOpenEnd != null) {
                        add("开馆 ${ui.boardOpenStart}–${ui.boardOpenEnd}")
                    }
                    rule?.minResvMinutes?.let { add("最短 ${it} 分钟") }
                    rule?.maxResvMinutes?.takeIf { it > 0 }?.let { add("最长 ${it} 分钟") }
                }.joinToString(" · ")
                if (summary.isNotEmpty()) {
                    Text(summary, fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(top = 7.dp))
                }
                if (slotReason.isNotBlank()) {
                    Text(slotReason, fontSize = 11.sp, color = t.brick, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp))
                } else {
                    Text(
                        localDateLabel(ui.date) + "  " + timeLabel(ui.beginMinutes) + "–" + timeLabel(ui.endMinutes) + " · 可选时间点由门户规则计算",
                        fontSize = 11.sp, color = t.inkFaint, modifier = Modifier.padding(top = 8.dp),
                    )
                }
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
                    enabled = ui.selectedSeats.isNotEmpty() && !ui.areaLoading && slotReason.isBlank(),
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = t.ink, contentColor = t.paper, disabledContainerColor = t.cardAlt, disabledContentColor = t.inkFaint),
                ) {
                    Text(
                        if (ui.selectedSeats.isEmpty()) "开始逐个预约" else "开始逐个预约（${ui.selectedSeats.size} 个候选）",
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    "按选择顺序逐一尝试，当前座位成功即停止。手机端不运行验证码识别，由你手动输入；最终结果以门户答复为准。",
                    fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 8.dp),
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
                else -> Text("选择区域后读取实时座位；颜色按上方所选日期与起止时间计算。", fontSize = 11.sp, color = t.inkFaint, lineHeight = 17.sp)
            }
        }
        if (ui.boardSeats.isNotEmpty()) {
            item(key = "seat-map") {
                val artwork = when {
                    ui.seatBackground != null -> LibrarySeatBackground.Ready(ui.seatBackground)
                    ui.seatBackgroundLoading -> LibrarySeatBackground.Loading()
                    ui.seatBackgroundMsg.isNotBlank() -> LibrarySeatBackground.Failed(detail = ui.seatBackgroundMsg)
                    else -> LibrarySeatBackground.Absent
                }
                LibrarySeatMap(
                    seats = ui.boardSeats,
                    selectedIds = ui.selectedSeats.map { it.id }.toSet(),
                    background = artwork,
                    onToggle = vm::openSeatDetail,
                    canSelect = { true },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                if (ui.seatBackgroundLoading) {
                    Text("正在读取馆方座位底图…", fontSize = 11.sp, color = t.inkFaint,
                        modifier = Modifier.padding(top = 6.dp))
                } else if (ui.seatBackgroundMsg.isNotBlank()) {
                    Text(ui.seatBackgroundMsg, fontSize = 11.sp, color = t.brick,
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
            item(key = "legend") {
                val rule = ui.boardRule
                val isJudgLimit = rule != null && ((rule.limit ?: 0) and 128) != 0
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                    val legendItems = listOf(
                        SeatMapTone.OPEN_HINT to "空闲",
                        SeatMapTone.PARTIAL_HINT to if (isJudgLimit) "暂离中" else "半空闲",
                        SeatMapTone.OCCUPIED_HINT to "已占用",
                        SeatMapTone.UNAVAILABLE to "不开放",
                        SeatMapTone.ON_SITE_ONLY to "仅现场",
                    )
                    legendItems.forEach { (tone, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val dotColor = when (tone) {
                                SeatMapTone.OPEN_HINT -> t.olive
                                SeatMapTone.PARTIAL_HINT -> t.amber
                                SeatMapTone.OCCUPIED_HINT -> t.amber.copy(alpha = 0.55f)
                                SeatMapTone.UNAVAILABLE -> t.inkFaint.copy(alpha = 0.5f)
                                else -> t.rust
                            }
                            Box(
                                Modifier.size(9.dp).clip(CircleShape)
                                    .background(if (tone == SeatMapTone.ON_SITE_ONLY || tone == SeatMapTone.OCCUPIED_HINT) Color.Transparent else dotColor)
                                    .border(1.5.dp, dotColor, CircleShape)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(label, fontSize = 10.sp, color = t.inkSoft)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(t.ink))
                        Spacer(Modifier.width(4.dp))
                        Text("已选 ${ui.selectedSeats.size}", fontSize = 10.sp, color = t.inkSoft)
                    }
                }
                Text(
                    "颜色按当前所选日期与时段计算；提交前仍以门户逐座校验为准。",
                    fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 5.dp),
                )
            }
        }
        item(key = "timed-seat") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(t.cardAlt)
                    .clickable(onClickLabel = "打开定时抢座") { if (onOpenTimedSeat != null) onOpenTimedSeat() else vm.openTimedSeat() }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("定时抢座", fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(if (ui.remoteHasTicket) "查看进度 ›" else "设置 ›", fontSize = 12.sp, color = t.inkSoft)
                }
                Text(
                    when {
                        ui.remoteHasTicket && ui.remoteJob?.state == null -> "已有一条定时任务，进入查看服务器回报"
                        ui.remoteJob?.state == cn.dkarbon.enroute.library.RemoteSeatState.Scheduled -> "计划已登记，等待到点执行 · 查看回报 ›"
                        ui.remoteJob?.state != null -> "最近任务：${ui.remoteJob!!.state.label} · 查看逐步回报 ›"
                        ui.sessionUsable -> "设定未来时刻自动执行候选座位，每一步结果由服务器回报"
                        else -> "使用统一身份自动登录后可创建定时任务"
                    },
                    fontSize = 11.sp, color = t.inkSoft, lineHeight = 16.sp, modifier = Modifier.padding(top = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun LibrarySlotOptionsDialog(
    title: String,
    options: List<Int>,
    selected: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val t = InkTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = t.paper,
        titleContentColor = t.ink,
        title = { Text(title, fontSize = 15.sp) },
        text = {
            if (options.isEmpty()) {
                Text("当前日期或预约规则下没有可选时间点。", fontSize = 12.sp, color = t.inkSoft)
            } else {
                LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(options.size) { index ->
                        val m = options[index]
                        val active = m == selected
                        Text(
                            timeLabel(m), fontSize = 14.sp,
                            color = if (active) t.paper else t.ink,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(if (active) t.ink else t.cardAlt)
                                .clickable { onPick(m) }.padding(horizontal = 12.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭", color = t.ink) } },
    )
}

@Composable
private fun LibraryDatePicker(selected: LocalDate, dates: List<LocalDate>, onSelect: (LocalDate) -> Unit) {
    val t = InkTokens.current
    val today = LocalDate.now()
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(selected.format(libraryDay), fontSize = 14.sp, color = t.ink, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("预约日期", fontSize = 10.sp, color = t.inkFaint)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            dates.forEach { date ->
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
                    Text(if (date == today) "今天" else libraryWeekday[date.dayOfWeek.value - 1], fontSize = 9.sp, color = if (active) t.paper.copy(alpha = 0.78f) else t.inkFaint)
                    Text(date.dayOfMonth.toString(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (active) t.paper else t.ink, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

/**
 * Select a real building/floor and then one of its portal-provided areas. No invented geometry:
 * the actual seat plan appears below only after the portal returns that area's seat coordinates.
 */
@Composable
private fun LibraryFloorSelector(
    buildings: List<SeatBuilding>,
    selectedAreaId: Long?,
    onSelect: (SeatArea) -> Unit,
) {
    val t = InkTokens.current
    val areaBuildingId = remember(selectedAreaId, buildings) {
        buildings.firstOrNull { building -> building.areas.any { it.id == selectedAreaId } }?.id
    }
    var pickedBuildingId by remember(buildings) { mutableStateOf<Long?>(null) }
    val building = buildings.firstOrNull { it.id == pickedBuildingId }
        ?: buildings.firstOrNull { it.id == areaBuildingId }
        ?: buildings.first()
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            buildings.forEach { item ->
                val selected = item.id == building.id
                val label = item.name.ifBlank { "场馆 ${item.id}" }
                Text(
                    label,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) t.paper else t.ink,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clip(RoundedCornerShape(9.dp))
                        .background(if (selected) t.ink else t.cardAlt.copy(alpha = 0.62f))
                        .border(1.dp, if (selected) t.ink else t.rule.copy(alpha = 0.45f), RoundedCornerShape(9.dp))
                        .semantics {
                            role = Role.Tab
                            this.selected = selected
                            contentDescription = "选择楼层 $label"
                        }
                        .clickable(onClickLabel = "查看 $label 的区域") { pickedBuildingId = item.id }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
        if (building.areas.isEmpty()) {
            Text("这一层暂未返回可预约区域。", fontSize = 11.sp, color = t.inkFaint)
        }
        building.areas.chunked(2).forEach { rowAreas ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowAreas.forEach { area ->
                    val selected = area.id == selectedAreaId
                    val remain = area.remain?.let { count ->
                        area.total?.let { total -> "余 $count / $total" } ?: "余 $count"
                    } ?: "余量暂缺"
                    val label = area.name.ifBlank { "区域 ${area.id}" }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                            .background(if (selected) t.ink else t.cardAlt.copy(alpha = 0.42f))
                            .border(
                                1.dp,
                                if (selected) t.ink else t.rule.copy(alpha = 0.42f),
                                RoundedCornerShape(11.dp),
                            )
                            .semantics {
                                role = Role.Tab
                                this.selected = selected
                                contentDescription = "选择区域 ${building.name} $label，$remain"
                            }
                            .clickable(onClickLabel = "选择区域 $label") { onSelect(area) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) t.paper else t.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            remain,
                            fontSize = 10.sp,
                            color = if (selected) t.paper.copy(alpha = 0.78f) else t.inkFaint,
                            maxLines = 1,
                        )
                    }
                }
                if (rowAreas.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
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
internal fun LibraryTimeField(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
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

/** 图书馆一级标签「定时抢座」：完整承载计划表单、专属候选选座与服务器进度回报（内含授权弹层） */
@Composable
private fun TimedSeatTabPage(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    Box(Modifier.fillMaxSize().background(InkTokens.current.paper).navigationBarsPadding()) {
        TimedSeatPage(ui = ui, vm = vm, onOpenReservations = {
            vm.selectTab(LibraryTab.Reservations)
            vm.loadReservations()
        })
    }
}

@Composable
private fun LibraryMoreTab(ui: LibraryUiState, vm: LibrarySeatsViewModel) {
    val t = InkTokens.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("图书馆服务与说明", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
        listOf(
            Triple(LibraryTab.Help, "使用帮助", "预约规则、签到与违约说明"),
            Triple(LibraryTab.Feedback, "意见反馈", "向馆方提交问题并查看回复"),
            Triple(LibraryTab.About, "关于座位预约", "门户来源、开放时间与本机凭据说明"),
        ).forEach { (tab, title, sub) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.cardAlt)
                    .clickable { vm.selectTab(tab) }.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = t.ink)
                    Text(sub, fontSize = 11.sp, color = t.inkFaint)
                }
                Text("›", fontSize = 18.sp, color = t.inkFaint)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("会话管理", fontSize = 12.sp, color = t.inkFaint)
        OutlinedButton(onClick = vm::forgetLogin, modifier = Modifier.fillMaxWidth()) { Text("退出本机图书馆登录", color = t.brick) }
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
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val scopes = listOf(
                Triple("未开始/已开始", false, 6),
                Triple("全部", false, 1 + 2 + 4 + 8 + 32 + 256 + 512 + 1024 + 64 + 2048 + 128 + 16 + 8192),
                Triple("待签离", true, ui.reservationsNeedStatus),
            )
            scopes.forEach { (label, signOff, need) ->
                val active = ui.signOffOnly == signOff && (!signOff && ui.reservationsNeedStatus == need || signOff)
                Text(
                    label, fontSize = 11.sp,
                    color = if (active) t.paper else t.inkSoft,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp))
                        .background(if (active) t.ink else t.cardAlt)
                        .clickable(enabled = !ui.reservationsLoading) { vm.setReservationScope(signOff, need) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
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
                Text(if (ui.signOffOnly) "暂无待签离记录" else "暂无预约记录", fontSize = 15.sp, color = t.inkSoft, modifier = Modifier.padding(top = 28.dp))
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
    val caps = vm.reservationCapabilities(record)
    val active = record.isActive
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
            if (record.shouldShowLatestCheckInTime && !record.latestCheckInTime.isNullOrBlank()) {
                Text("最晚签到 ${record.latestCheckInTime}", fontSize = 10.sp, color = t.brick, modifier = Modifier.padding(top = 4.dp))
            }
            val showLeave = caps.canTempLeave
            val showRenew = caps.canRenew
            val showEarlyEnd = caps.canEarlyEnd
            val showCancel = caps.canCancel
            if (!ui.sessionUsable) {
                Text("重新登录后可操作此预约。", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(top = 7.dp))
            } else if (ui.signOffOnly) {
                if (caps.canSignOff) {
                    Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !busy, onClick = { onUseAction("signOff") }, colors = ButtonDefaults.textButtonColors(contentColor = t.ink)) { Text("签离", fontSize = 12.sp) }
                    }
                } else {
                    Text("已签离或不满足签离条件", fontSize = 10.sp, color = t.inkFaint, modifier = Modifier.padding(top = 7.dp))
                }
            } else if (showLeave || showRenew || showEarlyEnd || showCancel) {
                Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (showLeave) TextButton(enabled = !busy, onClick = { onUseAction("leave") }, colors = ButtonDefaults.textButtonColors(contentColor = t.ink)) { Text("暂离", fontSize = 12.sp) }
                    if (showRenew) TextButton(enabled = !busy, onClick = { vm.openRenewal(record) }, colors = ButtonDefaults.textButtonColors(contentColor = t.ink)) { Text("续时", fontSize = 12.sp) }
                    if (showEarlyEnd) TextButton(enabled = !busy, onClick = { onUseAction("earlyEnd") }, colors = ButtonDefaults.textButtonColors(contentColor = t.inkSoft)) { Text("提前结束", fontSize = 12.sp) }
                    if (showCancel) TextButton(enabled = !busy, onClick = onCancel, colors = ButtonDefaults.textButtonColors(contentColor = t.brick)) { Text("取消预约", fontSize = 12.sp) }
                }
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
private fun PortalLoginDialog(
    onDismiss: () -> Unit,
    onSession: (String) -> Unit,
    onCookies: (String?) -> Unit,
) {
    val t = InkTokens.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val probe = remember { LibrarySessionCapture.jsProbe() }
    DisposableEffect(Unit) {
        fun inspect(current: WebView) {
            // The SPA may store the profile in either storage, under its own origin. Evaluate on
            // every page (CAS / portal / registered landing) and let the pure parser decide.
            runCatching {
                current.evaluateJavascript(probe) { value ->
                    if (LibrarySessionCapture.hasCandidate(value)) onSession(value)
                }
            }
            // CookieManager is scoped to the portal origin only; never read CAS/external cookies.
            runCatching {
                val cookies = CookieManager.getInstance().getCookie("http://58.154.100.28/")
                if (!cookies.isNullOrBlank()) onCookies(cookies)
            }
        }
        // Poll independently of onPageFinished: a hash/SPA redirect or an unreachable external
        // landing after CAS must not stop capture. DisposableEffect cancels it when the dialog closes.
        val poll = object : Runnable {
            override fun run() {
                val current = webView ?: return
                inspect(current)
                handler.postDelayed(this, 650)
            }
        }
        handler.postDelayed(poll, 500)
        onDispose {
            handler.removeCallbacksAndMessages(null)
            runCatching { CookieManager.getInstance().flush() }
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
                Text("通过学校统一身份认证；首次登录与会话失效续登都复用本机同一份统一身份加密凭据，不另存图书馆密码。仅在自动登录失败时需在此手动登录。", fontSize = 10.sp, color = t.inkFaint, lineHeight = 15.sp, modifier = Modifier.padding(top = 3.dp))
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
                                    // Do not require portalHost: the CAS callback can land on the
                                    // registered external page, whose storage has no portal profile.
                                    // Cookies on the portal origin are still readable from WebView.
                                    runCatching {
                                        val cookies = CookieManager.getInstance().getCookie("http://58.154.100.28/")
                                        if (!cookies.isNullOrBlank()) onCookies(cookies)
                                    }
                                    runCatching {
                                        view.evaluateJavascript(probe) { value ->
                                            if (LibrarySessionCapture.hasCandidate(value)) onSession(value)
                                        }
                                    }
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
                            "手机端不运行验证码识别。每个候选使用一张新验证码，只提交一次，请手动输入图中字符；未通过时按业务规则尝试下一个候选。",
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
                    RunState.SessionExpired -> Text(
                        if (ui.sessionUsable) "门户拒绝了旧会话，本机已自动重新登录。旧会话的验证码已失效，请关闭后重新开始预约；本次请求未提交成功，不计作座位预约失败。"
                        else "门户没有接受当前登录会话，自动续登也未成功。请重新登录后再决定是否开始新的尝试；会话失效不会被计作这个座位预约失败。",
                        fontSize = 13.sp, color = t.inkSoft, lineHeight = 20.sp,
                    )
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
                RunState.SessionExpired -> if (ui.sessionUsable) {
                    TextButton(onClick = vm::dismissRunResult) { Text("关闭", color = t.ink, fontWeight = FontWeight.SemiBold) }
                } else {
                    TextButton(onClick = { vm.dismissRunResult(); vm.openLogin() }) { Text("重新登录", color = t.ink, fontWeight = FontWeight.SemiBold) }
                }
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
