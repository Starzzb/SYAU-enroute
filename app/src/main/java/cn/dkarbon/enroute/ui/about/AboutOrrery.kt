package cn.dkarbon.enroute.ui.about

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.BuildConfig
import cn.dkarbon.enroute.ui.theme.InkTokenSet
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.theme.NumericFont
import cn.dkarbon.enroute.ui.theme.SerifFont
import kotlin.math.cos
import kotlin.math.sin

/**
 * 关于页 C 案「星轨罗盘（Orrery / Astrolabe）」自绘零件。
 * 原型：`docs/design/关于页-动效与图标重设计-2026-12-24.html`（家族 C）
 * 语言：1.35dp 细线星盘 + 1.15dp 虚线外环 + accent 点染；图标旋入、三层反向轨道刊头、
 * L 型准星角标、十点轨道仪目录；全部尊重系统「减弱动态效果」开关。
 */

// ───────────────────────── 刊头：三层反向轨道 + 中心「途」章 ─────────────────────────

@Composable
internal fun OrreryMasthead(
    enter: Float,
    animScaleOff: Boolean,
    onHeight: (Float) -> Unit,
    onTapOrrery: () -> Unit,
) {
    val t = InkTokens.current
    val inf = rememberInfiniteTransition(label = "orreryRings")
    val spinA by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(28_000, easing = LinearEasing)), label = "r1")
    val spinB by inf.animateFloat(360f, 0f, infiniteRepeatable(tween(19_000, easing = LinearEasing)), label = "r2")
    val spinC by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(44_000, easing = LinearEasing)), label = "r3")

    Column(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { onHeight(it.size.height.toFloat()) }
            .padding(top = 18.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(128.dp)
                .graphicsLayer {
                    val p = seg(enter, 0f, 0.75f)
                    alpha = p
                    scaleX = 0.3f + 0.7f * p
                    scaleY = 0.3f + 0.7f * p
                    rotationZ = (1f - p) * (-90f)
                }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTapOrrery),
            contentAlignment = Alignment.Center,
        ) {
            // 三层轨道环（静态或慢转）
            Canvas(Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val u = size.width / 128f
                // r1：虚线圆 r=60 + accent 卫星点
                rotate(if (animScaleOff) 0f else spinA, Offset(cx, cy)) {
                    drawCircle(
                        color = t.accent.copy(alpha = 0.55f),
                        radius = 60f * u,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f * u, 5f * u))),
                    )
                    drawCircle(t.accent, radius = 3.2f * u, center = Offset(cx + 60f * u, cy))
                }
                // r2：反向椭圆 (-28°) + 严格沿椭圆参数方程运行的 ink 卫星
                // 注意：卫星角 θ 按椭圆参数 (rx·cosθ, ry·sinθ) 取点后再随椭圆倾角旋转，绝不脱轨
                val tiltB = -28f
                rotate(tiltB, Offset(cx, cy)) {
                    drawOval(
                        color = t.ink.copy(alpha = 0.42f),
                        topLeft = Offset(cx - 52f * u, cy - 22f * u),
                        size = Size(104f * u, 44f * u),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
                val thetaB = (if (animScaleOff) 0f else spinB) * (Math.PI.toFloat() / 180f)
                val rxB = 52f * u
                val ryB = 22f * u
                val radB = (tiltB) * (Math.PI.toFloat() / 180f)
                val lxB = rxB * kotlin.math.cos(thetaB)
                val lyB = ryB * kotlin.math.sin(thetaB)
                val sxB = cx + lxB * kotlin.math.cos(radB) - lyB * kotlin.math.sin(radB)
                val syB = cy + lxB * kotlin.math.sin(radB) + lyB * kotlin.math.cos(radB)
                drawCircle(t.ink, radius = 2.6f * u, center = Offset(sxB, syB))

                // r3：椭圆 (+34°) + 顺向绕行的 accent 小卫星（同样按椭圆参数方程取点）
                val tiltC = 34f
                rotate(tiltC, Offset(cx, cy)) {
                    drawOval(
                        color = t.accent.copy(alpha = 0.40f),
                        topLeft = Offset(cx - 46f * u, cy - 19f * u),
                        size = Size(92f * u, 38f * u),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
                val thetaC = (if (animScaleOff) 0f else spinC) * (Math.PI.toFloat() / 180f)
                val radC = tiltC * (Math.PI.toFloat() / 180f)
                val lxC = 46f * u * kotlin.math.cos(thetaC)
                val lyC = 19f * u * kotlin.math.sin(thetaC)
                val sxC = cx + lxC * kotlin.math.cos(radC) - lyC * kotlin.math.sin(radC)
                val syC = cy + lxC * kotlin.math.sin(radC) + lyC * kotlin.math.cos(radC)
                drawCircle(t.accent, radius = 2.1f * u, center = Offset(sxC, syC))
            }
            // 中心圆章「途」：ink 实底 + paper 外圈 + rule 细环（缩放旋入）
            Box(
                Modifier
                    .size(70.dp)
                    .clip(CircleShape)
                    .background(t.paper),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(66.dp)
                        .clip(CircleShape)
                        .border(1.dp, t.rule.copy(alpha = 0.55f), CircleShape)
                        .padding(3.dp)
                        .graphicsLayer {
                            val p = seg(enter, 0f, 0.56f)
                            alpha = p
                            scaleX = 0.2f + 0.8f * p
                            scaleY = 0.2f + 0.8f * p
                            rotationZ = (1f - p) * (-120f)
                        }
                        .clip(CircleShape)
                        .background(t.ink),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("途", fontFamily = SerifFont, fontSize = 27.sp, fontWeight = FontWeight.Bold, color = t.paper, textAlign = TextAlign.Center)
                }
            }
        }

        Text(
            "沈农在途",
            fontFamily = SerifFont,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 5.sp,
            color = t.ink,
            modifier = Modifier
                .padding(top = 10.dp, start = 5.dp)
                .graphicsLayer { alpha = seg(enter, 0.22f, 0.62f); translationY = (1f - seg(enter, 0.22f, 0.62f)) * 10.dp.toPx() },
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 6.dp).graphicsLayer {
                val p = seg(enter, 0.30f, 0.70f)
                alpha = p
                translationY = (1f - p) * 8.dp.toPx()
            },
        ) {
            Box(Modifier.width(18.dp).height(1.dp).background(t.rule))
            Spacer(Modifier.width(8.dp))
            Text("${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}", fontFamily = NumericFont, fontSize = 11.sp, color = t.accent, letterSpacing = 1.2.sp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.width(18.dp).height(1.dp).background(t.rule))
        }

        Text(
            "沈阳农业大学校园学习与生活助手\n课表、资讯、教务查询与校园服务",
            fontSize = 11.5.sp,
            lineHeight = 18.sp,
            color = t.inkSoft,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp).graphicsLayer {
                val p = seg(enter, 0.38f, 0.78f)
                alpha = p
                translationY = (1f - p) * 8.dp.toPx()
            },
        )
    }
}

private fun seg(p: Float, a: Float, b: Float): Float = ((p - a) / (b - a)).coerceIn(0f, 1f)

// ───────────────────────── 章节头：36dp 星轨图标 + 旋入 + 涟漪 + 角度标记 ─────────────────────────

@Composable
internal fun AstroSectionHeader(
    index: Int,
    title: String,
    animScaleOff: Boolean,
    enterP: Float,
    rippleToken: Int,
    onIconReplay: () -> Unit,
    onTop: (Float) -> Unit,
) {
    val t = InkTokens.current
    val delayFrac = (0.28f + index * 0.05f) / 1.5f
    val endFrac = delayFrac + 0.55f

    // 点击动效与网页原型 replaySvg 同步：
    // 外层圆盘轻弹（1→1.14/-5°→1）+ 涟漪，内部路径逐笔 dashoffset 生长（620ms/笔、间隔 28ms），
    // accent 点染不走描边，延迟 ~220ms 后从 0.4 倍弹性落色。
    val replayT = remember { Animatable(1f) }
    val boxBounce = remember { Animatable(0f) }
    LaunchedEffect(rippleToken) {
        if (rippleToken > 0) {
            if (animScaleOff) {
                replayT.snapTo(1f)
            } else {
                replayT.snapTo(0f)
                boxBounce.snapTo(0f)
                boxBounce.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
            }
            if (!animScaleOff) replayT.animateTo(1f, tween(1180, easing = LinearEasing))
        }
    }
    val rippleP = remember { Animatable(1f) }
    LaunchedEffect(rippleToken) {
        if (rippleToken > 0 && !animScaleOff) {
            rippleP.snapTo(0f)
            rippleP.animateTo(1f, tween(800, easing = LinearEasing))
        }
    }

    val inf = rememberInfiniteTransition(label = "astroOrbit")
    val orbitDeg by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "orbitDeg")

    Row(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { onTop(it.positionInParent().y) }
            .padding(start = 2.dp, end = 2.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).graphicsLayer {
                if (boxBounce.value < 1f && rippleToken > 0 && !animScaleOff) {
                    val b = boxBounce.value
                    val k = if (b < 0.4f) b / 0.4f else 1f - (b - 0.4f) / 0.6f
                    val sc = 1f + 0.14f * k
                    scaleX = sc; scaleY = sc
                    rotationZ = -5f * k
                }
            }.clickable { onIconReplay() },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val c = size.minDimension / 2f
                drawCircle(t.paper.copy(alpha = 0.85f), radius = c - 4.dp.toPx())
                drawCircle(t.rule.copy(alpha = 0.45f), radius = c - 4.dp.toPx(), style = Stroke(width = 1.dp.toPx()))
                // 常驻外圈 24s 一圈虚线轨道
                rotate(if (animScaleOff) 0f else orbitDeg) {
                    drawCircle(
                        color = t.accent.copy(alpha = 0.42f),
                        radius = c - 1.dp.toPx(),
                        style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)),
                    )
                }
                // 涟漪环
                if (rippleP.value < 1f) {
                    val rp = rippleP.value
                    drawCircle(
                        color = t.accent.copy(alpha = (1f - rp) * 0.85f),
                        radius = (c - 4.dp.toPx()) * (0.8f + 1.1f * rp),
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            }
            // 首次入场：网页 cGlyphIn（-95° → 0° 旋入）；点击重播：网页 replaySvg 逐笔生长 + 点染落色
            val isReplaying = rippleToken > 0 && replayT.value < 1f
            Box(
                Modifier.size(24.dp).graphicsLayer {
                    if (!isReplaying) {
                        val secP = ((enterP - delayFrac) / (endFrac - delayFrac)).coerceIn(0f, 1f)
                        val p = if (animScaleOff) 1f else secP
                        rotationZ = (1f - p) * (-95f)
                        scaleX = 0.55f + 0.45f * p
                        scaleY = 0.55f + 0.45f * p
                        alpha = if (animScaleOff) 1f else (p * 1.3f).coerceIn(0f, 1f)
                    }
                },
            ) {
                AstroGlyph(index = index, replayProgress = replayT.value)
            }
        }
        Spacer(Modifier.width(11.dp))
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, color = t.ink)
        Spacer(Modifier.weight(1f))
        Text("${index * 36}°", fontFamily = NumericFont, fontSize = 9.5.sp, color = t.accent, letterSpacing = 0.5.sp)
    }
}

// ───────────────────────── L 型准星角标卡片 ─────────────────────────

@Composable
internal fun OrreryCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val t = InkTokens.current
    val lineCol = t.rule.copy(alpha = 0.15f)
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(t.card)
            .border(1.dp, lineCol, RoundedCornerShape(10.dp))
            .padding(horizontal = 13.dp, vertical = 8.dp),
    ) {
        Column(Modifier.fillMaxWidth()) { content() }
        // 原型 .astro-card:before / :after：左上与右下 9×9 贴边直角 L 角标（accent 色）
        Canvas(Modifier.matchParentSize()) {
            val w = size.width; val h = size.height
            val L = 9.dp.toPx()
            val sw = 1.5.dp.toPx()
            val off = sw / 2f
            drawLine(t.accent, Offset(off, off + L * 0.45f), Offset(off, off), strokeWidth = sw)
            drawLine(t.accent, Offset(off, off), Offset(off + L * 0.45f, off), strokeWidth = sw)

            drawLine(t.accent, Offset(w - off - L * 0.45f, h - off), Offset(w - off, h - off), strokeWidth = sw)
            drawLine(t.accent, Offset(w - off, h - off), Offset(w - off, h - off - L * 0.45f), strokeWidth = sw)
        }
    }
}

// ───────────────────────── 吸顶目录：十点圆形轨道仪 ─────────────────────────

@Composable
internal fun DialHudToc(
    current: Int,
    onJump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = InkTokens.current
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(t.paper.copy(alpha = 0.93f))
            .border(1.dp, t.rule.copy(alpha = 0.35f), RoundedCornerShape(19.dp))
            .heightIn(min = 40.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until 10) {
                val on = i == current
                Box(
                    Modifier
                        .size(28.dp)
                        .graphicsLayer { val s = if (on) 1.14f else 1f; scaleX = s; scaleY = s }
                        .clip(CircleShape)
                        .background(if (on) t.ink else Color.Transparent)
                        .clickable(onClick = { onJump(i) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(16.dp).graphicsLayer { alpha = if (on) 1f else 0.72f },
                    ) {
                        AstroGlyph(index = i, inkOverride = if (on) t.paper else t.inkFaint, accentOverride = if (on) t.paper else t.accent)
                    }
                }
            }
        }
    }
}

// ───────────────────────── 十枚星轨自绘图标（C 案）─────────────────────────

@Composable
internal fun AstroGlyph(
    index: Int,
    inkOverride: Color? = null,
    accentOverride: Color? = null,
    replayProgress: Float = 1f,
) {
    val t = InkTokens.current
    val ink = inkOverride ?: t.ink
    val acc = accentOverride ?: t.accent
    val pm = remember { android.graphics.PathMeasure() }
    Canvas(Modifier.fillMaxWidth().height(24.dp)) {
        val s = size.minDimension / 24f
        translate((size.width - 24f * s) / 2f, (size.height - 24f * s) / 2f) {
            drawAstroGlyph(index.coerceIn(0, 9), s, ink, acc, replayProgress, pm)
        }
    }
}

/** 按网页 replaySvg 顺序给每笔路径算 drawFraction（620ms 生长 + idx*28ms 延迟，总窗 1180ms） */
private fun strokeTrimFor(replay: Float, strokeIndex: Int): Float {
    if (replay >= 1f) return 1f
    if (replay <= 0f) return 0f
    val totalMs = 1180f
    val delayMs = strokeIndex * 28f
    val p = ((replay * totalMs - delayMs) / 620f).coerceIn(0f, 1f)
    // cubic-bezier(.3,.7,.2,1) 近似 easeOut
    val inv = 1f - p
    return 1f - inv * inv * inv
}

/** 实心点染圆点：220ms 延迟后从 0.4 倍弹性弹到 1（带一点 overshoot） */
private fun dotPopFor(replay: Float): Pair<Float, Float> {
    if (replay >= 1f) return 1f to 1f
    val t = ((replay * 1180f - 220f) / 360f).coerceIn(0f, 1f)
    if (t <= 0f) return 0.4f to 0f
    // 弹性回弹曲线
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val eased = 1f + c3 * Math.pow((t - 1f).toDouble(), 3.0).toFloat() + c1 * Math.pow((t - 1f).toDouble(), 2.0).toFloat()
    return (0.4f + 0.6f * eased) to t.coerceIn(0f, 1f).let { (it * 2.5f).coerceIn(0f, 1f) }
}

private fun DrawScope.drawAstroGlyph(
    i: Int,
    s: Float,
    ink: Color,
    acc: Color,
    replay: Float = 1f,
    @Suppress("UNUSED_PARAMETER") pm: android.graphics.PathMeasure? = null,
) {
    val stMain = Stroke(width = 1.35f * s)
    val stSub = Stroke(width = 1.15f * s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5f * s, 1.5f * s), 0f))
    val stFine = Stroke(width = 1.15f * s)
    val growing = replay < 1f
    var strokeIdx = 0
    val dotPair = dotPopFor(replay)
    fun p(x: Float, y: Float) = Offset(x * s, y * s)
    fun drawContoursTrimmed(ap: android.graphics.Path, trim: Float): List<android.graphics.Path> {
        if (!growing || trim >= 0.999f) return listOf(ap)
        if (trim <= 0f) return emptyList()
        val out = mutableListOf<android.graphics.Path>()
        val measurer = android.graphics.PathMeasure(ap, false)
        val allLen = run { var l = 0f; do { l += measurer.length } while (measurer.nextContour()); l }
        val targetTotal = allLen * trim
        var accLen = 0f
        do {
            val segL = measurer.length
            val remain = targetTotal - accLen
            if (remain <= 0f) break
            val piece = android.graphics.Path()
            val take = segL.coerceAtMost(remain)
            if (take > 0f) measurer.getSegment(0f, take, piece, true)
            out += piece
            accLen += segL
        } while (measurer.nextContour())
        return out
    }
    fun circle(x: Float, y: Float, r: Float, c: Color = ink, stroke: Stroke = stMain, dashSub: Boolean = false) {
        val trim = if (dashSub) 1f else strokeTrimFor(replay, strokeIdx++)
        if (trim <= 0f) return
        val wp = stroke.width
        val col = c
        val ap = android.graphics.Path().apply { addCircle(x * s, y * s, r * s, android.graphics.Path.Direction.CW) }
        if (stroke.pathEffect == null) {
            drawContoursTrimmed(ap, trim).forEach { segP ->
                drawPath(segP.asComposePath(), col, style = Stroke(width = wp, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        } else {
            // 虚线外环保持常显（网页 .sub 不走 dashoffset 生长）
            drawPath(ap.asComposePath(), col, style = stroke)
        }
    }
    fun oval(cx0: Float, cy0: Float, rx0: Float, ry0: Float, c: Color, stroke: Stroke) {
        val trim = strokeTrimFor(replay, strokeIdx++)
        if (trim <= 0f) return
        val ap = android.graphics.Path().apply { addOval(android.graphics.RectF((cx0-rx0)*s, (cy0-ry0)*s, (cx0+rx0)*s, (cy0+ry0)*s), android.graphics.Path.Direction.CW) }
        drawContoursTrimmed(ap, trim).forEach { segP ->
            drawPath(segP.asComposePath(), c, style = Stroke(width = stroke.width, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
    fun pathOf(build: Path.() -> Unit, c: Color, stroke: Stroke): Path {
        val trim = strokeTrimFor(replay, strokeIdx++)
        val path = Path().apply(build)
        if (trim >= 0.999f) drawPath(path, c, style = Stroke(width = stroke.width, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        else if (trim > 0f) {
            drawContoursTrimmed(path.asAndroidPath(), trim).forEach { segP ->
                drawPath(segP.asComposePath(), c, style = Stroke(width = stroke.width, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
        return path
    }
    fun dot(x: Float, y: Float, r: Float) {
        if (dotPair.second <= 0f) return
        drawCircle(acc.copy(alpha = acc.alpha * dotPair.second), r * s * dotPair.first, p(x, y))
    }

    when (i) {
        0 -> {
            circle(12f, 12f, 10f, ink.copy(alpha = 0.6f), stSub, dashSub = true)
            pathOf({ moveTo(12f*s,4.6f*s); lineTo(19.4f*s,12f*s); lineTo(12f*s,19.4f*s); lineTo(4.6f*s,12f*s); close() }, ink, stMain)
            circle(12f, 12f, 2.6f)
            dot(17.6f, 6.4f, 1.4f)
        }
        1 -> {
            circle(12f, 12f, 9.5f, ink.copy(alpha = 0.6f), stFine)
            pathOf({
                moveTo(12f*s,5f*s); lineTo(17.5f*s,7f*s); lineTo(17.5f*s,11.2f*s)
                cubicTo(17.5f*s,14.6f*s,15.2f*s,17f*s,12f*s,18.2f*s)
                cubicTo(8.8f*s,17f*s,6.5f*s,14.6f*s,6.5f*s,11.2f*s)
                lineTo(6.5f*s,7f*s); close()
            }, ink, stMain)
            pathOf({
                moveTo(8.5f*s,12.2f*s); lineTo(10.5f*s,12.2f*s); lineTo(11.9f*s,9.8f*s); lineTo(13.5f*s,14f*s); lineTo(14.7f*s,12.2f*s); lineTo(15.7f*s,12.2f*s)
            }, acc, stMain)
        }
        2 -> {
            circle(12f, 12f, 8.8f, ink, stMain)
            pathOf({ addArc(androidx.compose.ui.geometry.Rect((12f-5.2f)*s,(12f-5.2f)*s,(12f+5.2f)*s,(12f+5.2f)*s), -90f, 295f) }, acc, stMain)
            pathOf({
                moveTo(12f*s,4.8f*s); lineTo(12f*s,7.2f*s)
                moveTo(4.8f*s,12f*s); lineTo(7.2f*s,12f*s)
                moveTo(19.2f*s,12f*s); lineTo(16.8f*s,12f*s)
            }, ink, stMain)
            dot(17.2f, 9.2f, 1.8f)
        }
        3 -> {
            val e1 = android.graphics.Path().apply { addOval(android.graphics.RectF((12f-10.5f)*s,(12f-4.2f)*s,(12f+10.5f)*s,(12f+4.2f)*s), android.graphics.Path.Direction.CW) }
            val m = android.graphics.Matrix().apply { postRotate(-32f, 12f*s, 12f*s) }
            e1.transform(m)
            val tr1 = strokeTrimFor(replay, strokeIdx++)
            drawContoursTrimmed(e1, tr1).forEach { drawPath(it.asComposePath(), ink.copy(alpha = 0.65f), style = Stroke(width = stFine.width)) }
            pathOf({
                moveTo(5.2f*s,16.5f*s); lineTo(10.5f*s,8f*s); lineTo(14.7f*s,15.5f*s); lineTo(18.8f*s,4.5f*s)
            }, ink, stMain)
            circle(5.2f, 16.5f, 1.6f)
            dot(10.5f, 8f, 1.9f)
            circle(14.7f, 15.5f, 1.6f)
            circle(18.8f, 4.5f, 1.4f)
        }
        4 -> {
            pathOf({
                moveTo(8.2f*s,3.6f*s); lineTo(15.8f*s,3.6f*s); lineTo(20.4f*s,8.2f*s); lineTo(20.4f*s,15.8f*s)
                lineTo(15.8f*s,20.4f*s); lineTo(8.2f*s,20.4f*s); lineTo(3.6f*s,15.8f*s); lineTo(3.6f*s,8.2f*s); close()
            }, ink, stMain)
            circle(12f, 11.5f, 3.6f, acc, stMain)
            pathOf({
                moveTo(10.4f*s,14.6f*s); lineTo(9.6f*s,19f*s); lineTo(12f*s,17.7f*s); lineTo(14.4f*s,19f*s); lineTo(13.6f*s,14.6f*s)
            }, ink, stMain)
        }
        5 -> {
            pathOf({
                moveTo(12f*s,3.4f*s); lineTo(19f*s,7.4f*s); lineTo(19f*s,16.6f*s); lineTo(12f*s,20.6f*s); lineTo(5f*s,16.6f*s); lineTo(5f*s,7.4f*s); close()
            }, ink, stMain)
            pathOf({
                moveTo(5f*s,7.4f*s); lineTo(12f*s,11.4f*s); lineTo(19f*s,7.4f*s); moveTo(12f*s,11.4f*s); lineTo(12f*s,20.6f*s)
            }, ink, stMain)
            val e2 = android.graphics.Path().apply { addOval(android.graphics.RectF((12f-11f)*s,(12f-4.3f)*s,(12f+11f)*s,(12f+4.3f)*s), android.graphics.Path.Direction.CW) }
            e2.transform(android.graphics.Matrix().apply { postRotate(-24f, 12f*s, 12f*s) })
            val tr2 = strokeTrimFor(replay, strokeIdx++)
            drawContoursTrimmed(e2, tr2).forEach { drawPath(it.asComposePath(), acc, style = Stroke(width = stMain.width, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)) }
        }
        6 -> {
            pathOf({
                moveTo(12f*s,6.5f*s)
                cubicTo(10f*s,5f*s, 6.8f*s,4.8f*s, 4f*s,5.5f*s)
                lineTo(4f*s,18.1f*s)
                cubicTo(6.8f*s,17.4f*s, 10f*s,17.6f*s, 12f*s,19.1f*s)
                cubicTo(14f*s,17.6f*s, 17.2f*s,17.4f*s, 20f*s,18.1f*s)
                lineTo(20f*s,5.5f*s)
                cubicTo(17.2f*s,4.8f*s, 14f*s,5f*s, 12f*s,6.5f*s); close()
            }, ink, stMain)
            pathOf({ moveTo(12f*s,6.5f*s); lineTo(12f*s,19.1f*s) }, ink, stMain)
            val accLines = Path().apply {
                moveTo(6.8f*s,9.2f*s); lineTo(9.6f*s,9.2f*s)
                moveTo(6.8f*s,12f*s); lineTo(9.6f*s,12f*s)
                moveTo(14.4f*s,9.2f*s); lineTo(17.2f*s,9.2f*s)
                moveTo(14.4f*s,12f*s); lineTo(17.2f*s,12f*s)
            }
            val tAcc = strokeTrimFor(replay, strokeIdx++)
            drawContoursTrimmed(accLines.asAndroidPath(), tAcc).forEach { drawPath(it.asComposePath(), acc, style = Stroke(width = 1.35f*s, cap = androidx.compose.ui.graphics.StrokeCap.Round)) }
            dot(12f, 3.2f, 1.2f)
        }
        7 -> {
            circle(12f, 12f, 10f, ink.copy(alpha = 0.6f), stSub, dashSub = true)
            pathOf({
                moveTo(8f*s,10.5f*s); lineTo(8f*s,7.8f*s)
                cubicTo(8f*s,3.8f*s, 16f*s,3.8f*s, 16f*s,7.8f*s); lineTo(16f*s,10.5f*s)
            }, ink, stMain)
            circle(12f, 14.5f, 4.8f)
            dot(12f, 14.2f, 1.6f)
        }
        8 -> {
            pathOf({
                moveTo(12f*s,4f*s); lineTo(12f*s,20f*s)
                moveTo(7f*s,20f*s); lineTo(17f*s,20f*s)
                moveTo(4f*s,7.5f*s); lineTo(20f*s,7.5f*s)
            }, ink, stMain)
            circle(5.5f, 13f, 3f)
            circle(18.5f, 13f, 3f)
            val pLines = Path().apply {
                moveTo(5.5f*s,7.5f*s); lineTo(5.5f*s,10f*s)
                moveTo(18.5f*s,7.5f*s); lineTo(18.5f*s,10f*s)
            }
            val tL = strokeTrimFor(replay, strokeIdx++)
            drawContoursTrimmed(pLines.asAndroidPath(), tL).forEach { drawPath(it.asComposePath(), acc, style = Stroke(width = 1.35f*s, cap = androidx.compose.ui.graphics.StrokeCap.Round)) }
            dot(12f, 7.5f, 1.5f)
        }
        else -> {
            circle(12f, 12f, 2.3f)
            pathOf({
                moveTo(12f*s,9.7f*s); lineTo(12f*s,4.4f*s)
                moveTo(12f*s,19.6f*s); lineTo(12f*s,14.3f*s)
                moveTo(9.8f*s,12f*s); lineTo(4.3f*s,12f*s)
                moveTo(19.7f*s,12f*s); lineTo(14.2f*s,12f*s)
            }, ink, stMain)
            dot(12f, 4.2f, 1.9f)
            circle(4.2f, 12f, 1.9f)
            circle(19.8f, 12f, 1.9f)
            pathOf({
                moveTo(17f*s,17f*s); lineTo(19.5f*s,19.5f*s)
                moveTo(17.2f*s,19.5f*s); lineTo(19.5f*s,19.5f*s); lineTo(19.5f*s,17.2f*s)
            }, acc, stMain)
        }
    }
}
