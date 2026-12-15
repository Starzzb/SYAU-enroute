package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.feed.FeedImages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 正文插图的格式识别与解码采样（2026-12-11）。
 *
 * 两件事：
 *  1. 扩展名按**文件签名**定，不按 URL 猜 —— 服务器回 HTML 错误页时 URL 照样叫 `.jpg`；
 *  2. 解码按目标宽度采样，2976 宽的原图不再整张读进内存。
 */
class FeedImageFormatTest {

    private fun bytes(vararg v: Int): ByteArray = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun `四种实测格式按签名识别`() {
        assertEquals(".jpg", FeedImages.imageExtOf(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0x00)))
        assertEquals(
            ".png",
            FeedImages.imageExtOf(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)),
        )
        assertEquals(".gif", FeedImages.imageExtOf(bytes(0x47, 0x49, 0x46, 0x38, 0x39, 0x61)))
        assertEquals(
            ".webp",
            FeedImages.imageExtOf(bytes(0x52, 0x49, 0x46, 0x46, 0x00, 0x00, 0x00, 0x00, 0x57, 0x45, 0x42, 0x50)),
        )
    }

    @Test
    fun `HTML 错误页与空字节不算图片`() {
        assertNull(FeedImages.imageExtOf("<html><body>404</body></html>".toByteArray()))
        assertNull(FeedImages.imageExtOf(ByteArray(0)))
        assertNull(FeedImages.imageExtOf(bytes(0xFF, 0xD8))) // 头不完整
    }

    @Test
    fun `原图按目标宽度采样`() {
        // 沈农新闻实测原图 2976×1984；目标 720 → 1/4 边长
        assertEquals(4, FeedImages.sampleSizeFor(2976, 1984, 720))
        // 长截图 873×3780：本来就比目标窄，不缩
        assertEquals(1, FeedImages.sampleSizeFor(873, 3780, 720))
    }

    @Test
    fun `总像素封顶 超出继续降采样`() {
        // 12000×9000 = 1.08 亿像素；只按宽度 100 缩到 64 还剩 2600 万，必须继续降
        val sample = FeedImages.sampleSizeFor(12000, 9000, 100)
        val pixels = 12000L * 9000L / (sample.toLong() * sample)
        assert(pixels <= 4_000_000L) { "采样 $sample 后仍有 $pixels 像素" }
    }

    @Test
    fun `尺寸解不出来时返回 1`() {
        assertEquals(1, FeedImages.sampleSizeFor(0, 0, 720))
        assertEquals(1, FeedImages.sampleSizeFor(-1, 100, 720))
    }
}
