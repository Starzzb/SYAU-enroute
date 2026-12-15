package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.BodyPayload
import cn.dkarbon.enroute.data.feed.FeedLink
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「这次抓算不算成功」的判据（2026-12-11）。
 *
 * 以前仓库用 `payload.isEmpty` 决定要不要写永久缓存：只要 `text` 不是空白就算成功。
 * 但一个被截断的模板、一段只有省略号的页面，`text` 也不是空的 —— 存下来就是
 * 「永久缓存了一份读不了的东西」。这里锁住「只有符号的正文不算可用内容」，
 * 同时保证纯附件 / 纯图片 / 纯 PDF 的公告仍然算抓到。
 */
class FeedBodyContentTest {

    @Test
    fun `只有符号与空白的正文不算可用内容`() {
        assertFalse(BodyPayload(text = "… — · 。").hasUsableContent)
        assertFalse(BodyPayload(text = "   ").hasUsableContent)
        assertFalse(BodyPayload().hasUsableContent)
    }

    @Test
    fun `有汉字或数字算可用内容`() {
        assertTrue(BodyPayload(text = "关于期末考试安排的通知").hasUsableContent)
        assertTrue(BodyPayload(text = "2026").hasUsableContent)
    }

    @Test
    fun `纯附件 纯图片 纯 PDF 都算可用内容`() {
        assertTrue(
            BodyPayload(attachments = listOf(FeedLink("名单.xls", "https://a/b.xls", isAttachment = true)))
                .hasUsableContent,
        )
        assertTrue(BodyPayload(images = listOf(FeedLink("", "https://a/b.jpg"))).hasUsableContent)
        assertTrue(BodyPayload(pdfUrl = "https://a/b.pdf").hasUsableContent)
    }
}
