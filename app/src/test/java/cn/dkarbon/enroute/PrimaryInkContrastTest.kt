package cn.dkarbon.enroute

import androidx.compose.ui.graphics.Color
import cn.dkarbon.enroute.ui.theme.Ledger
import cn.dkarbon.enroute.ui.theme.Machine
import cn.dkarbon.enroute.ui.theme.Soil
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主色对比度锁（2026-11-14）。
 *
 * ## 为什么有这份测试
 * 品牌主色 `#C74E17` 对纸底只有 **4.15:1**（对卡片 4.37:1），低于正文 4.5:1。
 * 品牌色不许改，所以「主色**文字**」单独用更暗一档的 `primaryInk`（= `Machine.n600` `#A83D11`）。
 * 这份测试把两件事钉死：
 *
 * **正向**：`primaryInk` 在 4 组「底色 × 明暗」上都 ≥ 4.5:1（含账页的两组）。
 *  → 以后有人调 `paper` / `card`，这里立刻红。
 *
 * 2026-12-25：旧品牌主色 `#C74E17` 已不再使用，原先「旧主色必须 < 4.5」的
 * 反向断言随旧品牌一起移除；本文件只保留正向可读性与位值断言。
 *
 * ## 为什么自己算亮度而不用 `Color.luminance()`
 * 这份测试要在**纯 JVM** 上跑（没有 Robolectric）。`Color.value` 是 ULong 位运算
 * （sRGB 的 0xAARRGGBB 存在**高 32 位**），完全不碰 Android API；`Color.luminance()`
 * 走色彩空间对象，在单元测试里不一定可用。自己算 4 行数学，换来「不会被环境搞红」。
 */
class PrimaryInkContrastTest {

    /** `Color(0xAARRGGBB)` → 0xAARRGGBB（纯位运算，无 Android 依赖） */
    private fun argb(c: Color): Long = ContrastMath.argb(c)

    private fun channel(v: Long, shift: Int): Double = ContrastMath.channel(v, shift)

    private fun luminance(c: Color): Double = ContrastMath.luminance(c)

    private fun ratio(a: Color, b: Color): Double = ContrastMath.ratio(a, b)

    /** HARD 的卡片色（`Theme.kt` 里 `InkTokenSet.Light.card` 的实值 #FAF8F4） */
    private val hardCard = Color(0xFFFAF8F4)

    @Test
    fun `primaryInk passes 4_5 on all four surfaces`() {
        // 硬朗 亮：Machine.n600 = #A83D11
        assertTrue(
            "hard light: primaryInk/paper 只有 ${ratio(Machine.n600, Soil.n50)}",
            ratio(Machine.n600, Soil.n50) >= 4.5,
        )
        assertTrue(
            "hard light: primaryInk/card 只有 ${ratio(Machine.n600, hardCard)}",
            ratio(Machine.n600, hardCard) >= 4.5,
        )
        // 硬朗 暗：Machine.n300
        assertTrue(
            "hard dark: primaryInk/paper 只有 ${ratio(Machine.n300, Soil.n950)}",
            ratio(Machine.n300, Soil.n950) >= 4.5,
        )
        assertTrue(
            "hard dark: primaryInk/card 只有 ${ratio(Machine.n300, Soil.n900)}",
            ratio(Machine.n300, Soil.n900) >= 4.5,
        )
        // 账页 亮 / 暗：松针绿两档
        assertTrue(
            "ledger light: primaryInk/paper 只有 ${ratio(Ledger.Pine, Ledger.Paper)}",
            ratio(Ledger.Pine, Ledger.Paper) >= 4.5,
        )
        assertTrue(
            "ledger light: primaryInk/card 只有 ${ratio(Ledger.Pine, Ledger.Card)}",
            ratio(Ledger.Pine, Ledger.Card) >= 4.5,
        )
        assertTrue(
            "ledger dark: primaryInk/paper 只有 ${ratio(Ledger.PineDark, Ledger.PaperDark)}",
            ratio(Ledger.PineDark, Ledger.PaperDark) >= 4.5,
        )
        assertTrue(
            "ledger dark: primaryInk/card 只有 ${ratio(Ledger.PineDark, Ledger.CardDark)}",
            ratio(Ledger.PineDark, Ledger.CardDark) >= 4.5,
        )
    }

    @Test
    fun `body ink keeps its headroom`() {
        // 顺带锁住正文与二级/三级文字，防止有人为了「好看」把它们调灰
        assertTrue("ink/paper 低于 4.5", ratio(Soil.n900, Soil.n50) >= 4.5)
        assertTrue("inkSoft/paper 低于 4.5", ratio(Soil.n700, Soil.n50) >= 4.5)
        assertTrue("inkFaint/paper 低于 4.5", ratio(Soil.n600, Soil.n50) >= 4.5)
    }

    /** 位运算取值本身也要对（否则上面所有断言都在自欺欺人） */
    @Test
    fun `argb unpacking matches the literal palette values`() {
        assertTrue("Machine.n600 应该是 0xFFA83D11", argb(Machine.n600) == 0xFFA83D11L)
        assertTrue("Soil.n50 应该是 0xFFF5F2EC", argb(Soil.n50) == 0xFFF5F2ECL)
        assertTrue("Ledger.Pine 应该是 0xFF1F4A3D", argb(Ledger.Pine) == 0xFF1F4A3DL)
    }
}
