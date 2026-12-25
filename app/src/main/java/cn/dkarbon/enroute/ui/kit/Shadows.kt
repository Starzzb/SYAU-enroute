package cn.dkarbon.enroute.ui.kit

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * CSS `box-shadow` 风格的柔和投影（API 26 兼容，不依赖 API 31 的 RenderEffect）。
 *
 * 用多层递扩的低 alpha 圆角矩形近似高斯模糊，不拿 `Modifier.shadow` 的硬 elevation 影冒充；
 * 纯 `drawBehind` 矢量绘制，不分配 Bitmap、无每帧对象创建。
 *
 * 注意：柔影画在组件外扩区域，调用方需保证外层布局给足外扩留白（约 blur 的 1/3）或不被父容器 clip 裁掉。
 */
fun Modifier.enrSoftShadow(
    radius: Dp = 12.dp,
    offsetY: Dp = 6.dp,
    blur: Dp = 16.dp,
    color: Color = Color(0x381D1830),
    cornerRadius: Dp = 24.dp,
): Modifier = drawBehind {
    val layers = 8
    val baseAlpha = color.alpha
    val alphaPerLayer = baseAlpha / layers * 2.2f
    val blurPx = blur.toPx()
    val dy = offsetY.toPx()
    val rPx = cornerRadius.toPx()
    for (i in 1..layers) {
        val k = i / layers.toFloat()
        val spread = blurPx * k * 0.5f
        drawRoundRect(
            color = color.copy(alpha = (alphaPerLayer * (1f - k * 0.65f)).coerceIn(0f, 1f)),
            topLeft = Offset(-spread, dy - spread),
            size = Size(size.width + spread * 2f, size.height + spread * 2f),
            cornerRadius = CornerRadius(rPx + spread, rPx + spread),
        )
    }
}
