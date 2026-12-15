package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.FeedFiles
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 附件扩展名判定（2026-12-13）。
 *
 * 扩展名只用于两件事：给本地文件命名、给系统查看器认 MIME。
 * 规则是「URL 后缀优先，其次 Content-Type」—— 很多站点把后缀写在查询串里
 * （`xxx.pdf?e=.pdf`），不能把 `?` 后面的内容当后缀。
 */
class FeedFilesTest {

    @Test
    fun `URL 后缀优先于 Content-Type`() {
        assertEquals(
            "pdf",
            FeedFiles.extFor(
                "https://jwc.syau.edu.cn/__local/A/B/x.pdf?e=.pdf",
                "application/octet-stream",
            ),
        )
        assertEquals(
            "xlsx",
            FeedFiles.extFor("http://cxcy.syau.edu.cn/compattach/123.xlsx", "application/zip"),
        )
    }

    @Test
    fun `URL 没有可用后缀时看 Content-Type`() {
        assertEquals(
            "jpg",
            FeedFiles.extFor(
                "http://cxcy.syau.edu.cn/comp/articledownload?aid=175&id=161",
                "image/jpeg",
            ),
        )
        assertEquals(
            "xls",
            FeedFiles.extFor(
                "http://cxcy.syau.edu.cn/comp/articledownload?aid=175&id=162",
                "application/vnd.ms-excel",
            ),
        )
        assertEquals(
            "docx",
            FeedFiles.extFor(
                "https://a.example.com/download",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ),
        )
    }

    @Test
    fun `jpeg 统一落成 jpg`() {
        assertEquals("jpg", FeedFiles.extFor("https://a.example.com/a.jpeg", ""))
    }

    @Test
    fun `认不出就给 bin 不瞎猜`() {
        assertEquals("bin", FeedFiles.extFor("https://a.example.com/download.jsp", "application/octet-stream"))
        assertEquals("bin", FeedFiles.extFor("https://a.example.com/x", "text/html; charset=utf-8"))
    }

    @Test
    fun `查询串里的假后缀不算后缀`() {
        assertEquals(
            "bin",
            FeedFiles.extFor("https://a.example.com/get?file=report.pdf", "application/octet-stream"),
        )
    }

    @Test
    fun `UTF-8 文本原样解出`() {
        assertEquals("沈阳农业大学通知", FeedFiles.decodeText("沈阳农业大学通知".toByteArray()))
    }

    @Test
    fun `GB18030 文本也能解`() {
        // 校内 txt 常是 GBK；UTF-8 严格解码会失败，应退到 GB18030
        val bytes = "沈阳农业大学通知".toByteArray(java.nio.charset.Charset.forName("GB18030"))
        assertEquals("沈阳农业大学通知", FeedFiles.decodeText(bytes))
    }

    @Test
    fun `UTF-8 BOM 被剥掉`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "通知".toByteArray()
        assertEquals("通知", FeedFiles.decodeText(bytes))
    }

    @Test
    fun `空字节返回空串`() {
        assertEquals("", FeedFiles.decodeText(ByteArray(0)))
    }
}
