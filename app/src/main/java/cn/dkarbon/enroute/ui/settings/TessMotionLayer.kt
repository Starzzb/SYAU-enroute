package cn.dkarbon.enroute.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import cn.dkarbon.enroute.ui.common.MathFigure
import cn.dkarbon.enroute.ui.common.MathTrail
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.timetable.MathBackdropMotion
import cn.dkarbon.enroute.ui.timetable.mathFigureAlpha
import cn.dkarbon.enroute.ui.timetable.TtSlots

/**
 * 表格底层的数学图形（预览与「图形」样张共用一份参数映射）。
 *
 * 预览里也要真的动，否则「哪个图形 / 怎么驱动 / 多浓」在设置页看不见效果。
 * 主课表那层吃滑动手势当 drive；设置页没有手势，跟手档就退成自转，
 * 定格档给一个恒定 drive（[MathBackdropMotion] 600ms 后自己停帧）。
 *
 * 从 TtPreview 里抽出来是为了让每条轴的样张各跑自己的参数，
 * 而不是几枚同一个相位只差一个静态角度 —— 那样静态截图能分辨，动起来却看不出区别。
 */
@Composable
internal fun TessMotionLayer(
    slots: TtSlots,
    modifier: Modifier = Modifier,
    externalDrive: androidx.compose.runtime.State<Float>? = null,
) {
    val t = InkTokens.current
    val frozen = remember { mutableFloatStateOf(0f) }
    val figure = MathFigure.of(slots.tess)
    if (figure == MathFigure.NONE) return

    val dark = t.isDark
    // 浓淡三档与主课表同一份（mathFigureAlpha）：预览看到多浓，主表就是多浓
    val alpha = mathFigureAlpha(slots.density, dark)
    val onCurve = figure == MathFigure.LISSAJOUS || figure == MathFigure.TORUS_KNOT
    // 洛伦兹的混沌轨迹永不重复，按周期归零反而会「重来一次」——
    // 所以它固定自播放，不吃驱动也不吃定格（设置页里它本来就没有这两条子项）。
    val chaotic = figure == MathFigure.LORENZ

    MathBackdropMotion(
        modifier = modifier,
        color = if (dark) t.ink else t.outlineStrong,
        alpha = alpha,
        figure = figure,
        trail = if (onCurve) MathTrail.of(slots.trail) else MathTrail.NONE,
        drive = when {
            chaotic -> null
            slots.tessMode == 3 -> frozen
            slots.tessMode == 1 -> externalDrive ?: null
            else -> null
        },
        driveScale = 1f,
        orthographic = slots.tessMode == 4,
        reverseDual = !chaotic && slots.tessMode == 2,
        gyro = !chaotic && slots.tessMode == 5,
    )
}
