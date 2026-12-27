package cn.dkarbon.enroute.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkTokens

/**
 * HTML→Compose 复现公共装饰组件库（统一 `Enr` 前缀，2026-12-25）。
 *
 * 把原先散落在关于页的私有装饰几何收敛到这里，页面只调参数、不重算圆弧/路径：
 * - [EnrDashedBorderBox]：CSS `border: dashed` + `border-radius`（圆角矩形虚线框，可慢转）
 * - [EnrCornerBracketCard]：CSS `.astro-card` 细描边卡 + `:before`/`:after` 9dp 圆角 L 角标
 * - [EnrDrawOnGlyphBox]：`.astro-box` 36dp 圆盘 + 外扩 4dp 虚线轨道环 + 点击逐笔生长/点染/涟漪
 * - [EnrSectionReplayHeader]：行头组合（图标只重播不折叠、整行折叠由外层控制）
 * - [Modifier.enrDotPattern]：静态点阵背景（缓存路径，不每帧循环分配）
 * - [Modifier.enrSoftShadow]：CSS `box-shadow` 多层柔影近似（API 26 兼容，不靠硬 elevation 影冒充）
 */

// ───────────────────────── 圆角虚线框 ─────────────────────────

@Composable
fun EnrDashedBorderBox(
    modifier: Modifier = Modifier,
    radius: Dp = 30.dp,
    color: Color = Color.Unspecified,
    strokeWidth: Dp = 1.dp,
    dash: Dp = 3.dp,
    gap: Dp = 3.dp,
    spinPeriodMs: Int? = 26_000,
    modifierInside: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val t = InkTokens.current
    val lineColor = if (color != Color.Unspecified) color else t.brick.copy(alpha = 0.42f)
    val spinDeg by if (spinPeriodMs == null) {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "enrDashSpin").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(spinPeriodMs, easing = LinearEasing)),
            label = "deg",
        )
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .matchParentSize()
                .padding(strokeWidth / 2f)
                .graphicsLayerRotate(spinDeg, spinPeriodMs != null),
        ) {
            val inset = strokeWidth.toPx() / 2f
            val p = Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        left = inset,
                        top = inset,
                        right = size.width - inset,
                        bottom = size.height - inset,
                        radiusX = radius.toPx(),
                        radiusY = radius.toPx(),
                    ),
                )
            }
            drawPath(
                path = p,
                color = lineColor,
                style = Stroke(
                    width = strokeWidth.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), gap.toPx()), 0f),
                ),
            )
        }
        Box(modifierInside, contentAlignment = Alignment.Center, content = content)
    }
}

private fun Modifier.graphicsLayerRotate(deg: Float, enabled: Boolean): Modifier =
    if (!enabled) this else this.then(
        Modifier.graphicsLayer { rotationZ = deg },
    )


// ───────────────────────── 逐笔生长图标核心（纯逻辑可测）─────────────────────────


// ───────────────────────── L 角标卡片（对齐 .astro-card）─────────────────────────

/**
 * 纯几何函数：计算左上 / 右下 L 角标的三段点（含圆角弧的精确折线近似点集）。
 * 对齐原型：`.astro-card:before` 是 `9×9px`、`border-width:1.5px 0 0 1.5px`、`border-top-left-radius:10px`。
 */
internal fun enrCornerBracketPoints(
    left: Float, top: Float, width: Float, height: Float,
    armLengthPx: Float, strokeWidthPx: Float,
    topLeft: Boolean,
): List<Offset> {
    val off = strokeWidthPx / 2f
    return if (topLeft) {
        listOf(
            Offset(left + off, top + off + armLengthPx),
            Offset(left + off, top + off),
            Offset(left + off + armLengthPx, top + off),
        )
    } else {
        listOf(
            Offset(left + width - off - armLengthPx, top + height - off),
            Offset(left + width - off, top + height - off),
            Offset(left + width - off, top + height - off - armLengthPx),
        )
    }
}

@Composable
fun EnrCornerBracketCard(
    modifier: Modifier = Modifier,
    radius: Dp = 10.dp,
    armLength: Dp = 9.dp,
    showBrackets: Boolean = true,
    bracketColor: Color? = null,
    borderColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val t = InkTokens.current
    val accent = bracketColor ?: t.accent
    val lineCol = borderColor ?: t.rule.copy(alpha = 0.15f)
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(radius))
            .background(t.card)
            .border(1.dp, lineCol, RoundedCornerShape(radius)),
    ) {
        androidx.compose.foundation.layout.Column(
            Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 8.dp),
        ) { content() }
        if (showBrackets) {
            Canvas(Modifier.matchParentSize().testTag("EnrCornerBracketCanvas")) {
                val sw = 1.5.dp.toPx()
                val off = sw / 2f
                val w = size.width
                val h = size.height
                val arm = armLength.toPx()
                // 外层无 padding 画布：角标紧贴卡片外缘（对齐 CSS left:-1px; top:-1px）
                val tlPath = Path().apply {
                    moveTo(off, off + arm)
                    lineTo(off, off)
                    lineTo(off + arm, off)
                }
                val brPath = Path().apply {
                    moveTo(w - off - arm, h - off)
                    lineTo(w - off, h - off)
                    lineTo(w - off, h - off - arm)
                }
                val st = Stroke(width = sw, cap = StrokeCap.Square, join = StrokeJoin.Round)
                drawPath(tlPath, color = accent, style = st)
                drawPath(brPath, color = accent, style = st)
            }
        }
    }
}

// ───────────────────────── 点击逐笔生长圆盘图标（对齐 .astro-box）─────────────────────────

@Composable
fun EnrDrawOnGlyphBox(
    index: Int,
    modifier: Modifier = Modifier,
    boxSize: Dp = 36.dp,
    orbitInset: Dp = 4.dp,
    animScaleOff: Boolean = false,
    enterP: Float = 1f,
    rippleToken: Int = 0,
    onClick: (() -> Unit)? = null,
) {
    val t = InkTokens.current
    val replayT = remember { Animatable(1f) }
    val boxBounce = remember { Animatable(1f) }
    LaunchedEffect(rippleToken) {
        if (rippleToken > 0) {
            if (animScaleOff) {
                replayT.snapTo(1f)
            } else {
                replayT.snapTo(0f)
                boxBounce.snapTo(0f)
                boxBounce.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
                replayT.animateTo(1f, tween(1180, easing = LinearEasing))
            }
        }
    }
    val rippleP = remember { Animatable(1f) }
    LaunchedEffect(rippleToken) {
        if (rippleToken > 0 && !animScaleOff) {
            rippleP.snapTo(0f)
            rippleP.animateTo(1f, tween(800, easing = LinearEasing))
        }
    }

    val inf = rememberInfiniteTransition(label = "enrAstroOrbit")
    val orbitDeg by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "orbitDeg")

    val totalSize = boxSize + orbitInset * 2
    val clickMod = if (onClick != null) {
        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
    } else Modifier

    Box(
        modifier
            .size(totalSize)
            .then(clickMod)
            .testTag("EnrGlyphIcon_$index").semantics { contentDescription = "icon-$index" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(boxSize + orbitInset * 2).graphicsLayer {
                if (boxBounce.value < 1f && rippleToken > 0 && !animScaleOff) {
                    val b = boxBounce.value
                    val k = if (b < 0.4f) b / 0.4f else 1f - (b - 0.4f) / 0.6f
                    val sc = 1f + 0.14f * k
                    scaleX = sc; scaleY = sc
                    rotationZ = -5f * k
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize().testTag("EnrGlyphOrbitCanvas")) {
                val c = size.minDimension / 2f
                val rBox = boxSize.toPx() / 2f
                // 36dp 白底圆盘 + 1dp 细描边（.astro-box）
                drawCircle(t.paper, radius = rBox)
                drawCircle(t.rule.copy(alpha = 0.4f), radius = rBox - 0.5.dp.toPx(), style = Stroke(width = 1.dp.toPx()))
                // 外扩 4dp 的 24s 虚线轨道环（.astro-box:before，inset:-4px）
                rotate(if (animScaleOff) 0f else orbitDeg, Offset(c, c)) {
                    drawCircle(
                        color = t.accent.copy(alpha = 0.42f),
                        radius = c - 0.5.dp.toPx(),
                        style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.6.dp.toPx(), 2.6.dp.toPx()), 0f)),
                    )
                }
                if (rippleP.value < 1f) {
                    val rp = rippleP.value
                    drawCircle(
                        color = t.accent.copy(alpha = (1f - rp) * 0.85f),
                        radius = rBox * (0.85f + 1.05f * rp),
                        style = Stroke(width = 1.4.dp.toPx()),
                    )
                }
            }
        }
        val isReplaying = rippleToken > 0 && replayT.value < 1f
        Box(
            Modifier.size(boxSize * 0.6f).graphicsLayer {
                if (!isReplaying) {
                    val p = if (animScaleOff) 1f else ((enterP - 0.18f) / 0.55f).coerceIn(0f, 1f)
                    rotationZ = (1f - p) * (-95f)
                    scaleX = 0.55f + 0.45f * p
                    scaleY = 0.55f + 0.45f * p
                    alpha = if (animScaleOff) 1f else (p * 1.3f).coerceIn(0f, 1f)
                }
            },
        ) {
            EnrAstroGlyph(index = index, replayProgress = replayT.value)
        }
    }
}

// ───────────────────────── 行头组合（图标重播与整行折叠分离）─────────────────────────

@Composable
fun EnrSectionReplayHeader(
    index: Int,
    title: String,
    modifier: Modifier = Modifier,
    animScaleOff: Boolean = false,
    enterP: Float = 1f,
    rippleToken: Int = 0,
    trailing: @Composable (() -> Unit)? = null,
    onIconReplay: () -> Unit,
) {
    val t = InkTokens.current
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EnrDrawOnGlyphBox(
            index = index,
            animScaleOff = animScaleOff,
            enterP = enterP,
            rippleToken = rippleToken,
            onClick = onIconReplay,
        )
        androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
        androidx.compose.material3.Text(title, fontSize = 13.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = t.ink)
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        if (trailing != null) trailing() else {
            androidx.compose.material3.Text(
                "${index * 36}°",
                fontSize = 9.5.sp,
                fontFamily = cn.dkarbon.enroute.ui.theme.NumericFont,
                color = t.accent,
            )
        }
    }
}

// ───────────────────────── 十枚星轨自绘图标（C 案）─────────────────────────

@Composable
fun EnrAstroGlyph(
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
internal fun enrStrokeTrimFor(replay: Float, strokeIndex: Int): Float {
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
internal fun enrDotPopFor(replay: Float): Pair<Float, Float> {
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
    val dotPair = enrDotPopFor(replay)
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
        val trim = if (dashSub) 1f else enrStrokeTrimFor(replay, strokeIdx++)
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
        val trim = enrStrokeTrimFor(replay, strokeIdx++)
        if (trim <= 0f) return
        val ap = android.graphics.Path().apply { addOval(android.graphics.RectF((cx0-rx0)*s, (cy0-ry0)*s, (cx0+rx0)*s, (cy0+ry0)*s), android.graphics.Path.Direction.CW) }
        drawContoursTrimmed(ap, trim).forEach { segP ->
            drawPath(segP.asComposePath(), c, style = Stroke(width = stroke.width, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
    fun pathOf(build: Path.() -> Unit, c: Color, stroke: Stroke): Path {
        val trim = enrStrokeTrimFor(replay, strokeIdx++)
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
            val tr1 = enrStrokeTrimFor(replay, strokeIdx++)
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
            val tr2 = enrStrokeTrimFor(replay, strokeIdx++)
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
            val tAcc = enrStrokeTrimFor(replay, strokeIdx++)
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
            val tL = enrStrokeTrimFor(replay, strokeIdx++)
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
val EnrTicketShape: androidx.compose.ui.graphics.Shape = androidx.compose.foundation.shape.GenericShape { size, _ ->
    val r = minOf(size.width, size.height) * 0.06f
    val cut = size.height * 0.12f
    val cy = size.height * 0.5f
    val w = size.width
    val h = size.height
    moveTo(r, 0f)
    lineTo(w - r, 0f)
    lineTo(w, r)
    lineTo(w, cy - cut)
    cubicTo(w - cut * 1.6f, cy - cut * 0.65f, w - cut * 1.6f, cy + cut * 0.65f, w, cy + cut)
    lineTo(w, h - r)
    lineTo(w - r, h)
    lineTo(r, h)
    lineTo(0f, h - r)
    lineTo(0f, cy + cut)
    cubicTo(cut * 1.6f, cy + cut * 0.65f, cut * 1.6f, cy - cut * 0.65f, 0f, cy - cut)
    lineTo(0f, r)
    close()
}
