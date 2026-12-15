package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.FeedGuard
import cn.dkarbon.enroute.data.feed.FeedHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/**
 * gzip 响应的解码口径（2026-12-11）。
 *
 * 背景：`FeedHttp.get()` 以前在解压失败时 `getOrDefault(raw)` —— 把**压缩字节**继续当
 * HTML 解码、交给解析器。运气好解析出 0 条，运气不好把二进制里的片段当成标题。
 * 现在解压失败抛异常、调用方转成 `STATUS_BAD_ENCODING` 明确失败。
 *
 * 这里锁的是纯字节行为，不碰网络。
 */
class FeedHttpGzipTest {

    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    @Test
    fun `正常 gzip 解出原文`() {
        val raw = gzip("沈阳农业大学通知正文")
        assertEquals("沈阳农业大学通知正文", String(FeedHttp.gunzipCapped(raw), Charsets.UTF_8))
    }

    @Test
    fun `截断的 gzip 抛异常 而不是把压缩字节当正文`() {
        val raw = gzip("正文".repeat(200))
        val broken = raw.copyOf(raw.size / 2)
        assertThrows(Exception::class.java) { FeedHttp.gunzipCapped(broken) }
    }

    @Test
    fun `不是 gzip 的字节抛异常`() {
        val html = "<html><body>这不是压缩包</body></html>".toByteArray(Charsets.UTF_8)
        assertThrows(Exception::class.java) { FeedHttp.gunzipCapped(html) }
    }

    @Test
    fun `解压后超过上限抛 TooLarge`() {
        val raw = gzip("a".repeat(4096))
        assertThrows(FeedGuard.TooLarge::class.java) { FeedHttp.gunzipCapped(raw, cap = 1024) }
    }
}
