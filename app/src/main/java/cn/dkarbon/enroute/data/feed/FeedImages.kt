package cn.dkarbon.enroute.data.feed

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * 资讯正文插图的本地缓存：`filesDir/feed/img/<sha1>.<ext>`。
 *
 * 为什么要落盘而不是每次现拉（2026-11-21 实测依据）：
 *  · 沈农新闻一张原图 2976×1984 / **2.4 MB**，正文版 1024×682 / 73 KB，差 33 倍；
 *  · 挑战杯一条正文 13 张图合计 **2.16 MB**；
 *  · 校团委、教务通知的图都在校内 `/__local/`，出校门根本拉不到 —— 缓存是唯一能重复看的办法。
 *
 * 与 [FacultyImages] 同一套做法：文件名取 URL 的 sha1，同一张图在不同文章里只存一份；
 * 只在「清除所有数据」时整目录删掉。
 *
 * ⚠️ 超限策略与教师图**不同**：教师图超 1 MB 直接放弃，正文图不能 ——
 * 长截图（服务外包大赛 873×3780 / 706 KB、竞赛成果 2845×1280 ×4 张）本身就是内容，
 * 放弃了正文就只剩一行标题。这里放宽到 3 MB，超了才放弃并在界面说明。
 *
 * 2026-12-11 两条收紧：
 *  · **扩展名按文件签名定**，不再从 URL 猜 —— 服务器回一张 HTML 错误页时 URL 照样叫 `.jpg`，
 *    存下来就是打不开的坏文件；现在非图片内容一律不进缓存。
 *  · 解码时按目标宽度采样（[sampleSizeFor]），不再把 2976 宽的原图整张读进内存。
 */
object FeedImages {

    /** 单张上限：实测正文图最大 2.4 MB（沈农新闻原图），超 3 MB 的多半不是正文图 */
    private const val MAX_BYTES = 3 * 1024 * 1024

    /** 一条正文最多下几张：实测最多 13 张（挑战杯），取前 8 张够看 */
    private const val MAX_IMAGES = 8

    /** 缓存里可能出现的扩展名（按签名识别出的四种） */
    private val EXTS = listOf(".jpg", ".png", ".gif", ".webp")

    fun dir(ctx: Context): File = File(ctx.filesDir, "feed/img").apply { mkdirs() }

    fun fileFor(ctx: Context, url: String, ext: String): File {
        val hash = MessageDigest.getInstance("SHA-1")
            .digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(dir(ctx), hash + ext)
    }

    /** 本地已有的那张；没有返回 null（界面显示空位，不去猜） */
    fun cached(ctx: Context, url: String): File? =
        EXTS.firstNotNullOfOrNull { ext ->
            fileFor(ctx, url, ext).takeIf { it.isFile && it.length() > 0 }
        }

    /**
     * 把 [urls] 里还没落盘的几张拉下来。阻塞调用，请在 IO 线程里用。
     *
     * 单张失败只是少一张图，不影响文字与其它图。
     */
    fun ensure(ctx: Context, urls: List<String>): List<File> = urls.take(MAX_IMAGES).mapNotNull { url ->
        cached(ctx, url)?.let { return@mapNotNull it }
        val resp = FeedHttp.fetchImage(url) ?: return@mapNotNull null
        if (resp.bytes.isEmpty() || resp.bytes.size > MAX_BYTES) return@mapNotNull null
        // 只看内容，不看 URL：不是图片（HTML 错误页 / 空壳）就丢掉，别把坏文件写进缓存
        val ext = imageExtOf(resp.bytes) ?: return@mapNotNull null
        runCatching {
            val target = fileFor(ctx, url, ext)
            val tmp = File(target.absolutePath + ".tmp")
            tmp.writeBytes(resp.bytes)
            if (tmp.renameTo(target)) target else null
        }.getOrNull()
    }

    fun clear(ctx: Context) {
        runCatching { dir(ctx).deleteRecursively() }
    }

    /**
     * 按文件头判断图片类型；不是这四种之一就返回 null。
     *
     * 判据：JPEG `FF D8 FF`、PNG `89 50 4E 47 0D 0A 1A 0A`、GIF `GIF8`、
     * WebP `RIFF....WEBP`。这四种覆盖了实测所有正文图（jpg / png / gif / webp）。
     */
    fun imageExtOf(bytes: ByteArray): String? = when {
        bytes.size >= 3 && bytes.u(0) == 0xFF && bytes.u(1) == 0xD8 && bytes.u(2) == 0xFF -> ".jpg"
        bytes.size >= 8 && bytes.u(0) == 0x89 && bytes.u(1) == 0x50 &&
            bytes.u(2) == 0x4E && bytes.u(3) == 0x47 -> ".png"
        bytes.size >= 6 && bytes.u(0) == 0x47 && bytes.u(1) == 0x49 && bytes.u(2) == 0x46 &&
            bytes.u(3) == 0x38 -> ".gif"
        bytes.size >= 12 && bytes.u(0) == 0x52 && bytes.u(1) == 0x49 && bytes.u(2) == 0x46 &&
            bytes.u(3) == 0x46 && bytes.u(8) == 0x57 && bytes.u(9) == 0x45 &&
            bytes.u(10) == 0x42 && bytes.u(11) == 0x50 -> ".webp"
        else -> null
    }

    /**
     * 解码采样倍率：把长截图/原图缩到目标宽度附近，同时给总像素封顶。
     *
     * `BitmapFactory` 的 `inSampleSize` 只能取 2 的幂（向下取整时更小更省内存），
     * 所以这里算出来的值直接交给它，不追求精确宽度。
     *
     * @param targetWidthPx 期望显示宽度（dp → px），`<= 0` 表示不按宽度缩
     * @param maxPixels 单张位图上限，默认 400 万像素（约 16 MB ARGB_8888）
     */
    fun sampleSizeFor(
        srcWidth: Int,
        srcHeight: Int,
        targetWidthPx: Int,
        maxPixels: Long = 4_000_000L,
    ): Int {
        if (srcWidth <= 0 || srcHeight <= 0) return 1
        var sample = 1
        if (targetWidthPx > 0) {
            while (srcWidth / (sample * 2) >= targetWidthPx) sample *= 2
        }
        while (srcWidth.toLong() * srcHeight.toLong() / (sample.toLong() * sample) > maxPixels) {
            sample *= 2
        }
        return sample
    }

    private fun ByteArray.u(i: Int): Int = this[i].toInt() and 0xFF
}
