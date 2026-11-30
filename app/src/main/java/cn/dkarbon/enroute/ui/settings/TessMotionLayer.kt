package cn.dkarbon.enroute.ui.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import cn.dkarbon.enroute.ui.theme.InkTokens
import cn.dkarbon.enroute.ui.timetable.MathBackdropMotion
import cn.dkarbon.enroute.ui.timetable.TtSlots

/**
 * 超立方体层（预览与「转动逻辑」样张共用一份参数映射）。
 *
 * 预览里也要真的转，否则「淡线 / 亮线 / 怎么转」在设置页看不见效果。
 * 主课表那层吃滑动手势当 drive；设置页没有手势，跟随档就退成自转，
 * 定格档给一个恒定 drive（MathBackdropMotion 600ms 后自己停帧）。
 *
 * 从 TtPreview 里抽出来是为了「转动逻辑」那条轴的样张：五枚各跑自己的参数，
 * 而不是五枚同一个相位只差一个静态角度 —— 那样静态截图能分辨，动起来却看不出「跟手 / 反向 / 定格」的区别。
 */
@Composable
internal fun TessMotionLayer(slots: TtSlots, modifier: Modifier = Modifier) {
    val t = InkTokens.current
    val frozen = remember { mutableFloatStateOf(0f) }
    MathBackdropMotion(
        modifier = modifier,
        color = if (t.isDark) t.ink else t.outlineStrong,
        alpha = if (slots.tess == 2) {
            if (t.isDark) 0.26f else 0.18f
        } else {
            if (t.isDark) 0.17f else 0.11f
        },
        drive = if (slots.tessMode == 3) frozen else null,
        driveScale = if (slots.tessMode == 2) -2f else 1f,
        orthographic = slots.tessMode == 4,
    )
}
