package cn.dkarbon.enroute.ui.kit

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.dkarbon.enroute.ui.theme.InkLevel
import cn.dkarbon.enroute.ui.theme.InkTokenSet

/**
 * 纸纹：页面底与卡片内的 1px 级底纹，共八款。
 *
 * 来源（2026-11-20 主人指定四款参考，2026-11-20 晚追加四款自创）：
 * · [WEAVE]   uiverse.io/kandalgaonkarshubham/lovely-donkey-52 —— 斜向双层编织 + 竖向细导引。
 * · [GRID]    uiverse.io/Gautammsharma/brown-badger-26 —— 24dp 方格 + 交点圆点。
 * · [CROSS]   uiverse.io/lucas_5777/fluffy-chipmunk-60 —— 30dp 方格，交点刻短十字。
 * · [RIPPLE]  同心弧，圆心落在页脚外，裁切处只余平缓弧线。
 * · [SCALLOP] 半圆叠瓦，密而不乱，适合密集卡片页。
 * · [DOTS]    方阵细点，像纸面纤维，最轻，正文页不抢字。
 * · [CRACK]   哥窑开片式斜折裂纹，唯一不规则款，固定点表，逐帧一致不闪。
 *
 * 硬约束（见 docs/设计-m36-详情压底.md）：
 * 1. 浓度总和不超过 18%，否则正文开始发灰；
 * 2. 正文框里不重复铺纹 —— 纹是「底」，框是「面」；
 * 3. 一张卡只用一款；
 * 4. 数据卡密集时 α 再乘 0.6；个人身份卡不铺纹理。
 *
 * 实现：纯 [drawBehind]，无位图、无离屏、无额外依赖。
 */
enum class PaperTex { NONE, WEAVE, GRID, CROSS, RIPPLE, SCALLOP, DOTS, CRACK, EDGE }

/** 纹理线的颜色：亮档用墨、暗档用纸，暗档整体再淡三成。 */
private fun texInk(t: InkTokenSet, alpha: Float, scale: Float = 1f): Color {
    val base = if (t.isDark) t.ink else t.inkFaint
    // 底纹浓度档（InkLevel.texScale）：档 0 = 零纹线，档 6 = 1f = 现状，档 9 顶到 18% 硬上限
    val a = alpha * scale
    // 暗档原来乘 0.72（把它压得更淡）—— 2026-11-21 真机复核发现这条是反的：
    // 深色底是 #191713、纹理用 ink(#EDE7DA)，再乘 0.72 就等于「几乎没有」。
    // 深色下纹理要**提亮**才看得见：乘 1.35 后仍远低于正文对比度，不会抢字。
    return base.copy(alpha = if (t.isDark) (a * 1.35f).coerceAtMost(0.22f) else a)
}

/**
 * 在底上铺一层纸纹。用作卡片时调用位置要放在 `border` **之前**，让纹理随圆角一起被裁；
 * 用作整页底时传 `radius = 0.dp`，且要挂在滚动容器外层（纹随视口固定，不随内容滚）。
 *
 * @param radius 与宿主圆角一致，纹理不会溢出圆角
 */
fun Modifier.paperTexture(
    tex: PaperTex,
    t: InkTokenSet,
    radius: Dp = 10.dp,
    /** 底纹浓度档 0..9（默认 6 = 现状）；调用点传 InkLevel.current.tex */
    level: Int = 6,
): Modifier {
    if (tex == PaperTex.NONE) return this
    val k = InkLevel.texScale(level)
    return this
        .clip(RoundedCornerShape(radius))
        .drawBehind {
            when (tex) {
                PaperTex.GRID -> drawGrid(t, k)
                PaperTex.CROSS -> drawCross(t, k)
                PaperTex.WEAVE -> drawWeave(t, k)
                PaperTex.RIPPLE -> drawRipple(t, k)
                PaperTex.SCALLOP -> drawScallop(t, k)
                PaperTex.DOTS -> drawDots(t, k)
                PaperTex.CRACK -> drawCrack(t, k)
                PaperTex.EDGE -> drawEdge(t, k)
                PaperTex.NONE -> Unit
            }
        }
}

/** 24dp 方格 + 交点 1.1dp 圆点。 */
private fun DrawScope.drawGrid(t: InkTokenSet, k: Float = 1f) {
    val step = 24.dp.toPx()
    val sw = 1.dp.toPx()
    val line = texInk(t, 0.052f, k)
    var x = step
    while (x < size.width) {
        drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = sw)
        x += step
    }
    var y = step
    while (y < size.height) {
        drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = sw)
        y += step
    }
    val dot = texInk(t, 0.095f, k)
    val r = 1.1.dp.toPx()
    var gy = step
    while (gy < size.height) {
        var gx = step
        while (gx < size.width) {
            drawCircle(dot, radius = r, center = Offset(gx, gy))
            gx += step
        }
        gy += step
    }
}

/** 30dp 方格，交点上刻 7dp 的短十字（横 + 竖各一道）。 */
private fun DrawScope.drawCross(t: InkTokenSet, k: Float = 1f) {
    val step = 30.dp.toPx()
    val arm = 3.5.dp.toPx()
    val sw = 1.dp.toPx()
    val line = texInk(t, 0.090f, k)
    var gy = step
    while (gy < size.height) {
        var gx = step
        while (gx < size.width) {
            drawLine(line, Offset(gx - arm, gy), Offset(gx + arm, gy), strokeWidth = sw)
            drawLine(line, Offset(gx, gy - arm), Offset(gx, gy + arm), strokeWidth = sw)
            gx += step
        }
        gy += step
    }
}

/** 27dp 步距的斜向编织：+30° / −30° 两道斜线 + 一条竖向细导引。 */
private fun DrawScope.drawWeave(t: InkTokenSet, k: Float = 1f) {
    val step = 27.dp.toPx()
    val sw = 1.dp.toPx()
    val diag = texInk(t, 0.050f, k)
    val vert = texInk(t, 0.032f, k)
    val w = size.width
    val h = size.height
    val skew = h * 0.577f // tan30°

    var c = -h
    while (c < w + skew) {
        drawLine(diag, Offset(c, 0f), Offset(c + skew, h), strokeWidth = sw)
        c += step
    }
    c = -skew
    while (c < w + h) {
        drawLine(diag, Offset(c + skew, 0f), Offset(c, h), strokeWidth = sw)
        c += step
    }
    var x = step * 0.5f
    while (x < w) {
        drawLine(vert, Offset(x, 0f), Offset(x, h), strokeWidth = sw)
        x += step * 2f
    }
}


/** 同心弧：圆心落在容器下缘以外 18% 处，只让平缓的一段弧线穿过版面。 */
private fun DrawScope.drawRipple(t: InkTokenSet, k: Float = 1f) {
    val gap = 22.dp.toPx()
    val sw = 0.6.dp.toPx()
    val ink = texInk(t, 0.055f, k)
    val cx = size.width * 0.5f
    val cy = size.height * 1.18f
    var r = gap
    val maxR = size.height * 1.25f
    while (r < maxR) {
        drawCircle(ink, radius = r, center = Offset(cx, cy), style = Stroke(width = sw))
        r += gap
    }
}

/** 半圆叠瓦：28dp × 17dp 一格，格顶中点画半径 13.35dp 的下半圆，奇数行错开半格。 */
private fun DrawScope.drawScallop(t: InkTokenSet, k: Float = 1f) {
    val gw = 28.dp.toPx()
    val gh = 17.dp.toPx()
    val sw = 0.7.dp.toPx()
    val r = 13.35.dp.toPx()
    val ink = texInk(t, 0.055f, k)
    var row = 0
    var y = 0f
    while (y < size.height + gh) {
        val shift = if (row % 2 == 0) 0f else gw * 0.5f
        var x = -gw + shift
        while (x < size.width + gw) {
            drawArc(
                color = ink,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(x + gw * 0.5f - r, y - r),
                size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f),
                style = Stroke(width = sw),
            )
            x += gw
        }
        y += gh
        row++
    }
}

/** 方阵细点：12dp 步距，0.9dp 点，像纸面纤维。 */
private fun DrawScope.drawDots(t: InkTokenSet, k: Float = 1f) {
    val step = 12.dp.toPx()
    val r = 0.9.dp.toPx()
    val ink = texInk(t, 0.070f, k)
    var gy = step * 0.5f
    while (gy < size.height) {
        var gx = step * 0.5f
        while (gx < size.width) {
            drawCircle(ink, radius = r, center = Offset(gx, gy))
            gx += step
        }
        gy += step
    }
}

/**
 * 冰裂（哥窑开片）：120dp 见方一组五条斜折裂纹，固定点表 —— 同机同尺寸逐帧一致，不会闪。
 * 归一坐标，x 与 y 都按 0..1 落在格内。
 */
/**
 * 边缘深度：没有纹样，只有四边向内压暗、上沿一线亮边。
 *
 * 像一张纸被压进凹槽里 —— 卡面上没有任何会抢字的笔划，
 * 所以它也能用在内容最密的盒子上（教务数据那块）。
 */
private fun DrawScope.drawEdge(t: InkTokenSet, k: Float = 1f) {
    // 暗档不能用纯黑压边：黑底 + 黑边 = 没有边缘。改成用纸色极淡地提亮边缘，
    // 效果等价于「纸被压进凹槽」的暗档版本 —— 上沿一条亮边、四角略亮。
    val shade = t.ink
    // 亮档：墨色压边（0.105 / 0.075 / 0.055）；
    // 暗档：同一个 shade 现在是浅色，强度要压到亮档的一半左右 ——
    // 原来那组 0.55/0.42/0.34 是「用黑压边」时代的值，套在浅色上会糊成一片白雾。
    val aTop = (if (t.isDark) 0.075f else 0.105f) * k
    val aBottom = (if (t.isDark) 0.055f else 0.075f) * k
    val aSide = (if (t.isDark) 0.040f else 0.055f) * k
    val span = 18.dp.toPx().coerceAtMost(size.minDimension * 0.45f)

    // 四条渐变只跟（档位 / 尺寸 / 浓度）有关；同一张卡每帧重画时三者都不变。
    // 单槽缓存，命中就不必每帧 new 四个 Brush（2026-12-06 性能审计：每帧分配第二重的一处）。
    val b = edgeBrushes(shade, t.isDark, aTop, aBottom, aSide, size.width, size.height, span)

    // 上深下浅：光从上方来（与压印阴影同一套物理直觉）
    drawRect(brush = b.top, topLeft = Offset.Zero, size = Size(size.width, span))
    drawRect(brush = b.bottom, topLeft = Offset(0f, size.height - span), size = Size(size.width, span))
    drawRect(brush = b.left, topLeft = Offset.Zero, size = Size(span, size.height))
    drawRect(brush = b.right, topLeft = Offset(size.width - span, 0f), size = Size(span, size.height))

    // 上沿一线亮边：纸边被压出的一道高光
    drawLine(
        color = Color.White.copy(alpha = (if (t.isDark) 0.10f else 0.55f) * k),
        start = Offset(1.dp.toPx(), 0.5f.dp.toPx()),
        end = Offset(size.width - 1.dp.toPx(), 0.5f.dp.toPx()),
        strokeWidth = 1.dp.toPx(),
    )
}

/** drawEdge 的四条渐变（单槽缓存）。 */
private class EdgeBrushes(
    val top: Brush,
    val bottom: Brush,
    val left: Brush,
    val right: Brush,
)

private var edgeCacheShade: Color? = null
private var edgeCacheKey: Long = Long.MIN_VALUE
private var edgeCache: EdgeBrushes? = null

private fun edgeBrushes(
    shade: Color,
    isDark: Boolean,
    aTop: Float,
    aBottom: Float,
    aSide: Float,
    w: Float,
    h: Float,
    span: Float,
): EdgeBrushes {
    // 键：明暗 + 量化后的宽/高/跨度/浓度。尺寸量化到 1px、浓度量化到 1/1024，
    // 避免浮点抖动把同一张卡误判成未命中。
    val key = (if (isDark) 1L else 0L) or
        (w.toLong() shl 1) or
        (h.toLong() shl 21) or
        (span.toLong() shl 41) or
        ((aTop * 1024f).toLong() shl 55)
    edgeCache?.let { if (edgeCacheKey == key && edgeCacheShade == shade) return it }
    val built = EdgeBrushes(
        top = Brush.verticalGradient(listOf(shade.copy(alpha = aTop), Color.Transparent), 0f, span),
        bottom = Brush.verticalGradient(listOf(Color.Transparent, shade.copy(alpha = aBottom)), h - span, h),
        left = Brush.horizontalGradient(listOf(shade.copy(alpha = aSide), Color.Transparent), 0f, span),
        right = Brush.horizontalGradient(listOf(Color.Transparent, shade.copy(alpha = aSide)), w - span, w),
    )
    edgeCacheShade = shade
    edgeCacheKey = key
    edgeCache = built
    return built
}

/**
 * 哥窑开片的五条固定折线点表（单位：dp 坐标，落在 120dp 的格子里）。
 *
 * 提到文件级常量：原来每次 `drawCrack` 都新建这个 `arrayOf(floatArrayOf(...))`，
 * 而且在**每格每条**里又 new 一个 `Path` —— 一屏卡片算下来是「格子数 × 5」个 Path 分配
 * （2026-12-06 性能审计：全仓每帧分配最重的一处）。点表是固定的，改成直接 `drawLine` 连线，
 * 既不用 Path 也不用数组。
 */
private val CRACK_STROKES: Array<FloatArray> = arrayOf(
    floatArrayOf(0f, 34f, 28f, 30f, 46f, 42f, 74f, 38f, 98f, 52f, 120f, 48f),
    floatArrayOf(18f, 0f, 22f, 26f, 34f, 52f, 30f, 82f, 42f, 120f),
    floatArrayOf(120f, 74f, 86f, 78f, 60f, 70f, 34f, 80f, 0f, 74f),
    floatArrayOf(60f, 0f, 58f, 22f, 70f, 40f, 66f, 60f),
    floatArrayOf(96f, 0f, 92f, 24f, 104f, 44f),
)

private fun DrawScope.drawCrack(t: InkTokenSet, k: Float = 1f) {
    val step = 120.dp.toPx()
    val sw = 0.8.dp.toPx()
    val ink = texInk(t, 0.100f, k)
    var oy = 0f
    while (oy < size.height) {
        var ox = -step
        while (ox < size.width) {
            for (pts in CRACK_STROKES) {
                var i = 2
                while (i < pts.size) {
                    drawLine(
                        color = ink,
                        start = Offset(ox + pts[i - 2], oy + pts[i - 1]),
                        end = Offset(ox + pts[i], oy + pts[i + 1]),
                        strokeWidth = sw,
                    )
                    i += 2
                }
            }
            ox += step
        }
        oy += step
    }
}

/**
 * 极淡纸面点阵背景（对齐 HTML `radial-gradient` 点纹）。
 * 点坐标只在绘制时按画布尺寸计算、画进复用的 [android.graphics.Path] 一次提交，无每帧对象分配、零动画状态。
 */
fun Modifier.enrDotPattern(
    spacing: Dp = 10.dp,
    radius: Dp = 0.7.dp,
    color: Color = Color(0x0F888E89),
): Modifier = drawBehind {
    val step = spacing.toPx()
    val r = radius.toPx()
    val path = Path()
    var y = step / 2f
    while (y < size.height) {
        var x = step / 2f
        while (x < size.width) {
            path.addOval(androidx.compose.ui.geometry.Rect(x - r, y - r, x + r, y + r))
            x += step
        }
        y += step
    }
    drawPath(path, color = color)
}
