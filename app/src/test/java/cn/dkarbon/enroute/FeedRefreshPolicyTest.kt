package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.SyncProgress
import cn.dkarbon.enroute.data.feed.SyncSeg
import cn.dkarbon.enroute.ui.feed.FeedBanner
import cn.dkarbon.enroute.ui.feed.FeedUiState
import cn.dkarbon.enroute.ui.feed.onPlan
import cn.dkarbon.enroute.ui.feed.onProgress
import cn.dkarbon.enroute.ui.feed.onRefreshFailure
import cn.dkarbon.enroute.ui.feed.pullResultText
import cn.dkarbon.enroute.ui.feed.shouldAutoCollapsePullResult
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
}
