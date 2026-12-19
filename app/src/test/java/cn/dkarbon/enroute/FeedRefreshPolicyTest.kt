package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.SyncProgress
import cn.dkarbon.enroute.data.feed.SyncSeg
import cn.dkarbon.enroute.data.feed.SourceResult
import cn.dkarbon.enroute.ui.feed.FeedBanner
import cn.dkarbon.enroute.ui.feed.FeedUiState
import cn.dkarbon.enroute.ui.feed.PullResultLines
import cn.dkarbon.enroute.ui.feed.SunwheelAngles
import cn.dkarbon.enroute.ui.feed.onPlan
import cn.dkarbon.enroute.ui.feed.onProgress
import cn.dkarbon.enroute.ui.feed.onRefreshFailure
import cn.dkarbon.enroute.ui.feed.pullResultLines
import cn.dkarbon.enroute.ui.feed.pullResultText
import cn.dkarbon.enroute.ui.feed.shouldAutoCollapsePullResult
import cn.dkarbon.enroute.ui.feed.sunwheelDragAngles
import cn.dkarbon.enroute.ui.feed.sunwheelSpinAngles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 锁死断网全失败：进度/红短划保留、FAIL 文案可见且不自动收。 */
class FeedRefreshPolicyTest {
    private val at = 1_700_000_000_000L

    @Test
    fun `计划先为每个源建立待抓段`() {
        val s = FeedUiState(loading = true).onPlan(2)
        assertEquals(2, s.syncTotal)
        assertEquals(listOf(SyncSeg.PENDING, SyncSeg.PENDING), s.syncSegs)
    }

    @Test
    fun `完成顺序不变但按计划序号落红段`() {
        val s = FeedUiState(loading = true).onPlan(2).onProgress(
            SyncProgress(done = 1, total = 2, index = 1, current = "教务", ok = false)
        )
        assertEquals(1, s.syncDone)
        assertEquals(2, s.syncTotal)
        assertEquals(listOf(SyncSeg.PENDING, SyncSeg.FAIL), s.syncSegs)
    }

    @Test
    fun `整轮异常保留已完成计数和失败段`() {
        val before = FeedUiState(loading = true).onPlan(2).onProgress(
            SyncProgress(done = 1, total = 2, index = 0, current = "教务", ok = false)
        )
        val after = before.onRefreshFailure("刷新失败 · boom", at)
        assertFalse(after.loading)
        assertEquals("", after.syncCurrent)
        assertEquals(FeedBanner.Tone.FAIL, after.banner?.tone)
        assertEquals("刷新失败 · boom", after.banner?.text)
        assertEquals(1, after.syncDone)
        assertEquals(2, after.syncTotal)
        assertEquals(listOf(SyncSeg.FAIL, SyncSeg.PENDING), after.syncSegs)
    }

    @Test
    fun `计划前异常仍给失败结果并保留空进度`() {
        val s = FeedUiState(loading = true).onRefreshFailure("boom", at)
        assertFalse(s.loading)
        assertEquals(FeedBanner.Tone.FAIL, s.banner?.tone)
        assertEquals(0, s.syncDone)
        assertEquals(0, s.syncTotal)
        assertTrue(s.syncSegs.isEmpty())
    }

    @Test
    fun `只有干净全成功自动收起`() {
        assertFalse(shouldAutoCollapsePullResult(null))
        assertFalse(shouldAutoCollapsePullResult(FeedBanner(FeedBanner.Tone.FAIL, "x", at)))
        assertFalse(shouldAutoCollapsePullResult(FeedBanner(FeedBanner.Tone.PARTIAL, "x", at)))
        assertTrue(shouldAutoCollapsePullResult(FeedBanner(FeedBanner.Tone.OK, "已是最新", at)))
    }

    @Test
    fun `全失败结果使用固定文案`() {
        assertEquals(
            "这一轮没抓到东西",
            pullResultText(FeedBanner(FeedBanner.Tone.FAIL, "刷新失败 · HTTP 500", at)),
        )
    }

    @Test
    fun `日轮结果两行保留失败原因和真实来源数`() {
        val failed = FeedBanner(FeedBanner.Tone.FAIL, "刷新失败 · HTTP 500", at)
        assertEquals(
            PullResultLines("这一轮没抓到东西", "刷新失败 · HTTP 500"),
            pullResultLines(failed, done = 0, total = 2),
        )
        val partial = FeedBanner(
            FeedBanner.Tone.PARTIAL,
            "新增 2 条 · 1 个源失败",
            at,
            failed = listOf(SourceResult("src", error = "HTTP 500")),
        )
        assertEquals(
            PullResultLines("新增 2 条 · 1 个源失败", "9 / 21 个来源已处理"),
            pullResultLines(partial, done = 9, total = 21),
        )
        assertEquals(
            PullResultLines("新增 2 条 · 1 个源失败", ""),
            pullResultLines(partial, done = 0, total = 0),
        )
        val ok = FeedBanner(FeedBanner.Tone.OK, "已是最新", at)
        val lines = pullResultLines(ok, done = 21, total = 21)
        assertTrue(lines.title.startsWith("抓取完成 · 已是最新 · "))
        assertEquals("21 个来源已同步", lines.sub)
        assertEquals("", pullResultLines(ok, done = 0, total = 0).sub)
    }

    @Test
    fun `日轮拖动角随下拉位移且两层反向`() {
        assertEquals(SunwheelAngles(0f, 0f), sunwheelDragAngles(-3f))
        val at80 = sunwheelDragAngles(80f)
        assertEquals(192f, at80.outer, 0.001f)
        assertEquals(-416f, at80.inner, 0.001f)
        assertTrue(at80.outer > 0f && at80.inner < 0f)

        // 抓取：外圈 10 秒一周顺时针，内轮 3.2 秒一周逆时针，同一拍反向等速外扩。
        val one = sunwheelSpinAngles(at80, dtSeconds = 1f)
        assertEquals(192f + 36f, one.outer, 0.001f)
        assertEquals(-416f - 112.5f, one.inner, 0.001f)
        val ten = sunwheelSpinAngles(at80, dtSeconds = 10f)
        assertEquals(at80.outer + 360f, ten.outer, 0.01f)
        assertEquals(at80.inner - 1125f, ten.inner, 0.01f)
    }

    @Test
    fun `日轮减弱动效或零时长时原地不动`() {
        val at = SunwheelAngles(12f, -34f)
        assertEquals(at, sunwheelSpinAngles(at, dtSeconds = 1f, reducedMotion = true))
        assertEquals(at, sunwheelSpinAngles(at, dtSeconds = 0f))
        assertEquals(at, sunwheelSpinAngles(at, dtSeconds = -1f))
    }
}
