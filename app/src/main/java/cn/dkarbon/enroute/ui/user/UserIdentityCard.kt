package cn.dkarbon.enroute.ui.user

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.data.SessionState
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.SerifFont

/**
 * 「我的」页身份卡（2026-12-24 对齐原型 `.idcard`）：
 * - 16dp 圆角 `--key` 浅底无深边，右上保留纸色卷角（2026-12-25：纸色向墨色混出折面渐变 + 折痕暗线 +
 *   纸边高光 + 轻投影，明暗两态都从卡底里分得出来，仍是 34dp 三角纸角）；
 * - 收起态：圆形头像（paper 底 1.4dp ink 圈）+ 姓名/副标题 + 右端学号，下方 4 列等分读数；
 * - 展开态：显示真实学籍明细（[details]，缺字段显示「—」，不重复读数、不硬编学籍状态）；
 * - 未登录 / 过期：横向门禁卡（头像 + 文案 + 右侧圆角小按钮）。
 */
@Composable
fun UserIdentityCard(
    state: SessionState,
    name: String,
    studentNo: String,
    subtitle: String,
    cells: List<UserStatCell>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onLogin: () -> Unit,
    details: List<Pair<String, String>> = emptyList(),
    restoring: Boolean = false,
) {
    val t = InkTokens.current
    if (restoring) {
        // 冷启动会话尚未从本机加密存档恢复完：画与个人卡同骨架的素底占位（不闪「未登录」门禁卡）
        val shape = RoundedCornerShape(16.dp)
        Box(Modifier.fillMaxWidth().clip(shape).background(t.key, shape)) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(t.paper))
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxWidth(0.45f).height(15.dp).clip(RoundedCornerShape(4.dp)).background(t.paper))
                        Spacer(Modifier.height(7.dp))
                        Box(Modifier.fillMaxWidth(0.7f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(t.paper))
                    }
                }
            }
        }
        return
    }
    if (state != SessionState.Active) {
        LoginGateCard(state = state, onLogin = onLogin)
        return
    }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(16.dp)
    val foldAlpha by animateFloatAsState(
        targetValue = if (expanded) 0f else 1f,
        animationSpec = tween(if (expanded) 120 else 200),
        label = "identityFoldFade",
    )

    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (pressed) t.keyPress else t.key, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onToggle),
    ) {
        Column {
            IdentityHead(name = name, studentNo = studentNo, subtitle = subtitle)
            StatStrip(cells = cells)
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(280)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(150)),
            ) {
                DetailList(details = details)
            }
        }
        if (foldAlpha > 0.01f) {
            DogEarFold(
                foldSize = 34.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(34.dp)
                    .androidxGraphicsAlpha(foldAlpha),
            )
        }
    }
}

private fun Modifier.androidxGraphicsAlpha(a: Float): Modifier =
    this.graphicsLayer { alpha = a }

@Composable
private fun IdentityHead(name: String, studentNo: String, subtitle: String) {
    val t = InkTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(t.paper)
                .border(1.4.dp, t.ink, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = name.take(1).ifBlank { "—" },
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = SerifFont,
                color = t.ink,
            )
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name,
                fontSize = 19.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                fontSize = 11.3.sp,
                lineHeight = 16.sp,
                color = t.inkSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (studentNo.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                studentNo,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                fontFamily = NumericFont,
                color = t.inkSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatStrip(cells: List<UserStatCell>) {
    val t = InkTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        cells.take(4).forEach { cell ->
            Column(Modifier.weight(1f)) {
                val missing = cell.missing || cell.value.isBlank()
                Text(
                    text = if (missing) "—" else cell.value,
                    fontSize = if (missing) 13.5.sp else 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = NumericFont,
                    color = if (missing) t.inkFaint else t.ink,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = cell.label,
                    fontSize = 10.2.sp,
                    lineHeight = 14.sp,
                    color = t.inkFaint,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DetailList(details: List<Pair<String, String>>) {
    val t = InkTokens.current
    val rows = if (details.isNotEmpty()) details else listOf("学籍信息" to "—")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(t.rule.copy(alpha = 0.2f)),
        )
        rows.forEach { (k, v) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(21.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(k, fontSize = 11.5.sp, color = t.inkFaint)
                Spacer(Modifier.weight(1f))
                Text(
                    v.ifBlank { "—" },
                    fontSize = 11.5.sp,
                    color = if (v.isBlank()) t.inkFaint else t.inkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LoginGateCard(state: SessionState, onLogin: () -> Unit) {
    val t = InkTokens.current
    val expired = state == SessionState.Expired
    val title = if (expired) "会话已过期" else "未登录"
    val sub = if (expired) "续期登录后即可恢复课表、考试与成绩" else "登录教务后查看课表、考试与成绩"
    val action = if (expired) "续期登录" else "登录教务"
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.key, shape)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(t.paper)
                .border(1.4.dp, t.inkSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (expired) "续" else "未",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = t.inkSoft,
            )
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = t.ink)
            Spacer(Modifier.height(2.dp))
            Text(sub, fontSize = 11.3.sp, lineHeight = 16.sp, color = t.inkSoft, maxLines = 2)
        }
        Spacer(Modifier.width(8.dp))
        val btnShape = RoundedCornerShape(7.dp)
        val btnBg = if (expired) t.brick.copy(alpha = if (t.isDark) 0.14f else 0.075f) else t.primary
        val btnFg = if (expired) t.brick else (if (t.isDark) Color(0xFF121413) else Color.White)
        Box(
            Modifier
                .clip(btnShape)
                .background(btnBg, btnShape)
                .clickable(onClick = onLogin)
                .heightIn(min = 30.dp)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                action,
                color = btnFg,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * 右上纸页卷角（34dp，与原型 `.idcard .fold` 同构）：
 * - 折面：纸色往墨色混；浅色是压暗的纸背（12%→32%→52%），深色是受光卷角（58%→47%→38%），
 *   外角最亮、贴折痕最深，保证在 `t.key` 上都有明显色差；
 * - 折痕暗线：浅色叠 ink、深色叠黑，沿 45° 折线压出“脊”；
 * - 纸边高光：折痕内侧 1.2dp 的细亮线，表现纸页厚度；
 * - 轻投影：折面往左下偏移画两层低透明路径，不做 blur、不建离屏层。
 */
@Composable
private fun DogEarFold(
    foldSize: Dp,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Canvas(modifier) {
        val s = foldSize.toPx()
        val dark = t.isDark
        val tip = mixSrgb(t.paper, t.ink, if (dark) 0.58f else 0.12f)
        val mid = mixSrgb(t.paper, t.ink, if (dark) 0.47f else 0.32f)
        val deep = mixSrgb(t.paper, t.ink, if (dark) 0.38f else 0.52f)

        val a = Offset(s * 0.10f, 0f)      // 折痕起点：上沿
        val corner = Offset(s, 0f)         // 纸角
        val b = Offset(s, s * 0.90f)       // 折痕终点：右沿
        val flap = Path().apply {
            moveTo(a.x, a.y)
            lineTo(b.x, b.y)
            lineTo(corner.x, corner.y)
            close()
        }

        // 沿纸角→折痕中点方向的渐变：end 取两倍中点距离，折痕正好落在 50%。
        val grad = Brush.linearGradient(
            0f to tip,
            0.25f to mid,
            0.50f to deep,
            1f to deep,
            start = corner,
            end = Offset(s * 0.10f, s * 0.90f),
        )

        // 1) 折面投在卡面上的两层轻投影（远层更淡更远，近层稍实）。
        val shadow = if (dark) Color.Black else Color(0xFF121413)
        val shadowAlpha = if (dark) 0.50f else 0.22f
        val dx = 1.2.dp.toPx()
        val dy = 1.5.dp.toPx()
        translate(left = -dx * 1.8f, top = dy * 1.75f) {
            drawPath(flap, shadow.copy(alpha = shadowAlpha * 0.45f))
        }
        translate(left = -dx, top = dy) {
            drawPath(flap, shadow.copy(alpha = shadowAlpha))
        }

        // 2) 折面：外角亮、折痕处深。
        drawPath(flap, grad)

        // 折痕上的点；inward 为向纸角一侧（右上）的垂直内缩距离。
        fun onCrease(fraction: Float, inward: Float): Offset = Offset(
            a.x + (b.x - a.x) * fraction + inward * 0.70710678f,
            a.y + (b.y - a.y) * fraction - inward * 0.70710678f,
        )

        // 3) 纸边高光：折痕内侧 1.2dp 的细亮线，两端略收，避免戳出纸角。
        drawLine(
            color = Color.White.copy(alpha = if (dark) 0.55f else 0.80f),
            start = onCrease(0.03f, 1.2.dp.toPx()),
            end = onCrease(0.94f, 1.2.dp.toPx()),
            strokeWidth = 1.1.dp.toPx(),
            cap = StrokeCap.Round,
        )

        // 4) 折痕暗线：浅色向 ink 混 66%，深色向黑混 58%，压出折页的脊。
        drawLine(
            color = if (dark) mixSrgb(deep, Color.Black, 0.58f) else mixSrgb(deep, t.ink, 0.66f),
            start = a,
            end = b,
            strokeWidth = 1.2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/** 与 CSS `color-mix(in srgb, …)` 同口径的 sRGB 分量线性混合。 */
private fun mixSrgb(a: Color, b: Color, fraction: Float): Color = Color(
    red = a.red + (b.red - a.red) * fraction,
    green = a.green + (b.green - a.green) * fraction,
    blue = a.blue + (b.blue - a.blue) * fraction,
    alpha = a.alpha + (b.alpha - a.alpha) * fraction,
)
