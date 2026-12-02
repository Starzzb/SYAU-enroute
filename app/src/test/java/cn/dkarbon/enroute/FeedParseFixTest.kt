package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.FeedParser
import cn.dkarbon.enroute.data.feed.FeedSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-02 那轮「资讯解析体检」的回归测试。
 *
 * 夹具都是当天从站点原样存下来的（`src/test/resources/feed/`）：
 *   · `jwc_list.html`    教务处通知列表（VSB，日期只有 `12-02`）
 *   · `news_list.html`   沈农新闻（日期在标题**前面**，首屏还有 5 条无日期焦点图）
 *   · `jy_list.html`     就业信息网（日期被拆成 `<b>21</b><p>2026-10</p>`）
 *   · `jwc_article.html` / `news_article.html`  详情页（页头补发布日期）
 *   · `jy_article.html`  就业信息网详情（正文在 base64→zlib→base64 里）
 *   · `cxcyart_article.html` 竞赛成果详情（正文纯图片）
 *
 * 每条断言都对着一个真出过的故障，不是照着实现写的。
 */
class FeedParseFixTest {

    private fun html(name: String): String =
        javaClass.getResourceAsStream("/feed/$name")!!
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    private val dateRe = Regex("""^\d{4}-\d{2}-\d{2}$""")

    // ── 教务处：地址形态 + 月日日期 ────────────────────────

    @Test
    fun `教务处列表的详情地址都是规范 info 形态`() {
        val src = FeedSources.byKey("jwc")!!
        val items = FeedParser.parseList(html("jwc_list.html"), src.listUrl, src)
        assertTrue("只解析出 ${items.size} 条", items.size >= 10)
        assertEquals("主键重复", items.size, items.map { it.key }.toSet().size)
        items.forEach {
            assertTrue("地址不是规范形态：${it.url}", it.url.contains("/info/") && it.url.endsWith(".htm"))
            assertTrue("地址带查询串，会被闸门拦：${it.url}", !it.url.contains("?"))
        }
    }

    @Test
    fun `查询串形态的文章地址换算成规范地址`() {
        // 教务处某一页的第 13 条主链接就是这种形态（实测 2026-12-02）：
        // 不换算的话整条被跳过，而它的备用地址带 ? 、过不了闸门。
        val fragment = """
            <ul>
              <li class="item"><a href="../content_copy.jsp?urltype=news.NewsContentUrl&wbtreeid=1249&wbnewsid=10662"
                 title="关于做好 2026 年春季学期教学安排的通知">
                 <h6>关于做好 2026 年春季学期教学安排的通知</h6><span class="date">2025-12-02</span></a></li>
            </ul>
        """.trimIndent()
        val src = FeedSources.byKey("jwc")!!
        val items = FeedParser.parseList(fragment, src.listUrl, src)
        assertEquals("这条被丢掉了", 1, items.size)
        assertEquals("https://jwc.syau.edu.cn/info/1249/10662.htm", items[0].url)
        assertEquals("2025-12-02", items[0].publishedAt)
    }

    // ── 沈农新闻：日期在标题前面 + 首屏焦点图 ──────────────

    @Test
    fun `新闻列表日期全部取到且不串到下一条`() {
        val src = FeedSources.byKey("news")!!
        val items = FeedParser.parseList(html("news_list.html"), src.listUrl, src)
        assertTrue("只解析出 ${items.size} 条", items.size >= 20)
        val dated = items.filter { it.publishedAt.isNotBlank() }
        // 页面里有 20 个列表项是 `<li><em>日期</em><a …>`；其余是首屏焦点图与其它板块，
        // 本来就没有日期 —— 不能为了「看起来整齐」给它们编一个。
        assertTrue("带日期的条目太少：${dated.size}/${items.size}", dated.size >= 20)
        dated.forEach {
            assertTrue("日期格式不对：${it.publishedAt}（${it.title}）", dateRe.matches(it.publishedAt))
        }
        // 首屏第一条真实新闻（info/1002/24476）的日期就是 2026/12/01。
        // 以前这里会取到**下一条**的日期 —— 那是最危险的一种错：看起来完全正常。
        val first = items.first { it.url.contains("info/1002/24476.htm") }
        assertEquals("2026-12-01", first.publishedAt)
    }

    // ── 就业信息网：拆成两块的日期 + 压缩正文 ──────────────

    @Test
    fun `就业网列表日期来自日与年月的拆分块`() {
        val src = FeedSources.byKey("jy")!!
        val items = FeedParser.parseListGeneric(html("jy_list.html"), src.listUrl, src)
        assertTrue("只解析出 ${items.size} 条（以前是 0 条）", items.size >= 5)
        items.forEach {
            assertTrue("日期格式不对：${it.publishedAt}（${it.title}）", dateRe.matches(it.publishedAt))
        }
    }

    @Test
    fun `就业网详情能解出正文`() {
        val body = FeedParser.decodeJyBody(html("jy_article.html"))
        assertTrue("没解出正文（长度 ${body.length}）", body.length > 300)
        assertTrue("解出来的不是 HTML：${body.take(80)}", body.contains("<p"))
        assertTrue("解出来的开头还留着壳标记", !body.startsWith("view"))
    }

    // ── 竞赛成果：正文纯图片 ──────────────────────────────

    @Test
    fun `竞赛成果的纯图片正文能取到插图`() {
        val payload = FeedParser.parseBodyGeneric(
            html("cxcyart_article.html"),
            "http://cxcy.syau.edu.cn/comp/front/comp/articledetail?id=173",
        )
        assertTrue("一张图都没取到（正文全是图，取不到就等于正文空）", payload.images.isNotEmpty())
    }

    // ── 详情页补发布日期 ──────────────────────────────────

    @Test
    fun `详情页能从页头补出发布日期`() {
        // 教务处：`作者：… 时间：2026年12月02日 14:22 点击数：`
        assertEquals("2026-12-02", FeedParser.parseArticleDate(html("jwc_article.html")))
        // 沈农新闻：`日期：2026/12/01`
        assertEquals("2026-12-01", FeedParser.parseArticleDate(html("news_article.html")))
    }

    @Test
    fun `正文里的日期不会被当成发布日期`() {
        val page = """
            <html><body>
              <h1>关于开展某活动的通知</h1>
              <div id="vsb_content">
                <p>活动时间：2027-03-15 14:00，请提前十分钟到场。</p>
              </div>
            </body></html>
        """.trimIndent()
        assertEquals("把正文里的活动日期当成发布日了", "", FeedParser.parseArticleDate(page))
    }

    // ── 正文容器：单引号写法 ──────────────────────────────

    @Test
    fun `单引号的 Condiv 容器也认`() {
        val page = """
            <html><body>
              <div class="nav">首页 联系我们 招生就业 导航占位文字够长了</div>
              <div class='Condiv'>
                <p>这是公告正文的第一段，长度足够让它被当成正文保留下来，不会被当成导航丢掉。</p>
                <p>第二段同样是正文内容，用来确认容器切得准。</p>
              </div>
            </body></html>
        """.trimIndent()
        val payload = FeedParser.parseBodyGeneric(page, "https://ncre.neea.edu.cn/html1/report/1.htm")
        assertTrue("正文没取到", payload.text.contains("公告正文的第一段"))
        assertTrue("把导航当正文了：${payload.text.take(40)}", !payload.text.contains("导航占位文字"))
    }
}
