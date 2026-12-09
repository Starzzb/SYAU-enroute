package cn.dkarbon.enroute

import androidx.compose.ui.graphics.Color

/**
 * WCAG 相对亮度与对比度（纯 JVM，不碰 `android.graphics`）。
 *
 * 单测里算对比度的代码原先在四个测试里各抄了一遍（账页审计、暗卡可分性、主色对比、纯白主题），
 * 2026-12-09 收成这一份。口径与 `ui/theme/ContrastRules` 一致：sRGB 分段线性化后按
 * 0.2126 / 0.7152 / 0.0722 加权，比值 `(亮+0.05)/(暗+0.05)`。
 *
 * `Color.value` 高 32 位存的是 0xAARRGGBB，直接移位取通道，因此本文件可在 JVM 单测里跑。
 */
object ContrastMath {

    fun argb(c: Color): Long = (c.value shr 32).toLong() and 0xFFFFFFFFL

    fun channel(v: Long, shift: Int): Double {
        val c = ((v shr shift) and 0xFF).toDouble() / 255.0
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }

    fun luminance(c: Color): Double {
        val v = argb(c)
        return 0.2126 * channel(v, 16) + 0.7152 * channel(v, 8) + 0.0722 * channel(v, 0)
    }

    fun ratio(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** `#RRGGBB`，供断言消息用 */
    fun hex(c: Color): String = "#%06X".format(argb(c) and 0xFFFFFFL)
}
