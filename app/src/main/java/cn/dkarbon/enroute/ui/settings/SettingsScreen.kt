package cn.dkarbon.enroute.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.dkarbon.enroute.data.ProbeCatalog
import cn.dkarbon.enroute.data.Reminders
import cn.dkarbon.enroute.data.SessionState
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.SessionText
import cn.dkarbon.enroute.ui.TimetableViewModel
import cn.dkarbon.enroute.ui.academic.ProbeSheet
import cn.dkarbon.enroute.ui.theme.InkLevel
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.SerifFont
import kotlin.math.roundToInt

/**
 * 纸页上的小墨扣：40×22dp 的细轨，选中记墨，未选留纸；热区仍是 48dp。
 * 用自绘开关代替 Material 的大号彩色胶囊，设置页和共建区共用同一形态。
 */
@Composable
internal fun PaperSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val t = InkTokens.current
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "paperSwitch",
    )
    Box(
        modifier = modifier
            .size(48.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 40.dp, height = 22.dp)) {
            val track = Size(size.width, size.height)
            val radius = CornerRadius(size.height / 2f)
            val fade = if (enabled) 1f else 0.38f
            drawRoundRect(
                color = if (checked) t.ink.copy(alpha = fade) else t.keyPress.copy(alpha = fade),
                size = track,
                cornerRadius = radius,
            )
            val knobX = 11.dp.toPx() + progress * 18.dp.toPx()
            val knobRadius = 8.dp.toPx()
            drawCircle(color = t.paper.copy(alpha = fade), radius = knobRadius, center = Offset(knobX, size.height / 2f))
        }
    }
}

/**
 * 设置 —— 紧凑的「纸页目录」：正面只留一条工具带，正文从细线下开始。
 *
 * 不再用大刊头占掉首屏。格线、底纹各有一张随档位变化的样张，
 * 滑杆只画细墨线和刻度；明暗与预设主题用等宽分段。所有开关/确认/隐私说明保留原来的真实行为。
 */
@Composable
fun SettingsScreen(
    ui: AppState,
    vm: TimetableViewModel,
    onOpenCardSettings: () -> Unit = {},
    onOpenDebug: () -> Unit,
    onOpenAbout: () -> Unit,
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val ctx = LocalContext.current
    var confirmClearTimetable by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }
    var showDiag by remember { mutableStateOf(false) }
    var accessTick by remember { mutableStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) accessTick++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val canNotify = remember(ui.remindersEnabled, accessTick) { Reminders.canNotify(ctx) }
    val canExact = remember(ui.remindersEnabled, accessTick) { Reminders.canScheduleExact(ctx) }

    Column(modifier.fillMaxSize().background(t.paper)) {
        PaperToolbar(onBack)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // ── 01 外观 ──
            SettingsChapter("01", "外观", first = true) {
                PaperSubLabel("明暗")
                Spacer(Modifier.height(4.dp))
                PaperSegments(
                    options = listOf(0 to "跟随系统", 1 to "浅色", 2 to "深色"),
                    selected = ui.themeMode,
                    onSelect = { vm.setThemeMode(it) },
                )
                PaperSubLabel("纸面", modifier = Modifier.padding(top = 14.dp))
                Spacer(Modifier.height(4.dp))
                PaperGauge(
                    label = "格线",
                    value = ui.ruleLevel,
                    max = InkLevel.RULE_MAX,
                    kind = GaugeKind.Rule,
                    onChange = { vm.setRuleLevel(it) },
                )
                PaperGauge(
                    label = "底纹",
                    value = ui.texLevel,
                    max = InkLevel.TEX_MAX,
                    kind = GaugeKind.Texture,
                    onChange = { vm.setTexLevel(it) },
                )
                PaperSubLabel("主题", modifier = Modifier.padding(top = 14.dp))
                Spacer(Modifier.height(4.dp))
                PaperLabelsSegments(
                    labels = listOf("A", "B", "C"),
                    selectedIndex = ui.styleSet.let { v -> when (v) { cn.dkarbon.enroute.ui.theme.StyleSet.SCHOLAR -> 1; cn.dkarbon.enroute.ui.theme.StyleSet.EDITORIAL -> 2; else -> 0 } },
                    onSelectIndex = { idx ->
                        val target = cn.dkarbon.enroute.ui.theme.StyleSet.SELECTABLE.getOrElse(idx) { cn.dkarbon.enroute.ui.theme.StyleSet.HARD }
                        vm.setColorSource(cn.dkarbon.enroute.ui.theme.ColorSource.FIXED)
                        vm.setStyleSet(target)
                    },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "${cn.dkarbon.enroute.ui.theme.StyleSet.blurb(ui.styleSet)}。点选即刻生效，明暗跟随所选模式。",
                    fontSize = 11.3.sp,
                    lineHeight = 17.5.sp,
                    color = t.inkFaint,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                PaperLinkRow(
                    title = "课程表卡片",
                    detail = "版式、底色、侵蚀与幽灵",
                    onClick = onOpenCardSettings,
                )
                PaperSubLabel("桌面图标", modifier = Modifier.padding(top = 14.dp))
                Spacer(Modifier.height(6.dp))
                LauncherIconGrid()
            }

            // ── 02 上课提醒 ──
            SettingsChapter("02", "上课提醒") {
                PaperRow(
                    title = "课前提醒",
                    detail = "按课表在上课前提醒你",
                ) {
                    PaperSwitch(
                        checked = ui.remindersEnabled,
                        onCheckedChange = { vm.setRemindersEnabled(it) },
                    )
                }
                if (ui.remindersEnabled && (!canNotify || !canExact)) {
                    PaperNotice(
                        when {
                            !canNotify && !canExact -> "课前提醒还缺通知和精确闹钟权限，暂时不会按时响。"
                            !canNotify -> "还没给通知权限，提醒不会响。"
                            else -> "还没开启精确闹钟权限，提醒时间可能不准。"
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!canNotify) {
                            PaperButton(
                                text = "允许通知",
                                onClick = { vm.requestNotifPermission() },
                                color = t.brick,
                            )
                        }
                        if (!canExact) {
                            PaperButton(
                                text = "开启精确闹钟",
                                onClick = {
                                    runCatching {
                                        ctx.startActivity(
                                            Intent(
                                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                                Uri.parse("package:${ctx.packageName}"),
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }.recoverCatching {
                                        ctx.startActivity(
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:${ctx.packageName}"),
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                },
                                color = t.brick,
                            )
                        }
                    }
                }
            }

            // ── 03 数据 ──
            SettingsChapter("03", "数据") {
                PaperRow(
                    title = "已载入课程",
                    detail = "${ui.timetable?.courses?.size ?: 0} 门课 · ${SessionText.settingsLine(ui.sessionState)}",
                    detailColor = if (ui.sessionState == SessionState.Expired) t.brick else null,
                ) {
                    PaperButton("只清课表", onClick = { confirmClearTimetable = true })
                }
                if (confirmClearTimetable) {
                    PaperConfirm(
                        text = "清空课表和已排提醒？",
                        onCancel = { confirmClearTimetable = false },
                        onConfirm = { vm.clearTimetable(); confirmClearTimetable = false },
                    )
                }

                var telemetryOn by remember {
                    mutableStateOf(cn.dkarbon.enroute.data.telemetry.Telemetry.isEnabled())
                }
                PaperRow(
                    title = "匿名使用统计",
                    detail = "只发送功能使用次数，不包含学号与内容",
                ) {
                    PaperSwitch(
                        checked = telemetryOn,
                        onCheckedChange = { on ->
                            telemetryOn = on
                            cn.dkarbon.enroute.data.telemetry.Telemetry.setEnabled(on)
                        },
                    )
                }

                PaperRow(
                    title = "保持登录（自动续期）",
                    detail = ui.credStatus.ifBlank { "会话过期时用本机加密凭据自动续期" },
                ) {
                    PaperSwitch(
                        checked = ui.credEnabled,
                        onCheckedChange = { on ->
                            if (on) vm.enableKeepLogin() else vm.disableKeepLogin()
                        },
                    )
                }
                PaperRow(
                    title = "更新自动登录凭据",
                    detail = "统一身份学号与密码用设备密钥加密存在本机",
                ) {
                    PaperButton(
                        text = "更新",
                        onClick = {
                            if (ui.credEnabled) vm.openCredentialUpdate() else vm.enableKeepLogin()
                        },
                    )
                }
                PaperRow(
                    title = "清除本机保存的密码",
                    detail = "关闭或清除后立刻删除凭据密文与设备密钥",
                ) {
                    PaperButton(
                        text = "清除",
                        onClick = { vm.clearSavedPassword() },
                        color = t.brick,
                        enabled = ui.credSaved || ui.credEnabled,
                    )
                }
                if (ui.reloginMsg.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(ui.reloginMsg, fontSize = 11.3.sp, lineHeight = 17.5.sp, color = t.inkFaint)
                }

                PaperRow(
                    title = "清除所有数据",
                    detail = "连同课表、登录态、本机标注与全部缓存一起清除",
                ) {
                    PaperButton(
                        text = "清除",
                        onClick = { confirmWipe = true },
                        color = t.brick,
                    )
                }
                if (confirmWipe) {
                    PaperConfirm(
                        text = "确定清除全部？不可恢复。",
                        onCancel = { confirmWipe = false },
                        onConfirm = { vm.wipeAllData(); confirmWipe = false },
                    )
                }
                if (ui.wipeMsg.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("已清除：${ui.wipeMsg}", fontSize = 11.3.sp, lineHeight = 17.5.sp, color = t.olive)
                }
            }

            // ── 04 调试 ──
            SettingsChapter("04", "调试") {
                PaperLinkRow(
                    title = "调试日志",
                    detail = ui.debugFileUsage.ifBlank { "查看本机调试与网络日志" },
                    onClick = onOpenDebug,
                )
                PaperRow(
                    title = "保存日志到本机",
                    detail = if (ui.debugFileEnabled) {
                        ui.debugFileUsage.ifBlank { "保留 7 天 · 上限 2MB" } + "（只存本机，不上传）"
                    } else {
                        "已关闭 · 日志只留在内存，退出即丢"
                    },
                ) {
                    PaperSwitch(
                        checked = ui.debugFileEnabled,
                        onCheckedChange = { vm.setDebugLogToFile(it) },
                    )
                }
                PaperRow(
                    title = "清空历史日志",
                    detail = "只清日志，不影响登录与课表",
                ) {
                    PaperButton(
                        text = "清空",
                        onClick = { vm.clearDebugHistory() },
                    )
                }

                if (cn.dkarbon.enroute.data.AcademicSample.available) {
                    PaperRow(
                        title = "载入示例考试 / 成绩",
                        detail = "示例数据（仅调试包）",
                    ) {
                        PaperButton("载入", onClick = { vm.loadAcademicSample() })
                    }
                }

                val detail = when {
                    ui.probing -> if (ui.reloginRunning) "正在自动续期…" else "正在检测 ${ui.probe.size}/${ProbeCatalog.specs.size}"
                    ui.probe.isNotEmpty() -> {
                        val n = ui.probe.size.coerceAtMost(ProbeCatalog.specs.size)
                        val ok = (0 until n).count { i -> ui.probe[i].let { ProbeCatalog.ok(ProbeCatalog.specs[i], it) } }
                        "$ok/${ProbeCatalog.specs.size} 通"
                    }
                    else -> "教务、CAS、图书馆与成绩接口连通性"
                }
                PaperLinkRow(
                    title = "接口诊断",
                    detail = detail,
                    onClick = { showDiag = true },
                )
            }

            // ── 05 关于 ──
            SettingsChapter("05", "关于") {
                PaperLinkRow(
                    title = "关于青途",
                    detail = "版本、开源许可与数据去向",
                    onClick = onOpenAbout,
                )
                UpdateSection()
                ContributeSection(ui, vm)
            }
            Text(
                "青途 EnRoute ${cn.dkarbon.enroute.BuildConfig.VERSION_NAME} · ${cn.dkarbon.enroute.BuildConfig.VERSION_CODE}",
                fontSize = 11.3.sp,
                lineHeight = 17.5.sp,
                color = t.inkFaint,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
            )
            Spacer(Modifier.height(32.dp))
        }

        if (showDiag) {
            ProbeSheet(
                t = t,
                ui = ui,
                onRun = { vm.runProbe() },
                onDismiss = { showDiag = false },
                onLogin = { u, p -> vm.login(u, p) },
            )
        }
    }
}

// ── 纸页目录的排版零件 ─────────────────────────────────────

/**
 * 顶部只留一条 54dp 的工具带：左边的返回是一个完整 48dp 热区，标题退成小字。
 * 正文不再与巨大刊头抢首屏，滚动只发生在工具带下方。
 */
@Composable
private fun PaperToolbar(onBack: () -> Unit) {
    val t = InkTokens.current
    Row(
        Modifier.fillMaxWidth().height(52.dp).padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "返回",
                tint = t.inkSoft,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(
            "设置",
            fontSize = 15.5.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
            color = t.ink,
        )
        Spacer(Modifier.weight(1f))
        Text(
            "纸页目录",
            fontSize = 10.5.sp,
            letterSpacing = 0.4.sp,
            color = t.inkFaint,
        )
    }
}

@Composable
private fun SettingsChapter(
    number: String,
    title: String,
    first: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = InkTokens.current
    Column(Modifier.fillMaxWidth().padding(top = if (first) 8.dp else 21.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                number,
                fontSize = 10.sp,
                fontFamily = NumericFont,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                color = t.brick,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                title,
                fontSize = 16.5.sp,
                lineHeight = 23.sp,
                fontFamily = SerifFont,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                color = t.ink,
            )
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun LauncherIconGrid() {
    val t = InkTokens.current
    val ctx = LocalContext.current
    var selectedCode by remember { mutableStateOf(LauncherIcons.currentCode(ctx)) }
    Column(Modifier.fillMaxWidth()) {
        LauncherIcons.ALL.chunked(4).forEach { rowItems ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { item ->
                    val active = item.code == selectedCode
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) t.key else Color.Transparent)
                            .clickable {
                                if (LauncherIcons.apply(ctx, item.code)) {
                                    selectedCode = item.code
                                }
                            }
                            .padding(vertical = 8.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(item.previewRes),
                            contentDescription = item.name,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            item.name,
                            fontSize = 9.5.sp,
                            color = if (active) t.ink else t.inkFaint,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }
                }
                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PaperSubLabel(text: String, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp,
        color = t.inkSoft,
        modifier = modifier,
    )
}

@Composable
internal fun PaperRule(alpha: Float) {
    val t = InkTokens.current
    Box(Modifier.fillMaxWidth().height(1.dp).background(t.rule.copy(alpha = alpha)))
}

@Composable
private fun PaperRow(
    title: String,
    detail: String = "",
    detailColor: Color? = null,
    trailing: @Composable () -> Unit,
) {
    val t = InkTokens.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = t.ink,
            )
            if (detail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    detail,
                    fontSize = 11.1.sp,
                    lineHeight = 16.sp,
                    color = detailColor ?: t.inkFaint,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        trailing()
    }
}

@Composable
private fun PaperLinkRow(
    title: String,
    detail: String = "",
    onClick: () -> Unit,
) {
    val t = InkTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = t.ink,
            )
            if (detail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    detail,
                    fontSize = 11.1.sp,
                    lineHeight = 16.sp,
                    color = t.inkFaint,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Icon(
            imageVector = cn.dkarbon.enroute.ui.user.DeskGlyphs.ChevronRight,
            contentDescription = null,
            tint = t.inkSoft,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun PaperSegments(
    options: List<Pair<Int, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
) = PaperLabelsSegments(
    labels = options.map { it.second },
    selectedIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0),
    onSelectIndex = { idx -> options.getOrNull(idx)?.let { onSelect(it.first) } },
)

@Composable
private fun PaperLabelsSegments(
    labels: List<String>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
) {
    val t = InkTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(t.key, androidx.compose.foundation.shape.RoundedCornerShape(9.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val on = index == selectedIndex
            Box(
                Modifier
                    .weight(1f)
                    .height(34.dp)
                    .background(if (on) t.paper else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(7.dp))
                    .clickable { onSelectIndex(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 12.6.sp,
                    color = if (on) t.ink else t.inkSoft,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private enum class GaugeKind { Rule, Texture }

/**
 * 一档「看得见」的外观设置：左边是当前档位的真实样张，右边上排是名称/读数，下排是细墨线滑杆。
 * 行高仍是 48dp 可拖热区，但视觉重量从原来粗橙轨道收成 1–2dp 的线。
 */
@Composable
private fun PaperGauge(
    label: String,
    value: Int,
    max: Int,
    kind: GaugeKind,
    onChange: (Int) -> Unit,
) {
    val t = InkTokens.current
    val shown = value.coerceIn(0, max)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GaugeSwatch(kind, shown, Modifier.width(70.dp).height(34.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.ink,
                )
                Text(
                    "${shown.toString().padStart(2, '0')} / ${max.toString().padStart(2, '0')}",
                    fontSize = 9.5.sp,
                    lineHeight = 15.sp,
                    fontFamily = NumericFont,
                    letterSpacing = 0.5.sp,
                    color = t.inkFaint,
                )
            }
            InkRangeSlider(
                label = label,
                value = shown,
                max = max,
                onChange = onChange,
                modifier = Modifier.fillMaxWidth().height(30.dp),
            )
        }
    }
}

/** 格线样张按真实线宽/墨色画三道；底纹样张把当前档位放大成密排的小十字织纹，0 档留白。 */
@Composable
private fun GaugeSwatch(kind: GaugeKind, level: Int, modifier: Modifier) {
    val t = InkTokens.current
    val paint = when (kind) {
        GaugeKind.Rule -> modifier
            .background(t.card)
            .drawBehind {
                val a = InkLevel.ruleAlpha(level)
                if (a <= 0f) return@drawBehind
                val ink = if (InkLevel.usesInkFaint(level)) t.inkFaint else t.outline
                val stroke = InkLevel.ruleWidth(level).dp.toPx()
                val inset = 8.dp.toPx()
                for (i in 1..3) {
                    val y = size.height * i / 4f
                    drawLine(
                        color = ink.copy(alpha = a),
                        start = Offset(inset, y),
                        end = Offset(size.width - inset, y),
                        strokeWidth = stroke,
                    )
                }
            }
        // 真页底纹只有约 5%–15% 的墨量，原尺寸缩进 70×34 的样张几乎看不见。
        // 这里保留同一档位倍率，把图案压密、墨量提到样张可辨的范围；0 档仍然完全留白。
        GaugeKind.Texture -> modifier
            .background(t.paper)
            .drawBehind {
                val k = InkLevel.texScale(level)
                if (k <= 0f) return@drawBehind
                val ink = t.inkSoft.copy(alpha = (0.38f * k).coerceAtMost(0.56f))
                val sx = 16.dp.toPx()
                val sy = 12.dp.toPx()
                val arm = (3.0.dp * (0.86f + 0.12f * k.coerceAtMost(1.6f))).toPx()
                val stroke = 0.95.dp.toPx()
                var row = 0
                var y = sy * 0.75f
                while (y < size.height - 3.dp.toPx()) {
                    var x = if (row % 2 == 0) sx * 0.75f else sx * 1.25f
                    while (x < size.width - 3.dp.toPx()) {
                        drawLine(ink, Offset(x - arm, y), Offset(x + arm, y), strokeWidth = stroke)
                        drawLine(ink, Offset(x, y - arm), Offset(x, y + arm), strokeWidth = stroke)
                        x += sx
                    }
                    y += sy
                    row++
                }
            }
    }
    Box(paint.border(1.dp, t.rule.copy(alpha = 0.72f)))
}

/**
 * 紧凑离散滑杆：细墨轨 + 等宽刻度 + 描边纸色圆扣；仍按整档回调。
 * 手势热区覆盖整条 30dp 高轨道，语义上等价于一个 0..max 的进度滑杆。
 */
@Composable
private fun InkRangeSlider(
    label: String,
    value: Int,
    max: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    val latestValue by rememberUpdatedState(value.coerceIn(0, max))
    val latestChange by rememberUpdatedState(onChange)
    Canvas(
        modifier
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = latestValue.toFloat(),
                    range = 0f..max.toFloat(),
                    steps = (max - 1).coerceAtLeast(0),
                )
                setProgress { target ->
                    val next = target.roundToInt().coerceIn(0, max)
                    if (next != latestValue) latestChange(next)
                    true
                }
            }
            .pointerInput(max) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun pick(x: Float) {
                        val pad = 10.dp.toPx()
                        val usable = (size.width - pad * 2).coerceAtLeast(1f)
                        val fraction = ((x - pad) / usable).coerceIn(0f, 1f)
                        val next = (fraction * max).roundToInt().coerceIn(0, max)
                        if (next != latestValue) latestChange(next)
                    }
                    pick(down.position.x)
                    down.consume()
                    drag(down.id) { change ->
                        pick(change.position.x)
                        change.consume()
                    }
                }
            },
    ) {
        val y = size.height / 2f
        val pad = 10.dp.toPx()
        val start = pad
        val end = (size.width - pad).coerceAtLeast(start + 1f)
        val step = (end - start) / max.coerceAtLeast(1)
        val at = start + step * latestValue
        val radius = 6.5.dp.toPx()

        drawLine(
            color = t.rule.copy(alpha = 0.92f),
            start = Offset(start, y),
            end = Offset(end, y),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
        for (i in 0..max) {
            drawCircle(
                color = if (i <= latestValue) t.inkSoft else t.rule,
                radius = 1.05.dp.toPx(),
                center = Offset(start + step * i, y + 8.dp.toPx()),
            )
        }
        if (latestValue > 0) {
            drawLine(
                color = t.ink,
                start = Offset(start, y),
                end = Offset(at, y),
                strokeWidth = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        // 纸色圆扣 + 墨描边：与砖红轨道区分开，并在任意主题/壁纸取色下保持可读。
        drawCircle(t.paper, radius = radius, center = Offset(at, y))
        drawCircle(
            color = t.ink,
            radius = radius,
            center = Offset(at, y),
            style = Stroke(width = 1.7.dp.toPx()),
        )
        drawCircle(t.ink, radius = 2.dp.toPx(), center = Offset(at, y))
    }
}

@Composable
internal fun PaperButton(
    text: String,
    onClick: () -> Unit,
    color: Color? = null,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    val t = InkTokens.current
    val isBrick = color != null && color == t.brick
    val bg = when {
        !enabled -> t.key
        filled -> t.primary
        isBrick -> t.brick.copy(alpha = if (t.isDark) 0.14f else 0.075f)
        else -> t.key
    }
    val fg = when {
        !enabled -> t.inkFaint
        filled -> (if (t.isDark) Color(0xFF121413) else Color.White)
        isBrick -> t.brick
        else -> t.ink
    }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .padding(vertical = 4.dp)
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .heightIn(min = 28.dp)
                .background(bg, shape)
                .padding(horizontal = 11.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PaperNotice(text: String) {
    val t = InkTokens.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .background(
                t.brick.copy(alpha = if (t.isDark) 0.14f else 0.075f),
                androidx.compose.foundation.shape.RoundedCornerShape(11.dp),
            )
            .padding(horizontal = 13.dp, vertical = 11.dp),
    ) {
        Text(text, fontSize = 12.2.sp, lineHeight = 19.sp, color = t.inkSoft)
    }
}

@Composable
private fun PaperConfirm(text: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val t = InkTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .background(
                t.brick.copy(alpha = if (t.isDark) 0.14f else 0.075f),
                androidx.compose.foundation.shape.RoundedCornerShape(11.dp),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(text, fontSize = 12.5.sp, lineHeight = 20.sp, color = t.brick)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            PaperButton("取消", onClick = onCancel)
            Spacer(Modifier.width(6.dp))
            PaperButton("确定", onClick = onConfirm, color = t.brick)
        }
    }
}
