package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.BodyPayload
import cn.dkarbon.enroute.data.feed.FeedItem
import cn.dkarbon.enroute.data.feed.FeedLink
import cn.dkarbon.enroute.data.feed.FeedQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 解析质量哨兵（2026-12-15）。
 *
 * 只报警、不补数据、不删旧数据；阈值保守。这里锁住几类典型退化：
 * 条数骤降、日期全空、cxcy 字段漂移、标题塌缩、正文过短 / 附件达上限。
 */
class FeedQualityTest {

    private fun item(i: Int, title: String = "通知标题 $i", date: String = "2026-12-01") =
        FeedItem(
            key = "src|$i",
            sourceKey = "src",
            sourceName = "测试源",
            category = "通知",
            title = title,
            publishedAt = date,
        )

    @Test
    fun `条数骤降会报警`() {
        val findings = FeedQuality.inspect("vsb", (1..4).map { item(it) }, prevCount = 10)
        assertTrue(findings.any { it.code == "count_drop" })
    }

    @Test
    fun `小波动不算骤降`() {
        val findings = FeedQuality.inspect("vsb", (1..6).map { item(it) }, prevCount = 10)
        assertFalse(findings.any { it.code == "count_drop" })
    }

    @Test
    fun `上次少于 6 条不比较骤降`() {
        val findings = FeedQuality.inspect("vsb", (1..2).map { item(it) }, prevCount = 5)
        assertFalse(findings.any { it.code == "count_drop" })
    }

    @Test
    fun `本该有日期的源日期全空会报警`() {
        val items = (1..5).map { item(it, date = "") }
        assertTrue(FeedQuality.inspect("vsb", items, 0).any { it.code == "no_dates" })
        assertTrue(FeedQuality.inspect("tw", items, 0).any { it.code == "no_dates" })
        assertTrue(FeedQuality.inspect("cahe", items, 0).any { it.code == "no_dates" })
        // 我爱竞赛网列表本来就无日期，不报
        assertFalse(FeedQuality.inspect("jingsai", items, 0).any { it.code == "no_dates" })
    }

    @Test
    fun `竞赛平台报名窗口与日期全空会报警`() {
        val items = (1..3).map { item(it, date = "") }
        assertTrue(FeedQuality.inspect("cxcy", items, 0).any { it.code == "cxcy_no_dates" })
    }

    @Test
    fun `标题高度重复会报警`() {
        val items = (1..6).map { item(it, title = "通知公告") }
        assertTrue(FeedQuality.inspect("vsb", items, 0).any { it.code == "title_collapse" })
        // 正常各不相同的标题不报
        val normal = (1..6).map { item(it, title = "关于开展第 $it 项工作的通知") }
        assertFalse(FeedQuality.inspect("vsb", normal, 0).any { it.code == "title_collapse" })
    }

    @Test
    fun `正文过短与附件达上限会提醒`() {
        val short = BodyPayload(text = "正文")
        assertTrue(FeedQuality.bodyWarnings(short).any { it.code == "body_short" })

        val atts = (1..20).map { FeedLink("文件$it.pdf", "https://a/$it.pdf", isAttachment = true) }
        val capped = BodyPayload(text = "正文内容足够长，用于测试。", attachments = atts)
        assertTrue(FeedQuality.bodyWarnings(capped).any { it.code == "attachments_capped" })
    }

    @Test
    fun `正常正文不提醒`() {
        val ok = BodyPayload(text = "这是一段足够长的正常正文内容，不该被当成过短。")
        assertEquals(emptyList<FeedQuality.Finding>(), FeedQuality.bodyWarnings(ok))
    }
}
