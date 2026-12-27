package cn.dkarbon.enroute.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 叶饰·鸟形「三叶随风飘来」入场动画（2026-12-26 主人拍板方案，缩短版）。
 *
 * 主人定稿要点：
 *   1. 三片墨叶（翅膀 / 尾巴）**全部从右侧被同一阵风吹来**，高低错落、先后有别；
 *   2. **顺滑无卡顿**：位移走一条不间断的 `CubicBezierEasing(0.33, 0.6, 0.3, 1)`（与过目稿逐帧实测 0 停顿的那条相同）；
 *      摆荡用**连续阻尼正弦包络** `cos(u·2.6π)·(1-u)` —— 解析函数在任意时刻光滑，不存在分段关键帧的停顿点；
 *   3. **不出现下方墨荫阴影**；
 *   4. 鸟身约 **1.04s** 落定（头叶约 1.48s 落定、整段 **2.02s** 收尾）——比过目稿又快又利落；
 *   5. **只在退出关于页再进入时重播**：动画由页面进入时的时钟驱动，页内展开/收起卡片不碰时钟。
 *
 * 下面全部是纯函数（输入「已播放毫秒数 ms」），JVM 单测可直接锁定每个时间点的姿态。
 */
const val ENR_LEAF_TOTAL_MS = 2100f

/**
 * 「风推」缓动曲线：`0.55·u + 0.45·sin(πu/2)`。
 *
 * 为什么不用 `CubicBezier(0.33,0.6,0.3,1)`：后者的末段切线水平（终点导数 = 0），
 * 实测最后 0.3 秒每帧只动 0.02px，肉眼看成「最后蹭一下停住」。
 * 本函数导数为 `0.55 + 0.45·(π/2)·cos(πu/2)`，恒在 `[0.55, 1.26]` 之间，**任意时刻速度都不归零**，
 * 前段有风吹的加速感、后段稳稳落位不蠕行，900ms 处精确等于 1。
 */
internal fun enrWindEase(u: Float): Float {
    val x = u.coerceIn(0f, 1f)
    return 0.55f * x + 0.45f * sin(x * (PI.toFloat() / 2f))
}

internal const val ENR_EYE_X = 131f
internal const val ENR_EYE_Y = 247f

/** 三片墨叶（0 主翼 / 1 副翼 / 2 尾叶）的飘入参数：全部 fx > 0 = 从右侧吹来 */
internal data class EnrWindLeaf(
    val fx: Float,
    val fy: Float,
    val swayAmpDeg: Float,
    val startScale: Float,
    val durationMs: Float,
    val baseDelayMs: Float,
)

internal val ENR_WIND_LEAVES: List<EnrWindLeaf> = listOf(
    EnrWindLeaf(fx = 230f, fy = -190f, swayAmpDeg = -30f, startScale = 0.92f, durationMs = 900f, baseDelayMs = 0f),
    EnrWindLeaf(fx = 260f, fy = -60f, swayAmpDeg = 24f, startScale = 0.94f, durationMs = 900f, baseDelayMs = 70f),
    EnrWindLeaf(fx = 215f, fy = 70f, swayAmpDeg = -18f, startScale = 0.92f, durationMs = 900f, baseDelayMs = 140f),
)

/** 头叶（带眼孔的陶土红）参数 */
internal const val ENR_HEAD_DELAY_MS = 860f
internal const val ENR_HEAD_DURATION_MS = 620f
internal const val ENR_HEAD_FX = 190f
internal const val ENR_HEAD_FY = -170f
internal const val ENR_HEAD_ROT = -20f

/** 四片叶的 SVG path（与 V16「暖纸陶红」图标逐字一致，含内脉镂空与眼孔，靠 evenOdd 透出） */
internal val ENR_LEAF_PATHS: List<String> = listOf(
    "M195.37,348.85 C200.25,302.4 209.13,256.15 231.34,224.19 C261.52,180.8 312.32,161.43 339.46,112.49 C328.48,174.73 314.79,244.16 281.99,289.26 C263.43,314.75 226.33,330.97 195.37,348.85 Z M222.58,312.12 C240.86,293.78 254.43,274.93 267.7,256.14 C287.24,228.47 306.57,197.31 318.9,163.5 C300.98,194.51 283.46,223.42 262.8,252.68 C249.55,271.44 235.07,289.49 222.58,312.12 Z",
    "M218.64,367.42 C251.17,347.81 287.35,328.52 308.09,296.68 C333.31,258.23 359.84,248.79 407.38,242.1 C378.87,281.34 359.79,313.85 310.63,335.73 C278.64,349.95 248.62,349.38 218.64,367.42 Z M251.93,351.55 C272.22,344.26 288.74,333.79 304.65,323.11 C328.17,307.33 352.06,288.7 373.98,268.06 C348.89,284.53 326.67,302.08 301.75,318.79 C285.91,329.43 269.35,339.01 251.93,351.55 Z",
    "M212.69,389.26 C235.51,381.84 255.69,368.49 275.64,367.42 C304.26,365.88 327.88,381.87 358.05,385.04 C327.96,390.34 299.15,410.44 272.22,411.64 C253.16,412.49 232.13,398.74 212.69,389.26 Z M242.78,391.09 C255.04,393.05 266.24,392.92 277.26,392.32 C293.52,391.44 310.75,389.44 327.84,386.71 C310.56,386.42 294.31,387.6 277.05,388.53 C266.07,389.13 255.06,389.6 242.78,391.09 Z",
    "M120.86,213.9 C143.24,240.57 167.89,252.71 176.18,281.13 C187.25,319.15 173.57,358.74 199.55,388.63 C161.38,365.69 120.22,345.5 108.2,305.2 C99.25,275.16 120.86,250.77 120.86,213.9 Z M151,251.95 C160,280.17 168.16,319.53 176.74,343.77 C189.25,319.32 177.48,274.31 151,251.95 Z M141,247 C141,252.52 136.52,257 131,257 C125.48,257 121,252.52 121,247 C121,241.48 125.48,237 131,237 C136.52,237 141,241.48 141,247 Z",
)

internal val ENR_INK = Color(0xFF1D1830)
internal val ENR_CLAY = Color(0xFFB4553C)
internal val ENR_PAPER = Color(0xFFF5F2EB)

/** 一片叶在某一时刻的姿态 */
internal data class EnrLeafPose(
    val tx: Float,
    val ty: Float,
    val rotationDeg: Float,
    val scale: Float,
    val alpha: Float,
)

/**
 * 连续阻尼正弦摆荡（单位弧度无关，直接返回相对幅度系数 -1..1）：
 * `cos(u * 2.6π) * (1 - u)` —— u=0 时为 1（初始偏移角 = swayAmpDeg），u=1 时必为 0，
 * 中间两次平滑过零摆荡，且任意时刻一阶导连续（不会出现分段曲线衔接处的「顿一下」）。
 */
internal fun enrSwayEnvelope(u: Float): Float {
    val x = u.coerceIn(0f, 1f)
    return cos(x * 2.6f * PI.toFloat()) * (1f - x)
}

/** 第 i 片墨叶在 [ms] 毫秒的姿态（i in 0..2）。delayMs 是本次会话的随机微调延迟。 */
internal fun enrWindLeafPoseAt(ms: Float, index: Int, delayMs: Float): EnrLeafPose {
    val p = ENR_WIND_LEAVES[index]
    val u = ((ms - delayMs) / p.durationMs).coerceIn(0f, 1f)
    val remain = 1f - enrWindEase(u)
    return EnrLeafPose(
        tx = p.fx * remain,
        ty = p.fy * remain,
        rotationDeg = p.swayAmpDeg * enrSwayEnvelope(u),
        scale = p.startScale + (1f - p.startScale) * enrWindEase(u),
        alpha = (u / (180f / p.durationMs)).coerceIn(0f, 1f),
    )
}

/** 头叶姿态 */
internal fun enrHeadPoseAt(ms: Float, delayMs: Float): EnrLeafPose {
    val u = ((ms - delayMs) / ENR_HEAD_DURATION_MS).coerceIn(0f, 1f)
    val e = enrWindEase(u)
    val remain = 1f - e
    return EnrLeafPose(
        tx = ENR_HEAD_FX * remain,
        ty = ENR_HEAD_FY * remain,
        rotationDeg = ENR_HEAD_ROT * remain,
        scale = 0.92f + 0.08f * e,
        alpha = (u / (200f / ENR_HEAD_DURATION_MS)).coerceIn(0f, 1f),
    )
}

/** 眼睑（盖住眼孔的陶红圆片）缩放：1.4 → 0，缩到 0 即「睁眼」 */
internal fun enrHeadLidScaleAt(ms: Float, delayMs: Float): Float {
    val start = delayMs + ENR_HEAD_DURATION_MS - 100f
    val u = ((ms - start) / 360f).coerceIn(0f, 1f)
    return (1.4f * (1f - u)).coerceAtLeast(0f)
}

/** 头叶落定后整只鸟点一下头（微负角度再回正），返回角度 */
internal fun enrHeadNodAt(ms: Float, delayMs: Float): Float {
    val start = delayMs + ENR_HEAD_DURATION_MS + 160f
    val u = ((ms - start) / 380f).coerceIn(0f, 1f)
    if (u <= 0f || u >= 1f) return 0f
    return if (u < 0.35f) -7f * (u / 0.35f) else -7f * (1f - (u - 0.35f) / 0.65f)
}

/** 错峰浮起进度（标题、下方卡片用） */
internal fun enrLeafRevealAt(ms: Float, startMs: Float, durMs: Float = 420f): Float =
    enrWindEase(((ms - startMs) / durMs).coerceIn(0f, 1f))

/** 每片叶的延迟（每次进入小幅抖动 ±30ms，间隔仍严格递增） */
internal fun enrWindDelaysFor(seed: Long): List<Float> {
    val rnd = Random(seed)
    return ENR_WIND_LEAVES.map { it.baseDelayMs + (rnd.nextFloat() * 50f - 25f) }.let { list ->
        // 保证先后次序严格不乱（叶0 < 叶1 < 叶2）
        listOf(list[0], maxOf(list[0] + 30f, list[1]), maxOf(list[1] + 30f, list[2]))
    }
}

internal fun enrHeadDelayFor(seed: Long): Float =
    ENR_HEAD_DELAY_MS + (Random(seed xor 0xA5A5L).nextFloat() * 50f - 25f)

/** 纯数据 path 指令（与 Android 框架解耦，纯 JVM 单测直接验证解析结果） */
internal sealed interface EnrPathCmd {
    data class MoveTo(val x: Float, val y: Float) : EnrPathCmd
    data class LineTo(val x: Float, val y: Float) : EnrPathCmd
    data class CubicTo(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x: Float, val y: Float) : EnrPathCmd
    data object Close : EnrPathCmd
}

/** 把 M/L/C/Z 绝对坐标 path 数据解析成指令列表（纯 Kotlin，不依赖 Android Path，可纯 JVM 测） */
internal fun parseEnrLeafCommands(data: String): List<EnrPathCmd> {
    val out = ArrayList<EnrPathCmd>()
    val tokens = Regex("([MLCZ])|(-?\\d*\\.?\\d+)").findAll(data).map { it.value }.toList()
    var i = 0
    var cmd = ""
    while (i < tokens.size) {
        val t = tokens[i]
        if (t == "M" || t == "L" || t == "C" || t == "Z") {
            cmd = t
            i++
            if (cmd == "Z") out.add(EnrPathCmd.Close)
            continue
        }
        when (cmd) {
            "M" -> { out.add(EnrPathCmd.MoveTo(tokens[i].toFloat(), tokens[i + 1].toFloat())); i += 2; cmd = "L" }
            "L" -> { out.add(EnrPathCmd.LineTo(tokens[i].toFloat(), tokens[i + 1].toFloat())); i += 2 }
            "C" -> {
                out.add(
                    EnrPathCmd.CubicTo(
                        tokens[i].toFloat(), tokens[i + 1].toFloat(),
                        tokens[i + 2].toFloat(), tokens[i + 3].toFloat(),
                        tokens[i + 4].toFloat(), tokens[i + 5].toFloat(),
                    ),
                )
                i += 6
            }
            else -> i++
        }
    }
    return out
}

/** 把指令列表画进 Compose Path（只在真正要绘制时构造 Android Path） */
internal fun enrBuildPath(cmds: List<EnrPathCmd>): Path {
    val path = Path()
    for (c in cmds) {
        when (c) {
            is EnrPathCmd.MoveTo -> path.moveTo(c.x, c.y)
            is EnrPathCmd.LineTo -> path.lineTo(c.x, c.y)
            is EnrPathCmd.CubicTo -> path.cubicTo(c.x1, c.y1, c.x2, c.y2, c.x, c.y)
            is EnrPathCmd.Close -> path.close()
        }
    }
    path.fillType = PathFillType.EvenOdd
    return path
}

/**
 * 画一帧「三叶随风飘来」图标。
 *
 * @param ms 已播放毫秒数（≥ [ENR_LEAF_TOTAL_MS] 时画面与静态图标完全一致）
 * @param seed 本次进入的种子：只影响各叶起播时间的微调，不影响颜色与图标形状
 */
@Composable
fun EnrLeafBirdIcon(ms: Float, seed: Long, modifier: Modifier = Modifier) {
    val paths = remember { ENR_LEAF_PATHS.map { enrBuildPath(parseEnrLeafCommands(it)) } }
    val delays = remember(seed) { enrWindDelaysFor(seed) }
    val headDelay = remember(seed) { enrHeadDelayFor(seed) }

    Canvas(modifier) {
        val unit = size.minDimension / 512f
        val cx = 205f * unit
        val cy = 372f * unit
        drawRect(ENR_PAPER)

        // 每一片都先在 512 坐标系里构造变换后的 Path（rotate + scale 绕种子点 + translate），
        // 最后统一按 unit 缩放到屏幕像素再 drawPath —— 全程纯向量矩阵，零 pivot 歧义。
        fun drawLeaf(idx: Int, pose: EnrLeafPose, color: Color, extraRot: Float = 0f, lid: Float = 0f) {
            if (pose.alpha <= 0f) return
            val m = android.graphics.Matrix()
            val rMat = android.graphics.Matrix().apply { setRotate(pose.rotationDeg + extraRot, 205f, 372f) }
            val sMat = android.graphics.Matrix().apply { setScale(pose.scale, pose.scale, 205f, 372f) }
            val tMat = android.graphics.Matrix().apply { setTranslate(pose.tx, pose.ty) }
            m.setConcat(sMat, rMat)
            m.postConcat(tMat)
            val unitMat = android.graphics.Matrix().apply { setScale(unit, unit) }
            val finalM = android.graphics.Matrix()
            finalM.setConcat(unitMat, m)

            val src = android.graphics.Path(paths[idx].asAndroidPath())
            val dst = android.graphics.Path()
            src.transform(finalM, dst)
            val cp = dst.asComposePath().apply { fillType = PathFillType.EvenOdd }
            drawPath(cp, color = color.copy(alpha = pose.alpha))

            if (lid > 0.005f) {
                val pt = floatArrayOf(ENR_EYE_X, ENR_EYE_Y)
                m.mapPoints(pt)
                drawCircle(
                    color = color.copy(alpha = pose.alpha),
                    radius = (10f * lid * pose.scale) * unit,
                    center = Offset(pt[0] * unit, pt[1] * unit),
                )
            }
        }

        for (i in 0..2) drawLeaf(i, enrWindLeafPoseAt(ms, i, delays[i]), ENR_INK)
        val hp = enrHeadPoseAt(ms, headDelay)
        drawLeaf(3, hp, ENR_CLAY, extraRot = enrHeadNodAt(ms, headDelay), lid = enrHeadLidScaleAt(ms, headDelay))
    }
}
