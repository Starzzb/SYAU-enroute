package cn.dkarbon.enroute.library

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 本地、离线的一次性图形验证码识别器。模型只做前向推理，不联网、不记录图片或识别结果。
 * 输入必须是 104×38 RGB（ARGB int 低 24 位），输出是模型给出的四个字符，不代表验证码已被服务端接受。
 */
class LibraryCaptchaRecognizer private constructor(private val fw: FloatArray) {
    companion object {
        const val WIDTH = 104
        const val HEIGHT = 38
        const val CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456"
        private const val MAGIC = "SYAUCAP2"
        private const val CONV1 = 24
        private const val CONV2 = 48
        private const val CONV3 = 64
        private const val HIDDEN = 128
        private const val CLASSES = 33
        // 权重顺序：c1.w,c1.b,c2.w,c2.b,c3.w,c3.b,fc.w,fc.b,四个 head.w/head.b。
        private const val C1_W = 0
        private const val C1_B = C1_W + 24 * 3 * 25
        private const val C2_W = C1_B + 24
        private const val C2_B = C2_W + 48 * 24 * 9
        private const val C3_W = C2_B + 48
        private const val C3_B = C3_W + 64 * 48 * 9
        private const val FC_W = C3_B + 64
        private const val FC_B = FC_W + 128 * 64 * 4 * 13
        private const val HEAD = FC_B + 128

        /** 从应用私有 assets 中的只读权重构造。格式错误时拒绝加载，不填充或猜测。 */
        fun fromBytes(model: ByteArray): LibraryCaptchaRecognizer {
            require(model.size > 12 && String(model, 0, 8, Charsets.US_ASCII) == MAGIC) { "识别模型格式不匹配" }
            val bytes = ByteBuffer.wrap(model)
            require(bytes.order(ByteOrder.LITTLE_ENDIAN).getInt(8) == 16) { "识别模型层数不匹配" }
            require((model.size - 12) % 4 == 0) { "识别模型长度异常" }
            val fw = FloatArray((model.size - 12) / 4)
            // getInt(8) 是绝对读取，不移动 position；跳过文件头 12 字节后才读权重。
            bytes.position(12)
            bytes.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(fw)
            return LibraryCaptchaRecognizer(fw)
        }
    }

    /**
     * 同步 CPU 推理。像素按行优先，每个 int 为 0xRRGGBB（忽略 alpha）。
     * 尺寸不对返回 null；识别文本不做数据库查询、保存或自动重发。
     */
    fun recognize(rgb: IntArray): String? {
        if (rgb.size != WIDTH * HEIGHT) return null
        val x = FloatArray(3 * HEIGHT * WIDTH)
        for (i in rgb.indices) {
            val p = rgb[i]
            x[i] = ((p shr 16) and 255) / 255f
            x[HEIGHT * WIDTH + i] = ((p shr 8) and 255) / 255f
            x[2 * HEIGHT * WIDTH + i] = (p and 255) / 255f
        }
        val a1 = conv(x, 3, HEIGHT, WIDTH, CONV1, 5, 5, 2, C1_W, C1_B)
        val p1 = pool(a1, CONV1, HEIGHT, WIDTH) // 19×52
        val a2 = conv(p1, CONV1, 19, 52, CONV2, 3, 3, 1, C2_W, C2_B)
        val p2 = pool(a2, CONV2, 19, 52) // 9×26
        val a3 = conv(p2, CONV2, 9, 26, CONV3, 3, 3, 1, C3_W, C3_B)
        val p3 = pool(a3, CONV3, 9, 26) // 4×13
        val flat = p3 // CHW 已按通道、行、列展开
        require(flat.size == CONV3 * 4 * 13)
        val fcW = FC_W
        val fcB = FC_B
        val head = HEAD
        val hid = FloatArray(HIDDEN)
        for (j in 0 until HIDDEN) {
            var sum = fw[fcB + j]
            val row = fcW + j * flat.size
            for (k in flat.indices) sum += fw[row + k] * flat[k]
            if (sum > 0f) hid[j] = sum
        }
        val sb = StringBuilder(4)
        for (pos in 0 until 4) {
            val hb = head + pos * (CLASSES * HIDDEN + CLASSES)
            val bestClass = (0 until CLASSES).maxByOrNull { c ->
                var sum = fw[hb + CLASSES * HIDDEN + c]
                val row = hb + c * HIDDEN
                for (j in 0 until HIDDEN) sum += fw[row + j] * hid[j]
                sum
            } ?: return null
            sb.append(CHARS[bestClass])
        }
        return sb.toString()
    }

    /** 权重偏移由各层元素数唯一确定，不能靠手工检查常量猜模型。 */
    private fun conv(
        input: FloatArray, inC: Int, inH: Int, inW: Int,
        outC: Int, kh: Int, kw: Int, pad: Int, wBase: Int, bBase: Int,
    ): FloatArray {
        val outH = inH
        val outW = inW
        val out = FloatArray(outC * outH * outW)
        for (oc in 0 until outC) {
            val bias = fw[bBase + oc]
            val obase = oc * outH * outW
            for (y in 0 until outH) {
                for (xx in 0 until outW) {
                    var sum = bias
                    for (ic in 0 until inC) {
                        val ibase = ic * inH * inW
                        val kbase = wBase + (oc * inC + ic) * kh * kw
                        for (ky in 0 until kh) {
                            val iy = y + ky - pad
                            if (iy !in 0 until inH) continue
                            val irow = ibase + iy * inW
                            val krow = kbase + ky * kw
                            for (kx in 0 until kw) {
                                val ix = xx + kx - pad
                                if (ix in 0 until inW) sum += fw[krow + kx] * input[irow + ix]
                            }
                        }
                    }
                    if (sum > 0f) out[obase + y * outW + xx] = sum
                }
            }
        }
        return out
    }

    private fun pool(input: FloatArray, c: Int, h: Int, w: Int): FloatArray {
        val oh = h / 2
        val ow = w / 2
        val out = FloatArray(c * oh * ow)
        for (ch in 0 until c) for (y in 0 until oh) for (x in 0 until ow) {
            val i = ch * h * w + (y * 2) * w + x * 2
            var m = input[i]
            val v = input[i + 1]; if (v > m) m = v
            val v2 = input[i + w]; if (v2 > m) m = v2
            val v3 = input[i + w + 1]; if (v3 > m) m = v3
            out[ch * oh * ow + y * ow + x] = m
        }
        return out
    }

}
