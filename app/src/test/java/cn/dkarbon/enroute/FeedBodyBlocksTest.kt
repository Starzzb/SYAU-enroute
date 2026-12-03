package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.BodyBlock
import cn.dkarbon.enroute.data.feed.FeedParser
import cn.dkarbon.enroute.data.feed.FeedParser.buildBlocks
import cn.dkarbon.enroute.data.feed.BodyPayload
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正文原位分块（2026-12-03）。锁住：
 * 1. 文中链接留在它那句话里，span 下标对得上拍平后的文字；
 * 2. 单独成行的附件链接提升为 ATTACH 块（文件名、url）；
 * 3. 旧的纯文本字段 text 不变（老消费者不受影响）；
 * 4. schema 2 的旧缓存（没有 blocks）会被闸门拦下。
 */
class FeedBodyBlocksTest {

    private val html = """
        <div id="vsb_content">
          <p>各学院、各位同学：</p>
          <p>根据安排，具体见<a href="/info/1002/24476.htm" title="安排表">通知原文</a>，查考场请登录<a href="https://jw.syau.edu.cn/" target="_blank">教务系统</a>。</p>
          <p><a href="/system/_content/download.jsp?urltype=news.DownloadAttachUrl&owner=1&wbfileid=ABC">期末考试安排表.xlsx</a></p>
          <p>请各学院于12月10日前报送。<a href="javascript:void(0)">点这里</a></p>
          <p style="text-align:right">教务处<br>2026年12月1日</p>
        </div>
    """.trimIndent()

    @Test
    fun `文中链接留在原位且 span 对准`() {
        val p = FeedParser.parseBody(html, "https://jwc.syau.edu.cn/info/1002/24476.htm")
        val paras = p.blocks.filter { it.kind == BodyBlock.Kind.PARA }
        val withLink = paras.first { it.text.contains("通知原文") }
        assertEquals("根据安排，具体见通知原文，查考场请登录教务系统。", withLink.text)
        assertEquals(2, withLink.spans.size)
        val s0 = withLink.spans[0]
        assertEquals("通知原文", withLink.text.substring(s0.start, s0.end))
        assertEquals("https://jwc.syau.edu.cn/info/1002/24476.htm", s0.url)
        val s1 = withLink.spans[1]
        assertEquals("教务系统", withLink.text.substring(s1.start, s1.end))
        assertEquals("https://jw.syau.edu.cn/", s1.url)
        assertTrue(withLink.spans.none { it.isAttachment })
    }

    @Test
    fun `单独成行的附件提升为 ATTACH 块`() {
        val p = FeedParser.parseBody(html, "https://jwc.syau.edu.cn/info/1002/24476.htm")
        val att = p.blocks.filter { it.kind == BodyBlock.Kind.ATTACH }
        assertEquals(1, att.size)
        assertEquals("期末考试安排表.xlsx", att[0].text)
        assertTrue(att[0].link!!.url.startsWith("https://jwc.syau.edu.cn/system/_content/download.jsp"))
        assertTrue(att[0].link!!.isAttachment)
        // 没有任何段落里残留附件名
        assertTrue(p.blocks.filter { it.kind == BodyBlock.Kind.PARA }.none { it.text.contains("安排表.xlsx") })
    }

    @Test
    fun `javascript 伪链接被丢弃，纯文本字段不变`() {
        val p = FeedParser.parseBody(html, "https://jwc.syau.edu.cn/info/1002/24476.htm")
        val jsPara = p.blocks.first { it.text.startsWith("请各学院") }
        assertTrue(jsPara.spans.isEmpty())
        assertEquals("请各学院于12月10日前报送。点这里", jsPara.text)
        // 老字段照旧：text 仍含链接文字，links 仍有两条
        assertTrue(p.text.contains("具体见通知原文，查考场请登录教务系统"))
        assertEquals(2, p.links.size)
    }

    @Test
    fun `buildBlocks 对空输入不炸`() {
        assertTrue(buildBlocks("").isEmpty())
        assertTrue(buildBlocks("<p></p><p>   </p>").isEmpty())
    }

    @Test
    fun `右对齐落款在同一段里换行保留`() {
        val p = FeedParser.parseBody(html, "https://jwc.syau.edu.cn/info/1002/24476.htm")
        val last = p.blocks.last()
        assertEquals("教务处 2026年12月1日", last.text)
    }

    @Test
    fun `schema 2 的旧缓存被闸门拦下`() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        // 升级前写进设备的那种 JSON：没有 blocks 字段，版本号 2
        val old = """{"text":"旧正文","links":[],"attachments":[],"images":[],"pdfUrl":"","attachmentsBlocked":false,"schema":2}"""
        val p = json.decodeFromString(BodyPayload.serializer(), old)
        assertEquals(2, p.schema)
        assertTrue("2 必须低于当前版本，才会重抓出 blocks", p.schema < BodyPayload.SCHEMA)
        assertTrue(p.blocks.isEmpty())
    }

    @Test
    fun `截断点落在开标签中间不残留半截标签`() {
        // 真机（2026-12-03，xsc.syau.edu.cn 凡舟助学金公示）：正文末尾多出一行 `<div`。
        // 原因是页脚截断点 `id="div_vote_id"` 正好落在这个开标签里，只留下 `<div `，
        // 半截标签没有 `>`，htmlToText 的 `<[^>]+>` 删不掉。
        val broken = """
            <div id="vsb_content">
              <p>正文第一段。</p>
              <p>2026年12月1日</p>
              <div id="div_vote_id"></div>
            </div>
        """.trimIndent()
        val p = FeedParser.parseBody(broken, "https://xsc.syau.edu.cn/info/1048/5436.htm")
        assertTrue("正文里不该出现半截标签：${p.text}", !p.text.contains("<"))
        assertTrue("落款段要留到最后：${p.text}", p.text.trim().endsWith("2026年12月1日"))
    }
}
