package cn.dkarbon.enroute.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.data.UpdateDialogPolicy
import cn.dkarbon.enroute.data.UpdateInfo
import cn.dkarbon.enroute.ui.kit.backdropBlur
import cn.dkarbon.enroute.ui.theme.Form
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.Stroke
import cn.dkarbon.enroute.ui.theme.primaryInk

/**
 * 更新提醒弹窗 · 贴纸数字版（2026-12-03 定稿）。
 *
 * 原型：docs/design/更新弹窗-贴纸数字-变化位发光-大版本号重坠-2026-12-03.html
 *
 * 版面：
 *   1. 居中卡（不再是底部抽屉）；遮罩压暗 + 背景模糊；
 *   2. 标题「可更新到」+ 贴纸数字：无底盒、衬线数字，**只有变化的位**从旧数字滚到新数字
 *      （没变的位静止），到位后放大一下（pop）；主版本号那一位是「重坠」：从上方落下、回弹、
 *      落地时一圈冲击环，落定染陶土红；
 *   3. 副行「当前 x.y.z · size」；主体公告分条；页脚出口与 m31 版相同。
 *
 * 动画参数全部来自 [UpdateDialogPolicy]（纯函数，可单测）：变化位判定 [UpdateDialogPolicy.digitPlan]、
 * 逐位进度 [UpdateDialogPolicy.digitProgress]、圈数 [UpdateDialogPolicy.spinTurns]。
 */
@Composable
fun UpdateDialog(
    info: UpdateInfo,
    fromCode: Long,
    mandatory: Boolean,
    onUpdateNow: () -> Unit,
    onGotIt: () -> Unit,
    onDismissVersion: () -> Unit,
) {
    val t = InkTokens.current
    val f = Form.current
    // fromCode 只用于调用方判定 mandatory，版面不再显示 versionCode
    val body = remember(info.notes) { UpdateDialogPolicy.presentNotes(info.notes) }
    val size = remember(info.size) { UpdateDialogPolicy.sizeLabel(info.size) }

    val plan = remember(info.versionName) {
        UpdateDialogPolicy.digitPlan(BuildConfig.VERSION_NAME, info.versionName)
    }
    // 标题动画总进度 0 → 1（线性）；每个数字位各自的局部进度由 UpdateDialogPolicy.digitProgress 算
    val titleProgress = remember { Animatable(0f) }
    LaunchedEffect(plan) {
        titleProgress.snapTo(0f)
        titleProgress.animateTo(1f, tween(UpdateDialogPolicy.TITLE_TOTAL_MS, easing = LinearEasing))
    }

    Box(Modifier.fillMaxSize()) {
        // 遮罩不设点击：三个出口必须显式选一个（频率语义靠这个不跑偏）
        Box(
            Modifier
                .fillMaxSize()
                .backdropBlur(active = true)
                .background(Color.Black.copy(alpha = 0.42f)),
        )

        Column(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .background(t.paper, androidx.compose.foundation.shape.RoundedCornerShape(17.dp)),
        ) {
            // ── 标题：可更新到 + 贴纸数字 ──
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 26.dp, end = 26.dp, top = 26.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("可更新到", fontSize = 12.sp, color = t.inkFaint)
                Spacer(Modifier.height(6.dp))
                StickerDigits(plan = plan, progress = titleProgress.value, ink = t.ink, clay = t.brick)
                Spacer(Modifier.height(10.dp))
                Text(
                    buildString {
                        append("当前 ")
                        append(BuildConfig.VERSION_NAME)
                        if (size.isNotBlank()) {
                            append(" · ")
                            append(size)
                        }
                    },
                    fontSize = 11.sp,
                    fontFamily = NumericFont,
                    letterSpacing = 0.04.sp,
                    color = t.inkSoft,
                )
            }

            // ── 主体：Release 公告 ──
            if (!body.isEmpty) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 26.dp)
                        .height(Stroke.hairline)
                        .background(t.rule),
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 26.dp, vertical = 14.dp),
                ) {
                    if (body.summary.isNotBlank()) {
                        Text(
                            body.summary,
                            fontSize = 13.sp,
                            lineHeight = 21.sp,
                            color = if (body.items.isEmpty()) t.ink else t.inkSoft,
                            textAlign = if (body.items.isEmpty()) TextAlign.Center else TextAlign.Start,
                            modifier = if (body.items.isEmpty()) {
                                Modifier.fillMaxWidth()
                            } else {
                                Modifier.fillMaxWidth().padding(bottom = 10.dp)
                            },
                        )
                    }
                    body.items.forEach { note ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                Modifier
                                    .padding(top = 8.dp)
                                    .size(3.dp)
                                    .clip(CircleShape)
                                    .background(primaryInk()),
                            )
                            Spacer(Modifier.size(11.dp))
                            Text(
                                note,
                                fontSize = 13.sp,
                                lineHeight = 21.sp,
                                color = t.inkSoft,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // ── 页脚固定：立即更新独占一行，两个次要按钮同行等分 ──
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 26.dp)
                    .height(Stroke.hairline)
                    .background(t.rule),
            )
            Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 16.dp)) {
                PrimaryButton(text = "立即更新", onClick = onUpdateNow)
                Spacer(Modifier.height(9.dp))
                if (UpdateDialogPolicy.showsDismiss(mandatory)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        GhostButton("我知道了", Modifier.weight(1f), onClick = onGotIt)
                        GhostButton("不再提醒本次更新", Modifier.weight(1f), onClick = onDismissVersion)
                    }
                } else {
                    // 强制更新：整块移除「不再提醒」，只剩两个出口（可催，不能锁死）
                    GhostButton("我知道了", Modifier.fillMaxWidth(), onClick = onGotIt)
                }
                if (mandatory) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "当前版本已停止支持",
                        fontSize = 9.5.sp,
                        letterSpacing = 0.06.sp,
                        color = t.inkFaint,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
        }
    }
}

// ── 贴纸数字 ─────────────────────────────────────────────────────────

/**
 * 一排数字位：按 [UpdateDialogPolicy.DigitPlan.cells] 顺序排。
 * 数字位各自有滚轮 / 到位放大 / 重坠；分隔符与 +mNN 后缀是静态文字。
 *
 * @param progress 标题动画总进度 0→1（线性）；每个数字位用它算自己的局部进度
 */
@Composable
private fun StickerDigits(plan: UpdateDialogPolicy.DigitPlan, progress: Float, ink: Color, clay: Color) {
    val cellHeightPx = with(LocalDensity.current) { 38.sp.toPx() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        plan.cells.forEach { cell ->
            when (cell) {
                is UpdateDialogPolicy.Cell.Digit -> {
                    val local = UpdateDialogPolicy.digitProgress(progress, cell)
                    StickerDigit(
                        local = local,
                        cell = cell,
                        ink = ink,
                        clay = clay,
                        cellHeightPx = cellHeightPx,
                    )
                }
                is UpdateDialogPolicy.Cell.Sep -> Text(
                    cell.char.toString(),
                    fontSize = 30.sp,
                    fontFamily = NumericFont,
                    color = ink,
                )
                is UpdateDialogPolicy.Cell.Suffix -> Text(
                    cell.text,
                    fontSize = 12.sp,
                    fontFamily = NumericFont,
                    color = ink.copy(alpha = 0.55f),
                )
            }
        }
    }
}

/**
 * 单个数字位。
 *
 *  · 滚轮：offset = wheelOffset(local) → 当前显示数字 = (offset mod 10)，上下相邻两位一起画在
 *    高度 38sp 的格子里，向上平移；没变的位 local 恒为 1、只画新数字。
 *  · 到位放大：local 到 1 时 spring 弹到 POP_SCALE 再回 1（主版本位用 POP_SCALE_MAJOR）。
 *  · 主版本位重坠：local ∈ [0,1] 的前 55% 从上方 -1.1em 落到 0（scale 1.35→1，模糊 3px→0），
 *    55%~72% 回弹 -2px，之后静止；落地时在格子里画一圈冲击环（0.55s 扩散淡出）；
 *    落定后数字染陶土红。
 */
@Composable
private fun StickerDigit(
    local: Float,
    cell: UpdateDialogPolicy.Cell.Digit,
    ink: Color,
    clay: Color,
    cellHeightPx: Float,
) {
    val major = cell.major
    val landed = local >= 1f

    // 到位后的 pop：只触发一次
    val pop = remember { Animatable(1f) }
    LaunchedEffect(landed) {
        if (landed) {
            val peak = if (major) UpdateDialogPolicy.POP_SCALE_MAJOR else UpdateDialogPolicy.POP_SCALE
            pop.animateTo(peak, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
            pop.animateTo(1f, tween(260))
        } else {
            pop.snapTo(1f)
        }
    }

    // 冲击环：落地后 0.55s 扩散淡出
    val ring = remember { Animatable(0f) }
    LaunchedEffect(landed) {
        if (landed) {
            ring.snapTo(0f)
            ring.animateTo(1f, tween(550))
        } else {
            ring.snapTo(0f)
        }
    }

    // 主版本位的「落」位移：前 55% 从 -1.1em 落到 0，55~72% 回弹到 -2px，100% 回 0
    val dropY: Float
    val dropScale: Float
    val dropAlpha: Float
    val dropBlur: Float
    if (major && !landed) {
        val p = local
        when {
            p < 0.55f -> {
                val k = p / 0.55f
                dropY = -1.1f * cellHeightPx * (1f - k)
                dropScale = 1.35f - 0.35f * k
                dropAlpha = k
                dropBlur = 3f * (1f - k)
            }
            p < 0.72f -> {
                val k = (p - 0.55f) / 0.17f
                dropY = -2f * k * (1f - k) * 4f
                dropScale = 1f
                dropAlpha = 1f
                dropBlur = 0f
            }
            else -> {
                dropY = 0f
                dropScale = 1f
                dropAlpha = 1f
                dropBlur = 0f
            }
        }
    } else {
        dropY = 0f
        dropScale = 1f
        dropAlpha = 1f
        dropBlur = 0f
    }

    Box(
        Modifier
            .height(with(LocalDensity.current) { 38.sp.toDp() })
            .width(with(LocalDensity.current) { 22.sp.toDp() }),
        contentAlignment = Alignment.Center,
    ) {
        // 冲击环
        if (major && landed && ring.value < 1f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 0.4f + ring.value * 1.2f
                        scaleY = 0.4f + ring.value * 1.2f
                        alpha = (1f - ring.value) * 0.9f
                    }
                    .border(2.dp, clay.copy(alpha = 0.6f), CircleShape),
            )
        }

        // 滚轮
        Box(
            Modifier
                .fillMaxWidth()
                .height(with(LocalDensity.current) { 38.sp.toDp() })
                .graphicsLayer {
                    scaleX = pop.value * dropScale
                    scaleY = pop.value * dropScale
                    translationY = dropY
                    alpha = dropAlpha
                }
                .then(if (dropBlur > 0.1f) Modifier.blur(dropBlur.dp) else Modifier),
        ) {
            if (!cell.changed || landed) {
                Text(
                    cell.new.toString(),
                    fontSize = 30.sp,
                    fontFamily = NumericFont,
                    color = if (major && landed) clay else ink,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                val offset = UpdateDialogPolicy.wheelOffset(local, cell.old, UpdateDialogPolicy.spinTurns(major))
                val whole = offset.toInt()
                val frac = offset - whole
                val cur = ((whole % 10) + 10) % 10
                val next = ((whole + 1) % 10 + 10) % 10
                Text(
                    cur.toString(),
                    fontSize = 30.sp,
                    fontFamily = NumericFont,
                    color = ink,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer { translationY = -frac * cellHeightPx },
                )
                Text(
                    next.toString(),
                    fontSize = 30.sp,
                    fontFamily = NumericFont,
                    color = ink,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer { translationY = (1f - frac) * cellHeightPx },
                )
            }
        }
    }
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    val t = InkTokens.current
    val f = Form.current
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(f.shapes.control)
            .background(t.primary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (t.isDark) Color(0xFF100E0B) else Color.White,
        )
    }
}

@Composable
private fun GhostButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    val t = InkTokens.current
    val f = Form.current
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .background(t.key, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = t.ink,
        )
    }
}
