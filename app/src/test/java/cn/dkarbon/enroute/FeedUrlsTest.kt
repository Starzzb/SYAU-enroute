package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.FeedUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 外链地址白名单（2026-12-11）。
 *
 * 正文里的地址来自站方页面，内容不可信；详情页又直接交给系统 `ACTION_VIEW`。
 * 这里锁住「只放行 http/https 的绝对地址」，别的 scheme 一律 null ——
 * 调用方会把链接降级成纯文字，不留可点但打不开的 span。
 */
class FeedUrlsTest {

    @Test
    fun `http 与 https 放行`() {
        assertEquals(
            "https://jwc.syau.edu.cn/info/1002/24476.htm",
            FeedUrls.safeWebUrl("https://jwc.syau.edu.cn/info/1002/24476.htm"),
        )
        assertEquals(
            "http://cxcy.syau.edu.cn/comp/info?id=1542",
            FeedUrls.safeWebUrl("http://cxcy.syau.edu.cn/comp/info?id=1542"),
        )
    }

    @Test
    fun `协议大小写不敏感`() {
        assertEquals("HTTP://example.com/a", FeedUrls.safeWebUrl("HTTP://example.com/a"))
    }

    @Test
    fun `危险 scheme 一律拒绝`() {
        assertNull(FeedUrls.safeWebUrl("javascript:void(0)"))
        assertNull(FeedUrls.safeWebUrl("javascript:alert(1)"))
        assertNull(FeedUrls.safeWebUrl("data:text/html;base64,PHNjcmlwdD4="))
        assertNull(FeedUrls.safeWebUrl("file:///sdcard/a.pdf"))
        assertNull(FeedUrls.safeWebUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(FeedUrls.safeWebUrl("content://media/external/images/1"))
    }

    @Test
    fun `相对地址与空地址返回 null`() {
        assertNull(FeedUrls.safeWebUrl(""))
        assertNull(FeedUrls.safeWebUrl("   "))
        assertNull(FeedUrls.safeWebUrl("/info/1002/24476.htm"))
        assertNull(FeedUrls.safeWebUrl("article-123-1.html"))
        assertNull(FeedUrls.safeWebUrl("not a url"))
    }

    @Test
    fun `没有主机或带 user-info 的地址拒绝`() {
        assertNull(FeedUrls.safeWebUrl("http://"))
        assertNull(FeedUrls.safeWebUrl("https://user@example.com/a"))
    }

    @Test
    fun `中文路径与空格被百分号编码`() {
        val chinese = FeedUrls.safeWebUrl("https://jwc.syau.edu.cn/info/中文.htm")
        assertTrue("中文路径没被编码：$chinese", chinese?.contains("%E4%B8%AD%E6%96%87") == true)
        assertEquals("https://a.example.com/x%20y", FeedUrls.safeWebUrl("https://a.example.com/x y"))
    }

    @Test
    fun `已经编码的百分号原样保留`() {
        assertEquals(
            "https://a.example.com/%E4%B8%AD",
            FeedUrls.safeWebUrl("https://a.example.com/%E4%B8%AD"),
        )
    }
}
