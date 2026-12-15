package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.SourceResult
import cn.dkarbon.enroute.ui.feed.FeedSourceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 来源菜单副标题的口径（2026-12-11）。
 *
 * 以前：时间拿全局 `lastSyncAt`，TTL 跳过的源在结果里根本不出现。
 * 于是「刚刷新过」会被安到二十个小时没抓的源头上。
 */
class FeedSourceStatusTest {

    private val now = 1_700_000_000_000L
    private val oneHourAgo = now - 60 * 60 * 1000L

    @Test
    fun `TTL 跳过说本轮跳过 时间用该源自己的`() {
        val res = SourceResult("jwc", 0, 0, ttlSkipped = true)
        val s = FeedSourceStatus.label(res, lastOkAt = oneHourAgo, lastSyncAt = now, now = now)
        assertTrue("没说本轮跳过：$s", s.contains("本轮跳过"))
        assertTrue("时间没取该源自己的：$s", s.contains("1 小时前"))
        assertTrue("把 TTL 当成了抓取条数：$s", !s.contains("0 条"))
    }

    @Test
    fun `校外没路沿用跳过原因`() {
        val res = SourceResult("jwc", 0, 0, skipped = "需校园网")
        val s = FeedSourceStatus.label(res, lastOkAt = oneHourAgo, lastSyncAt = now, now = now)
        assertTrue(s.contains("需校园网"))
    }

    @Test
    fun `失败不显示条数`() {
        val res = SourceResult("jwc", 0, 0, error = "HTTP 502")
        val s = FeedSourceStatus.label(res, lastOkAt = oneHourAgo, lastSyncAt = now, now = now)
        assertTrue(s.contains("失败"))
        assertTrue(!s.contains("0 条"))
    }

    @Test
    fun `本轮没轮到但以前成功过 说本轮未检查`() {
        val s = FeedSourceStatus.label(null, lastOkAt = oneHourAgo, lastSyncAt = now, now = now)
        assertTrue("应说本轮未检查：$s", s.contains("本轮未检查"))
    }

    @Test
    fun `从未成功且没有结果 说未抓取`() {
        assertEquals("未抓取", FeedSourceStatus.label(null, lastOkAt = 0L, lastSyncAt = 0L, now = now))
    }

    @Test
    fun `质量提醒显示需留意`() {
        val res = SourceResult("jwc", 12, 0, warning = "条数骤降：20 → 12")
        val s = FeedSourceStatus.label(res, lastOkAt = oneHourAgo, lastSyncAt = now, now = now)
        assertTrue("未提示需留意：$s", s.contains("需留意"))
    }

    @Test
    fun `连续失败显示次数`() {
        val res = SourceResult("jwc", 0, 0, error = "HTTP 502")
        val s = FeedSourceStatus.label(res, lastOkAt = oneHourAgo, lastSyncAt = now, now = now, failStreak = 3)
        assertTrue("未显示连续失败：$s", s.contains("连续 3 次"))
    }

    @Test
    fun `304 未改动不显示 0 条`() {
        val res = SourceResult("ncre", 0, 0, notModified = true)
        val s = FeedSourceStatus.label(res, lastOkAt = oneHourAgo, lastSyncAt = now, now = now)
        assertTrue("304 被说成了 0 条：$s", s.contains("未改动"))
        assertTrue(!s.contains("0 条"))
    }

    @Test
    fun `正常抓取显示条数`() {
        val res = SourceResult("jwc", 15, 2)
        val s = FeedSourceStatus.label(res, lastOkAt = oneHourAgo, lastSyncAt = now, now = now)
        assertEquals("1 小时前 · 15 条", s)
    }

    @Test
    fun `时间描述只讲事实`() {
        assertEquals("刚刚", FeedSourceStatus.agoLabel(now + 10_000, now))
        assertEquals("12 分钟前", FeedSourceStatus.agoLabel(now - 12 * 60_000, now))
        assertEquals("3 小时前", FeedSourceStatus.agoLabel(now - 3 * 3_600_000, now))
        assertEquals("2 天前", FeedSourceStatus.agoLabel(now - 2 * 86_400_000L, now))
    }
}
