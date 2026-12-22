package cn.dkarbon.enroute.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 离线模型格式与真实门户样本的回归测试；只使用打包后同一份权重，不联网。 */
class LibraryCaptchaRecognizerTest {
    private fun root(): File = listOf(File("."), File("app")).first { File(it, "src/main/assets/library_captcha_v2.bin").isFile }

    private fun recognize(sample: String): String? {
        // Android unit tests do not ship java.desktop；夹具为原 JPEG 解码后的 RGB888，Android 侧由 BitmapFactory 解码。
        val raw = File(root(), "src/test/resources/library/$sample").readBytes()
        assertEquals(LibraryCaptchaRecognizer.WIDTH * LibraryCaptchaRecognizer.HEIGHT * 3, raw.size)
        val pixels = IntArray(raw.size / 3) { i ->
            ((raw[3 * i].toInt() and 255) shl 16) or
                ((raw[3 * i + 1].toInt() and 255) shl 8) or
                (raw[3 * i + 2].toInt() and 255)
        }
        val model = File(root(), "src/main/assets/library_captcha_v2.bin").readBytes()
        return LibraryCaptchaRecognizer.fromBytes(model).recognize(pixels)
    }

    @Test fun recognizesPackedPortalSamples() {
        // 两张来自门户 /captcha 的样本；标签由原始训练标签与人工复核交叉确认。
        assertEquals("KF30", recognize("raw_001.rgb"))
        assertEquals("EFG6", recognize("raw_002.rgb"))
    }

    @Test fun rejectsWrongNumberOrSizeOfPixels() {
        val recognizer = LibraryCaptchaRecognizer.fromBytes(
            File(root(), "src/main/assets/library_captcha_v2.bin").readBytes(),
        )
        assertNull(recognizer.recognize(IntArray(100)))
        assertNull(recognizer.recognize(IntArray(LibraryCaptchaRecognizer.WIDTH * LibraryCaptchaRecognizer.HEIGHT + 1)))
    }

    @Test fun rejectsUnknownModelHeaderWithoutGuessingWeights() {
        val model = File(root(), "src/main/assets/library_captcha_v2.bin").readBytes()
        assertTrue(runCatching { LibraryCaptchaRecognizer.fromBytes(model.copyOf().also { it[0] = 0 }) }.isFailure)
        assertTrue(runCatching { LibraryCaptchaRecognizer.fromBytes(model.copyOf(model.size - 3)) }.isFailure)
    }

    @Test fun modelContainsExpectedNumberOfFiniteWeights() {
        val bytes = File(root(), "src/main/assets/library_captcha_v2.bin").readBytes()
        val buf = java.nio.ByteBuffer.wrap(bytes, 12, bytes.size - 12).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        var finite = 0
        while (buf.remaining() >= 4) if (buf.float.isFinite()) finite++
        val expected = 24 * 3 * 25 + 24 + 48 * 24 * 9 + 48 + 64 * 48 * 9 + 64 +
            128 * 64 * 4 * 13 + 128 + 4 * (33 * 128 + 33)
        assertEquals(expected, finite)
    }
}
