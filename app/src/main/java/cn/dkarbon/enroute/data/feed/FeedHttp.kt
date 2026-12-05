package cn.dkarbon.enroute.data.feed

import cn.dkarbon.enroute.data.DebugLog
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * 抓取用的 HTTP。
 *
 * 三条实测结论写死在这里：
 *   1. 响应体是 **UTF-8**（四个站实测都是，但保留 charset 探测兜底，别假设）
 *   2. 支持 gzip（`Vary: Accept-Encoding`），不带就白吃流量
 *   3. 支持 ETag / Last-Modified 条件请求 —— **m57 已接上**（见 [get] 的 etag / lastModified 形参）
 */
object FeedHttp {

    /**
     * 抓取 UA —— **桌面版浏览器**（2026-12-02 改）。
     *
     * 以前用的是 `SYAU-Enroute/1.0 …`，实测有三家站（高教学会、我爱竞赛网、创新创业平台）
     * 会按 UA 把请求 302 到移动版 `m.*` 域名，而移动版既不在闸门白名单里、结构也和桌面版不同。
     * 现在统一用桌面版 UA：和 PC 端抓下来的页面**同一套结构**，解析规则不用分叉。
     *
     * 仍然只抓列表页与详情页，不发任何写请求；链接里带着我们的身份说明（见 docs/）。
     */
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    /** @param elapsedMs 本次请求耗时（票 20 / D1）；`-1` = 未计时 */
    data class Resp(
        val status: Int,
        val body: String,
        val finalUrl: String,
        val elapsedMs: Long = -1,
        /** 响应头里的 ETag（m57 条件请求用；没有就是空串） */
        val etag: String = "",
        /** 响应头里的 Last-Modified（m57 条件请求用；没有就是空串） */
        val lastModified: String = "",
    )

    /**
     * @param etag 上次该地址的 ETag；非空时带 If-None-Match，服务器回 304 就省掉整个下载与解析
     * @param lastModified 上次该地址的 Last-Modified；非空时带 If-Modified-Since
     */
    fun get(
        url: String,
        timeoutMs: Int = 15_000,
        etag: String = "",
        lastModified: String = "",
    ): Resp {
        // 票 20 / D1：自己计时（nanoTime，不受系统时间调整影响）
        val startedAt = System.nanoTime()
        var current = url
        var hops = 0
        while (hops < 5) {
            // 每一跳都过闸：跳转可以把我们带到任意主机（含站外、含 file:// 之类）
            FeedGuard.check(current)?.let { why ->
                DebugLog.http("FEED", "GET", current, -1, 0, note = "已拦下：$why")
                return Resp(-1, "", current, msSince(startedAt))
            }
            val host = runCatching { URI(current).host.orEmpty() }.getOrDefault("")
            FeedGuard.waitFor(host).takeIf { it > 0 }?.let { Thread.sleep(it) }
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "GET"
                conn.instanceFollowRedirects = false
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs * 2
                conn.setRequestProperty("User-Agent", UA)
                conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                conn.setRequestProperty("Accept-Encoding", "gzip")
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                if (etag.isNotBlank()) conn.setRequestProperty("If-None-Match", etag)
                if (lastModified.isNotBlank()) conn.setRequestProperty("If-Modified-Since", lastModified)

                val code = conn.responseCode
                val loc = conn.getHeaderField("Location")

                if (code in 300..399 && loc != null) {
                    current = FeedParser.resolve(current, loc)
                    hops++
                    continue
                }

                if (code == 304) {
                    // 内容没变：不下载、不解析，调用方当成功处理
                    DebugLog.http("FEED", "GET", current, code, 0, elapsedMs = msSince(startedAt), note = "304 未改动")
                    return Resp(304, "", current, msSince(startedAt))
                }

                if (code !in 200..299) {
                    DebugLog.http("FEED", "GET", current, code, 0, elapsedMs = msSince(startedAt), note = "非 2xx")
                    return Resp(code, "", current, msSince(startedAt))
                }

                // 上限在**读取时**生效，不是读完再判断 —— 读完就已经把内存吃掉了
                val raw = try {
                    conn.inputStream.use { FeedGuard.readCapped(it, FeedGuard.MAX_TEXT_BYTES) }
                } catch (e: FeedGuard.TooLarge) {
                    DebugLog.http("FEED", "GET", current, code, 0, elapsedMs = msSince(startedAt), note = e.message.orEmpty())
                    return Resp(-2, "", current, msSince(startedAt))
                }
                val enc = conn.getHeaderField("Content-Encoding").orEmpty()
                // 解压后同样限一次：gzip 炸弹在压缩体那一层是看不出来的
                val bytes = if (enc.contains("gzip", true)) {
                    runCatching {
                        GZIPInputStream(raw.inputStream()).use { FeedGuard.readCapped(it, FeedGuard.MAX_TEXT_BYTES) }
                    }.getOrDefault(raw)
                } else {
                    raw
                }
                val text = decode(bytes, conn.contentType.orEmpty())
                val elapsed = msSince(startedAt)
                DebugLog.http("FEED", "GET", current, code, bytes.size, elapsedMs = elapsed, preview = text.take(120))
                return Resp(
                    code,
                    text,
                    current,
                    elapsed,
                    conn.getHeaderField("ETag").orEmpty(),
                    conn.getHeaderField("Last-Modified").orEmpty(),
                )
            } finally {
                runCatching { conn.disconnect() }
            }
        }
        return Resp(-1, "", url)
    }

    /**
     * 取二进制（图片）。与 [get] 同一套 UA / 超时 / 跳转策略，只是不解码成文本。
     *
     * @return 2xx 的字节；非 2xx 或异常返回 null（图片是锦上添花，不值得让整页失败）
     */
    fun getBytes(url: String, timeoutMs: Int = 15_000): ByteArray? {
        val startedAt = System.nanoTime()
        var current = url
        var hops = 0
        while (hops < 5) {
            if (FeedGuard.check(current) != null) return null
            val host = runCatching { URI(current).host.orEmpty() }.getOrDefault("")
            FeedGuard.waitFor(host).takeIf { it > 0 }?.let { Thread.sleep(it) }
            val conn = runCatching { URL(current).openConnection() as HttpURLConnection }.getOrNull() ?: return null
            try {
                conn.requestMethod = "GET"
                conn.instanceFollowRedirects = false
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs * 2
                conn.setRequestProperty("User-Agent", UA)
                conn.setRequestProperty("Accept", "image/*,*/*;q=0.8")
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                val code = conn.responseCode
                val loc = conn.getHeaderField("Location")
                if (code in 300..399 && loc != null) {
                    current = FeedParser.resolve(current, loc)
                    hops++
                    continue
                }
                if (code !in 200..299) {
                    DebugLog.http("FEED", "IMG", current, code, 0, elapsedMs = msSince(startedAt), note = "非 2xx")
                    return null
                }
                val bytes = try {
                    conn.inputStream.use { FeedGuard.readCapped(it, FeedGuard.MAX_IMAGE_BYTES) }
                } catch (e: FeedGuard.TooLarge) {
                    DebugLog.http("FEED", "IMG", current, code, 0, note = e.message.orEmpty())
                    return null
                }
                DebugLog.http("FEED", "IMG", current, code, bytes.size, elapsedMs = msSince(startedAt))
                return bytes
            } catch (e: Exception) {
                DebugLog.error("FEED", "取图片失败 $current · ${e.javaClass.simpleName}: ${e.message}")
                return null
            } finally {
                runCatching { conn.disconnect() }
            }
        }
        return null
    }

    /** 从 nanoTime 起算到现在的毫秒数 */
    private fun msSince(startedAt: Long): Long = (System.nanoTime() - startedAt) / 1_000_000

    /** 编码探测：header 的 charset → meta charset → UTF-8 */
    private fun decode(bytes: ByteArray, contentType: String): String {
        var charset = Regex("""charset=([\w-]+)""", RegexOption.IGNORE_CASE)
            .find(contentType)?.groupValues?.get(1)

        if (charset == null) {
            val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
            charset = Regex("""charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE)
                .find(head)?.groupValues?.get(1)
        }

        val cs = runCatching { charsetOf(charset ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)
        // 剥 UTF-8 BOM：2026-11-21 实测 7 个校内源里 6 个带 BOM（EF BB BF）。
    // 不剥的话第一行变成 "\uFEFF<html…"，任何行首正则 / startsWith 判定都会整条失效。
    return String(bytes, cs).removePrefix("\uFEFF")
    }

    private fun charsetOf(name: String): java.nio.charset.Charset = when (name.lowercase()) {
        "gb2312", "gbk", "gb18030" -> Charset.forNameOrUtf8("GB18030")
        else -> Charset.forNameOrUtf8(name)
    }

    private object Charset {
        fun forNameOrUtf8(name: String): java.nio.charset.Charset =
            runCatching { java.nio.charset.Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
    }
}
