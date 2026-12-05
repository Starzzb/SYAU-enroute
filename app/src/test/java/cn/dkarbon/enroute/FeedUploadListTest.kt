package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.FeedParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 竞赛平台（cxcy）详情页的**附件识别**回归测试 —— 2026-12-05 真机故障。
 *
 * 故障现场：点开「竞赛成果」里的获奖公示，附件显示成一句普通正文
 * 「微信图片_….jpg | 点击下载」「…名单.xls | 点击下载」，没有附件行该有的分隔线与文件名样式。
 *
 * 两个独立的原因，各自锁一条：
 *  1. 附件容器 `div.upload_list` 在正文 `div.content_detail` **之外、同级**，
 *     正文切割窗口按 `class="footer"` 收尾，正好把它包进来 → 整块被摊平成一行文字；
 *  2. `isAttachment()` 只认 `download.jsp` / 文档后缀 / `wbfileid=`，
 *     竞赛平台的 `articledownload?aid=175&id=161` 三样都不占 → 被降级成普通链接，
 *     于是附件列表是空的，连「附件 N」区都不会出现。
 *
 * 另外修掉一个**说错话**的地方（见 `articledownload 不再被判成验证码附件`）：
 * 实测这些地址返回的是真文件，不是验证码页。
 *
 * 夹具 `cxcy_upload_list.html` 是当天原页面的结构切片（文件名改成中性名）。
 */
class FeedUploadListTest {

    private fun html(name: String): String =
        javaClass.getResourceAsStream("/feed/$name")!!
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    private val base = "http://cxcy.syau.edu.cn/comp/front/comp/articledetail?id=175"
    private fun payload() = FeedParser.parseBodyGeneric(html("cxcy_upload_list.html"), base)

    @Test
    fun `upload_list 里的两条附件都被识别成附件`() {
        val p = payload()
        assertEquals("附件条数不对：${p.attachments.map { it.text }}", 2, p.attachments.size)
        assertTrue("附件没打上 isAttachment", p.attachments.all { it.isAttachment })
        assertTrue("articledownload 没认出来", p.attachments.any { it.url.contains("articledownload") })
        assertTrue("静态 compattach 没认出来", p.attachments.any { it.url.contains("/compattach/") })
    }

    @Test
    fun `附件名取 span_name 而不是链接文字`() {
        val names = payload().attachments.map { it.text }
        assertTrue("名字取成了「点击下载」：$names", names.none { it.contains("点击下载") })
        assertEquals(listOf("获奖现场照片.jpg", "各代表队项目获奖信息名单.xls"), names)
    }

    @Test
    fun `附件容器不会留在正文里`() {
        val p = payload()
        assertFalse("正文里还留着「点击下载」", p.text.contains("点击下载"))
        assertFalse("正文里还留着文件名", p.text.contains("获奖现场照片.jpg"))
        // 附件行不该再当成正文块画一遍
        assertTrue("还有块把附件画成了文字", p.blocks.none { it.text.contains("点击下载") })
    }

    @Test
    fun `正文本身没被附件扫描弄丢`() {
        val p = payload()
        assertTrue("正文丢了：${p.text}", p.text.contains("三项省级二等奖"))
    }

    @Test
    fun `articledownload 不再被判成验证码附件`() {
        // 2026-12-05 实测：articledownload?aid=175&id=161 → 298673 字节 image/jpeg；
        // id=162 → 52736 字节 application/vnd.ms-excel，都是真文件，直下。
        assertFalse(
            "把能下的文件说成「需在浏览器过验证码后下载」",
            payload().attachmentsBlocked,
        )
    }

    @Test
    fun `VSB 的 download_jsp 仍然是验证码附件`() {
        // 对照组：jwc.syau.edu.cn 的 download.jsp 实测返回 3789 字节 text/html 验证码页
        val page = """
            <html><body>
              <div id="vsb_content">
                <p>现将名单予以公示，如有异议请于公示期内反映。</p>
                <p><a href="/system/_content/download.jsp?urltype=news.DownloadAttachUrl&owner=1&wbfileid=88">附件：公示名单</a></p>
              </div>
              <div class="footer"></div>
            </body></html>
        """.trimIndent()
        val p = FeedParser.parseBody(page, "https://jwc.syau.edu.cn/info/1/1.htm")
        assertEquals(1, p.attachments.size)
        assertTrue("download.jsp 不再判成验证码附件了", p.attachmentsBlocked)
    }

    @Test
    fun `没有 upload_list 的详情页照旧`() {
        // 竞赛成果的纯图片正文页：附件容器不存在，不能因为新增扫描把正文/插图弄丢
        val p = FeedParser.parseBodyGeneric(
            html("cxcyart_article.html"),
            "http://cxcy.syau.edu.cn/comp/front/comp/articledetail?id=173",
        )
        assertTrue("插图丢了", p.images.isNotEmpty())
        assertTrue("凭空多出附件：${p.attachments.map { it.text }}", p.attachments.isEmpty())
    }
}
