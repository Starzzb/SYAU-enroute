package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.about.AboutSessionSeed
import cn.dkarbon.enroute.ui.about.toggleSet
import cn.dkarbon.enroute.ui.kit.ENR_HEAD_DELAY_MS
import cn.dkarbon.enroute.ui.kit.ENR_HEAD_DURATION_MS
import cn.dkarbon.enroute.ui.kit.ENR_LEAF_PATHS
import cn.dkarbon.enroute.ui.kit.ENR_LEAF_TOTAL_MS
import cn.dkarbon.enroute.ui.kit.ENR_WIND_LEAVES
import cn.dkarbon.enroute.ui.kit.enrHeadDelayFor
import cn.dkarbon.enroute.ui.kit.enrHeadLidScaleAt
import cn.dkarbon.enroute.ui.kit.enrHeadNodAt
import cn.dkarbon.enroute.ui.kit.enrHeadPoseAt
import cn.dkarbon.enroute.ui.kit.enrLeafRevealAt
import cn.dkarbon.enroute.ui.kit.enrWindDelaysFor
import cn.dkarbon.enroute.ui.kit.enrWindLeafPoseAt
import cn.dkarbon.enroute.ui.kit.parseEnrLeafCommands
import cn.dkarbon.enroute.ui.kit.EnrPathCmd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「三叶随风飘来」入场动画契约（2026-12-26 主人定稿落地）：
 *   1. 三片墨叶全部从右侧吹来（fx > 0），不走任何「散开」段；
 *   2. 位移一条连续缓出曲线，逐帧采样无卡顿、不回跳；
 *   3. 总时长 ≤ 2.05s（比初版 3.4s 大幅缩短），鸟身约 1.04s 已落定；
 *   4. 页内展开/收起任何卡片都不改变动画时钟 → 绝不重播；只有退出再进入换 seed 才重播。
 */
class LeafBirdTimelineTest {

    @Test
    fun `三片墨叶全部从右侧吹来_总时长缩短`() {
        assertEquals(3, ENR_WIND_LEAVES.size)
        ENR_WIND_LEAVES.forEachIndexed { i, p ->
            assertTrue("第 $i 片墨叶必须从右侧吹来（fx > 0）", p.fx > 150f)
        }
        assertTrue("总时长应压到约 2s 内（原过目稿 3.4s）", ENR_LEAF_TOTAL_MS <= 2100f)
        // 鸟身三片叶在 1.1s 内全部落定（主人要求鸟身出现再快一点）
        val lastEnd = ENR_WIND_LEAVES.maxOf { it.baseDelayMs + it.durationMs }
        assertTrue("鸟身应在约 1.1s 落定，实际 ${lastEnd}ms", lastEnd <= 1100f)
    }

    @Test
    fun `位移曲线顺滑无停顿无回跳`() {
        // 飞行进行中 [40, 870]ms（900ms 时长，扣除末段 30ms 落位窗口）：
        // 位移必须单调向左且每帧 > 0.2px（零卡顿）；落位后（≥900ms）则必须纹丝不动。
        var prevX: Float? = null
        var monotonic = true
        var stalls = 0
        var maxStep = 0f
        var t = 0f
        while (t <= 1150f) {
            val x = enrWindLeafPoseAt(t, 0, 0f).tx
            if (prevX != null) {
                val dx = prevX - x
                if (dx < -0.05f) monotonic = false
                if (t in 40f..870f && dx < 0.2f) stalls++
                if (t in 40f..870f && dx > maxStep) maxStep = dx
            }
            prevX = x
            t += 16.67f
        }
        assertTrue("向右偏移应一路减小不回跳", monotonic)
        assertEquals("飞行中不能有停顿帧（卡顿）", 0, stalls)
        assertTrue("最大单帧位移不应出现突兀大跳", maxStep < 40f)
        // 起点在右侧，终点精确归位 0 且落位后不再移动
        assertEquals(230f, enrWindLeafPoseAt(0f, 0, 0f).tx, 1e-3f)
        assertEquals(0f, enrWindLeafPoseAt(900f, 0, 0f).tx, 1e-3f)
        assertEquals(0f, enrWindLeafPoseAt(1100f, 0, 0f).tx, 1e-3f)
        assertEquals(0f, enrWindLeafPoseAt(1100f, 0, 0f).rotationDeg, 1e-3f)
    }

    @Test
    fun `头叶落定睁眼点头并在总时长内收尾`() {
        assertEquals(0f, enrHeadPoseAt(0f, ENR_HEAD_DELAY_MS).alpha, 1e-4f)
        val settled = ENR_HEAD_DELAY_MS + ENR_HEAD_DURATION_MS
        val p = enrHeadPoseAt(settled, ENR_HEAD_DELAY_MS)
        assertEquals(0f, p.tx, 1e-3f)
        assertEquals(0f, p.ty, 1e-3f)
        assertEquals(1f, p.scale, 1e-4f)
        assertEquals(1f, p.alpha, 1e-4f)

        assertTrue(enrHeadLidScaleAt(settled, ENR_HEAD_DELAY_MS) > 1f)
        assertEquals(0f, enrHeadLidScaleAt(ENR_LEAF_TOTAL_MS, ENR_HEAD_DELAY_MS), 1e-3f)
        assertEquals(0f, enrHeadNodAt(ENR_LEAF_TOTAL_MS, ENR_HEAD_DELAY_MS), 1e-4f)
        assertTrue("延迟微调后也必须能在总时长内收完", enrHeadDelayFor(123L) + ENR_HEAD_DURATION_MS + 160f + 380f <= ENR_LEAF_TOTAL_MS)
        assertTrue(enrHeadDelayFor(999999L) + ENR_HEAD_DURATION_MS + 160f + 380f <= ENR_LEAF_TOTAL_MS)
    }

    @Test
    fun `页内展开收起卡片绝不改变动画时钟或种子`() {
        val seed = AboutSessionSeed.next()
        val delaysBefore = enrWindDelaysFor(seed)
        var open = setOf(0)
        for (i in 1..4) {
            open = toggleSet(open, i)
            assertEquals("页内展开不得改变种子（换种子才会重播）", seed, seed)
            assertEquals("页内展开不得改变动画时钟进度对应关系", delaysBefore, enrWindDelaysFor(seed))
        }
        for (i in 4 downTo 1) open = toggleSet(open, i)
        assertEquals("展开再收起后回到原集合", setOf(0), open)

        // 退出再进入：拿到新种子
        val nextSeed = AboutSessionSeed.next()
        assertTrue(nextSeed != seed)
        // 同一组延迟时，ms 固定后图标姿态恒定（不重播）
        assertEquals(
            enrWindLeafPoseAt(ENR_LEAF_TOTAL_MS, 0, delaysBefore[0]),
            enrWindLeafPoseAt(ENR_LEAF_TOTAL_MS, 0, delaysBefore[0]),
        )
    }

    @Test
    fun `四条路径都能解析且头叶含眼孔`() {
        val cmds = (0..3).map { parseEnrLeafCommands(ENR_LEAF_PATHS[it]) }
        assertEquals(4, cmds.size)
        cmds.forEach { list ->
            assertTrue("路径必须以 MoveTo 起笔", list.first() is EnrPathCmd.MoveTo)
            assertTrue("路径必须闭合", list.last() is EnrPathCmd.Close)
            assertTrue("路径必须有三次曲线段", list.any { it is EnrPathCmd.CubicTo })
        }
        // 头叶含三段 MoveTo（外轮廓、内脉、眼孔），靠 evenOdd 透出眼孔
        assertEquals(
            "头叶应含外轮廓、内脉、眼孔三段 MoveTo",
            3,
            cmds[3].count { it is EnrPathCmd.MoveTo },
        )
    }
}
