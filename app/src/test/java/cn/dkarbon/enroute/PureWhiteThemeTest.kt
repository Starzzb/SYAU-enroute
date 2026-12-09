package cn.dkarbon.enroute

import androidx.compose.ui.graphics.Color
import cn.dkarbon.enroute.ui.theme.EditorialDarkTokens
import cn.dkarbon.enroute.ui.theme.EditorialLightTokens
import cn.dkarbon.enroute.ui.theme.InkTokenSet
import cn.dkarbon.enroute.ui.theme.Ledger
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「纯白极简」主题的身份锁（2026-12-09）。
 *
 * ## 这是什么
 *
 * 主题从暖米纸（`#FAF7F1`）切成纯白之后，光有对比度还不够 ——
 * [ContrastAuditTest] 只证明「读得清」，不证明「是这套主题」。
 * 这一组锁的是**身份**：纸必须是纯白、行带必须可见但不脏、暗色纸必须是中性灰（不带绿）。
 *
 * ## 为什么值得锁
 *
 * 1. 纸底一旦被谁改回米色，对比度依然全绿，没人会发现 —— 只有这条会红
 * 2. 行带在纯白上只剩 1.03:1 的微差，掉了就变成「一张没有横线的纸」，密列表会散
 * 3. 暗色纸的绿是上一版遗留的；去绿是本轮的决定，得有人守着
 */
class PureWhiteThemeTest {

    private fun argb(c: Color): Long = ContrastMath.argb(c)

    private fun channel(v: Long, shift: Int): Double = ContrastMath.channel(v, shift)

    private fun luminance(c: Color): Double = ContrastMath.luminance(c)

    private fun ratio(a: Color, b: Color): Double = ContrastMath.ratio(a, b)

    private fun hex(c: Color): String = "#%06X".format(argb(c) and 0xFFFFFFL)

    private fun ch(c: Color, shift: Int): Int = ((argb(c) shr shift) and 0xFF).toInt()

    // ── 亮：纸与卡是纯白 ──────────────────────────────

    @Test
    fun `亮色的纸与卡都是纯白`() {
        val t = EditorialLightTokens
        assertTrue("paper 应为 #FFFFFF，实际 ${hex(t.paper)}", t.paper == Color(0xFFFFFFFF))
        assertTrue("card 应为 #FFFFFF，实际 ${hex(t.card)}", t.card == Color(0xFFFFFFFF))
    }

    @Test
    fun `行带在纯白上仍可见但不脏`() {
        val t = EditorialLightTokens
        val r = ratio(Ledger.BandTint, t.paper)
        assertTrue("行带对纸 %.3f，应 ≥1.02（否则密列表散架）".format(r), r >= 1.02)
        assertTrue("行带对纸 %.3f，应 ≤1.20（否则像补丁）".format(r), r <= 1.20)
    }

    // ── 暗：纸是中性灰，卡比纸亮 ────────────────────────

    @Test
    fun `暗色的纸不带绿`() {
        val p = EditorialDarkTokens.paper
        val r = ch(p, 16)
        val g = ch(p, 8)
        val b = ch(p, 0)
        assertTrue(
            "paper ${hex(p)} 通道差 R-G=${r - g} G-B=${g - b}，应都在 ±2 内（去绿）",
            kotlin.math.abs(r - g) <= 2 && kotlin.math.abs(g - b) <= 2,
        )
    }

    @Test
    fun `暗色的卡比纸亮一档`() {
        val t = EditorialDarkTokens
        val r = ratio(t.card, t.paper)
        assertTrue("card 对 paper %.3f，应 ≥1.12（呼应卡片可分性）".format(r), r >= 1.12)
    }

    @Test
    fun `暗色的行带在深底上仍可见`() {
        val t = EditorialDarkTokens
        val r = ratio(Ledger.BandTintDark, t.paper)
        assertTrue("暗行带对纸 %.3f，应 ≥1.02".format(r), r >= 1.02)
    }

    // ── 两态：装裱线在卡与分节带上也够深 ─────────────────

    @Test
    fun `装裱线对三种底都达到 3 比 1`() {
        listOf("亮" to EditorialLightTokens, "暗" to EditorialDarkTokens).forEach { (name, t) ->
            listOf("paper" to t.paper, "card" to t.card, "cardAlt" to t.cardAlt).forEach { (b, bg) ->
                val r = ratio(t.rule, bg)
                assertTrue("$name 装裱线对 $b %.2f，应 ≥3.0".format(r), r >= 3.0)
            }
        }
    }

    @Test
    fun `暗色正文不是纯白`() {
        val t = EditorialDarkTokens
        assertTrue("ink 不应是 #FFFFFF（夜里刺眼）", t.ink != Color(0xFFFFFFFF))
        assertTrue("ink 对 card ≥7:1，实际 %.2f".format(ratio(t.ink, t.card)), ratio(t.ink, t.card) >= 7.0)
    }

    /** 供 `InkTokenSet` 编译期自检用；不放断言，避免与 ContrastAuditTest 重复报同一件事。 */
    @Suppress("unused")
    private val sets: List<InkTokenSet> = listOf(EditorialLightTokens, EditorialDarkTokens)

    // ── 字色三档：本轮三个值一起动了，得有人守着 ───────────

    @Test
    fun `亮色字色三档都留出余量`() {
        val t = EditorialLightTokens
        val ink = ratio(t.ink, t.paper)
        val soft = ratio(t.inkSoft, t.paper)
        val faint = ratio(t.inkFaint, t.paper)
        assertTrue("正文 %.2f，应 ≥18".format(ink), ink >= 18.0)
        assertTrue("次要 %.2f，应 ≥8.8".format(soft), soft >= 8.8)
        assertTrue("说明 对纸 %.2f，应 ≥5.0".format(faint), faint >= 5.0)
        // 说明字要落在分节色带上，卡Alt 才是真门槛
        assertTrue("说明 对卡Alt %.2f，应 ≥4.5".format(ratio(t.inkFaint, t.cardAlt)),
            ratio(t.inkFaint, t.cardAlt) >= 4.5)
    }

    @Test
    fun `暗色字色三档都留出余量`() {
        val t = EditorialDarkTokens
        assertTrue("正文 对卡 %.2f，应 ≥14".format(ratio(t.ink, t.card)), ratio(t.ink, t.card) >= 14.0)
        assertTrue("次要 对卡 %.2f，应 ≥9".format(ratio(t.inkSoft, t.card)), ratio(t.inkSoft, t.card) >= 9.0)
        assertTrue("说明 对卡Alt %.2f，应 ≥5".format(ratio(t.inkFaint, t.cardAlt)),
            ratio(t.inkFaint, t.cardAlt) >= 5.0)
    }

    @Test
    fun `纸卡同色时描边必须扛得住`() {
        // 亮色纸与卡都是纯白（1.00:1），卡片边界只能由描边画出来。
        // 这条锁的是「描边够深」——它不是装饰，是唯一的边界。
        val t = EditorialLightTokens
        assertTrue("纸与卡应同色（这是纯白档的定义）", ratio(t.card, t.paper) < 1.01)
        assertTrue("outline 对纸 %.2f，应 ≥3.0".format(ratio(t.outline, t.paper)),
            ratio(t.outline, t.paper) >= 3.0)
    }
}
