package cn.dkarbon.enroute.data.feed

import android.content.Context
import android.webkit.MimeTypeMap
import java.io.File
import java.security.MessageDigest

/**
 * 附件的本地缓存：`filesDir/feed/files/<sha1(url)>.<ext>`（2026-12-13）。
 *
 * 为什么现在才做：以前附件只能交给浏览器，用户下完还得自己回浏览器找文件。
 * 现在「可直下的附件」下载到 App 私有目录，点开就能预览（PDF 走内嵌阅读，其它交系统查看器）。
 *
 * 三条边界：
 *  · **只下 FeedGuard 放行的地址** —— `download.jsp?…` 这类挂验证码的地址在界面层就判成
 *    「浏览器打开」，根本不会走到这里；这里再拦一次是兜底。
 *  · **服务器回 HTML 不当文件存**（验证码页 / 错误页）—— 见 `FeedHttp.fetchFile`。
 *  · 单文件 20 MB 上限，与正文图片分开存，`clear()` 时整目录删。
 *
 * 文件名用 URL 的 sha1：同一份附件在不同文章里只存一份；扩展名取 URL 后缀或 Content-Type，
 * 只用于给系统查看器认 MIME，不影响内容。
 */
object FeedFiles {

    /** 认得出来的附件后缀（决定 MIME；认不出就落 `bin`） */
    private val KNOWN_EXTS = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "zip", "txt", "csv", "jpg", "jpeg", "png", "gif", "webp",
    )

    fun dir(ctx: Context): File = File(ctx.filesDir, "feed/files").apply { mkdirs() }

    /** 本地已有的那份；没有返回 null。按 sha1 前缀扫目录，不依赖记住原 URL 的后缀 */
    fun cached(ctx: Context, url: String): File? {
        val prefix = hash(url) + "."
        return dir(ctx).listFiles()?.firstOrNull {
            it.isFile && it.name.startsWith(prefix) && it.length() > 0
        }
    }

    /**
     * 下载到本地（已存在直接返回）。阻塞调用，请在 IO 线程里用。
     *
     * @return 落盘的文件；下不到 / 超限 / 返回 HTML 时 null
     */
    fun ensure(ctx: Context, url: String, maxBytes: Int = FeedHttp.MAX_FILE_BYTES): File? {
        cached(ctx, url)?.let { return it }
        val resp = FeedHttp.fetchFile(url, cap = maxBytes) ?: return null
        if (resp.bytes.isEmpty() || resp.bytes.size > maxBytes) return null
        val ext = extFor(url, resp.contentType)
        return runCatching {
            val target = File(dir(ctx), hash(url) + "." + ext)
            val tmp = File(target.absolutePath + ".tmp")
            tmp.writeBytes(resp.bytes)
            val ok = tmp.renameTo(target)
            if (ok) {
                prune(ctx)
                target
            } else {
                null
            }
        }.getOrNull()
    }

    /** 给系统查看器用的 MIME；认不出就当二进制流 */
    fun mimeOf(file: File): String {
        val ext = file.extension.lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    /** 文本预览单次读取上限（512 KB）：再大就不是「看一眼前言」了 */
    const val TEXT_PREVIEW_BYTES = 512 * 1024

    /**
     * 读文本类附件（txt / csv）。阻塞调用，请在 IO 线程里用。
     *
     * 只读前 [maxBytes]：大文件不把整份读进内存，界面据 `file.length()` 自己说明「只显示前 2 MB」。
     */
    fun readText(file: File, maxBytes: Int = TEXT_PREVIEW_BYTES): String {
        val bytes = runCatching {
            file.inputStream().use { input ->
                val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (total < maxBytes) {
                    val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                }
                out.toByteArray()
            }
        }.getOrDefault(ByteArray(0))
        return decodeText(bytes)
    }

    /**
     * 文本解码：先按 UTF-8 严格解，失败退 GB18030（校内 txt 常是 GBK）。
     * 纯函数，JVM 单测直接打。
     */
    internal fun decodeText(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val utf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()
        val text = utf8
            ?: runCatching { String(bytes, java.nio.charset.Charset.forName("GB18030")) }
                .getOrDefault(String(bytes, Charsets.ISO_8859_1))
        return text.removePrefix("\uFEFF")
    }

    fun clear(ctx: Context) {
        runCatching { dir(ctx).deleteRecursively() }
    }

    /** 目录总大小上限：超了从最老的开始删（附件是缓存，不是用户文件） */
    private const val KEEP_BYTES = 200L * 1024 * 1024

    private fun prune(ctx: Context) {
        val files = dir(ctx).listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        if (total <= KEEP_BYTES) return
        for (f in files) {
            if (total <= KEEP_BYTES) break
            total -= f.length()
            runCatching { f.delete() }
        }
    }

    /**
     * 扩展名：URL 后缀优先，其次 Content-Type。纯函数，JVM 单测直接打。
     *
     * 为什么 URL 优先：很多站点用 `xxx.pdf?e=.pdf` 这种地址，`?` 后面的内容不能当后缀；
     * 但 Content-Type 有时是 `application/octet-stream`（不指明具体类型），那时只能靠 URL。
     */
    internal fun extFor(url: String, contentType: String): String {
        val fromUrl = url.substringBefore('?').substringBefore('#')
            .substringAfterLast('/')
            .substringAfterLast('.')
            .lowercase()
        if (fromUrl in KNOWN_EXTS) return if (fromUrl == "jpeg") "jpg" else fromUrl

        val ct = contentType.substringBefore(';').trim().lowercase()
        return when {
            ct == "application/pdf" -> "pdf"
            ct == "application/msword" -> "doc"
            ct == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            ct == "application/vnd.ms-excel" -> "xls"
            ct == "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            ct == "application/vnd.ms-powerpoint" -> "ppt"
            ct == "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
            ct == "application/zip" || ct == "application/x-zip-compressed" -> "zip"
            ct == "text/plain" -> "txt"
            ct == "text/csv" -> "csv"
            ct.startsWith("image/") -> when (ct) {
                "image/png" -> "png"
                "image/gif" -> "gif"
                "image/webp" -> "webp"
                else -> "jpg"
            }
            else -> "bin"
        }
    }

    private fun hash(url: String): String =
        MessageDigest.getInstance("SHA-1")
            .digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
