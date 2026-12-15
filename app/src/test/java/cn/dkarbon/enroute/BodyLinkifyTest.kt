package cn.dkarbon.enroute

import cn.dkarbon.enroute.ui.feed.BodyLinkify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正文裸 URL 识别（2026-12-13）。
 *
 * 站方常把地址直接写在句子里；识别出来才能点。规则：只认 http/https，
 * 末尾标点不算地址的一部分。
 */
class BodyLinkifyTest {

    @Test
    fun `句子里的 https 地址被识别`() {
        val text = "详情见 https://jwc.syau.edu.cn/info/1002/24476.htm 。"
        val ranges = BodyLinkify.bareUrls(text)
        assertEquals(1, ranges.size)
        assertEquals("https://jwc.syau.edu.cn/info/1002/24476.htm", text.substring(ranges[0].first, ranges[0].last + 1))
    }

    @Test
    fun `末尾中文标点不算地址`() {
        val text = "报名网址：http://cxcy.syau.edu.cn/comp/info?id=1542，请按时提交。"
        val ranges = BodyLinkify.bareUrls(text)
        assertEquals(1, ranges.size)
        assertEquals("http://cxcy.syau.edu.cn/comp/info?id=1542", text.substring(ranges[0].first, ranges[0].last + 1))
    }

    @Test
    fun `末尾英文句号与右括号不算地址`() {
        val text = "见 https://a.example.com/x)."
        val ranges = BodyLinkify.bareUrls(text)
        assertEquals(1, ranges.size)
        assertEquals("https://a.example.com/x", text.substring(ranges[0].first, ranges[0].last + 1))
    }

    @Test
    fun `一句里多个地址都能识别`() {
        val text = "A https://a.example.com/1 与 B http://b.example.com/2 。"
        val ranges = BodyLinkify.bareUrls(text)
        assertEquals(2, ranges.size)
    }

    @Test
    fun `不猜 www 与邮箱`() {
        assertTrue(BodyLinkify.bareUrls("访问 www.example.com 看看").isEmpty())
        assertTrue(BodyLinkify.bareUrls("联系 abc@example.com").isEmpty())
    }

    @Test
    fun `只有协议头不算地址`() {
        assertTrue(BodyLinkify.bareUrls("https:// 后面没东西").isEmpty())
    }

    @Test
    fun `空文本不炸`() {
        assertTrue(BodyLinkify.bareUrls("").isEmpty())
    }
}
