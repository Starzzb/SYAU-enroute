package cn.dkarbon.enroute.ui.feed

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.dkarbon.enroute.ui.theme.InkTokens
import kotlinx.coroutines.flow.filter
import kotlin.math.cos
import kotlin.math.sin

/** 日轮刷新器的两枚角度（度）；外圈正值为顺时针，内圈负值即逆时针。 */
internal data class SunwheelAngles(val outer: Float, val inner: Float)

internal const val SunwheelOuterRevolutionSeconds = 10f
internal const val SunwheelInnerRevolutionSeconds = 3.2f
internal const val SunwheelDragOuterDegPerDp = 2.4f
internal const val SunwheelDragInnerDegPerDp = 5.2f

/** 下拉时外圈顺转、内轮逆转：角度只跟手指位移走，不跟时间走。 */
internal fun sunwheelDragAngles(pullDp: Float): SunwheelAngles {
    if (pullDp <= 0f) return SunwheelAngles(0f, 0f)
    val p = pullDp
    return SunwheelAngles(p * SunwheelDragOuterDegPerDp, -p * SunwheelDragInnerDegPerDp)
}

/** 抓取时只走这一条：外圈 10 秒一周顺时针，内轮 3.2 秒一周逆时针。减弱动效时原地不动。 */
internal fun sunwheelSpinAngles(
    from: SunwheelAngles,
    dtSeconds: Float,
    reducedMotion: Boolean = false,
): SunwheelAngles {
    if (reducedMotion || dtSeconds <= 0f) return from
    return SunwheelAngles(
        outer = from.outer + dtSeconds * 360f / SunwheelOuterRevolutionSeconds,
        inner = from.inner - dtSeconds * 360f / SunwheelInnerRevolutionSeconds,
    )
}

/**
 * 日轮 · 日晷细刻（原型 B，`docs/design/资讯页-日轮刷新器-原型.html`）。
 *
 * 外圈是日晷表圈：十二道主刻探进圈内、末端各缀一枚空心珠，二十四道短细刻排在中间，
 * 顺时针缓转；内轮两圈细环、一枚菱形晷针与轴心珠，逆时针快转。
 * 只画两枚 Canvas 层，不用无限 transition：旋转角在绘制期读取，
 * 每帧只重绘这一个 46dp 的方块。抓取结束进入结果态时停在最后一帧，不跳回起点。
 */
@Composable
internal fun SunwheelLoader(
    pullPx: () -> Float,
    spinning: Boolean,
    holdingResult: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    alpha: Float = 1f,
) {
    val tokens = InkTokens.current
    val tint = tokens.brick
    val paper = tokens.paper
    val dpScale = LocalDensity.current.density
    val outer = remember { mutableFloatStateOf(0f) }
    val inner = remember { mutableFloatStateOf(0f) }
    // stored=true：角度由旋转/冻结保存；false：角度由当前下拉位移实时决定。
    var stored by remember { mutableStateOf(false) }
    val pullNow = rememberUpdatedState(pullPx)
    val holdingNow = rememberUpdatedState(holdingResult)
    val spinningNow = rememberUpdatedState(spinning)

    LaunchedEffect(spinning, reducedMotion) {
        if (!spinning) return@LaunchedEffect
        // 从松手时的下拉角接着转，不闪回 0°。
        val seed = sunwheelDragAngles(pullNow.value() / dpScale)
        outer.floatValue = seed.outer
        inner.floatValue = seed.inner
        stored = true
        if (reducedMotion) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now
            val next = sunwheelSpinAngles(SunwheelAngles(outer.floatValue, inner.floatValue), dt)
            outer.floatValue = next.outer
            inner.floatValue = next.inner
        }
    }

    // 结果槽收回到零、且不在转/不在摆结果时，下一轮下拉重新跟手。
    LaunchedEffect(Unit) {
        snapshotFlow {
            pullNow.value() <= 0.5f && !spinningNow.value && !holdingNow.value
        }.filter { it }.collect { stored = false }
    }

    Canvas(modifier.size(size)) {
        val angles = if (stored) {
            SunwheelAngles(outer.floatValue, inner.floatValue)
        } else {
            sunwheelDragAngles(pullPx() / dpScale)
        }
        drawSunwheelLace(tint, paper, alpha, angles)
    }
}

/** 64×64 单位坐标里的日晷细刻；圆心 (32,32)，屏幕 y 向下、角度顺时针。 */
private fun DrawScope.drawSunwheelLace(
    tint: Color,
    paper: Color,
    alpha: Float,
    angles: SunwheelAngles,
) {
    val side = size.minDimension
    val u = side / 64f
    val cx = size.width / 2f
    val cy = size.height / 2f
    val a = alpha.coerceIn(0f, 1f)
    fun ink(factor: Float = 1f): Color = tint.copy(alpha = tint.alpha * a * factor)
    fun p(r: Float, deg: Float): Offset {
        val rad = Math.toRadians(deg.toDouble())
        return Offset(cx + (r * u * sin(rad)).toFloat(), cy - (r * u * cos(rad)).toFloat())
    }
    fun tick(from: Float, to: Float, deg: Float, widthDp: Float, factor: Float) {
        drawLine(
            color = ink(factor),
            start = p(from, deg),
            end = p(to, deg),
            strokeWidth = widthDp.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }

    rotate(degrees = angles.outer, pivot = Offset(cx, cy)) {
        drawCircle(
            color = ink(0.55f),
            radius = 21.5f * u,
            center = Offset(cx, cy),
            style = Stroke(width = 1.05.dp.toPx()),
        )
        for (i in 0 until 36) {
            val deg = i * 10f
            if (i % 3 == 0) {
                tick(19.4f, 27.5f, deg, 1.45f, 1f)
                val bead = p(29.15f, deg)
                drawCircle(
                    color = paper,
                    radius = 1.05f * u,
                    center = bead,
                )
                drawCircle(
                    color = ink(),
                    radius = 1.05f * u,
                    center = bead,
                    style = Stroke(width = 1.05.dp.toPx()),
                )
            } else {
                tick(24.8f, 27.15f, deg, 1.05f, 0.78f)
            }
        }
    }

    rotate(degrees = angles.inner, pivot = Offset(cx, cy)) {
        drawCircle(
            color = ink(),
            radius = 16.6f * u,
            center = Offset(cx, cy),
            style = Stroke(width = 1.25.dp.toPx()),
        )
        drawCircle(
            color = ink(0.42f),
            radius = 13.2f * u,
            center = Offset(cx, cy),
            style = Stroke(width = 1.0.dp.toPx()),
        )
        // 菱形晷针：针尖朝上（0°），两肩稍宽、针尾收成短尖。
        val tip = p(14.4f, 0f)
        val right = p(2.55f, 64.5f)
        val tail = p(3.1f, 180f)
        val left = p(2.55f, 295.5f)
        val needle = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(right.x, right.y)
            lineTo(tail.x, tail.y)
            lineTo(left.x, left.y)
            close()
        }
        drawPath(path = needle, color = ink())
        // 轴心：先挖出纸色圆盘，再点一颗墨珠。
        drawCircle(color = paper, radius = 2.55f * u, center = Offset(cx, cy))
        drawCircle(color = ink(), radius = 1.25f * u, center = Offset(cx, cy))
    }
}
