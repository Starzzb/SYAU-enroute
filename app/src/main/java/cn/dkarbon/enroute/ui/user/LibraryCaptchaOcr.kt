package cn.dkarbon.enroute.ui.user

import android.content.Context
import android.graphics.BitmapFactory
import cn.dkarbon.enroute.library.CaptchaImage
import cn.dkarbon.enroute.library.LibraryCaptchaRecognizer

/** 应用内置的本地验证码识别；仅解码内存里的服务器图片，不申请存储、相机或网络权限。 */
internal object LibraryCaptchaOcr {
    @Volatile
    private var model: LibraryCaptchaRecognizer? = null

    private fun load(context: Context): LibraryCaptchaRecognizer {
        return model ?: synchronized(this) {
            model ?: LibraryCaptchaRecognizer.fromBytes(
                context.applicationContext.assets.open("library_captcha_v2.bin").use { it.readBytes() }
            ).also { model = it }
        }
    }

    /** 返回四位猜测文本；图片格式或尺寸不符时返回 null，不伪造结果。 */
    fun recognize(context: Context, captcha: CaptchaImage): String? {
        if (captcha.bytes.isEmpty()) return null
        val bitmap = BitmapFactory.decodeByteArray(captcha.bytes, 0, captcha.bytes.size) ?: return null
        return try {
            if (bitmap.width != LibraryCaptchaRecognizer.WIDTH || bitmap.height != LibraryCaptchaRecognizer.HEIGHT) return null
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            load(context).recognize(pixels)
        } finally {
            bitmap.recycle()
        }
    }
}
