package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.BodyBlock
import cn.dkarbon.enroute.data.feed.FeedParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正文里的地址与实体安全（2026-12-11）。
 *
 * 站方给的 HTML 不可信：`<a href>` 可能是 `javascript:` / `file:`，实体可能是非法码点。
 * 口径：
 *  · 不是 http/https 的地址**不产生可点 span**，但可见文字必须留在段落里；
 *  · 非法实体保留原文，不能让一个坏页面把清洗抛崩；
 *  · 标题优先取正文容器内的（站点头部 `<h1>` 常是站名）。
 */
class FeedUrlSafetyTest {

    private fun vsb(body: String): String =
        "<html><body><div id=\"vsb_content\"><div class=\"v_news_content\">" +
            body + "</div></div></body></html>"

    private val base = "https://jwc.syau.edu.cn/info/1002/24476.htm"

    @Test
    fun `非 http 的附件不进附件列表`() {
        val p = FeedParser.parseBody(
            vsb("<p>现将名单予以公示，请下载查看。</p><p><a href=\"file:///sdcard/名单.pdf\">名单.pdf</a></p>"),
            base,
        )
        assertTrue("坏地址不该进附件：${p.attachments.map { it.url }}", p.attachments.isEmpty())
        assertTrue("可见文字该留在正文里", p.text.contains("名单.pdf"))
    }

    @Test
    fun `javascript 链接不产生可点 span`() {
        val blocks = FeedParser.buildBlocks(
            "<p>具体见<a href=\"javascript:alert(1)\">这里</a>。</p>",
            emptySet(),
            base,
        )
        val para = blocks.first { it.kind == BodyBlock.Kind.PARA }
        assertTrue("不该有可点区间：${para.spans}", para.spans.isEmpty())
        assertTrue("可见文字丢了", para.text.contains("这里"))
    }

    @Test
    fun `十六进制实体能解码`() {
        val p = FeedParser.parseBody(vsb("<p>&#x4E2D;&#x6587;内容够长了吧</p>"), base)
        assertTrue("十六进制实体没解开：${p.text}", p.text.contains("中文内容够长了吧"))
    }

    @Test
    fun `非法数字实体保留原文不抛异常`() {
        val p = FeedParser.parseBody(vsb("<p>&#9999999; 正文内容够长了吧</p>"), base)
        assertTrue("非法码点应原样保留：${p.text}", p.text.contains("&#9999999;"))
    }

    @Test
    fun `标题优先取正文容器内的`() {
        val html = "<html><head><title>沈阳农业大学新闻网</title></head><body>" +
            "<h1>沈阳农业大学</h1>" +
            "<div id=\"vsb_content\"><h1>关于做好期末考试安排的通知</h1><p>正文内容</p></div>" +
            "</body></html>"
        assertEquals("关于做好期末考试安排的通知", FeedParser.parseArticleTitle(html))
    }

    @Test
    fun `没有正文容器时退回整页标题`() {
        val html = "<html><head><title>关于做好期末考试安排的通知</title></head><body><p>正文</p></body></html>"
        assertEquals("关于做好期末考试安排的通知", FeedParser.parseArticleTitle(html))
    }
}
