package cn.dkarbon.enroute.ui.common

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 课表底层能画的数学图形。
 *
 * 序号就是契约：[cn.dkarbon.enroute.ui.timetable.TtSlots.tess] 存的就是这个序号，
 * 存进 SharedPreferences 也不用序列化，**改动要同步改测试与迁移**。
 */
enum class MathFigure(val label: String) {
    /** 不画（省电，或想让表格更干净） */
    NONE("不显示"),

    /** 四维超立方体投影（原有，绘制在 [Tesseract4D]） */
    TESSERACT("超立方体"),

    /** 三条正弦叠出来的闭曲线 */
    LISSAJOUS("利萨茹结"),

    /** 绕轴两圈、穿孔三圈的结 */
    TORUS_KNOT("环面纽结"),

    /** 只有一个面的曲面，从中间长出来 */
    MOBIUS("莫比乌斯带"),

    /** 球面上的五瓣波，形状不动、相位在转 */
    HARMONIC("球面谐波"),

    /** 混沌轨迹，永不重复 */
    LORENZ("洛伦兹"),
    ;

    companion object {
        fun of(index: Int): MathFigure = entries.getOrElse(index) { NONE }
    }
}

/**
 * 轨迹点画法。
 *
 * 旧版是一个 6×6 的实心方块（`fillRect(x-3, y-3, 6, 6)`）—— 看不出方向，也看不出速度。
 * 现在统一成「圆点 + 尾迹」：头是实心圆加白心，身后一串渐隐的点表示来路。
 */
enum class MathTrail(val label: String) {
    /** 20 点拖尾渐隐（推荐） */
    TAIL("尾迹"),

    /** 拖尾 + 脉动环，强调「此刻在这儿」 */
    TAIL_RING("尾迹+环"),

    /** 头后 1/3 圈取 7 个等距圆点 */
    DOTS("等距"),

    /** 不画 */
    NONE("无"),
    ;

    companion object {
        fun of(index: Int): MathTrail = entries.getOrElse(index) { TAIL }
    }
}

/** 每帧复用的缓冲。进组合时建一次，之后一直复用 —— 60fps 下每帧 new 上千个点的代价远大于画线本身。 */
internal class MathBuffers {
    val path = Path()
    val xy = FloatArray(MAX_POINTS * 2)
    /** 洛伦兹的当前状态（x, y, z）与已积累的轨迹 */
    val lorenzState = floatArrayOf(1f, 1f, 20f)
    val lorenzPts = FloatArray(LORENZ_POINTS * 3)
    var lorenzHead = 0
    var lorenzCount = 0
    val stroke = Stroke(width = 1.4f, cap = StrokeCap.Round)
    val ring = Stroke(width = 1.2f)

    /**
     * 先跑 [steps] 步，把轨迹攒出来。
     *
     * 给静态样张用：设置页那种「只画一帧」的地方，不预热就只有 8 个点，
     * 看上去像个逗号而不是吸引子。
     */
    fun warmLorenz(steps: Int) {
        repeat(steps) {
            lorenzStep(lorenzState, LORENZ_STEP)
            val h = lorenzHead
            lorenzPts[h * 3] = lorenzState[0] * 0.028f
            lorenzPts[h * 3 + 1] = (lorenzState[2] - 25f) * 0.028f
            lorenzPts[h * 3 + 2] = lorenzState[1] * 0.028f
            lorenzHead = (h + 1) % LORENZ_POINTS
            if (lorenzCount < LORENZ_POINTS) lorenzCount++
        }
    }
}

private const val LISSAJOUS_POINTS = 600
private const val KNOT_POINTS = 500
private const val MOBIUS_SEGMENTS = 200
private const val HARMONIC_GRID = 20

/**
 * [MathBuffers.xy] 的容量，按**点最多**的那张图算。
 *
 * 用 maxOf 从各图自己的点数推出来，不写字面量：这里曾经写死 601（只算了闭曲线），
 * 而球面谐波是 21×41 = 861 个网格顶点，于是真机上写出界
 * （`ArrayIndexOutOfBoundsException: length=1202; index=1202`，整个设置页崩掉）。
 * 以后改 [HARMONIC_GRID] 或任何一张图的点数，缓冲跟着变，同一个 bug 回不来。
 */
internal val MAX_POINTS: Int = maxOf(
    LISSAJOUS_POINTS + 1,                            // 闭曲线首尾相接，取 n+1 个点
    KNOT_POINTS + 1,
    (HARMONIC_GRID + 1) * (2 * HARMONIC_GRID + 1),   // 纬线数 × 每圈经线数
)
/** 洛伦兹环形缓冲存 1400 点，但单帧只画最近 [LORENZ_DRAW_POINTS] 个 —— 全画是 861 段抗锯齿线 */
private const val LORENZ_POINTS = 1400
private const val LORENZ_DRAW_POINTS = 420
private const val LORENZ_STEP = 0.004f

/** 利萨茹结 `x=sin(3t+π/2)·0.62, y=sin(4t)·0.62, z=sin(5t)·0.62`，闭曲线，首尾相接 */
private val LISSAJOUS: FloatArray by lazy {
    val a = FloatArray((LISSAJOUS_POINTS + 1) * 3)
    for (i in 0..LISSAJOUS_POINTS) {
        val t = i.toFloat() / LISSAJOUS_POINTS * (2f * PI.toFloat())
        a[i * 3] = sin(3f * t + PI.toFloat() / 2f) * 0.62f
        a[i * 3 + 1] = sin(4f * t) * 0.62f
        a[i * 3 + 2] = sin(5f * t) * 0.62f
    }
    a
}

/** 环面纽结 (2,3)：`r = 2 + cos 3t`，再除以 3 归一到单位球附近 */
private val KNOT: FloatArray by lazy {
    val a = FloatArray((KNOT_POINTS + 1) * 3)
    for (i in 0..KNOT_POINTS) {
        val t = i.toFloat() / KNOT_POINTS * (2f * PI.toFloat())
        val r = 2f + cos(3f * t)
        a[i * 3] = r * cos(2f * t) / 3f
        a[i * 3 + 1] = r * sin(2f * t) / 3f
        a[i * 3 + 2] = sin(3f * t)
    }
    a
}

/** 球面谐波的顶点数（21 纬线 × 41 经线），光是给它算 [MAX_POINTS] 的 */
internal fun harmonicVertexCount(): Int = (HARMONIC_GRID + 1) * (2 * HARMONIC_GRID + 1)

/** [MathBuffers.xy] 能装多少个点 —— 单测拿它锁住「画出来的点不超过缓冲」 */
internal fun mathXyCapacity(): Int = MAX_POINTS

/**
 * 某张图单帧最多往 [MathBuffers.xy] 写多少**对**坐标。
 *
 * 测试按它逐图断言 `≤ [mathXyCapacity]`，而不是只比两个常量大小：
 * 之前那条断言拿 `mathCurvePoints()`（601）去比容量，绘制代码根本不引用这个数，
 * 等于什么都没锁住。
 */
internal fun figureVertexCount(figure: MathFigure): Int = when (figure) {
    MathFigure.LISSAJOUS -> LISSAJOUS_POINTS + 1
    MathFigure.TORUS_KNOT -> KNOT_POINTS + 1
    // 莫比乌斯每次只写一对横跨连线的两个端点
    MathFigure.MOBIUS -> 2
    MathFigure.HARMONIC -> (HARMONIC_GRID + 1) * (2 * HARMONIC_GRID + 1)
    // 洛伦兹画 min(count, LORENZ_DRAW_POINTS) 个点
    MathFigure.LORENZ -> LORENZ_DRAW_POINTS
    // 超立方体走 Tesseract4D 自己的缓冲，这里一个点都不写
    MathFigure.TESSERACT, MathFigure.NONE -> 0
}

private fun sphericalHarmonic(c: Float): Float {
    val s = 1f - c * c
    if (s <= 0f) return 0f
    val c2 = c * c
    return s * sqrt(s) * (15f - 70f * c2 + 63f * c2 * c2) / 8f
}

/**
 * 3D → 2D：先绕 X 轴转 [pitch]、再绕 Y 轴转 [yaw]，最后按 z 做透视除法。
 * 结果写进 [out] 的 [i]、[i]+1 两位，不分配。
 */
private const val ORTHO_K = 0.452f

private fun project(
    x: Float, y: Float, z: Float,
    pitch: Float, yaw: Float,
    cx: Float, cy: Float, radius: Float,
    out: FloatArray, i: Int,
    modelSpin: Float = 0f,
    ortho: Boolean = false,
) {
    // 模型自身先绕 Y 轴转起来：利萨茹结 / 环面纽结之前只把相机写死，
    // 相位只挪轨迹点、曲线本身纹丝不动，导致「驱动方式 / 正交投影」在曲线上完全看不出效果。
    val cs = cos(modelSpin)
    val sn = sin(modelSpin)
    val mx = x * cs + z * sn
    val mz = -x * sn + z * cs
    val cp = cos(pitch)
    val sp = sin(pitch)
    val x1 = mx * cp + mz * sp
    var z1 = -mx * sp + mz * cp
    val cyw = cos(yaw)
    val syw = sin(yaw)
    val y1 = y * cyw - z1 * syw
    z1 = y * syw + z1 * cyw
    val k = if (ortho) ORTHO_K else 1.9f / (4.2f - z1.coerceIn(-3f, 3f))
    out[i] = cx + x1 * k * radius
    out[i + 1] = cy + y1 * k * radius
}
/**
 * 画一帧数学图形。
 *
 * @param phase 0..1 的周期相位。利萨茹结与环面纽结按它决定「点跑到哪」；莫比乌斯带按它生长；
 *   球面谐波按它绕 Y 轴转；洛伦兹不用它（它是自走的，永不重复）。
 * @param alpha 整体不透明度（浓淡轴给 0.30 / 0.42 / 0.55）
 * @param pitch 相机俯角（陀螺仪驱动时由设备姿态覆盖）
 * @param yaw 相机偏角（同上）
 * @param radiusFactor 外接半径相对短边的倍数。**不是 0.5 那一档**：
 *   曲线自身坐标幅度只有 0.62，经 `k = 1.9/(2.6-z)` 这类透视因子一压，
 *   屏幕半径只剩六成左右。1.5 时图形直径刚好占满短边。
 */
internal fun DrawScope.drawMathFigure(
    figure: MathFigure,
    color: Color,
    phase: Float,
    alpha: Float,
    buffers: MathBuffers,
    pitch: Float = 0.45f,
    yaw: Float = 0.60f,
    trail: MathTrail = MathTrail.NONE,
    radiusFactor: Float = 1.5f,
    ortho: Boolean = false,
) {
    if (figure == MathFigure.NONE) return
    val cx = size.width / 2f
    val cy = size.height * 0.52f
    val radius = min(size.width, size.height) * radiusFactor
    val line = color.copy(alpha = alpha)
    val dot = color.copy(alpha = (alpha * 2.6f).coerceAtMost(0.85f))
    when (figure) {
        MathFigure.LISSAJOUS -> drawCurve(LISSAJOUS, LISSAJOUS_POINTS, phase, line, dot, pitch, yaw, cx, cy, radius, trail, buffers, ortho)
        MathFigure.TORUS_KNOT -> drawCurve(KNOT, KNOT_POINTS, phase, line, dot, pitch, yaw, cx, cy, radius, trail, buffers, ortho)
        MathFigure.MOBIUS -> drawMobius(phase, line, pitch, yaw, cx, cy, radius, buffers, ortho)
        MathFigure.HARMONIC -> drawHarmonic(phase, line, pitch, yaw, cx, cy, radius, buffers, ortho)
        MathFigure.LORENZ -> drawLorenz(line, dot, pitch, yaw, cx, cy, radius, trail, buffers, ortho)
        // 超立方体在 ui/timetable 里画（Tesseract4D），这里不重复实现
        MathFigure.TESSERACT, MathFigure.NONE -> Unit
    }
}

/** 一条闭曲线：投影全部点 → 一条 Path 画完 → 可选轨迹点 */
private fun DrawScope.drawCurve(
    pts: FloatArray, n: Int, phase: Float, line: Color, dot: Color,
    pitch: Float, yaw: Float, cx: Float, cy: Float, radius: Float,
    trail: MathTrail, buffers: MathBuffers, ortho: Boolean = false,
) {
    val xy = buffers.xy
    val spin = phase * TAU
    for (i in 0..n) project(pts[i * 3], pts[i * 3 + 1], pts[i * 3 + 2], pitch, yaw, cx, cy, radius, xy, i * 2, spin, ortho)
    val p = buffers.path
    p.reset()
    p.moveTo(xy[0], xy[1])
    var i = 1
    while (i <= n) {
        p.lineTo(xy[i * 2], xy[i * 2 + 1])
        i++
    }
    drawPath(p, line, style = buffers.stroke)
    if (trail != MathTrail.NONE) {
        val idx = floor(phase * n).toInt()
        drawTrail(xy, n, idx, trail, dot, radius / 95f, phase, buffers)
    }
}

/**
 * 轨迹点。旧版是一个 6×6 实心方块，看不出方向也看不出速度；
 * 现在是「实心圆 + 白心 + 外环」加一串渐隐的来路。
 *
 * @param unit 半径相对值：图形越大点越大（按 radius/95 缩放，再夹在 0.55..1 之间，
 *   免得小样张里点糊成一团）
 */
private fun DrawScope.drawTrail(
    xy: FloatArray, n: Int, idx: Int, style: MathTrail, color: Color,
    unit: Float, phase: Float, buffers: MathBuffers,
) {
    if (n <= 0) return
    val hs = unit.coerceIn(0.55f, 1f)
    val head = ((idx % n) + n) % n
    val hx = xy[head * 2]
    val hy = xy[head * 2 + 1]
    when (style) {
        MathTrail.TAIL, MathTrail.TAIL_RING -> {
            var k = 20
            while (k >= 1) {
                val j = ((head - k * 3) % n + n) % n
                val a = 0.58f * (1f - k / 21f)
                drawCircle(
                    color = color.copy(alpha = a),
                    radius = (3.2f - 0.115f * k) * hs,
                    center = Offset(xy[j * 2], xy[j * 2 + 1]),
                )
                k--
            }
        }
        MathTrail.DOTS -> {
            var k = 7
            while (k >= 1) {
                val j = ((head - k * n / 22) % n + n) % n
                val a = 0.58f * (1f - k / 8f)
                drawCircle(
                    color = color.copy(alpha = a),
                    radius = (3.4f - 0.28f * k) * hs,
                    center = Offset(xy[j * 2], xy[j * 2 + 1]),
                )
                k--
            }
        }
        MathTrail.NONE -> return
    }
    if (style == MathTrail.TAIL_RING) {
        val pulse = 1f + 0.16f * sin(phase * 2f * PI.toFloat() * 12f)
        drawCircle(color.copy(alpha = 0.34f), 8.2f * hs * pulse, Offset(hx, hy), style = buffers.ring)
    }
    drawCircle(color, 4.6f * hs, Offset(hx, hy))
    drawCircle(Color(0xFFFFFDF7), 1.7f * hs, Offset(hx, hy))
}
private val TAU = 2f * PI.toFloat()

private fun mobiusRadius(u: Float, v: Float) = 1f + 0.5f * v * cos(u / 2f)

/** 莫比乌斯带：从中间往两头「长」出来（grow 跟相位走），只画边线 + 若干横跨连线，不填面 */
private fun DrawScope.drawMobius(
    phase: Float, line: Color,
    pitch: Float, yaw: Float, cx: Float, cy: Float, radius: Float,
    buffers: MathBuffers, ortho: Boolean = false,
) {
    val grow = 1f - abs(1f - 2f * phase)
    val m = (MOBIUS_SEGMENTS * grow).toInt().coerceIn(2, MOBIUS_SEGMENTS)
    // 带子坐标半径到 1.5，比曲线幅度（0.62）大两倍多 —— 直接用同一个 radius 会顶出画布。
    // 0.45 把它压回与其它图形同一视觉尺度。
    val rad = radius * 0.45f
    val xy = buffers.xy
    val p = buffers.path
    p.reset()
    var i = 0
    while (i < m) {
        val u = i.toFloat() / MOBIUS_SEGMENTS * TAU
        // 一条横跨连线：v = -1 → +1
        val r0 = mobiusRadius(u, -1f)
        val r1 = mobiusRadius(u, 1f)
        project(r0 * cos(u), r0 * sin(u), -0.55f * sin(u / 2f), pitch, yaw, cx, cy, rad, xy, 0, 0f, ortho)
        project(r1 * cos(u), r1 * sin(u), 0.55f * sin(u / 2f), pitch, yaw, cx, cy, rad, xy, 2, 0f, ortho)
        p.moveTo(xy[0], xy[1])
        p.lineTo(xy[2], xy[3])
        i += 7
    }
    // 两条边界线
    for (side in 0..1) {
        val v = if (side == 0) -1f else 1f
        i = 0
        while (i <= m) {
            val u = i.toFloat() / MOBIUS_SEGMENTS * TAU
            val r = mobiusRadius(u, v)
            project(r * cos(u), r * sin(u), 0.55f * v * sin(u / 2f), pitch, yaw, cx, cy, rad, xy, 0, 0f, ortho)
            if (i == 0) p.moveTo(xy[0], xy[1]) else p.lineTo(xy[0], xy[1])
            i++
        }
    }
    drawPath(p, line, style = buffers.stroke)
}

/**
 * 球面谐波 l=4, m=3。形状不动，整张网格绕 Y 轴转 —— 这才是「波在球面上」而不是「球在转」。
 * 20×20 网格：441 个顶点、800 条线段，投影全在 [MathBuffers.xy] 里完成，不分配。
 */
private fun DrawScope.drawHarmonic(
    phase: Float, line: Color,
    pitch: Float, yaw: Float, cx: Float, cy: Float, radius: Float,
    buffers: MathBuffers, ortho: Boolean = false,
) {
    val n = HARMONIC_GRID
    val w = 2 * n + 1
    val turn = phase * TAU
    val ct = cos(turn)
    val st = sin(turn)
    val xy = buffers.xy
    for (i in 0..n) {
        val th = i.toFloat() / n * PI.toFloat()
        val stH = sin(th)
        val ctH = cos(th)
        for (j in 0..2 * n) {
            val ph = j.toFloat() / (2 * n) * TAU
            val r = 0.14f + 0.60f * abs(sphericalHarmonic(ctH) * cos(3f * ph))
            val x = r * stH * cos(ph)
            val z = r * stH * sin(ph)
            project(x * ct - z * st, r * ctH, x * st + z * ct, pitch, yaw, cx, cy, radius, xy, (i * w + j) * 2, turn, ortho)
        }
    }
    val p = buffers.path
    p.reset()
    // 纬线
    for (i in 0..n) {
        var j = 0
        while (j <= 2 * n) {
            val k = (i * w + j) * 2
            if (j == 0) p.moveTo(xy[k], xy[k + 1]) else p.lineTo(xy[k], xy[k + 1])
            j++
        }
    }
    // 经线
    for (j in 0..2 * n) {
        var i = 0
        while (i <= n) {
            val k = (i * w + j) * 2
            if (i == 0) p.moveTo(xy[k], xy[k + 1]) else p.lineTo(xy[k], xy[k + 1])
            i++
        }
    }
    drawPath(p, line, style = buffers.stroke)
}

/** 洛伦兹一步 RK4（σ=10, ρ=28, β=8/3），原地改 [s]，不分配 */
private fun lorenzStep(s: FloatArray, h: Float) {
    val x = s[0]
    val y = s[1]
    val z = s[2]
    val k1x = 10f * (y - x); val k1y = x * (28f - z) - y; val k1z = x * y - 8f / 3f * z
    val x2 = x + h * 0.5f * k1x; val y2 = y + h * 0.5f * k1y; val z2 = z + h * 0.5f * k1z
    val k2x = 10f * (y2 - x2); val k2y = x2 * (28f - z2) - y2; val k2z = x2 * y2 - 8f / 3f * z2
    val x3 = x + h * 0.5f * k2x; val y3 = y + h * 0.5f * k2y; val z3 = z + h * 0.5f * k2z
    val k3x = 10f * (y3 - x3); val k3y = x3 * (28f - z3) - y3; val k3z = x3 * y3 - 8f / 3f * z3
    val x4 = x + h * k3x; val y4 = y + h * k3y; val z4 = z + h * k3z
    val k4x = 10f * (y4 - x4); val k4y = x4 * (28f - z4) - y4; val k4z = x4 * y4 - 8f / 3f * z4
    s[0] = x + h / 6f * (k1x + 2f * k2x + 2f * k3x + k4x)
    s[1] = y + h / 6f * (k1y + 2f * k2y + 2f * k3y + k4y)
    s[2] = z + h / 6f * (k1z + 2f * k2z + 2f * k3z + k4z)
}

/**
 * 洛伦兹吸引子。它**不吃相位** —— 混沌轨迹永不重复，硬按 34 秒归零反而会「重来一次」。
 * 所以它自己往前走：每帧推进 8 步，攒够 1400 点后环形覆盖最老的。
 */
private fun DrawScope.drawLorenz(
    line: Color, dot: Color,
    pitch: Float, yaw: Float, cx: Float, cy: Float, radius: Float,
    trail: MathTrail, buffers: MathBuffers, ortho: Boolean = false,
) {
    val s = buffers.lorenzState
    val pts = buffers.lorenzPts
    val n = LORENZ_POINTS
    repeat(8) {
        lorenzStep(s, LORENZ_STEP)
        val h = buffers.lorenzHead
        pts[h * 3] = s[0] * 0.028f
        pts[h * 3 + 1] = (s[2] - 25f) * 0.028f
        pts[h * 3 + 2] = s[1] * 0.028f
        buffers.lorenzHead = (h + 1) % n
        if (buffers.lorenzCount < n) buffers.lorenzCount++
    }
    val count = buffers.lorenzCount
    if (count < 2) return
    val xy = buffers.xy
    val drawn = min(count, LORENZ_DRAW_POINTS)
    // 只画最近 drawn 个点：更早的已经「跑到纸外面」了，画出来只是糊在一起的噪声
    val start = (buffers.lorenzHead - drawn + n) % n
    var i = 0
    while (i < drawn) {
        val k = ((start + i) % n) * 3
        project(pts[k], pts[k + 1], pts[k + 2], pitch, yaw, cx, cy, radius, xy, i * 2, 0f, ortho)
        i++
    }
    val p = buffers.path
    p.reset()
    p.moveTo(xy[0], xy[1])
    i = 1
    while (i < drawn) {
        p.lineTo(xy[i * 2], xy[i * 2 + 1])
        i++
    }
    drawPath(p, line, style = buffers.stroke)
    if (trail != MathTrail.NONE) {
        drawTrail(xy, drawn, drawn - 1, trail, dot, radius / 95f, 0f, buffers)
    }
}