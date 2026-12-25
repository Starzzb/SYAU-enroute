// @ui-kit-exempt: 挂锁锁梁半圆 arcTo 为专用图元，非通用 L 角标装饰
package cn.dkarbon.enroute.ui.academic

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.dkarbon.enroute.data.ProbeCatalog
import cn.dkarbon.enroute.data.ProbeResult
import cn.dkarbon.enroute.data.ProbeSpec
import cn.dkarbon.enroute.data.SessionState
import cn.dkarbon.enroute.ui.AppState
import cn.dkarbon.enroute.ui.SessionText
import cn.dkarbon.enroute.ui.theme.InkTokenSet
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Stroke as InkStroke
import kotlin.math.PI
import kotlin.math.sin

/** 一行的高度；窗口最多放 [VIEW] 行，多出来的整叠往上滚 */
private val ROW_H = 66.dp
private const val VIEW = 6

/** 一次诊断里某一行此刻的样子 */
private enum class Phase { Acting, Ok, Reject }

/**
 * 接口诊断 —— 一张独立的半遮罩悬浮层。
 *
 * 之前「开始检测」只是嵌在页面里一条 44dp 描边长条的右格，不显眼；结果窗口只露三行、
 * 失败原因也只躲在 10.5sp 的小字里。这一版把整块搬进悬浮层：
 * - 背景压暗（纸墨色 46%），底部白色面板上滑，顶部 22dp 圆角 + 拖柄 + 右上角关闭；
 * - 标题下一行是本次事实：尚未检测 / 正在检测 N/total（带进度条）/ N 通 · N 断 · N 拒；
 * - 主按钮固定在面板底部：开始检测 → 检测中 → 重新检测；会话过期且续不回来时变「重新登录」；
 * - 锁与钥匙原样保留（92×44 动作区、开锁 34°、锈红晃动、虚线分隔），窗口放宽到 6 行。
 *
 * 会话过期（整轮被踢回登录页）时，后端会自动用本机加密保存的学号密码续期一次并整轮重探；
 * 续期失败时面板底部给一行锈红小字，主按钮改为「重新登录」，在面板内就能完成续期登录。
 *
 * @param onRun 点主按钮触发一次完整探测（[ProbeCatalog.specs] 全部条目，条数动态取 `size`）
 * @param onDismiss 点遮罩 / 右上角关闭
 * @param onLogin 面板内续期登录（学号、密码），成功后会自动重跑一轮探测
 */
@Composable
fun ProbeSheet(
    t: InkTokenSet,
    ui: AppState,
    onRun: () -> Unit,
    onDismiss: () -> Unit,
    onLogin: (String, String) -> Unit = { _, _ -> },
) {
    val total = ProbeCatalog.specs.size
    val done = ui.probe.size.coerceAtMost(total)
    val running = ui.probing
    val renewing = running && ui.reloginRunning
    val rows = (done + if (running && !renewing) 1 else 0).coerceAtMost(total)

    val okCount = (0 until done).count { i ->
        val r = ui.probe.getOrNull(i)
        r != null && ProbeCatalog.ok(ProbeCatalog.specs[i], r)
    }
    // 断里再分两笔：服务器明说「不」（403/412/429）与压根没问到，是两件事
    val refusedCount = (0 until done).count { i ->
        val r = ui.probe.getOrNull(i)
        r != null && ProbeCatalog.refused(r.status)
    }
    val failCount = done - okCount - refusedCount
    val allOk = done == total && okCount == total

    // 会话过期且续不回来：整轮一条都没通、里面有被踢回登录页的行（或根本没问出结果），
    // 并且当前登录态确实是过期（别拿旧结果冤枉一份刚续好的会话）
    val expired = !running && okCount == 0 && ui.sessionState != SessionState.Active &&
        (ui.probe.any { it.expired } || (done == 0 && ui.probeMsg.isNotBlank()))

    var showLogin by remember { mutableStateOf(false) }
    var loginUser by remember { mutableStateOf("") }
    var loginPass by remember { mutableStateOf("") }
    var loginTried by remember { mutableStateOf(false) }

    // 面板内登录成功：收起表单，换新会话立刻把整轮重新探一遍
    LaunchedEffect(showLogin, ui.sessionState, ui.timetableLoading) {
        if (showLogin && ui.sessionState == SessionState.Active && !ui.timetableLoading && loginTried) {
            showLogin = false
            loginTried = false
            loginUser = ""
            loginPass = ""
            onRun()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val sheetMax = maxHeight * 0.88f
            Box(
                Modifier
                    .fillMaxSize()
                    .background(t.ink.copy(alpha = 0.46f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = onDismiss,
                    ),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = sheetMax)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                            onClick = {},
                        )
                        .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                        .background(t.paper),
                ) {
                    // ── 拖柄 ──
                    Box(
                        Modifier
                            .padding(top = 10.dp)
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(t.ink.copy(alpha = 0.16f)),
                    )

                    // ── 标题行 ──
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 14.dp, top = 12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "接口诊断",
                                fontSize = 19.sp,
                                lineHeight = 25.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.19.sp,
                                color = t.ink,
                            )
                            Text(
                                text = "$total 个教务接口 · 只读",
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                letterSpacing = 0.23.sp,
                                color = t.inkFaint,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            CloseGlyph(t.inkSoft)
                        }
                    }

                    // ── 摘要行 ──
                    Summary(
                        t = t,
                        total = total,
                        done = done,
                        running = running,
                        renewing = renewing,
                        okCount = okCount,
                        failCount = failCount,
                        refusedCount = refusedCount,
                        allOk = allOk,
                    )

                    // ── 内容：未检测时是概览大数字，检测后是锁与钥匙的列表 ──
                    if (done == 0 && !running) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(
                                text = total.toString(),
                                fontSize = 52.sp,
                                lineHeight = 52.sp,
                                letterSpacing = (-2.08).sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = NumericFont,
                                color = t.ink,
                            )
                            Column {
                                Text(
                                    text = "个只读接口",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = t.ink,
                                )
                                Text(
                                    text = "学籍 · 课表 · 考试 · 成绩\n培养方案 · 完成情况\n大纲 · 教室查询",
                                    fontSize = 11.5.sp,
                                    lineHeight = 17.25.sp,
                                    color = t.inkFaint,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    } else if (rows > 0) {
                        ProbeWindow(
                            t = t,
                            ui = ui,
                            rows = rows,
                            maxRows = if (showLogin) 2 else VIEW,
                        )
                    } else if (!running && ui.probeMsg.isNotBlank() && !showLogin) {
                        Spacer(Modifier.height(18.dp))
                    }

                    // ── 面板内续期登录（主按钮「重新登录」点开）──
                    if (showLogin) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "登录教务系统",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = t.ink,
                            )
                            SheetInput(
                                t = t,
                                value = loginUser,
                                onChange = { loginUser = it },
                                placeholder = "学号",
                                keyboardType = KeyboardType.Number,
                            )
                            SheetInput(
                                t = t,
                                value = loginPass,
                                onChange = { loginPass = it },
                                placeholder = "密码",
                                keyboardType = KeyboardType.Password,
                                password = true,
                            )
                            val canSubmit = loginUser.isNotBlank() && loginPass.isNotBlank() && !ui.timetableLoading
                            val failed = loginTried && !ui.timetableLoading && ui.sessionState != SessionState.Active
                            val note = when {
                                ui.timetableLoading -> "正在登录…"
                                failed -> ui.timetableMsg.ifBlank { "登录没成功" }
                                else -> ""
                            }
                            if (note.isNotBlank()) {
                                Text(
                                    text = note,
                                    fontSize = 11.5.sp,
                                    lineHeight = 17.sp,
                                    color = if (failed) t.rust else t.inkSoft,
                                )
                            }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (canSubmit) t.primary else t.primary.copy(alpha = 0.55f))
                                    .clickable(enabled = canSubmit) {
                                        loginTried = true
                                        onLogin(loginUser.trim(), loginPass)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (ui.timetableLoading) "登录中…" else "登录",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = t.paper,
                                )
                            }
                        }
                    }

                    // ── 底部：一行状态 + 固定主按钮 ──
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 22.dp),
                    ) {
                        when {
                            renewing -> FootNote(t, color = t.inkSoft, text = "正在用本机保存的凭据自动续期…", spinner = true)
                            expired && !showLogin -> FootNote(t, color = t.rust, text = ui.probeMsg.ifBlank { SessionText.EXPIRED_HINT })
                            !running && ui.probeMsg.isNotBlank() && !showLogin -> FootNote(t, color = t.inkSoft, text = ui.probeMsg)
                            else -> {}
                        }

                        val enabled = !running
                        val label = when {
                            renewing -> "正在自动续期…"
                            running -> "检测中 $done / $total"
                            expired -> if (showLogin) "收起登录" else "重新登录"
                            done > 0 -> "重新检测"
                            else -> "开始检测"
                        }
                        Row(
                            Modifier
                                .padding(top = if (renewing || (!running && ui.probeMsg.isNotBlank() && !showLogin)) 12.dp else 0.dp)
                                .fillMaxWidth()
                                .height(52.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (enabled) t.primary else t.primary.copy(alpha = 0.86f))
                                .clickable(enabled = enabled) {
                                    if (expired) showLogin = !showLogin else onRun()
                                },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            when {
                                running -> {
                                    Spinner(t.paper, 13.dp)
                                    Spacer(Modifier.width(10.dp))
                                }
                                else -> {
                                    KeyGlyph(t.paper)
                                    Spacer(Modifier.width(10.dp))
                                }
                            }
                            Text(
                                text = label,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.31.sp,
                                color = t.paper,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── 摘要行 ────────────────────────────────────────────────

@Composable
private fun Summary(
    t: InkTokenSet,
    total: Int,
    done: Int,
    running: Boolean,
    renewing: Boolean,
    okCount: Int,
    failCount: Int,
    refusedCount: Int,
    allOk: Boolean,
) {
    val mono = TextStyle(fontFamily = NumericFont, fontSize = 12.sp, letterSpacing = 0.12.sp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 14.dp),
    ) {
        when {
            running && !renewing -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Text("正在检测 $done / $total", style = mono.copy(color = t.inkFaint), modifier = Modifier.weight(1f))
                    Text("只读", style = mono.copy(color = t.inkFaint))
                }
                val target = done.toFloat() / total.coerceAtLeast(1)
                val frac by animateFloatAsState(target, tween(120, easing = LinearEasing), label = "probeProgress")
                Box(
                    Modifier
                        .padding(top = 9.dp)
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(t.ink.copy(alpha = 0.08f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(frac.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(t.ink),
                    )
                }
            }

            done == 0 && !renewing -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Text("尚未检测", style = mono.copy(color = t.inkFaint), modifier = Modifier.weight(1f))
                    Text("$total 个接口", style = mono.copy(color = t.inkFaint))
                }
            }

            else -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                        Text(
                            "$okCount 通",
                            style = mono.copy(color = if (allOk) t.olive else t.inkSoft, fontWeight = FontWeight.Medium),
                        )
                        if (failCount > 0) {
                            Text("  ·  ", style = mono.copy(color = t.inkFaint))
                            Text("$failCount 断", style = mono.copy(color = t.rust, fontWeight = FontWeight.Medium))
                        }
                        if (refusedCount > 0) {
                            Text("  ·  ", style = mono.copy(color = t.inkFaint))
                            Text("$refusedCount 拒", style = mono.copy(color = t.rust, fontWeight = FontWeight.Medium))
                        }
                    }
                    Text("共 $total 项", style = mono.copy(color = t.inkFaint))
                }
            }
        }
    }
}

// ── 六行窗口 ──────────────────────────────────────────────

@Composable
private fun ProbeWindow(t: InkTokenSet, ui: AppState, rows: Int, maxRows: Int) {
    val visible = rows.coerceAtMost(maxRows)
    val windowH by animateDpAsState(
        targetValue = ROW_H * visible,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "probeWin",
    )
    val scroll = rememberScrollState()
    // 新行进来就跟到底；手动往上翻时 rows 不变，不会被强行拉回。
    LaunchedEffect(rows, maxRows, scroll.maxValue) {
        if (rows > 0 && scroll.maxValue > 0) scroll.animateScrollTo(scroll.maxValue)
    }
    val fade by animateDpAsState(
        targetValue = if (visible > 0) 18.dp else 0.dp,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "probeFade",
    )
    Box(
        Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .height(windowH)
            .clipToBounds(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(scroll),
        ) {
            for (i in 0 until rows) {
                ProbeRow(
                    t = t,
                    spec = ProbeCatalog.specs[i],
                    result = ui.probe.getOrNull(i),
                )
            }
        }
        // 窗口被切掉的行会露出半截锁与半行字。用纸色把上下边缘淡掉，只用渐隐说明「这里还能翻」。
        Box(
            Modifier
                .matchParentSize()
                .drawWithContent {
                    drawContent()
                    val h = fade.toPx()
                    if (h <= 0f) return@drawWithContent
                    val atTop = scroll.value > 2
                    val atEnd = scroll.value < scroll.maxValue - 2
                    if (atTop) {
                        drawRect(
                            Brush.verticalGradient(listOf(t.paper, t.paper.copy(alpha = 0f)), 0f, h),
                            size = Size(size.width, h),
                        )
                    }
                    if (atEnd) {
                        drawRect(
                            Brush.verticalGradient(listOf(t.paper.copy(alpha = 0f), t.paper), size.height - h, size.height),
                            size = Size(size.width, h),
                            topLeft = Offset(0f, size.height - h),
                        )
                    }
                },
        )
    }
}

// ── 一行 ──────────────────────────────────────────────────

@Composable
private fun ProbeRow(t: InkTokenSet, spec: ProbeSpec, result: ProbeResult?) {
    val phase = when {
        result == null -> Phase.Acting
        ProbeCatalog.ok(spec, result) -> Phase.Ok
        else -> Phase.Reject
    }
    val metaColor = when (phase) {
        Phase.Ok -> t.olive
        Phase.Reject -> t.rust
        Phase.Acting -> t.inkFaint
    }
    val lineColor = if (phase == Phase.Reject) t.rust.copy(alpha = 0.34f) else t.rule.copy(alpha = 0.5f)
    val dashed = phase == Phase.Reject

    Column(Modifier.fillMaxWidth().height(ROW_H)) {
        Row(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = spec.label,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (phase == Phase.Reject) t.rust else t.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = ProbeCatalog.metaLine(result),
                    fontSize = 10.5.sp,
                    lineHeight = 13.sp,
                    fontFamily = NumericFont,
                    color = metaColor,
                )
                Text(
                    text = shortPath(spec.path),
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    fontFamily = NumericFont,
                    color = t.inkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(92.dp).height(44.dp)) {
                LockKey(t = t, phase = phase)
            }
        }

        // 分隔线：断掉的那条画成虚线，把「这条没通」写进形状里
        Box(
            Modifier
                .fillMaxWidth()
                .height(InkStroke.hairline)
                .drawBehind {
                    if (dashed) {
                        drawLine(
                            color = lineColor,
                            start = Offset(0f, size.height / 2f),
                            end = Offset(size.width, size.height / 2f),
                            strokeWidth = size.height,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f)),
                        )
                    } else {
                        drawRect(lineColor)
                    }
                },
        )
    }
}

// ── 底部小字、输入框、主按钮里的图形 ──────────────────────

@Composable
private fun FootNote(t: InkTokenSet, color: Color, text: String, spinner: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 2.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (spinner) {
            Spinner(color = t.inkSoft, size = 13.dp, modifier = Modifier.padding(top = 3.dp, end = 8.dp))
        } else {
            Box(
                Modifier
                    .padding(top = 7.dp, end = 8.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Text(
            text = text,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            color = color,
        )
    }
}

@Composable
private fun SheetInput(
    t: InkTokenSet,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType,
    password: Boolean = false,
) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(fontSize = 13.sp, color = t.ink),
        cursorBrush = SolidColor(t.ink),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .border(1.dp, t.outline.copy(alpha = 0.7f), RoundedCornerShape(8.dp)),
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, fontSize = 13.sp, color = t.inkFaint)
                }
                inner()
            }
        },
    )
}

@Composable
private fun Spinner(color: Color, size: Dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "probeSpin")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(800, easing = LinearEasing)),
        label = "probeSpinAngle",
    )
    Canvas(modifier.size(size)) {
        drawArc(
            color = color,
            startAngle = angle - 90f,
            sweepAngle = 100f,
            useCenter = false,
            style = Stroke(width = this.size.width / 8f, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun CloseGlyph(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.7f / 18f * w
        drawLine(color, Offset(w * 4f / 18f, h * 4f / 18f), Offset(w * 14f / 18f, h * 14f / 18f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 14f / 18f, h * 4f / 18f), Offset(w * 4f / 18f, h * 14f / 18f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

/** 主按钮里的小钥匙：环、斜杆、两枚齿 */
@Composable
private fun KeyGlyph(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val u = size.height / 18f
        val sw = 1.7f * u
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(color, radius = 3.6f * u, center = Offset(c.x - 4.2f * u, c.y - 2.6f * u), style = Stroke(sw))
        drawLine(
            color,
            start = Offset(c.x - 1.6f * u, c.y - 0.2f * u),
            end = Offset(c.x + 6.6f * u, c.y + 4.6f * u),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
        drawLine(
            color,
            start = Offset(c.x + 3.4f * u, c.y + 2.6f * u),
            end = Offset(c.x + 2.2f * u, c.y + 5.4f * u),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
        drawLine(
            color,
            start = Offset(c.x + 5.8f * u, c.y + 4.0f * u),
            end = Offset(c.x + 4.6f * u, c.y + 6.8f * u),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}

// ── 锁与钥匙 ──────────────────────────────────────────────

/**
 * 路径只留末尾两段。
 *
 * 接口里有 3 条的路径前半段完全一样（都挂 `freeClassroom/`），从头截断会让它们
 * 看起来一模一样；从尾部截断又会让「校区别」「楼栋别」分不出来。所以保留尾巴。
 */
private fun shortPath(path: String): String {
    val p = path.replace(ProbeCatalog.TOKEN, "…")
    val parts = p.split('/').filter { it.isNotEmpty() }
    return if (parts.size <= 2) p else "…/" + parts.takeLast(2).joinToString("/")
}

@Composable
private fun LockKey(t: InkTokenSet, phase: Phase) {
    val open by animateFloatAsState(
        targetValue = if (phase == Phase.Ok) 1f else 0f,
        animationSpec = tween(230, easing = FastOutSlowInEasing),
        label = "open",
    )
    val tick by animateFloatAsState(
        targetValue = if (phase == Phase.Ok) 1f else 0f,
        animationSpec = tween(200, delayMillis = 110, easing = LinearEasing),
        label = "tick",
    )
    val keyAlpha by animateFloatAsState(
        targetValue = if (phase == Phase.Acting) 1f else 0f,
        animationSpec = if (phase == Phase.Reject) tween(220, delayMillis = 190) else tween(160),
        label = "keyA",
    )
    val keyX by animateFloatAsState(
        targetValue = when (phase) {
            Phase.Acting -> 26f
            Phase.Ok -> 44f
            Phase.Reject -> -34f
        },
        animationSpec = tween(if (phase == Phase.Reject) 240 else 300, easing = FastOutSlowInEasing),
        label = "keyX",
    )

    // 不通时锁身晃两下：sin 三个来回，幅度随时间衰减
    val shake = remember { Animatable(0f) }
    LaunchedEffect(phase) {
        if (phase == Phase.Reject) {
            shake.snapTo(0f)
            shake.animateTo(1f, tween(300, easing = LinearEasing))
        } else {
            shake.snapTo(0f)
        }
    }

    val lockColor = t.ink
    val okColor = t.olive
    val badColor = t.rust
    val keyColor = t.primary

    Canvas(Modifier.fillMaxSize()) {
        val u = size.height / 44f          // 1dp 的像素数（动作区 44dp 高）
        val cy = size.height / 2f
        // 锁：36×40，右对齐
        val lockW = 36f * u
        val lockH = 40f * u
        val ox = size.width - lockW
        val oy = cy - lockH / 2f

        val p = shake.value
        val dx = if (p < 1f) sin(p * 3f * 2f * PI.toFloat()) * 2.5f * (1f - p) * u else 0f

        drawLock(
            ink = lockColor,
            ok = okColor,
            bad = badColor,
            open = open,
            tick = tick,
            reject = phase == Phase.Reject,
            ox = ox + dx,
            oy = oy,
            u = u,
        )

        if (keyAlpha > 0.01f) {
            drawKey(
                color = if (phase == Phase.Reject) badColor else keyColor,
                alpha = keyAlpha,
                cx = ox - 40f * u + keyX * u,
                cy = cy,
                u = u,
            )
        }
    }
}

private fun DrawScope.drawLock(
    ink: Color,
    ok: Color,
    bad: Color,
    open: Float,
    tick: Float,
    reject: Boolean,
    ox: Float,
    oy: Float,
    u: Float,
) {
    val color = if (reject) bad else ink
    val stroke = Stroke(width = 2.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

    // 锁体
    drawRoundRect(
        color = color,
        topLeft = Offset(ox + 6f * u, oy + 17f * u),
        size = Size(24f * u, 18f * u),
        cornerRadius = CornerRadius(1.5f * u, 1.5f * u),
        style = stroke,
    )

    // 锁孔：开锁时淡出
    if (open < 0.99f) {
        drawCircle(color.copy(alpha = color.alpha * (1f - open)), radius = 2f * u, center = Offset(ox + 18f * u, oy + 24.5f * u))
        drawLine(
            color = color.copy(alpha = color.alpha * (1f - open)),
            start = Offset(ox + 18f * u, oy + 26f * u),
            end = Offset(ox + 18f * u, oy + 30.5f * u),
            strokeWidth = 2f * u,
            cap = StrokeCap.Round,
        )
    }

    // 锁梁：以**右脚底**为铰点往外拧开（34°），右脚留在锁体里不动。
    // 不能整体平移 —— 那样两端一起离开，看起来像锁头掉了下来，而不是被打开了。
    val shackle = Path().apply {
        moveTo(ox + 10f * u, oy + 17f * u)
        lineTo(ox + 10f * u, oy + 11f * u)
        arcTo(
            rect = Rect(ox + 10f * u, oy + 3f * u, ox + 26f * u, oy + 19f * u),
            startAngleDegrees = 180f,
            sweepAngleDegrees = 180f,
            forceMoveTo = false,
        )
        lineTo(ox + 26f * u, oy + 17f * u)
    }
    withTransform({
        rotate(34f * open, pivot = Offset(ox + 26f * u, oy + 17f * u))
    }) {
        drawPath(shackle, color, style = stroke)
    }

    // 通了描一个勾
    if (tick > 0.01f) {
        val a = Offset(ox + 11.5f * u, oy + 26f * u)
        val b = Offset(ox + 15.8f * u, oy + 30.4f * u)
        val c = Offset(ox + 24f * u, oy + 21.2f * u)
        val l1 = (b - a).getDistance()
        val l2 = (c - b).getDistance()
        val d = tick * (l1 + l2)
        val sw = 2.4f * u
        if (d <= l1) {
            drawLine(ok, a, a + (b - a) * (d / l1), strokeWidth = sw, cap = StrokeCap.Round)
        } else {
            drawLine(ok, a, b, strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(ok, b, b + (c - b) * ((d - l1) / l2), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawKey(color: Color, alpha: Float, cx: Float, cy: Float, u: Float) {
    val c = color.copy(alpha = color.alpha * alpha)
    val sw = 2.2f * u
    // 环
    drawCircle(c, radius = 4.6f * u, center = Offset(cx, cy - 2f * u), style = Stroke(sw))
    // 杆：往右下斜，通向锁孔
    drawLine(
        c,
        start = Offset(cx + 4.2f * u, cy + 0.4f * u),
        end = Offset(cx + 15.6f * u, cy + 5.6f * u),
        strokeWidth = sw,
        cap = StrokeCap.Round,
    )
    // 两枚齿
    drawLine(
        c,
        start = Offset(cx + 12.4f * u, cy + 4.2f * u),
        end = Offset(cx + 10.6f * u, cy + 7.6f * u),
        strokeWidth = sw,
        cap = StrokeCap.Round,
    )
    drawLine(
        c,
        start = Offset(cx + 16.4f * u, cy + 6f * u),
        end = Offset(cx + 14.6f * u, cy + 9.4f * u),
        strokeWidth = sw,
        cap = StrokeCap.Round,
    )
}
